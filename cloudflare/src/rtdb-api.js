import { verifyWorkerSession } from './sessions.js';

const FIREBASE_PROJECT_ID = 'secret-notes-6c2ca';
const FIREBASE_ISSUER = `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`;
const FIREBASE_JWKS_URL = 'https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com';
const MAX_BODY_BYTES = 2_000_000;

let cachedKeys = null;
let cachedKeysUntil = 0;

function json(data, status = 200, headers = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...headers }
  });
}

function decodeBase64Url(value) {
  const normalized = value.replace(/-/g, '+').replace(/_/g, '/');
  const binary = atob(normalized + '='.repeat((4 - normalized.length % 4) % 4));
  return Uint8Array.from(binary, character => character.charCodeAt(0));
}

async function getFirebaseKey(kid, retryUnknownKid = true) {
  if (!cachedKeys || Date.now() >= cachedKeysUntil) {
    const response = await fetch(FIREBASE_JWKS_URL, { cf: { cacheTtl: 3600, cacheEverything: true } });
    if (!response.ok) throw new Error('Could not load Firebase signing keys.');
    const body = await response.json();
    cachedKeys = new Map((body.keys || []).map(key => [key.kid, key]));
    cachedKeysUntil = Date.now() + 50 * 60 * 1000;
  }
  const jwk = cachedKeys.get(kid);
  if (!jwk) {
    if (!retryUnknownKid) throw new Error('Unknown Firebase signing key.');
    cachedKeys = null;
    return getFirebaseKey(kid, false);
  }
  return crypto.subtle.importKey('jwk', jwk, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']);
}

export async function verifyFirebaseIdToken(token) {
  const parts = String(token || '').split('.');
  if (parts.length !== 3 || token.length > 12_000) return null;
  try {
    const header = JSON.parse(new TextDecoder().decode(decodeBase64Url(parts[0])));
    const claims = JSON.parse(new TextDecoder().decode(decodeBase64Url(parts[1])));
    if (header.alg !== 'RS256' || typeof header.kid !== 'string') return null;
    const key = await getFirebaseKey(header.kid);
    const signatureValid = await crypto.subtle.verify(
      'RSASSA-PKCS1-v1_5', key, decodeBase64Url(parts[2]), new TextEncoder().encode(`${parts[0]}.${parts[1]}`)
    );
    const now = Math.floor(Date.now() / 1000);
    if (!signatureValid || claims.aud !== FIREBASE_PROJECT_ID || claims.iss !== FIREBASE_ISSUER ||
        typeof claims.sub !== 'string' || !claims.sub || claims.sub.length > 128 ||
        !Number.isFinite(claims.exp) || claims.exp <= now || !Number.isFinite(claims.iat) || claims.iat > now + 60) return null;
    return claims;
  } catch (_) {
    return null;
  }
}

function parsePath(value) {
  if (typeof value !== 'string') throw new Error('A database path is required.');
  const parts = value.split('/').filter(Boolean);
  if (parts.length > 24 || parts.some(part => part === '.' || part === '..' || /[.#$\[\]]/.test(part) || part.length > 768)) {
    throw new Error('Invalid database path.');
  }
  return parts;
}

function own(claims, key) { return claims?.admin === true || claims?.userKey === key; }
function isMessenger(claims) { return claims?.messenger === true && typeof claims.userKey === 'string'; }

function safeUserRead(parts, claims) {
  if (claims.admin === true) return true;
  if (parts.length < 2 || parts[1] !== claims.userKey) {
    return parts[0] === 'users' && ((parts.length === 3 && parts[2] === 'username') ||
      (parts.length === 4 && parts[2] === 'settings' && parts[3] === 'profileImage'));
  }
  if (parts.length < 3) return false;
  const field = parts[2];
  if (field === 'settings') return true;
  return parts.length === 3 && [
    'username', 'online', 'lastSeen', 'channel', 'notifyWhenOffline',
    'chatNotificationSentSinceLastVisit', 'devices', 'lastChatVisitAt', 'fcmToken'
  ].includes(field);
}

async function messageChannel(env, messageKey) {
  const chatRow = await env.DB.prepare('SELECT channel FROM chat_messages WHERE message_id = ?').bind(messageKey).first();
  if (chatRow) return chatRow.channel || 'general';
  const row = await env.DB.prepare('SELECT value_json FROM rtdb_records WHERE path = ?').bind(`chat/${messageKey}`).first();
  if (row) return JSON.parse(row.value_json)?.channel || 'general';
  const collection = await env.DB.prepare('SELECT value_json FROM rtdb_records WHERE path = ?').bind('chat').first();
  const message = collection ? JSON.parse(collection.value_json)?.[messageKey] : null;
  return message?.channel || null;
}

async function canRead(parts, query, claims, env) {
  if (!isMessenger(claims)) return false;
  if (!parts.length) return false;
  const [root, key, field, subfield] = parts;
  if (root === 'users') return safeUserRead(parts, claims);
  if (root === 'register') return claims.admin === true || (parts.length >= 2 && claims.userKey === key);
  if (root === 'chat') {
    if (claims.admin === true) return true;
    if (parts.length === 1) return query.orderByChild === 'channel' &&
      (query.equalTo === claims.channel || (query.startAt === claims.channel && query.endAt === claims.channel));
    return (await messageChannel(env, key)) === claims.channel;
  }
  if (root === 'status' || root === 'typing') {
    if (claims.admin === true) return true;
    if (parts.length === 1) return query.orderByChild === 'channel' &&
      (query.equalTo === claims.channel || (query.startAt === claims.channel && query.endAt === claims.channel));
    const row = await env.DB.prepare('SELECT value_json FROM rtdb_records WHERE path = ?').bind(`${root}/${key}`).first();
    if (!row) return false;
    const record = JSON.parse(row.value_json);
    if (record?.channel !== claims.channel) return false;
    const callerAudience = await channelAudience(env, claims);
    if (callerAudience === 'all') return true;
    return await audienceForUsername(env, record.channel, record.username) === callerAudience;
  }
  if (root === 'reactions') {
    if (parts.length !== 2) return false;
    if (claims.admin === true) return true;
    const message = await env.DB.prepare('SELECT channel,audience FROM chat_messages WHERE message_id = ?').bind(key).first();
    if (!message || message.channel !== claims.channel) return false;
    const audience = await channelAudience(env, claims, message.channel);
    return audience === 'all' || message.audience === audience;
  }
  if (root === 'crazyMode' && key === 'users') return claims.admin === true || (parts.length === 3 && parts[2] === claims.userKey);
  return false;
}

async function readRecords(env, path) {
  const exact = await env.DB.prepare('SELECT path,value_json,revision FROM rtdb_records WHERE path = ?').bind(path).first();
  if (exact) return [{ ...exact, value: JSON.parse(exact.value_json) }];
  const descendantPrefix = `${path}/`;
  // '/' is the separator; '0' is its next ASCII character for the exclusive bound.
  const descendantRangeEnd = `${path}0`;
  const result = path
    ? await env.DB.prepare(
      'SELECT path,value_json,revision FROM rtdb_records WHERE path >= ? AND path < ? ORDER BY path LIMIT 5000'
    ).bind(descendantPrefix, descendantRangeEnd).all()
    : await env.DB.prepare('SELECT path,value_json,revision FROM rtdb_records ORDER BY path LIMIT 5000').all();
  return result.results.map(row => ({ ...row, value: JSON.parse(row.value_json) }));
}

function setNested(root, parts, value) {
  if (!parts.length) return value;
  let current = root;
  for (let i = 0; i < parts.length - 1; i++) {
    if (!current[parts[i]] || typeof current[parts[i]] !== 'object' || Array.isArray(current[parts[i]])) current[parts[i]] = {};
    current = current[parts[i]];
  }
  if (value === null || value === undefined) delete current[parts.at(-1)];
  else current[parts.at(-1)] = value;
  return root;
}

function getNested(root, parts) {
  let value = root;
  for (const part of parts) {
    if (!value || typeof value !== 'object') return null;
    value = value[part];
  }
  return value === undefined ? null : value;
}

async function readPath(env, parts, query, claims) {
  if (parts[0] === 'chat') return readChatPath(env, parts, query, claims);
  if (parts[0] === 'reactions' && parts.length >= 2) {
    const rows = await env.DB.prepare(`SELECT emoji,reactor_key FROM message_reactions
      WHERE message_id = ? AND is_active = 1 ORDER BY emoji,reactor_key`).bind(parts[1]).all();
    const value = {};
    for (const row of rows.results) (value[row.emoji] ||= []).push(row.reactor_key);
    let selected = value;
    for (const part of parts.slice(2)) selected = selected && typeof selected === 'object' ? selected[part] ?? null : null;
    return { value: selected, revision: 0 };
  }
  const path = parts.join('/');
  for (let length = parts.length - 1; length > 0; length--) {
    const ancestorPath = parts.slice(0, length).join('/');
    const ancestor = await env.DB.prepare('SELECT value_json,revision FROM rtdb_records WHERE path = ?').bind(ancestorPath).first();
    if (ancestor) {
      const value = getNested(JSON.parse(ancestor.value_json), parts.slice(length));
      return { value, revision: Number(ancestor.revision) || 0 };
    }
  }
  const records = await readRecords(env, path);
  let value = null;
  let revision = 0;
  if (records.length === 1 && records[0].path === path) {
    value = records[0].value;
    revision = records[0].revision;
  } else {
    for (const record of records) {
      const relative = record.path.slice(path ? path.length + 1 : 0).split('/');
      value = setNested(value || {}, relative, record.value);
      revision = Math.max(revision, Number(record.revision) || 0);
    }
  }

  if (value && typeof value === 'object' && !Array.isArray(value)) {
    const entries = Object.entries(value).filter(([, child]) => child !== null && child !== undefined);
    const orderBy = query.orderByChild;
    if (orderBy) entries.sort((a, b) => compareValues(a[1]?.[orderBy], b[1]?.[orderBy]) || a[0].localeCompare(b[0]));
    else entries.sort((a, b) => a[0].localeCompare(b[0]));
    const audienceVisibleKeys = new Set();
    if (parts.length === 1 && (parts[0] === 'status' || parts[0] === 'typing') && claims.admin !== true) {
      const callerAudience = await channelAudience(env, claims);
      if (callerAudience === 'all') {
        for (const [key, child] of entries) if (child?.channel === claims.channel) audienceVisibleKeys.add(key);
      } else {
        // Load membership once per aggregate query instead of issuing one D1 lookup per user.
        const members = await env.DB.prepare(
          'SELECT normalized_username FROM channel_whitelist_members WHERE channel = ?'
        ).bind(String(claims.channel || 'general')).all();
        const mainUsers = new Set(members.results.map(row => String(row.normalized_username || '').trim().toLowerCase()));
        for (const [key, child] of entries) {
          if (child?.channel !== claims.channel) continue;
          const recordAudience = mainUsers.has(String(child.username || '').trim().toLowerCase()) ? 'main' : 'open';
          if (recordAudience === callerAudience) audienceVisibleKeys.add(key);
        }
      }
    }
    const filtered = entries.filter(([key, child]) => {
      if (query.equalTo !== undefined && (orderBy ? child?.[orderBy] : key) !== query.equalTo) return false;
      if (query.startAt !== undefined && compareValues(orderBy ? child?.[orderBy] : key, query.startAt) < 0) return false;
      if (query.endAt !== undefined && compareValues(orderBy ? child?.[orderBy] : key, query.endAt) > 0) return false;
      if (orderBy && orderBy !== 'key' && query.startAtKey !== undefined &&
          compareValues(child?.[orderBy], query.startAt) === 0 && key < query.startAtKey) return false;
      if (orderBy && orderBy !== 'key' && query.endAtKey !== undefined &&
          compareValues(child?.[orderBy], query.endAt) === 0 && key > query.endAtKey) return false;
      if (parts.length === 1 && parts[0] === 'chat' && claims.admin !== true && child?.channel !== claims.channel) return false;
      if (parts.length === 1 && (parts[0] === 'status' || parts[0] === 'typing') && claims.admin !== true && !audienceVisibleKeys.has(key)) return false;
      return true;
    });
    const limited = query.limitToLast ? filtered.slice(-query.limitToLast) : filtered;
    value = Object.fromEntries(limited);
  }
  return { value, revision };
}

async function channelAudience(env, claims, channel = claims.channel || 'general') {
  if (claims.admin === true) return 'all';
  const setting = await env.DB.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel = ?').bind(String(channel)).first();
  if (Number(setting?.enabled) !== 1) return 'all';
  const member = await env.DB.prepare('SELECT 1 AS allowed FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ? LIMIT 1')
    .bind(String(channel), String(claims.username || '').trim().toLowerCase()).first();
  return member ? 'main' : 'open';
}
async function audienceForUsername(env, channel, username) {
  const setting = await env.DB.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel = ?').bind(String(channel)).first();
  if (Number(setting?.enabled) !== 1) return 'all';
  const member = await env.DB.prepare('SELECT 1 AS allowed FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ? LIMIT 1')
    .bind(String(channel), String(username || '').trim().toLowerCase()).first();
  return member ? 'main' : 'open';
}

async function readChatPath(env, parts, query, claims) {
  if (parts.length > 1) {
    const messageId = parts[1];
    const row = await env.DB.prepare('SELECT payload_json,channel,audience FROM chat_messages WHERE message_id = ?').bind(messageId).first();
    const audience = await channelAudience(env, claims, row?.channel || claims.channel || 'general');
    const visible = row && (claims.admin === true || audience === 'all' || row.audience === audience);
    const revisionRow = await env.DB.prepare('SELECT revision FROM rtdb_records WHERE path = ?').bind(`chat/${messageId}`).first();
    const value = visible ? getNested(JSON.parse(row.payload_json), parts.slice(2)) : null;
    return { value, revision: Number(revisionRow?.revision) || 0 };
  }
  const fieldMap = {
    key: 'message_id', channel: 'channel', timestamp: 'message_timestamp', time: 'message_timestamp',
    userId: 'user_id', name: 'username'
  };
  const orderField = fieldMap[query.orderByChild] || 'message_id';
  const conditions = [];
  const params = [];
  if (claims.admin !== true) {
    conditions.push('channel = ?');
    params.push(String(claims.channel || 'general'));
    const audience = await channelAudience(env, claims);
    if (audience !== 'all') { conditions.push('audience = ?'); params.push(audience); }
  }
  if (query.equalTo !== undefined) {
    conditions.push(`${orderField} = ?`);
    params.push(orderField === 'message_timestamp' ? Number(query.equalTo) : String(query.equalTo));
  }
  if (query.startAt !== undefined) {
    conditions.push(`${orderField} >= ?`);
    params.push(orderField === 'message_timestamp' ? Number(query.startAt) : String(query.startAt));
  }
  if (query.endAt !== undefined) {
    conditions.push(`${orderField} <= ?`);
    params.push(orderField === 'message_timestamp' ? Number(query.endAt) : String(query.endAt));
  }
  if (orderField !== 'message_id' && query.startAt !== undefined && query.startAtKey !== undefined) {
    conditions.push(`(${orderField} > ? OR (${orderField} = ? AND message_id >= ?))`);
    const startAt = orderField === 'message_timestamp' ? Number(query.startAt) : String(query.startAt);
    params.push(startAt, startAt, String(query.startAtKey));
  }
  if (orderField !== 'message_id' && query.endAt !== undefined && query.endAtKey !== undefined) {
    conditions.push(`(${orderField} < ? OR (${orderField} = ? AND message_id <= ?))`);
    const endAt = orderField === 'message_timestamp' ? Number(query.endAt) : String(query.endAt);
    params.push(endAt, endAt, String(query.endAtKey));
  }
  const where = conditions.length ? `WHERE ${conditions.join(' AND ')}` : '';
  const limit = Number.isInteger(query.limitToLast) && query.limitToLast > 0 ? Math.min(query.limitToLast, 1000) : 0;
  const direction = limit ? 'DESC' : 'ASC';
  const selection = 'message_id,payload_json,message_timestamp';
  const sql = limit
    ? `SELECT ${selection} FROM (SELECT ${selection}, ${orderField} AS sort_value FROM chat_messages ${where} ORDER BY sort_value ${direction}, message_id ${direction} LIMIT ?) ORDER BY sort_value ASC, message_id ASC`
    : `SELECT ${selection} FROM chat_messages ${where} ORDER BY ${orderField} ASC, message_id ASC`;
  if (limit) params.push(limit);
  const rows = await env.DB.prepare(sql).bind(...params).all();
  // The SQL timestamp is the authoritative pagination key, including for
  // migrated records whose original payload has no numeric timestamp.
  const value = Object.fromEntries(rows.results.map(row => {
    const message = JSON.parse(row.payload_json);
    if (query.orderByChild === 'timestamp' || query.orderByChild === 'time') {
      message.timestamp = Number(row.message_timestamp) || 0;
    }
    return [row.message_id, message];
  }));
  return { value, revision: 0 };
}

function compareValues(a, b) {
  if (a === b) return 0;
  if (a == null) return -1;
  if (b == null) return 1;
  return a < b ? -1 : 1;
}

function replaceServerTimestamp(value, now) {
  if (Array.isArray(value)) return value.map(child => replaceServerTimestamp(child, now));
  if (!value || typeof value !== 'object') return value;
  if (Object.keys(value).length === 1 && value['.sv'] === 'timestamp') return now;
  return Object.fromEntries(Object.entries(value).map(([key, child]) => [key, replaceServerTimestamp(child, now)]));
}

export async function validateDisconnectAction(env, claims, action) {
  if (!isMessenger(claims) || !action || typeof action.path !== 'string') return false;
  const parts = parsePath(action.path);
  if (action.op === 'cancel') return true;
  if (!['set', 'update', 'remove'].includes(action.op)) return false;
  const current = await readPath(env, parts, {}, claims);
  if (action.op === 'remove') {
    if (current.value == null && parts.length === 2 && ['status', 'typing'].includes(parts[0])) return true;
    return authorizeWrite(env, parts, current.value, null, claims);
  }
  if (['set', 'update'].includes(action.op) && !Object.hasOwn(action, 'value')) return false;
  if (action.op === 'update' &&
      (!action.value || typeof action.value !== 'object' || Array.isArray(action.value))) return false;
  const value = replaceServerTimestamp(action.value, Date.now());
  const next = action.op === 'update'
    ? { ...(current.value && typeof current.value === 'object' ? current.value : {}), ...value }
    : value;
  return authorizeWrite(env, parts, current.value, next, claims);
}

export async function applyDisconnectAction(env, claims, action) {
  const parts = parsePath(action.path);
  if (!await validateDisconnectAction(env, claims, action)) {
    throw new Error('Disconnect action is no longer authorized.');
  }
  if (action.op === 'remove') {
    const current = await readPath(env, parts, {}, claims);
    if (current.value == null) return;
    const result = await deletePath(env, parts, claims);
    if (!result.ok) throw new Error('Disconnect removal failed.');
    return;
  }
  const result = await writePath(env, parts, action.value, claims, { operation: action.op });
  if (!result.ok) throw new Error('Disconnect update failed.');
}

async function readJsonLimited(request) {
  const reader = request.body?.getReader();
  if (!reader) return {};
  const chunks = [];
  let size = 0;
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.byteLength;
    if (size > MAX_BODY_BYTES) {
      await reader.cancel();
      throw new Error('Request is too large.');
    }
    chunks.push(value);
  }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
  return JSON.parse(new TextDecoder().decode(bytes));
}

async function nearestRecord(env, parts) {
  for (let length = parts.length; length > 0; length--) {
    const path = parts.slice(0, length).join('/');
    const row = await env.DB.prepare('SELECT path,value_json,revision FROM rtdb_records WHERE path = ?').bind(path).first();
    if (row) return { ...row, value: JSON.parse(row.value_json), rest: parts.slice(length) };
  }
  return null;
}

async function syncChatRecord(env, path, value, claims) {
  const parts = path.split('/').filter(Boolean);
  if (parts[0] !== 'chat' || parts.length !== 2) return;
  const messageId = parts[1];
  if (value == null) {
    await env.DB.prepare('DELETE FROM chat_messages WHERE message_id = ?').bind(messageId).run();
    return;
  }
  const timestamp = Number.isFinite(Number(value.timestamp)) ? Math.trunc(Number(value.timestamp))
    : Number.isFinite(Date.parse(value.time || '')) ? Date.parse(value.time) : 0;
  const existing = await env.DB.prepare('SELECT audience FROM chat_messages WHERE message_id = ?').bind(messageId).first();
  const resolvedAudience = await channelAudience(env, claims || {}, String(value.channel || 'general'));
  const audience = existing?.audience || (resolvedAudience === 'open' ? 'open' : 'main');
  await env.DB.prepare(`INSERT INTO chat_messages (message_id,channel,user_id,username,message_timestamp,payload_json,audience)
    VALUES (?,?,?,?,?,?,?) ON CONFLICT(message_id) DO UPDATE SET channel=excluded.channel,user_id=excluded.user_id,
    username=excluded.username,message_timestamp=excluded.message_timestamp,payload_json=excluded.payload_json,updated_at=unixepoch()`)
    .bind(messageId,String(value.channel || 'general'),value.userId == null ? null : String(value.userId),
      value.name == null ? null : String(value.name),timestamp,JSON.stringify(value),audience).run();
}

function writeAllowed(parts, oldValue, newValue, claims) {
  if (!isMessenger(claims) || !parts.length) return false;
  const [root, key, field, nested, userKey] = parts;
  if (['calling', 'privateChannelMessages', 'messengerCredentials', 'messengerSecrets', 'secretCode', 'secretCode2', 'loginAttempts', '_private'].includes(root)) return false;
  if (root === 'status' && claims.admin === true) return true;
  if (root === 'chat' && claims.admin === true) return true;
  if (root === 'users' && claims.admin === true) return true;
  if (root === 'register' && claims.admin === true) return true;
  if (root === 'reactions' && claims.admin === true) return true;
  if (root === 'crazyMode' && key === 'users' && claims.admin === true) return true;
  if (root === 'register') return parts.length >= 2 && own(claims, key);
  if (root === 'users') {
    if (!own(claims, key)) return false;
    if (claims.admin === true) return true;
    if (parts.length === 2) {
      const locked = ['loginCredential', 'messengerUid', 'isAdmin', 'renamedTo', 'renamedAt'];
      return locked.every(name => JSON.stringify(oldValue?.[name] ?? null) === JSON.stringify(newValue?.[name] ?? null)) &&
        newValue?.username === claims.username && newValue?.channel === claims.channel;
    }
    return ['settings', 'devices', 'online', 'lastSeen', 'channel', 'notifyWhenOffline', 'chatNotificationSentSinceLastVisit', 'fcmToken', 'lastChatVisitAt'].includes(field) &&
      (field !== 'channel' || (parts.length > 2 ? newValue?.channel : newValue) === claims.channel);
  }
  if (root === 'chat') {
    if (claims.admin === true) return true;
    if (field === 'seenBy' && parts.length === 4 && nested === claims.userKey) {
      return oldValue?.channel === claims.channel && (newValue == null || newValue.name === claims.username);
    }
    if (newValue == null) {
      return parts.length === 2 && oldValue?.channel === claims.channel && oldValue?.userId === claims.deviceUserId &&
        [claims.username, claims.previousUsername].filter(Boolean).includes(oldValue?.name);
    }
    const ownsExisting = !oldValue || (oldValue.channel === claims.channel && oldValue.userId === claims.deviceUserId &&
      [claims.username, claims.previousUsername].filter(Boolean).includes(oldValue.name));
    return parts.length >= 2 && ownsExisting && newValue?.channel === claims.channel &&
      newValue?.userId === claims.deviceUserId && newValue?.name === claims.username;
  }
  if (root === 'status' || root === 'typing') {
    if (root === 'typing' && key !== `${claims.deviceUserId}_${claims.channel}`) return false;
    return parts.length >= 2 && (newValue == null
      ? root === 'typing' ||
        (oldValue?.userId === claims.deviceUserId && oldValue?.channel === claims.channel)
      : newValue?.userId === claims.deviceUserId && newValue?.username === claims.username && newValue?.channel === claims.channel &&
        (root !== 'status' || newValue?.isAdmin === false));
  }
  if (root === 'crazyMode' && key === 'users') return claims.admin === true || (parts.length === 3 && field === claims.userKey && newValue == null);
  return false;
}

async function authorizeWrite(env, parts, currentValue, nextValue, claims) {
  if (parts[0] === 'chat' && parts[2] === 'seenBy') {
    const message = await readPath(env, parts.slice(0, 2), {}, claims);
    return writeAllowed(parts, message.value, nextValue, claims);
  }
  if (['chat', 'users', 'status', 'typing'].includes(parts[0]) && parts.length > 2) {
    const parentParts = parts.slice(0, 2);
    const parent = await readPath(env, parentParts, {}, claims);
    const nextParent = setNested(structuredClone(parent.value || {}), parts.slice(2), nextValue);
    return writeAllowed(parts, parent.value, nextParent, claims);
  }
  return writeAllowed(parts, currentValue, nextValue, claims);
}

async function persistAt(env, parts, value, claims) {
  const parent = await nearestRecord(env, parts);
  if (parent) {
    const nextValue = parent.rest.length ? setNested(parent.value, parent.rest, value) : value;
    if (nextValue === null || nextValue === undefined || (typeof nextValue === 'object' && !Array.isArray(nextValue) && Object.keys(nextValue).length === 0)) {
      const update = await env.DB.prepare('DELETE FROM rtdb_records WHERE path = ? AND revision = ?').bind(parent.path, parent.revision).run();
      if (Number(update.meta?.changes) > 0) await syncChatRecord(env, parent.path, null, claims);
      return Number(update.meta?.changes) > 0;
    }
    const update = await env.DB.prepare('UPDATE rtdb_records SET value_json = ?, revision = revision + 1, updated_at = ? WHERE path = ? AND revision = ?')
      .bind(JSON.stringify(nextValue), Date.now(), parent.path, parent.revision).run();
    if (Number(update.meta?.changes) > 0) await syncChatRecord(env, parent.path, nextValue, claims);
    return Number(update.meta?.changes) > 0;
  }
  if (value === null || value === undefined) {
    const path = parts.join('/');
    if (path) {
      await env.DB.prepare(
        'DELETE FROM rtdb_records WHERE path = ? OR (path >= ? AND path < ?)'
      ).bind(path, `${path}/`, `${path}0`).run();
    } else {
      await env.DB.prepare('DELETE FROM rtdb_records').run();
    }
    if (parts[0] === 'chat') {
      if (parts.length === 1) await env.DB.prepare('DELETE FROM chat_messages').run();
      else if (parts.length === 2) await syncChatRecord(env, path, null, claims);
    }
    return true;
  }
  const row = await env.DB.prepare('INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?) ON CONFLICT(path) DO NOTHING')
    .bind(parts.join('/'), JSON.stringify(value), Date.now()).run();
  if (Number(row.meta?.changes) > 0) await syncChatRecord(env, parts.join('/'), value, claims);
  return Number(row.meta?.changes) > 0;
}

async function writePath(env, parts, value, claims, { expectedRevision, operation = 'set' } = {}) {
  for (let attempt = 0; attempt < 5; attempt++) {
    const current = await readPath(env, parts, {}, claims);
    let next = replaceServerTimestamp(value, Date.now());
    if (operation === 'update') {
      if (!next || typeof next !== 'object' || Array.isArray(next)) return { ok: false, status: 400 };
      next = { ...(current.value && typeof current.value === 'object' ? current.value : {}), ...next };
    }
    if (!(await authorizeWrite(env, parts, current.value, next, claims))) return { ok: false, status: 403 };
    if (expectedRevision !== undefined && current.revision !== expectedRevision) return { ok: false, status: 409, current };
    if (await persistAt(env, parts, next, claims)) return { ok: true, snapshot: await readPath(env, parts, {}, claims) };
  }
  return { ok: false, status: 409 };
}

async function deletePath(env, parts, claims) {
  const current = await readPath(env, parts, {}, claims);
  if (!(await authorizeWrite(env, parts, current.value, null, claims))) return { ok: false, status: 403 };
  return writePath(env, parts, null, claims);
}

export async function handleRtdbRequest(request, env, corsHeaders = {}) {
  if (!env.DB) return json({ error: 'Database is unavailable.' }, 503, corsHeaders);
  const auth = request.headers.get('Authorization') || '';
  const bearer = auth.startsWith('Bearer ') ? auth.slice(7) : '';
  const claims = await verifyWorkerSession(bearer, env) || await verifyFirebaseIdToken(bearer);
  if (!claims || !isMessenger(claims)) return json({ error: 'A valid Messenger session is required.' }, 401, corsHeaders);
  const url = new URL(request.url);
  try {
    if (request.method === 'GET') {
      const parts = parsePath(url.searchParams.get('path') || '');
      const query = Object.fromEntries(['orderByChild', 'equalTo', 'startAt', 'endAt', 'startAtKey', 'endAtKey']
        .map(key => [key, url.searchParams.get(key)]).filter(([, value]) => value !== null));
      const limit = Number(url.searchParams.get('limitToLast'));
      if (Number.isInteger(limit) && limit > 0) query.limitToLast = Math.min(limit, 1000);
      if (!(await canRead(parts, query, claims, env))) return json({ error: 'Permission denied.' }, 403, corsHeaders);
      const snapshot = await readPath(env, parts, query, claims);
      return json({ ok: true, ...snapshot, exists: snapshot.value !== null }, 200, corsHeaders);
    }
    if (request.method !== 'POST') return json({ error: 'Method not allowed.' }, 405, corsHeaders);
    const size = Number(request.headers.get('Content-Length') || 0);
    if (size > MAX_BODY_BYTES) return json({ error: 'Request is too large.' }, 413, corsHeaders);
    let body;
    try { body = await readJsonLimited(request); }
    catch (error) { return json({ error: error.message === 'Request is too large.' ? error.message : 'Invalid JSON request.' }, error.message === 'Request is too large.' ? 413 : 400, corsHeaders); }
    const parts = parsePath(body.path || '');
    if (body.op === 'update' && parts.length === 0 && body.value && typeof body.value === 'object') {
      for (const [childPath, value] of Object.entries(body.value)) {
        const childParts = parsePath(childPath);
        const result = value === null
          ? await deletePath(env, childParts, claims)
          : await writePath(env, childParts, value, claims);
        if (!result.ok) return json({ error: result.status === 403 ? 'Permission denied.' : 'Update could not be committed.' }, result.status, corsHeaders);
      }
      return json({ ok: true }, 200, corsHeaders);
    }
    const result = body.op === 'remove'
      ? await deletePath(env, parts, claims)
      : await writePath(env, parts, body.value, claims, { expectedRevision: body.expectedRevision, operation: body.op === 'update' ? 'update' : 'set' });
    if (!result.ok) return json({ error: result.status === 403 ? 'Permission denied.' : result.status === 409 ? 'Concurrent update; retry.' : 'Invalid update.' }, result.status, corsHeaders);
    return json({ ok: true, ...result.snapshot }, 200, corsHeaders);
  } catch (error) {
    return json({ error: error.message || 'Invalid request.' }, 400, corsHeaders);
  }
}
