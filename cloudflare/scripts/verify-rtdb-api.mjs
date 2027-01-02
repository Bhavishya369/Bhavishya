import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { generateKeyPairSync, sign, webcrypto } from 'node:crypto';
import worker, { MessengerRoom } from '../src/index.js';

globalThis.crypto ||= webcrypto;

const moduleUrl = new URL('../src/rtdb-api.js', import.meta.url);
moduleUrl.searchParams.set('verification', String(Date.now()));
const { applyDisconnectAction, handleRtdbRequest, validateDisconnectAction } = await import(moduleUrl);
const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'local-verification-key', alg: 'RS256', use: 'sig' };
const chatQueryCaptures = [];
const recordQueryCaptures = [];
const recordFixtures = new Map([
  ['users/sample-user/settings/theme', { value: 'light', revision: 2 }],
  ['users/sample-user/settings/notificationsEnabled', { value: true, revision: 3 }],
  ['users/sample-user/settings-archive/theme', { value: 'dark', revision: 4 }],
  ['status/main-user', { value: { username: 'Sample', channel: 'general', online: true }, revision: 1 }],
  ['status/open-user', { value: { username: 'Visitor', channel: 'general', online: true }, revision: 1 }],
  ['typing/main-device', { value: { username: 'Sample', channel: 'general', timestamp: 1 }, revision: 1 }],
  ['typing/open-device', { value: { username: 'Visitor', channel: 'general', timestamp: 1 }, revision: 1 }]
]);

globalThis.fetch = async url => {
  assert.equal(String(url), 'https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com');
  return Response.json({ keys: [jwk] }, { headers: { 'Cache-Control': 'public, max-age=3600' } });
};

const workerConfig = JSON.parse(await readFile(new URL('../wrangler.jsonc', import.meta.url), 'utf8'));
const corsEnv = { ALLOWED_ORIGINS: workerConfig.vars.ALLOWED_ORIGINS };
for (const origin of corsEnv.ALLOWED_ORIGINS.split(',')) {
  const preflight = await worker.fetch(new Request('https://worker.invalid/messenger/login', {
    method: 'OPTIONS',
    headers: {
      Origin: origin,
      'Access-Control-Request-Method': 'POST',
      'Access-Control-Request-Headers': 'content-type'
    }
  }), corsEnv);
  assert.equal(preflight.status, 204, `allow CORS preflight from ${origin}`);
  assert.equal(preflight.headers.get('Access-Control-Allow-Origin'), origin);
}
const deniedPreflight = await worker.fetch(new Request('https://worker.invalid/messenger/login', {
  method: 'OPTIONS',
  headers: { Origin: 'https://untrusted.invalid', 'Access-Control-Request-Method': 'POST' }
}), corsEnv);
assert.equal(deniedPreflight.status, 403, 'continue denying CORS requests from untrusted origins');

const message = { channel: 'general', userId: 'device-1', name: 'Sample', text: 'fixture', timestamp: 1000 };
const mockDb = {
  prepare(sql) {
    return {
      bind(...params) {
        return {
          async first() {
            if (sql.includes('SELECT enabled FROM channel_whitelist_settings')) return { enabled: 1 };
            if (sql.includes('SELECT 1 AS allowed FROM channel_whitelist_members')) {
              return params[1] === 'sample' ? { allowed: 1 } : null;
            }
            if (sql.includes('SELECT channel FROM chat_messages')) {
              return ['test-message', 'normalized-message'].includes(params[0]) ? { channel: 'general' } : null;
            }
            if (sql.includes('SELECT value_json FROM rtdb_records')) {
              return params[0] === 'chat/test-message' ? { value_json: JSON.stringify(message) } : null;
            }
            if (sql.includes('SELECT payload_json') && sql.includes('FROM chat_messages')) {
              return ['test-message', 'normalized-message'].includes(params[0])
                ? { payload_json: JSON.stringify(message), channel: 'general', audience: 'main' }
                : null;
            }
            if (sql.includes('SELECT revision FROM rtdb_records')) return { revision: 3 };
            return null;
          },
          async all() {
            if (sql.includes('SELECT normalized_username FROM channel_whitelist_members')) {
              return { results: [{ normalized_username: 'sample' }] };
            }
            if (sql.includes('FROM chat_messages')) chatQueryCaptures.push({ sql, params });
            if (sql.includes('FROM rtdb_records') && sql.includes('path >= ?')) {
              recordQueryCaptures.push({ sql, params });
              return {
                results: [...recordFixtures.entries()]
                  .filter(([path]) => path >= params[0] && path < params[1])
                  .sort(([pathA], [pathB]) => pathA.localeCompare(pathB))
                  .map(([path, record]) => ({
                    path,
                    value_json: JSON.stringify(record.value),
                    revision: record.revision
                  }))
              };
            }
            return { results: [] };
          }
        };
      }
    };
  }
};

function token(overrides = {}) {
  const now = Math.floor(Date.now() / 1000);
  const header = Buffer.from(JSON.stringify({ alg: 'RS256', kid: jwk.kid })).toString('base64url');
  const claims = {
    aud: 'secret-notes-6c2ca',
    iss: 'https://securetoken.google.com/secret-notes-6c2ca',
    sub: 'fixture-uid',
    iat: now,
    exp: now + 3600,
    messenger: true,
    userKey: 'sample-user',
    username: 'Sample',
    channel: 'general',
    deviceUserId: 'device-1',
    ...overrides
  };
  const payload = Buffer.from(JSON.stringify(claims)).toString('base64url');
  const input = `${header}.${payload}`;
  return `${input}.${sign('RSA-SHA256', Buffer.from(input), privateKey).toString('base64url')}`;
}

async function call(path, bearer = '') {
  const headers = bearer ? { Authorization: `Bearer ${bearer}` } : {};
  return handleRtdbRequest(new Request(`https://worker.invalid/rtdb?path=${encodeURIComponent(path)}`, { headers }), { DB: mockDb });
}

async function callQuery(query, bearer = '') {
  const headers = bearer ? { Authorization: `Bearer ${bearer}` } : {};
  const url = new URL('https://worker.invalid/rtdb');
  for (const [key, value] of Object.entries(query)) url.searchParams.set(key, value);
  return handleRtdbRequest(new Request(url, { headers }), { DB: mockDb });
}

const noAuth = await call('chat/test-message');
assert.equal(noAuth.status, 401, 'reject requests without a Firebase ID token');

const allowed = await call('chat/test-message', token());
assert.equal(allowed.status, 200, 'allow an authenticated user to read a message in their channel');
assert.equal((await allowed.json()).value.text, 'fixture');

const openCannotReadMainMessage = await call('chat/test-message', token({ userKey: 'visitor-user', username: 'Visitor' }));
assert.equal(openCannotReadMainMessage.status, 200, 'allow an open-audience user to request a same-channel message key');
assert.equal((await openCannotReadMainMessage.json()).exists, false, 'never return a main-audience message through a direct-key read to an open-audience user');

const openHistory = await callQuery({ path: 'chat', orderByChild: 'channel', equalTo: 'general', limitToLast: '200' }, token({ userKey: 'visitor-user', username: 'Visitor' }));
assert.equal(openHistory.status, 200, 'allow open-audience channel history');
assert.ok(chatQueryCaptures.at(-1).sql.includes('audience = ?'), 'scope open-audience history SQL by its audience');
assert.ok(chatQueryCaptures.at(-1).params.includes('open'), 'bind the open audience in the channel history query');

const normalizedMessage = await call('chat/normalized-message', token());
assert.equal(normalizedMessage.status, 200,
  'authorize normalized chat rows even when their legacy RTDB record is absent');
assert.equal((await normalizedMessage.json()).value.text, 'fixture');
assert.equal((await call('chat/normalized-message', token({ channel: 'private' }))).status, 403,
  'continue denying normalized messages from another channel');

const wrongChannel = await call('chat/test-message', token({ channel: 'private' }));
assert.equal(wrongChannel.status, 403, 'deny reads across Messenger channels');

const mainStatus = await callQuery({
  path: 'status', orderByChild: 'channel', equalTo: 'general'
}, token());
assert.equal(mainStatus.status, 200, 'allow a whitelisted user to query channel presence');
const mainStatusValue = (await mainStatus.json()).value;
assert.deepEqual(Object.keys(mainStatusValue), ['main-user'],
  'hide open-audience presence records from the whitelisted audience');
const openTyping = await callQuery({
  path: 'typing', orderByChild: 'channel', equalTo: 'general'
}, token({ userKey: 'visitor-user', username: 'Visitor' }));
assert.equal(openTyping.status, 200, 'allow a non-whitelisted user to query channel typing');
const openTypingValue = (await openTyping.json()).value;
assert.deepEqual(Object.keys(openTypingValue), ['open-device'],
  'hide main-audience typing records from the open audience');

const olderHistory = await callQuery({
  path: 'chat',
  orderByChild: 'channel',
  startAt: 'general',
  endAt: 'general',
  endAtKey: 'message_cursor',
  limitToLast: '51'
}, token());
assert.equal(olderHistory.status, 200, 'allow channel-bounded older-history queries');
assert.ok(chatQueryCaptures.at(-1).sql.includes('message_id <= ?'),
  'apply the endAt child-key cursor when reading older history');
assert.ok(chatQueryCaptures.at(-1).params.includes('message_cursor'),
  'bind the history cursor in the D1 query');
const generalLiveQuery = await callQuery({
  path: 'chat',
  orderByChild: 'channel',
  equalTo: 'general',
  limitToLast: '200'
}, token());
assert.equal(generalLiveQuery.status, 200, 'read the bounded general-chat live query');
assert.ok(chatQueryCaptures.at(-1).sql.includes('ORDER BY sort_value DESC, message_id DESC LIMIT ?'),
  'keep general chat ordered by channel and Firebase message key');
const adminLiveQuery = await callQuery({
  path: 'chat',
  orderByChild: 'timestamp',
  limitToLast: '200'
}, token({ admin: true }));
assert.equal(adminLiveQuery.status, 200, 'read the bounded admin live query');
assert.ok(chatQueryCaptures.at(-1).sql.includes('ORDER BY sort_value DESC, message_id DESC LIMIT ?'),
  'keep the admin live query ordered by timestamp and key');
assert.ok(!chatQueryCaptures.at(-1).sql.includes('WHERE channel = ?'),
  'keep the admin live query across all channels');
assert.equal((await callQuery({
  path: 'chat',
  orderByChild: 'channel',
  startAt: 'private',
  endAt: 'private',
  limitToLast: '51'
}, token())).status, 403, 'deny channel-bounded queries for another channel');

const validToken = token();
const tokenParts = validToken.split('.');
tokenParts[2] = (tokenParts[2][0] === 'A' ? 'B' : 'A') + tokenParts[2].slice(1);
const tampered = tokenParts.join('.');
assert.equal((await call('chat/test-message', tampered)).status, 401, 'reject an invalid JWT signature');

const rootAdmin = await call('', token({ admin: true }));
assert.equal(rootAdmin.status, 403, 'deny reading the database root even to an admin');

const unavailable = await worker.fetch(new Request('https://worker.invalid/rtdb?path=chat/test-message', {
  headers: {
    Origin: 'https://bhavishya369.github.io',
    Authorization: `Bearer ${'session-token'.padEnd(43, 'x')}`
  }
}), {
  MIGRATION_API_ENABLED: 'true',
  DB: { prepare() { throw new Error('D1 is overloaded.'); } }
});
assert.equal(unavailable.status, 503, 'return a service-unavailable response for D1 failures');
assert.equal(unavailable.headers.get('Access-Control-Allow-Origin'), 'https://bhavishya369.github.io',
  'keep the production site CORS header on database error responses');
assert.equal((await unavailable.json()).error, 'Messenger database is temporarily unavailable.');

const messengerUnavailable = await worker.fetch(new Request(
  'https://worker.invalid/messenger/reactions?messageKeys=message_fixture_1',
  {
    headers: {
      Origin: 'https://bhavishya369.github.io',
      Authorization: `Bearer ${'session-token'.padEnd(43, 'x')}`
    }
  }
), {
  MIGRATION_API_ENABLED: 'true',
  DB: { prepare() { throw new Error('D1 is unavailable.'); } }
});
assert.equal(messengerUnavailable.status, 503, 'return a service-unavailable response for Messenger API failures');
assert.equal(messengerUnavailable.headers.get('Access-Control-Allow-Origin'), 'https://bhavishya369.github.io',
  'keep the production site CORS header on Messenger API failures');

assert.equal((await call('users/sample-user/settings', token())).status, 200,
  'allow a user to read their own settings');
assert.equal((await call('users/sample-user/loginCredential', token())).status, 403,
  'deny reads of private login credential fields');
assert.equal((await call('users/sample-user/unlistedPrivateField', token())).status, 403,
  'deny reads of unlisted fields in the user record');
assert.equal((await call('users/another-user/username', token())).status, 200,
  'allow Messenger users to read another profile username');
assert.equal((await call('users/another-user/settings/profileImage', token())).status, 200,
  'allow Messenger users to read another profile image');
assert.equal((await call('users/another-user/settings/theme', token())).status, 403,
  'deny reads of another user’s private settings');

const profileRecord = {
  username: 'Sample',
  channel: 'general',
  online: false,
  notifyWhenOffline: true
};
const profileDb = {
  prepare(sql) {
    return {
      bind(...values) {
        return {
          async first() {
            if (!sql.includes('FROM rtdb_records') || values[0] !== 'users/sample-user') return null;
            return { path: values[0], value_json: JSON.stringify(profileRecord), revision: 1 };
          },
          async all() { return { results: [] }; },
          async run() {
            if (!sql.startsWith('UPDATE rtdb_records SET value_json') ||
                values[2] !== 'users/sample-user' || values[3] !== 1) return { meta: { changes: 0 } };
            const next = JSON.parse(values[0]);
            Object.assign(profileRecord, next);
            return { meta: { changes: 1 } };
          }
        };
      }
    };
  }
};
const batchedPresenceUpdate = await handleRtdbRequest(new Request('https://worker.invalid/rtdb', {
  method: 'POST',
  headers: { Authorization: `Bearer ${token()}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({
    path: 'users/sample-user',
    op: 'update',
    value: { username: 'Sample', channel: 'general', online: true, notifyWhenOffline: false, lastSeen: null }
  })
}), { DB: profileDb });
assert.equal(batchedPresenceUpdate.status, 200,
  'allow a Messenger user to batch presence fields without changing protected profile fields');
assert.equal(profileRecord.online, true);
assert.equal(profileRecord.notifyWhenOffline, false);

const visitRecords = new Map();
const visitDb = {
  prepare(sql) {
    return {
      bind(...values) {
        return {
          async first() {
            if (!sql.includes('FROM rtdb_records WHERE path = ?')) return null;
            const record = visitRecords.get(values[0]);
            return record ? {
              path: values[0],
              value_json: JSON.stringify(record.value),
              revision: record.revision
            } : null;
          },
          async all() {
            if (!sql.includes('FROM rtdb_records') || values.length < 2) return { results: [] };
            return { results: [...visitRecords.entries()]
              .filter(([path]) => path >= values[0] && path < values[1])
              .map(([path, record]) => ({
                path,
                value_json: JSON.stringify(record.value),
                revision: record.revision
              })) };
          },
          async run() {
            if (!sql.startsWith('INSERT INTO rtdb_records')) return { meta: { changes: 0 } };
            const path = values[0];
            if (visitRecords.has(path)) return { meta: { changes: 0 } };
            visitRecords.set(path, { value: JSON.parse(values[1]), revision: 1 });
            return { meta: { changes: 1 } };
          }
        };
      }
    };
  }
};
const visitUpdate = await handleRtdbRequest(new Request('https://worker.invalid/rtdb', {
  method: 'POST',
  headers: { Authorization: `Bearer ${token()}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({
    path: '',
    op: 'update',
    value: {
      'users/sample-user/chatNotificationSentSinceLastVisit': false,
      'users/sample-user/lastChatVisitAt': 12345
    }
  })
}), { DB: visitDb });
assert.equal(visitUpdate.status, 200,
  `allow a user to update whitelisted visit metadata when their profile record is absent: ${await visitUpdate.clone().text()}`);
assert.equal(visitRecords.get('users/sample-user/chatNotificationSentSinceLastVisit')?.value, false);
assert.equal(visitRecords.get('users/sample-user/lastChatVisitAt')?.value, 12345);

const settingsRead = await call('users/sample-user/settings', token());
assert.equal(settingsRead.status, 200, 'read settings assembled from child records');
assert.deepEqual((await settingsRead.json()).value, {
  notificationsEnabled: true,
  theme: 'light'
});
assert.ok(recordQueryCaptures.at(-1).sql.includes('path >= ? AND path < ?'),
  'use an indexed path range when reading descendant records');
assert.deepEqual(recordQueryCaptures.at(-1).params, [
  'users/sample-user/settings/',
  'users/sample-user/settings0'
]);

const disconnectClaims = {
  messenger: true,
  userKey: 'sample-user',
  username: 'Sample',
  channel: 'general',
  deviceUserId: 'device-1'
};
assert.equal(await validateDisconnectAction({ DB: mockDb }, disconnectClaims, {
  path: 'users/sample-user/online', op: 'set', value: false
}), true, 'allow a user to queue a set against their own presence');
assert.equal(await validateDisconnectAction({ DB: mockDb }, disconnectClaims, {
  path: 'users/another-user/online', op: 'set', value: false
}), false, 'deny disconnect writes against another user');
assert.equal(await validateDisconnectAction({ DB: mockDb }, disconnectClaims, {
  path: 'status/presence_session', op: 'remove'
}), true, 'allow registering cleanup before the transient status record exists');
await applyDisconnectAction({ DB: mockDb }, disconnectClaims, {
  path: 'status/presence_session', op: 'remove'
});

const disconnectRecords = new Map();
disconnectRecords.set('typing/device-1_general', {
  value: { username: 'Previous Name', channel: 'general', timestamp: Date.now() },
  revision: 1
});
disconnectRecords.set('register/sample-user/session_1', {
  value: { username: 'Sample', status: 'active', leftTime: null },
  revision: 1
});
const disconnectDb = {
  prepare(sql) {
    return {
      bind(...values) {
        return {
          async first() {
            if (!sql.includes('FROM rtdb_records') || typeof values[0] !== 'string') return null;
            const record = disconnectRecords.get(values[0]);
            return record ? {
              path: values[0],
              value_json: JSON.stringify(record.value),
              revision: record.revision
            } : null;
          },
          async all() {
            if (!sql.includes('FROM rtdb_records') || !sql.includes('path >= ? AND path < ?')) return { results: [] };
            const [prefix, prefixEnd] = values;
            return {
              results: [...disconnectRecords.entries()]
                .filter(([path]) => path >= prefix && path < prefixEnd)
                .map(([path, record]) => ({
                  path, value_json: JSON.stringify(record.value), revision: record.revision
                }))
            };
          },
          async run() {
            if (sql.startsWith('INSERT INTO rtdb_records')) {
              disconnectRecords.set(values[0], {
                value: JSON.parse(values[1]),
                revision: 1
              });
              return { meta: { changes: 1 } };
            }
            if (sql.startsWith('UPDATE rtdb_records SET value_json')) {
              const record = disconnectRecords.get(values[2]);
              if (!record || record.revision !== values[3]) return { meta: { changes: 0 } };
              record.value = JSON.parse(values[0]);
              record.revision += 1;
              return { meta: { changes: 1 } };
            }
            return { meta: { changes: 0 } };
          }
        };
      }
    };
  }
};
assert.equal(await validateDisconnectAction({ DB: disconnectDb }, disconnectClaims, {
  path: 'typing/device-1_general', op: 'remove'
}), true, 'allow a device to clear its own legacy typing entry');
assert.equal(await validateDisconnectAction({ DB: disconnectDb }, disconnectClaims, {
  path: 'typing/another-device_general', op: 'set',
  value: { username: 'Sample', userId: 'device-1', channel: 'general' }
}), false, 'deny writes to another device’s typing key');
const socketMessages = [];
let socketAttachment = {
  claims: disconnectClaims,
  sessionTokenHash: 'a'.repeat(64),
  sessionVerifiedAt: Date.now(),
  disconnectActions: [],
  windowStartedAt: Date.now(),
  messageCount: 0
};
const mockSocket = {
  serializeAttachment(value) { socketAttachment = structuredClone(value); },
  deserializeAttachment() { return structuredClone(socketAttachment); },
  send(value) { socketMessages.push(JSON.parse(value)); }
};
const room = new MessengerRoom({ getWebSockets: () => [] }, { DB: disconnectDb });
await room.webSocketMessage(mockSocket, JSON.stringify({
  type: 'disconnect-register',
  requestId: 'register-online',
  action: { path: 'users/sample-user/online', op: 'set', value: false }
}));
assert.deepEqual(socketMessages.at(-1), {
  type: 'disconnect-ack', requestId: 'register-online', ok: true
}, 'acknowledge a validated server-side disconnect registration');
await room.webSocketMessage(mockSocket, JSON.stringify({
  type: 'disconnect-register',
  requestId: 'register-activity',
  action: {
    path: 'register/sample-user/session_1',
    op: 'update',
    value: { leftTime: { '.sv': 'timestamp' }, leftTimeClient: 123, status: 'left' }
  }
}));
assert.deepEqual(socketMessages.at(-1), {
  type: 'disconnect-ack', requestId: 'register-activity', ok: true
}, 'acknowledge a validated server-side update-on-disconnect operation');
await room.webSocketClose(mockSocket);
assert.equal(disconnectRecords.get('users/sample-user/online')?.value, false,
  'apply the registered presence action when its WebSocket disconnects');
const activity = disconnectRecords.get('register/sample-user/session_1')?.value;
assert.equal(activity.status, 'left', 'apply the activity status update after disconnect');
assert.equal(activity.leftTimeClient, 123, 'preserve explicit disconnect update fields');
assert.ok(Number.isFinite(activity.leftTime) && activity.leftTime > 0, 'resolve server timestamp sentinels when disconnect occurs');

let revokedSocketClosedWith;
socketAttachment = {
  claims: disconnectClaims,
  sessionTokenHash: 'b'.repeat(64),
  sessionVerifiedAt: 0,
  disconnectActions: [],
  windowStartedAt: Date.now(),
  messageCount: 0
};
const revokedSocket = {
  serializeAttachment(value) { socketAttachment = structuredClone(value); },
  deserializeAttachment() { return structuredClone(socketAttachment); },
  close(code, reason) { revokedSocketClosedWith = { code, reason }; },
  send(value) { socketMessages.push(JSON.parse(value)); }
};
const revokedRoom = new MessengerRoom({ getWebSockets: () => [] }, {
  DB: { prepare() { return { bind() { return { async first() { return null; } }; } }; } }
});
await revokedRoom.webSocketMessage(revokedSocket, JSON.stringify({ type: 'invalidate', path: 'chat' }));
assert.equal(revokedSocketClosedWith?.code, 1008, 'close realtime sockets when their Worker session expires or is revoked');

console.log('Worker checks passed: token validation, channel isolation, profile privacy, and server-side disconnect/session revocation.');
