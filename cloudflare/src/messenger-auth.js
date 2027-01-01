import { createHash, randomBytes, scrypt as scryptCallback } from 'node:crypto';
import { promisify } from 'node:util';
import { constantTimeEqual, issueSession, revokeSession, verifyWorkerSession } from './sessions.js';

const scrypt = promisify(scryptCallback);
const LOGIN_WINDOW_SECONDS = 15 * 60;
const LOGIN_MAX_ATTEMPTS = 12;
const IP_MAX_ATTEMPTS = 60;
const SCRYPT_OPTIONS = { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', Pragma: 'no-cache' }
  });
}

function safeUserKey(username) {
  return String(username || '').trim().toLowerCase().replace(/\.+/g, '_').replace(/[#$\[\]]/g, '_').replace(/\s+/g, '_').slice(0, 100);
}

function extractChannel(roboId) {
  const value = String(roboId || '').trim();
  const privateMatch = value.match(/^p-(\d{3})$/i);
  if (privateMatch) return `p-${privateMatch[1]}`;
  const channelMatch = value.match(/^ch-(\d{3})$/i);
  return channelMatch ? channelMatch[1] : 'general';
}

function getBearer(request) {
  const header = request.headers.get('Authorization') || '';
  return header.startsWith('Bearer ') ? header.slice(7) : '';
}

async function readBody(request) {
  const length = Number(request.headers.get('Content-Length') || 0);
  if (length > 32_768) throw new Error('Request body is too large.');
  const text = await request.text();
  if (new TextEncoder().encode(text).byteLength > 32_768) throw new Error('Request body is too large.');
  return JSON.parse(text || '{}');
}

export async function limitBucket(env, value, maximum, windowSeconds = LOGIN_WINDOW_SECONDS) {
  const digest = createHash('sha256').update(String(value)).digest('hex');
  const now = Math.floor(Date.now() / 1000);
  const resetBefore = now - windowSeconds;
  const row = await env.DB.prepare(`INSERT INTO auth_login_limits
      (bucket_sha256, window_started_at, attempt_count, expires_at)
    VALUES (?, ?, 1, ?)
    ON CONFLICT(bucket_sha256) DO UPDATE SET
      attempt_count = CASE WHEN auth_login_limits.window_started_at <= ? THEN 1 ELSE auth_login_limits.attempt_count + 1 END,
      window_started_at = CASE WHEN auth_login_limits.window_started_at <= ? THEN ? ELSE auth_login_limits.window_started_at END,
      expires_at = excluded.expires_at
    RETURNING attempt_count`)
    .bind(digest, now, now + windowSeconds, resetBefore, resetBefore, now)
    .first();
  return Number(row?.attempt_count) <= maximum;
}

async function getRecord(env, path) {
  const row = await env.DB.prepare('SELECT value_json FROM rtdb_records WHERE path = ?').bind(path).first();
  if (!row) return null;
  try { return JSON.parse(row.value_json); } catch (_) { return null; }
}

async function resolveAccount(env, startKey, fallbackUsername) {
  let userKey = startKey;
  let username = fallbackUsername;
  const visited = new Set();
  for (let depth = 0; depth < 5; depth++) {
    if (!userKey || visited.has(userKey)) throw new Error('Invalid account alias.');
    visited.add(userKey);
    const userRow = await env.DB.prepare('SELECT username,profile_json,settings_json,notification_json FROM app_users WHERE user_key = ?')
      .bind(userKey).first();
    const legacyRecord = userRow ? null : await getRecord(env, `users/${userKey}`);
    let profile = {};
    if (userRow) {
      try { profile = JSON.parse(userRow.profile_json) || {}; } catch (_) {}
      try { profile.settings = JSON.parse(userRow.settings_json) || {}; } catch (_) {}
      try { Object.assign(profile, JSON.parse(userRow.notification_json) || {}); } catch (_) {}
      profile.username = profile.username || userRow.username;
    } else if (legacyRecord && typeof legacyRecord === 'object') profile = legacyRecord;
    if (typeof profile.renamedTo !== 'string' || !profile.renamedTo.trim()) {
      username = String(profile.username || username || userKey).trim();
      return { userKey, username, profile, exists: Boolean(userRow || legacyRecord) };
    }
    username = profile.renamedTo.trim();
    userKey = safeUserKey(username);
  }
  throw new Error('Account alias chain is too long.');
}

async function loadCredential(env, userKey) {
  const normalized = await env.DB.prepare(`SELECT messenger_uid,password_salt,password_hash,hash_version
    FROM messenger_credentials WHERE user_key = ?`).bind(userKey).first();
  const source = normalized ? null : await getRecord(env, `messengerCredentials/${userKey}`);
  const legacyUser = source ? null : await getRecord(env, `users/${userKey}`);
  const credential = normalized
    ? { salt: normalized.password_salt, passwordHash: normalized.password_hash, hashVersion: normalized.hash_version }
    : (source?.loginCredential || legacyUser?.loginCredential || null);
  const messengerUid = normalized?.messenger_uid || source?.messengerUid || legacyUser?.messengerUid || '';
  return { credential, messengerUid };
}

async function verifyCredential(password, credential) {
  if (!credential || typeof credential !== 'object' || typeof credential.salt !== 'string' || !credential.salt ||
      typeof credential.passwordHash !== 'string' || !credential.passwordHash) {
    return { configured: false, valid: false, legacy: false };
  }
  const version = Number(credential.hashVersion) || 1;
  let actual;
  if (version === 1) {
    actual = createHash('sha256').update(`${credential.salt}:${password}`, 'utf8').digest('hex');
  } else if (version === 2) {
    const derived = await scrypt(password, credential.salt, 64, SCRYPT_OPTIONS);
    actual = Buffer.from(derived).toString('hex');
  } else return { configured: true, valid: false, legacy: false };
  return { configured: true, valid: constantTimeEqual(actual, credential.passwordHash.toLowerCase()), legacy: version === 1 };
}

async function saveCredentialAndProfile(env, account, messengerUid, credential, channel) {
  const now = Math.floor(Date.now() / 1000);
  const profile = account.profile && typeof account.profile === 'object' ? { ...account.profile } : {};
  const storedUsername = String(profile.username || account.username);
  profile.username = storedUsername;
  if (!profile.channel) profile.channel = channel;
  if (typeof profile.isAdmin !== 'boolean') profile.isAdmin = false;
  const settings = profile.settings && typeof profile.settings === 'object' ? profile.settings : {};
  const notification = Object.fromEntries(['notificationsEnabled', 'notifyWhenOffline', 'fcmToken', 'devices']
    .filter(key => Object.hasOwn(profile, key)).map(key => [key, profile[key]]));
  delete profile.settings;
  for (const key of Object.keys(notification)) delete profile[key];
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO app_users (user_key,username,profile_json,settings_json,notification_json,updated_at)
      VALUES (?,?,?,?,?,?) ON CONFLICT(user_key) DO NOTHING`)
      .bind(account.userKey, account.username, JSON.stringify(profile), JSON.stringify(settings), JSON.stringify(notification), now),
    env.DB.prepare(`INSERT INTO messenger_credentials (user_key,messenger_uid,password_salt,password_hash,hash_version,updated_at)
      VALUES (?,?,?,?,?,?) ON CONFLICT(user_key) DO UPDATE SET
        messenger_uid=excluded.messenger_uid,
        password_salt=COALESCE(excluded.password_salt,messenger_credentials.password_salt),
        password_hash=COALESCE(excluded.password_hash,messenger_credentials.password_hash),
        hash_version=COALESCE(excluded.hash_version,messenger_credentials.hash_version), updated_at=excluded.updated_at`)
      .bind(account.userKey, messengerUid, credential?.salt || null, credential?.passwordHash || null, Number(credential?.hashVersion) || null, now),
    env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at)
      VALUES (?,?,1,?) ON CONFLICT(path) DO NOTHING`)
      .bind(`users/${account.userKey}`, JSON.stringify({ ...profile, settings, ...notification }), now)
  ]);
}

async function writeUpgradedCredential(env, userKey, messengerUid, credential) {
  const now = Math.floor(Date.now() / 1000);
  const current = await getRecord(env, `messengerCredentials/${userKey}`) || {};
  const updated = { ...current, messengerUid, loginCredential: credential };
  await env.DB.batch([
    env.DB.prepare(`UPDATE messenger_credentials SET password_salt=?,password_hash=?,hash_version=?,updated_at=? WHERE user_key=?`)
      .bind(credential.salt, credential.passwordHash, credential.hashVersion, now, userKey),
    env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?)
      ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
      .bind(`messengerCredentials/${userKey}`, JSON.stringify(updated), now)
  ]);
}

async function resolveChannelAudience(env, claims) {
  if (claims.admin === true) return 'all';
  const channel = String(claims.channel || 'general');
  const setting = await env.DB.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel = ?').bind(channel).first();
  if (Number(setting?.enabled) !== 1) return 'all';
  const member = await env.DB.prepare('SELECT 1 AS allowed FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ? LIMIT 1')
    .bind(channel, String(claims.username || '').trim().toLowerCase()).first();
  return member ? 'main' : 'open';
}
async function sessionClaims(request, env) {
  const claims = await verifyWorkerSession(getBearer(request), env);
  return claims?.messenger === true && typeof claims.userKey === 'string' ? claims : null;
}

async function handleSwitchChannel(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again before switching channels.' }, 401);
  let body;
  try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid channel request.' }, 400); }
  const requested = typeof body.channel === 'string' ? body.channel.trim().toLowerCase() : '';
  const channel = /^ch-\d{3}$/.test(requested) ? requested.slice(3) : requested;
  if (!['general', 'admin'].includes(channel) && !/^\d{3}$/.test(channel) && !/^p-\d{3}$/.test(channel)) {
    return json({ error: 'Choose General, a three-digit channel, or a private channel.' }, 400);
  }
  if (channel === 'admin' && claims.admin !== true) return json({ error: 'The admin password is required to enter the Admin Panel.' }, 403);
  const nextClaims = { ...claims, channel };
  delete nextClaims.sessionIdentityType;
  delete nextClaims.sessionIdentityKey;
  const sessionToken = await issueSession(env, 'messenger', claims.userKey, nextClaims);
  await revokeSession(getBearer(request), env);
  return json({ ok: true, sessionToken, channel });
}

async function handleAdminSwitchUser(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again before switching users.' }, 401);
  if (claims.admin !== true) return json({ error: 'Only an authenticated admin can switch the viewed user.' }, 403);
  let body;
  try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid user selection.' }, 400); }
  const username = typeof body.username === 'string' ? body.username.trim() : '';
  const deviceUserId = typeof body.deviceUserId === 'string' ? body.deviceUserId.trim() : '';
  if (!username || username.length > 100 || username.includes('/') || !/^[A-Za-z0-9_-]{1,128}$/.test(deviceUserId)) {
    return json({ error: 'Choose a valid user and device session.' }, 400);
  }
  const targetKey = safeUserKey(username);
  const target = await env.DB.prepare('SELECT username FROM app_users WHERE user_key = ?').bind(targetKey).first();
  const targetRecord = target || await getRecord(env, `users/${targetKey}`);
  if (!targetRecord) return json({ error: 'That user could not be found.' }, 404);
  const targetUsername = String(target.username || targetRecord.username || username).trim();
  const nextClaims = { ...claims, userKey: targetKey, username: targetUsername, deviceUserId };
  delete nextClaims.sessionIdentityType;
  delete nextClaims.sessionIdentityKey;
  const sessionToken = await issueSession(env, 'messenger', targetKey, nextClaims);
  await revokeSession(getBearer(request), env);
  return json({ ok: true, sessionToken, username: targetUsername });
}

async function appUserData(env, userKey) {
  const row = await env.DB.prepare(`SELECT username,profile_json,settings_json,notification_json
    FROM app_users WHERE user_key = ?`).bind(userKey).first();
  if (row) {
    let profile = {};
    let settings = {};
    let notification = {};
    try { profile = JSON.parse(row.profile_json) || {}; } catch (_) {}
    try { settings = JSON.parse(row.settings_json) || {}; } catch (_) {}
    try { notification = JSON.parse(row.notification_json) || {}; } catch (_) {}
    profile.username = profile.username || row.username;
    return { exists: true, profile, settings, notification };
  }
  const source = await getRecord(env, `users/${userKey}`);
  if (!source || typeof source !== 'object') return { exists: false, profile: {}, settings: {}, notification: {} };
  const profile = { ...source };
  const settings = profile.settings && typeof profile.settings === 'object' ? profile.settings : {};
  delete profile.settings;
  const notification = Object.fromEntries(['notificationsEnabled', 'notifyWhenOffline', 'fcmToken', 'devices']
    .filter(key => Object.hasOwn(profile, key)).map(key => [key, profile[key]]));
  for (const key of Object.keys(notification)) delete profile[key];
  return { exists: true, profile, settings, notification };
}

async function readCredentialData(env, userKey) {
  const credential = await loadCredential(env, userKey);
  return {
    exists: Boolean(credential.messengerUid || credential.credential),
    uid: credential.messengerUid,
    loginCredential: credential.credential || null
  };
}

async function handleRename(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again before changing your username.' }, 401);
  let body;
  try { body = await readBody(request); } catch (_) { return json({ error: 'Enter a valid username.' }, 400); }
  const newUsername = typeof body.username === 'string' ? body.username.trim() : '';
  if (!newUsername || newUsername.length > 100 || newUsername.includes('/')) return json({ error: 'Enter a valid username.' }, 400);
  const newUserKey = safeUserKey(newUsername);
  if (!newUserKey) return json({ error: 'Enter a valid username.' }, 400);
  if (claims.admin === true) {
    const renamedClaims = { ...claims, userKey: newUserKey, username: newUsername, previousUsername: claims.username };
    delete renamedClaims.sessionIdentityType;
    delete renamedClaims.sessionIdentityKey;
    const sessionToken = await issueSession(env, 'messenger', newUserKey, renamedClaims);
    await revokeSession(getBearer(request), env);
    return json({ ok: true, sessionToken, username: newUsername });
  }

  const current = await resolveAccount(env, claims.userKey, claims.username);
  const oldUserKey = current.userKey;
  const oldProfile = await appUserData(env, oldUserKey);
  const oldCredential = await readCredentialData(env, oldUserKey);
  if (oldCredential.uid && oldCredential.uid !== claims.uid) return json({ error: 'Could not update the username. Sign in again and retry.' }, 401);

  const newProfile = newUserKey === oldUserKey ? { exists: true, ...oldProfile } : await appUserData(env, newUserKey);
  const newCredential = newUserKey === oldUserKey ? { exists: true, ...oldCredential } : await readCredentialData(env, newUserKey);
  if (newUserKey !== oldUserKey && newProfile.exists && newCredential.uid !== claims.uid) {
    return json({ error: 'That username is already in use.' }, 409);
  }
  const mergedProfile = {
    ...newProfile.profile,
    ...oldProfile.profile,
    username: newUsername
  };
  delete mergedProfile.loginCredential;
  delete mergedProfile.messengerUid;
  const mergedSettings = { ...newProfile.settings, ...oldProfile.settings };
  const mergedNotification = { ...newProfile.notification, ...oldProfile.notification };
  const mergedCredential = {
    uid: claims.uid,
    loginCredential: oldCredential.loginCredential || newCredential.loginCredential
  };
  const now = Math.floor(Date.now() / 1000);
  const statements = [
    env.DB.prepare(`INSERT INTO app_users (user_key,username,profile_json,settings_json,notification_json,updated_at)
      VALUES (?,?,?,?,?,?) ON CONFLICT(user_key) DO UPDATE SET username=excluded.username,
      profile_json=excluded.profile_json,settings_json=excluded.settings_json,
      notification_json=excluded.notification_json,updated_at=excluded.updated_at`)
      .bind(newUserKey, newUsername, JSON.stringify(mergedProfile), JSON.stringify(mergedSettings), JSON.stringify(mergedNotification), now),
    env.DB.prepare(`INSERT INTO messenger_credentials (user_key,messenger_uid,password_salt,password_hash,hash_version,updated_at)
      VALUES (?,?,?,?,?,?) ON CONFLICT(user_key) DO UPDATE SET messenger_uid=excluded.messenger_uid,
      password_salt=excluded.password_salt,password_hash=excluded.password_hash,hash_version=excluded.hash_version,updated_at=excluded.updated_at`)
      .bind(newUserKey, mergedCredential.uid, mergedCredential.loginCredential?.salt || null,
        mergedCredential.loginCredential?.passwordHash || null, Number(mergedCredential.loginCredential?.hashVersion) || null, now),
    env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?)
      ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
      .bind(`users/${newUserKey}`, JSON.stringify({ ...mergedProfile, settings: mergedSettings, ...mergedNotification }), now),
    env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?)
      ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
      .bind(`messengerCredentials/${newUserKey}`, JSON.stringify({ messengerUid: mergedCredential.uid,
        ...(mergedCredential.loginCredential ? { loginCredential: mergedCredential.loginCredential } : {}) }), now)
  ];

  if (newUserKey !== oldUserKey) {
    const aliasProfile = { ...oldProfile.profile, renamedTo: newUsername, renamedAt: Date.now() };
    statements.push(
      env.DB.prepare(`INSERT INTO app_users (user_key,username,profile_json,settings_json,notification_json,updated_at)
        VALUES (?,?,?,?,?,?) ON CONFLICT(user_key) DO UPDATE SET profile_json=excluded.profile_json,updated_at=excluded.updated_at`)
        .bind(oldUserKey, oldProfile.profile.username || claims.username, JSON.stringify(aliasProfile), JSON.stringify(oldProfile.settings), JSON.stringify(oldProfile.notification), now),
      env.DB.prepare(`INSERT INTO user_devices (user_key,device_key,provider,token,enabled,device_json,updated_at)
        SELECT ?,device_key,provider,token,enabled,device_json,updated_at FROM user_devices WHERE user_key=?
        ON CONFLICT(user_key,device_key,provider) DO UPDATE SET token=excluded.token,enabled=excluded.enabled,
        device_json=excluded.device_json,updated_at=excluded.updated_at`).bind(newUserKey, oldUserKey),
      env.DB.prepare('DELETE FROM user_devices WHERE user_key = ?').bind(oldUserKey),
      env.DB.prepare(`DELETE FROM messenger_credentials WHERE user_key = ?`).bind(oldUserKey),
      env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?)
        ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
        .bind(`users/${oldUserKey}`, JSON.stringify({ ...aliasProfile, settings: oldProfile.settings, ...oldProfile.notification }), now),
      env.DB.prepare('DELETE FROM rtdb_records WHERE path = ?').bind(`messengerCredentials/${oldUserKey}`)
    );
  }
  await env.DB.batch(statements);
  const renamedClaims = { ...claims, userKey: newUserKey, username: newUsername, previousUsername: claims.username };
  delete renamedClaims.sessionIdentityType;
  delete renamedClaims.sessionIdentityKey;
  const sessionToken = await issueSession(env, 'messenger', newUserKey, renamedClaims);
  await revokeSession(getBearer(request), env);
  return json({ ok: true, sessionToken, username: newUsername });
}

async function handlePasswordChange(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again before changing your password.' }, 401);
  if (claims.admin === true) return json({ error: 'This account cannot change a messenger password.' }, 403);
  const ip = request.headers.get('CF-Connecting-IP') || 'unknown';
  if (!await limitBucket(env, `password:${ip}:${claims.userKey}`, 5)) {
    return json({ error: 'Too many password changes. Please wait and try again.' }, 429);
  }
  let body;
  try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid password request.' }, 400); }
  const password = typeof body.password === 'string' ? body.password : '';
  if (password.length < 8 || password.length > 128) return json({ error: 'Choose a password between 8 and 128 characters.' }, 400);
  const account = await resolveAccount(env, claims.userKey, claims.username);
  const salt = randomBytes(16).toString('hex');
  const passwordHash = Buffer.from(await scrypt(password, salt, 64, SCRYPT_OPTIONS)).toString('hex');
  const credential = { salt, passwordHash, hashVersion: 2, updatedAt: Date.now() };
  const record = await getRecord(env, `messengerCredentials/${account.userKey}`) || {};
  const updated = { ...record, messengerUid: claims.uid, loginCredential: credential };
  const now = Math.floor(Date.now() / 1000);
  await env.DB.batch([
    env.DB.prepare(`INSERT INTO messenger_credentials (user_key,messenger_uid,password_salt,password_hash,hash_version,updated_at)
      VALUES (?,?,?,?,?,?) ON CONFLICT(user_key) DO UPDATE SET password_salt=excluded.password_salt,
      password_hash=excluded.password_hash,hash_version=excluded.hash_version,updated_at=excluded.updated_at`)
      .bind(account.userKey, claims.uid, salt, passwordHash, 2, now),
    env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?)
      ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
      .bind(`messengerCredentials/${account.userKey}`, JSON.stringify(updated), now)
  ]);
  return json({ ok: true });
}

async function handlePublicSettings(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again to view shared settings.' }, 401);
  if (!await limitBucket(env, `public-settings:${claims.userKey}`, 20, 60)) {
    return json({ error: 'Please wait before refreshing shared settings again.' }, 429);
  }
  const rows = await env.DB.prepare('SELECT user_key,username,settings_json FROM app_users ORDER BY user_key LIMIT 2000').all();
  const users = {};
  for (const row of rows.results) {
    let settings = {};
    try { settings = JSON.parse(row.settings_json) || {}; } catch (_) {}
    users[row.user_key] = {
      username: typeof row.username === 'string' && row.username.trim() ? row.username.trim() : row.user_key,
      betterUi: settings.betterUi && typeof settings.betterUi === 'object' ? settings.betterUi : null
    };
  }
  return json({ users });
}

async function handleSeenUpdates(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again to update read receipts.' }, 401);
  if (!await limitBucket(env, `seen:${claims.userKey}`, 60, 30)) return json({ error: 'Please wait before updating more read receipts.' }, 429);
  let body;
  try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid message receipt request.' }, 400); }
  const keys = Array.isArray(body.messageKeys) ? body.messageKeys : [];
  if (!keys.length || keys.length > 100 || keys.some(key => typeof key !== 'string' || !/^[A-Za-z0-9_-]{1,128}$/.test(key))) {
    return json({ error: 'Invalid message receipt request.' }, 400);
  }
  let updated = 0;
  const uniqueKeys = [...new Set(keys)];
  const batchSize = 20;
  for (let offset = 0; offset < uniqueKeys.length; offset += batchSize) {
    const messageKeys = uniqueKeys.slice(offset, offset + batchSize);
    const placeholders = messageKeys.map(() => '?').join(',');
    const rows = await env.DB.prepare(`SELECT message_id,channel,audience,payload_json FROM chat_messages
      WHERE message_id IN (${placeholders})`).bind(...messageKeys).all();
    const writes = [];
    for (const row of rows.results) {
      if (claims.admin !== true) {
        if (String(row.channel || 'general') !== String(claims.channel || 'general')) continue;
        const audience = await resolveChannelAudience(env, claims);
        if (audience !== 'all' && row.audience !== audience) continue;
      }
      let message;
      try { message = JSON.parse(row.payload_json); } catch (_) { continue; }
      const receipt = { name: String(claims.username || '').slice(0, 100), seenAt: Date.now() };
      message.seenBy = { ...(message.seenBy && typeof message.seenBy === 'object' ? message.seenBy : {}), [claims.userKey]: receipt };
      const now = Math.floor(Date.now() / 1000);
      writes.push(
        env.DB.prepare('UPDATE chat_messages SET payload_json=?,updated_at=? WHERE message_id=?')
          .bind(JSON.stringify(message), now, row.message_id),
        env.DB.prepare(`INSERT INTO message_receipts (message_id,user_key,seen_at,username) VALUES (?,?,?,?)
          ON CONFLICT(message_id,user_key) DO UPDATE SET seen_at=excluded.seen_at,username=excluded.username`)
          .bind(row.message_id, claims.userKey, receipt.seenAt, receipt.name),
        env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?)
          ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
          .bind(`chat/${row.message_id}`, JSON.stringify(message), now)
      );
      updated++;
    }
    if (writes.length) await env.DB.batch(writes);
  }
  return json({ ok: true, updated });
}

async function readReactionState(env, messageKey) {
  const rows = await env.DB.prepare(`SELECT emoji,reactor_key FROM message_reactions
    WHERE message_id = ? AND is_active = 1 ORDER BY emoji,reactor_key`).bind(messageKey).all();
  const reactions = {};
  for (const row of rows.results) (reactions[row.emoji] ||= []).push(row.reactor_key);
  return reactions;
}

async function handleReactionRead(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again to view reactions.' }, 401);
  const rawKeys = new URL(request.url).searchParams.get('messageKeys') || '';
  const messageKeys = [...new Set(rawKeys.split(',').filter(Boolean))];
  const maxKeys = claims.admin === true ? 100 : 99;
  if (!messageKeys.length || messageKeys.length > maxKeys ||
      messageKeys.some(key => !/^[A-Za-z0-9_-]{1,128}$/.test(key))) {
    return json({ error: 'Invalid reaction message keys.' }, 400);
  }

  const reactions = Object.fromEntries(messageKeys.map(key => [key, {}]));
  const placeholders = messageKeys.map(() => '?').join(',');
  const channelFilter = claims.admin === true ? '' : ' AND chat.channel = ?';
  const audience = claims.admin === true ? 'all' : await resolveChannelAudience(env, claims);
  const audienceFilter = audience === 'all' ? '' : ' AND chat.audience = ?';
  const params = claims.admin === true
    ? messageKeys
    : [...messageKeys, String(claims.channel || 'general'), ...(audience === 'all' ? [] : [audience])];
  const rows = await env.DB.prepare(`SELECT reaction.message_id,reaction.emoji,reaction.reactor_key
      FROM message_reactions AS reaction
      JOIN chat_messages AS chat ON chat.message_id = reaction.message_id
      WHERE reaction.is_active = 1 AND reaction.message_id IN (${placeholders})${channelFilter}${audienceFilter}
      ORDER BY reaction.message_id,reaction.emoji,reaction.reactor_key`)
    .bind(...params).all();
  for (const row of rows.results) {
    (reactions[row.message_id][row.emoji] ||= []).push(row.reactor_key);
  }
  return json({ ok: true, reactions });
}

async function handleReaction(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again to react.' }, 401);
  let body;
  try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid reaction request.' }, 400); }
  const messageKey = typeof body.messageKey === 'string' ? body.messageKey : '';
  const emoji = typeof body.emoji === 'string' ? body.emoji.trim() : '';
  const action = body.action === 'remove' ? 'remove' : 'toggle';
  if (!/^[A-Za-z0-9_-]{1,128}$/.test(messageKey) || !emoji || [...emoji].length > 16) {
    return json({ error: 'Invalid reaction request.' }, 400);
  }
  if (!await limitBucket(env, `reaction:${claims.userKey}:${messageKey}`, 30, 10)) {
    return json({ error: 'You are reacting too quickly. Please wait a moment.' }, 429);
  }
  const message = await env.DB.prepare('SELECT channel,audience FROM chat_messages WHERE message_id = ?').bind(messageKey).first();
  if (!message) return json({ error: 'Message not found.' }, 404);
  if (claims.admin !== true) {
    if (String(message.channel || 'general') !== String(claims.channel || 'general')) {
      return json({ error: 'You cannot react to a message in another channel.' }, 403);
    }
    const audience = await resolveChannelAudience(env, claims);
    if (audience !== 'all' && message.audience !== audience) return json({ error: 'You cannot react to a message outside your channel audience.' }, 403);
  }
  const reactionUser = `${String(claims.username || '')}:${String(claims.deviceUserId || claims.uid || '')}`;
  const now = Math.floor(Date.now() / 1000);
  await env.DB.prepare(`INSERT INTO message_reactions (message_id,emoji,reactor_key,reactor_name,is_active,updated_at)
    VALUES (?,?,?,?,?,?) ON CONFLICT(message_id,emoji,reactor_key) DO UPDATE SET
      is_active = CASE WHEN excluded.is_active = 0 THEN 0 ELSE 1-message_reactions.is_active END,
      reactor_name=excluded.reactor_name,updated_at=excluded.updated_at`)
    .bind(messageKey, emoji, reactionUser, claims.username || null, action === 'remove' ? 0 : 1, now).run();
  const reactions = await readReactionState(env, messageKey);
  await env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at) VALUES (?,?,1,?)
    ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
    .bind(`reactions/${messageKey}`, Object.keys(reactions).length ? JSON.stringify(reactions) : '{}', now).run();
  return json({ ok: true, reactions });
}

async function handleLogin(request, env) {
  let body;
  try { body = await readBody(request); }
  catch (error) { return json({ error: error.message === 'Request body is too large.' ? error.message : 'Invalid sign-in request.' }, error.message === 'Request body is too large.' ? 413 : 400); }
  const username = typeof body.username === 'string' ? body.username.trim() : '';
  const password = typeof body.password === 'string' ? body.password : '';
  const roboId = typeof body.robo_id === 'string' ? body.robo_id.trim() : '';
  const deviceUserId = typeof body.deviceUserId === 'string' ? body.deviceUserId.trim() : '';
  if (!username || username.length > 100 || username.includes('/') || !password || password.length > 1024 ||
      (deviceUserId && !/^[A-Za-z0-9_-]{1,128}$/.test(deviceUserId))) {
    return json({ error: 'Enter a valid username and password.' }, 400);
  }
  const userKeyStart = safeUserKey(username);
  if (!userKeyStart) return json({ error: 'Enter a valid username.' }, 400);
  const ip = request.headers.get('CF-Connecting-IP') || 'unknown';
  try {
    if (!await limitBucket(env, `ip:${ip}`, IP_MAX_ATTEMPTS) ||
        !await limitBucket(env, `user:${ip}:${userKeyStart}`, LOGIN_MAX_ATTEMPTS)) {
      return json({ error: 'Too many login attempts. Please wait and try again.' }, 429);
    }
    const account = await resolveAccount(env, userKeyStart, username);
    const { credential, messengerUid } = await loadCredential(env, account.userKey);
    const adminSecret = String(env.MESSENGER_ADMIN_PASSWORD || '').trim();
    const isAdmin = Boolean(adminSecret && constantTimeEqual(password.trim(), adminSecret));
    const channel = isAdmin ? 'admin' : extractChannel(roboId);
    let check = { configured: false, valid: false, legacy: false };
    if (!isAdmin) {
      check = await verifyCredential(password, credential);
      if (check.configured && !check.valid) return json({ error: 'Invalid username or password.' }, 401);
      if (!check.configured) {
        const sharedSecret = String(env.MESSENGER_SHARED_PASSWORD || '').trim();
        if (!sharedSecret || !constantTimeEqual(password.trim(), sharedSecret)) return json({ error: 'Invalid username or password.' }, 401);
      }
    }
    const uid = isAdmin ? 'messenger_admin' : (messengerUid || `msg_${createHash('sha256').update(account.userKey).digest('hex')}`);
    let savedCredential = credential;
    if (!isAdmin && check.valid && check.legacy) {
      const salt = randomBytes(16).toString('hex');
      const passwordHash = Buffer.from(await scrypt(password, salt, 64, SCRYPT_OPTIONS)).toString('hex');
      savedCredential = { salt, passwordHash, hashVersion: 2, updatedAt: Date.now() };
    }
    await saveCredentialAndProfile(env, account, uid, savedCredential, channel);
    if (!isAdmin && check.valid && check.legacy) await writeUpgradedCredential(env, account.userKey, uid, savedCredential);
    const claims = {
      messenger: true,
      uid,
      userKey: account.userKey,
      username: account.username,
      channel,
      admin: isAdmin,
      deviceUserId: deviceUserId || ''
    };
    if (username !== account.username) claims.previousUsername = username;
    const sessionToken = await issueSession(env, 'messenger', account.userKey, claims);
    return json({ ok: true, sessionToken, username: account.username, channel, isAdmin });
  } catch (error) {
    console.error('Cloudflare Messenger sign-in failed:', error.message);
    return json({ error: 'Unable to verify your login right now. Please try again.' }, 503);
  }
}

async function handleChannelWhitelist(request, env) {
  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again to manage channel whitelist.' }, 401);
  const validChannel = value => typeof value === 'string' &&
    (value === 'general' || /^\d{3}$/.test(value) || /^p-\d{3}$/.test(value));
  let body = {};
  if (request.method === 'POST') {
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid whitelist request.' }, 400); }
  }
  const channel = String(request.method === 'GET'
    ? new URL(request.url).searchParams.get('channel') || claims.channel || ''
    : body.channel || claims.channel || '').trim().toLowerCase();
  if (!validChannel(channel)) return json({ error: 'Choose a valid channel.' }, 400);
  if (claims.admin !== true && channel !== String(claims.channel || '').toLowerCase()) {
    return json({ error: 'You can only manage the channel you are currently in.' }, 403);
  }
  const now = Math.floor(Date.now() / 1000);
  const actor = String(claims.username || '').trim();
  const normalizedActor = actor.toLowerCase();
  if (!actor || !normalizedActor) return json({ error: 'Your account username could not be verified.' }, 403);
  const settingBefore = await env.DB.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel = ?').bind(channel).first();
  const enabledBefore = Number(settingBefore?.enabled) === 1;
  const membership = await env.DB.prepare('SELECT 1 AS member FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ?').bind(channel, normalizedActor).first();
  const canManage = claims.admin === true || !enabledBefore || !!membership;

  if (request.method === 'POST') {
    const action = String(body.action || '');
    if (!canManage) return json({ error: 'Only members of this channel whitelist can manage it.' }, 403);
    if (action === 'enable') {
      const registered = await env.DB.prepare('SELECT user_key,username FROM app_users WHERE lower(username) = ? LIMIT 1').bind(normalizedActor).first();
      await env.DB.prepare("INSERT INTO channel_whitelist_members (channel,username,normalized_username,user_key,registered,added_by,created_at) VALUES (?,?,?,?,?,?,?) ON CONFLICT(channel,normalized_username) DO NOTHING")
        .bind(channel, registered?.username || actor, normalizedActor, registered?.user_key || claims.userKey || null, registered ? 1 : 0, actor, now).run();
      await env.DB.prepare("INSERT INTO channel_whitelist_settings (channel,enabled,updated_by,updated_at) VALUES (?,1,?,?) ON CONFLICT(channel) DO UPDATE SET enabled=1,updated_by=excluded.updated_by,updated_at=excluded.updated_at")
        .bind(channel, actor, now).run();
    } else if (action === 'disable') {
      await env.DB.prepare("INSERT INTO channel_whitelist_settings (channel,enabled,updated_by,updated_at) VALUES (?,0,?,?) ON CONFLICT(channel) DO UPDATE SET enabled=0,updated_by=excluded.updated_by,updated_at=excluded.updated_at")
        .bind(channel, actor, now).run();
    } else if (action === 'add' || action === 'remove') {
      const username = typeof body.username === 'string' ? body.username.trim().slice(0,100) : '';
      if (!username || username.includes('/') || username.includes('\\')) return json({ error: 'Enter a valid username.' }, 400);
      const normalized = username.toLowerCase();
      if (action === 'remove') {
        const count = await env.DB.prepare('SELECT COUNT(*) AS count FROM channel_whitelist_members WHERE channel = ?').bind(channel).first();
        const exists = await env.DB.prepare('SELECT 1 AS member FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ?').bind(channel, normalized).first();
        if (enabledBefore && exists && Number(count?.count || 0) <= 1) return json({ error: 'Add another member or disable whitelist mode before removing the last member.' }, 400);
        await env.DB.prepare('DELETE FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ?').bind(channel, normalized).run();
      } else {
        const registered = await env.DB.prepare('SELECT user_key,username FROM app_users WHERE lower(username) = ? LIMIT 1').bind(normalized).first();
        await env.DB.prepare("INSERT INTO channel_whitelist_members (channel,username,normalized_username,user_key,registered,added_by,created_at) VALUES (?,?,?,?,?,?,?) ON CONFLICT(channel,normalized_username) DO UPDATE SET username=excluded.username,user_key=excluded.user_key,registered=excluded.registered,added_by=excluded.added_by")
          .bind(channel, registered?.username || username, normalized, registered?.user_key || null, registered ? 1 : 0, actor, now).run();
      }
    } else if (action === 'addChannelParticipants') {
      const source = String(body.sourceChannel || '').trim().toLowerCase();
      if (!validChannel(source) || source === channel) return json({ error: 'Choose a different valid source channel.' }, 400);
      if (claims.admin !== true) {
        if (source.startsWith('p-')) return json({ error: 'Only admins can import from private channels.' }, 403);
        const sourceSetting = await env.DB.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel = ?').bind(source).first();
        if (Number(sourceSetting?.enabled) === 1) {
          const sourceMember = await env.DB.prepare('SELECT 1 AS member FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ?').bind(source, normalizedActor).first();
          if (!sourceMember) return json({ error: 'You must have access to the source channel.' }, 403);
        }
      }
      await env.DB.prepare("INSERT OR IGNORE INTO channel_whitelist_members (channel,username,normalized_username,user_key,registered,added_by,created_at) SELECT ?, chat.username, lower(trim(chat.username)), users.user_key, CASE WHEN users.user_key IS NULL THEN 0 ELSE 1 END, ?, ? FROM (SELECT DISTINCT username FROM chat_messages WHERE channel = ? AND username IS NOT NULL AND trim(username) <> '') AS chat LEFT JOIN app_users AS users ON lower(users.username) = lower(trim(chat.username))")
        .bind(channel, actor, now, source).run();
    } else if (action === 'addParticipants') {
      await env.DB.prepare("INSERT OR IGNORE INTO channel_whitelist_members (channel,username,normalized_username,user_key,registered,added_by,created_at) SELECT ?, chat.username, lower(trim(chat.username)), users.user_key, CASE WHEN users.user_key IS NULL THEN 0 ELSE 1 END, ?, ? FROM (SELECT DISTINCT username FROM chat_messages WHERE channel = ? AND username IS NOT NULL AND trim(username) <> '') AS chat LEFT JOIN app_users AS users ON lower(users.username) = lower(trim(chat.username))")
        .bind(channel, actor, now, channel).run();
    } else return json({ error: 'Unknown whitelist action.' }, 400);
  } else if (request.method !== 'GET') {
    return json({ error: 'Method not allowed.' }, 405);
  }

  const [setting, members, users, participants] = await Promise.all([
    env.DB.prepare('SELECT enabled,updated_by,updated_at FROM channel_whitelist_settings WHERE channel = ?').bind(channel).first(),
    canManage ? env.DB.prepare('SELECT username,user_key,registered,created_at FROM channel_whitelist_members WHERE channel = ? ORDER BY lower(username)').bind(channel).all() : Promise.resolve({ results: [] }),
    canManage ? env.DB.prepare('SELECT username,user_key FROM app_users ORDER BY lower(username) LIMIT 2000').all() : Promise.resolve({ results: [] }),
    canManage ? env.DB.prepare("SELECT DISTINCT username FROM chat_messages WHERE channel = ? AND username IS NOT NULL AND trim(username) <> '' ORDER BY lower(username)").bind(channel).all() : Promise.resolve({ results: [] })
  ]);
  return json({ ok: true, channel, enabled: Number(setting?.enabled) === 1, canManage,
    members: members.results, users: users.results, participants: participants.results.map(row => row.username) });
}
export async function handleMessengerAuth(request, env) {
  const url = new URL(request.url);
  if (url.pathname === '/messenger/login' && request.method === 'POST') return handleLogin(request, env);
  if (url.pathname === '/messenger/session' && request.method === 'GET') {
    const claims = await sessionClaims(request, env);
    if (!claims) return json({ error: 'Sign in again to continue.' }, 401);
    return json({
      claims: {
        messenger: true,
        uid: claims.uid,
        userKey: claims.userKey,
        username: claims.username,
        channel: claims.channel,
        admin: claims.admin === true,
        deviceUserId: claims.deviceUserId || '',
        previousUsername: claims.previousUsername || '',
        audience: await resolveChannelAudience(env, claims)
      }
    });
  }
  if (url.pathname === '/messenger/channel-whitelist' && (request.method === 'GET' || request.method === 'POST')) return handleChannelWhitelist(request, env);
  if (url.pathname === '/messenger/switch-channel' && request.method === 'POST') return handleSwitchChannel(request, env);
  if (url.pathname === '/messenger/admin/switch-user' && request.method === 'POST') return handleAdminSwitchUser(request, env);
  if (url.pathname === '/messenger/rename' && request.method === 'POST') return handleRename(request, env);
  if (url.pathname === '/messenger/password' && request.method === 'POST') return handlePasswordChange(request, env);
  if (url.pathname === '/messenger/messages/seen' && request.method === 'POST') return handleSeenUpdates(request, env);
  if (url.pathname === '/messenger/public-settings' && request.method === 'GET') return handlePublicSettings(request, env);
  if (url.pathname === '/messenger/reactions' && request.method === 'GET') return handleReactionRead(request, env);
  if (url.pathname === '/messenger/reactions' && request.method === 'POST') return handleReaction(request, env);
  if (url.pathname === '/messenger/logout' && request.method === 'POST') {
    if (!await revokeSession(getBearer(request), env)) return json({ error: 'Session is already signed out.' }, 401);
    return json({ ok: true });
  }
  return json({ error: 'Method not allowed.' }, 405);
}
