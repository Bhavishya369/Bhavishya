import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { handleMessengerAuth } from '../src/messenger-auth.js';
import { verifyWorkerSession } from '../src/sessions.js';

const password = 'legacy-password-for-fixture';
const salt = 'fixture-salt';
const legacyHash = createHash('sha256').update(`${salt}:${password}`).digest('hex');
const sessions = new Map();
const rateCounts = new Map();
const batches = [];
const reactionState = new Map();
let receiptReadQueries = 0;
let dbBatchCalls = 0;
let userExists = true;
let credentialExists = true;

const db = {
  prepare(sql) {
    const statement = { sql, params: [] };
    return {
      bind(...params) {
        statement.params = params;
        return {
          sql,
          params,
          async first() {
            if (sql.includes('INSERT INTO auth_login_limits')) {
              const key = params[0];
              const attempt_count = (rateCounts.get(key) || 0) + 1;
              rateCounts.set(key, attempt_count);
              return { attempt_count };
            }
            if (sql.includes('FROM app_users WHERE user_key')) {
              return userExists ? {
                username: 'Alice',
                profile_json: JSON.stringify({ username: 'Alice', channel: 'general', isAdmin: false }),
                settings_json: '{}',
                notification_json: '{}'
              } : null;
            }
            if (sql.includes('FROM messenger_credentials WHERE user_key')) {
              return credentialExists ? {
                messenger_uid: 'fixture-messenger-uid',
                password_salt: salt,
                password_hash: legacyHash,
                hash_version: 1
              } : null;
            }
            if (sql.includes('SELECT channel FROM chat_messages')) return { channel: 'general' };
            if (sql.includes('SELECT channel,payload_json FROM chat_messages')) {
              return { channel: 'general', payload_json: JSON.stringify({ channel: 'general', text: 'fixture', seenBy: {} }) };
            }
            if (sql.includes('FROM worker_sessions')) {
              const row = sessions.get(params[0]);
              return row && !row.revoked && row.expiresAt > params[1] ? row : null;
            }
            return null;
          },
          async run() {
            if (sql.includes('INSERT INTO worker_sessions')) {
              sessions.set(params[0], {
                identity_type: params[1], identity_key: params[2], claims_json: params[3],
                expiresAt: params[5], revoked: false
              });
            }
            if (sql.includes('UPDATE worker_sessions SET revoked_at')) {
              const row = sessions.get(params[1]);
              if (row) row.revoked = true;
              return { meta: { changes: row ? 1 : 0 } };
            }
            if (sql.includes('INSERT INTO message_reactions')) {
              const key = `${params[0]}|${params[1]}|${params[2]}`;
              const active = reactionState.get(key) || false;
              reactionState.set(key, params[4] === 0 ? false : !active);
              return { meta: { changes: 1 } };
            }
            return { meta: { changes: 1 } };
          },
          async all() {
            if (sql.includes('SELECT message_id,channel,payload_json FROM chat_messages')) {
              receiptReadQueries++;
              const channelRestricted = sql.includes('AND channel = ?');
              const messageKeys = params.slice(0, channelRestricted ? -1 : undefined);
              const channel = channelRestricted ? params.at(-1) : 'general';
              return {
                results: messageKeys.map(message_id => ({
                  message_id,
                  channel,
                  payload_json: JSON.stringify({ channel, text: 'fixture', seenBy: {} })
                }))
              };
            }
            if (sql.includes('FROM message_reactions AS reaction')) {
              const channelRestricted = sql.includes('AND chat.channel = ?');
              const requestedKeys = new Set(params.slice(0, channelRestricted ? -1 : undefined));
              const channel = channelRestricted ? params.at(-1) : null;
              return {
                results: [...reactionState.entries()]
                  .filter(([key, active]) => {
                    const [messageKey] = key.split('|');
                    return active && requestedKeys.has(messageKey) &&
                      (!channel || channel === 'general');
                  })
                  .map(([key]) => {
                    const [message_id, emoji, reactor_key] = key.split('|');
                    return { message_id, emoji, reactor_key };
                  })
              };
            }
            if (!sql.includes('SELECT emoji,reactor_key FROM message_reactions')) return { results: [] };
            return { results: [...reactionState.entries()].filter(([key, active]) => active && key.startsWith(`${params[0]}|`))
              .map(([key]) => { const [, emoji, reactor_key] = key.split('|'); return { emoji, reactor_key }; }) };
          }
        };
      }
    };
  },
  async batch(statements) {
    dbBatchCalls++;
    batches.push(...statements);
    return statements.map(() => ({ success: true }));
  }
};

const env = { DB: db, MESSENGER_SHARED_PASSWORD: 'shared-fixture-password', MESSENGER_ADMIN_PASSWORD: 'admin-fixture-password' };

async function login(overrides = {}) {
  const body = { username: 'Alice', password, robo_id: 'ch-123', deviceUserId: 'browser_device_1', ...overrides };
  return handleMessengerAuth(new Request('https://worker.invalid/messenger/login', {
    method: 'POST', headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': '192.0.2.15' }, body: JSON.stringify(body)
  }), env);
}

const response = await login();
assert.equal(response.status, 200, 'accept a valid legacy SHA-256 credential');
const result = await response.json();
assert.equal(result.channel, '123', 'preserve Robo ID channel parsing');
assert.equal(result.isAdmin, false);
assert.equal(result.username, 'Alice');
assert.ok(result.sessionToken, 'issue an opaque Worker session');
assert.ok(batches.some(statement => statement.sql.includes('UPDATE messenger_credentials SET password_salt')),
  'upgrade a successful legacy password hash without changing the password');

const session = await verifyWorkerSession(result.sessionToken, env);
assert.equal(session.userKey, 'alice');
assert.equal(session.deviceUserId, 'browser_device_1');
assert.equal(session.channel, '123');

const restoredSession = await handleMessengerAuth(new Request('https://worker.invalid/messenger/session', {
  method: 'GET', headers: { Authorization: `Bearer ${result.sessionToken}` }
}), env);
assert.equal(restoredSession.status, 200, 'restore a stored Worker session for the browser adapter');
const restoredClaims = (await restoredSession.json()).claims;
assert.equal(restoredClaims.messenger, true);
assert.equal(restoredClaims.userKey, 'alice');
assert.equal(restoredClaims.channel, '123');

const invalid = await login({ password: 'wrong-password' });
assert.equal(invalid.status, 401, 'reject an incorrect account password');

const logout = await handleMessengerAuth(new Request('https://worker.invalid/messenger/logout', {
  method: 'POST', headers: { Authorization: `Bearer ${result.sessionToken}` }
}), env);
assert.equal(logout.status, 200, 'revoke a Worker session on sign-out');
assert.equal(await verifyWorkerSession(result.sessionToken, env), null, 'reject a revoked session');

userExists = false;
credentialExists = false;
const sharedLogin = await login({ username: 'New Name', password: 'shared-fixture-password', robo_id: 'p-123', deviceUserId: 'new_device' });
assert.equal(sharedLogin.status, 200, 'preserve shared-password sign-in for accounts without individual credentials');
const sharedResult = await sharedLogin.json();
assert.equal(sharedResult.channel, 'p-123', 'preserve private Robo ID channel parsing');
assert.equal((await verifyWorkerSession(sharedResult.sessionToken, env)).userKey, 'new_name');

userExists = true;
credentialExists = true;
const adminLogin = await login({ password: 'admin-fixture-password' });
assert.equal(adminLogin.status, 200, 'preserve admin-password sign-in');
const adminResult = await adminLogin.json();
assert.equal(adminResult.isAdmin, true);
assert.equal(adminResult.channel, 'admin');

const deniedReaction = await handleMessengerAuth(new Request('https://worker.invalid/messenger/reactions', {
  method: 'POST', headers: { Authorization: `Bearer ${sharedResult.sessionToken}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({ messageKey: 'message_fixture_1', emoji: '✨', action: 'toggle' })
}), env);
assert.equal(deniedReaction.status, 403, 'deny reactions across channels');
const unauthenticatedReactionRead = await handleMessengerAuth(new Request(
  'https://worker.invalid/messenger/reactions?messageKeys=message_fixture_1'
), env);
assert.equal(unauthenticatedReactionRead.status, 401, 'require authentication for batched reaction reads');

async function toggleAdminReaction() {
  return handleMessengerAuth(new Request('https://worker.invalid/messenger/reactions', {
    method: 'POST', headers: { Authorization: `Bearer ${adminResult.sessionToken}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ messageKey: 'message_fixture_1', emoji: '✨', action: 'toggle' })
  }), env);
}
const addedReaction = await toggleAdminReaction();
assert.equal(addedReaction.status, 200, 'allow an admin to react to a message');
assert.deepEqual((await addedReaction.json()).reactions['✨'], ['Alice:browser_device_1']);
const reactionReadUrl = new URL('https://worker.invalid/messenger/reactions');
reactionReadUrl.searchParams.set('messageKeys', 'message_fixture_1,missing_message');
const allowedReactionRead = await handleMessengerAuth(new Request(reactionReadUrl, {
  headers: { Authorization: `Bearer ${adminResult.sessionToken}` }
}), env);
assert.equal(allowedReactionRead.status, 200, 'read reactions for message batches');
assert.deepEqual((await allowedReactionRead.json()).reactions, {
  message_fixture_1: { '✨': ['Alice:browser_device_1'] },
  missing_message: {}
});
const deniedReactionRead = await handleMessengerAuth(new Request(reactionReadUrl, {
  headers: { Authorization: `Bearer ${sharedResult.sessionToken}` }
}), env);
assert.equal(deniedReactionRead.status, 200);
assert.deepEqual((await deniedReactionRead.json()).reactions, {
  message_fixture_1: {},
  missing_message: {}
}, 'do not reveal reactions for messages in another channel');
const userBatch99 = new URL('https://worker.invalid/messenger/reactions');
userBatch99.searchParams.set('messageKeys', Array.from({ length: 99 }, (_, index) => `message_${index}`).join(','));
assert.equal((await handleMessengerAuth(new Request(userBatch99, {
  headers: { Authorization: `Bearer ${sharedResult.sessionToken}` }
}), env)).status, 200, 'allow a non-admin batch within D1 bind-variable limits');
const userBatch100 = new URL('https://worker.invalid/messenger/reactions');
userBatch100.searchParams.set('messageKeys', Array.from({ length: 100 }, (_, index) => `message_${index}`).join(','));
assert.equal((await handleMessengerAuth(new Request(userBatch100, {
  headers: { Authorization: `Bearer ${sharedResult.sessionToken}` }
}), env)).status, 400, 'reject a non-admin batch that would exceed D1 bind-variable limits');
const removedReaction = await toggleAdminReaction();
assert.equal(removedReaction.status, 200, 'toggle an existing reaction off');
assert.deepEqual((await removedReaction.json()).reactions, {});
const invalidReactionRead = await handleMessengerAuth(new Request(
  `https://worker.invalid/messenger/reactions?messageKeys=${Array.from({ length: 101 }, (_, index) => `message_${index}`).join(',')}`,
  { headers: { Authorization: `Bearer ${adminResult.sessionToken}` } }
), env);
assert.equal(invalidReactionRead.status, 400, 'bound reaction batch sizes');

const channelDenied = await handleMessengerAuth(new Request('https://worker.invalid/messenger/switch-channel', {
  method: 'POST', headers: { Authorization: `Bearer ${sharedResult.sessionToken}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({ channel: 'admin' })
}), env);
assert.equal(channelDenied.status, 403, 'prevent a regular user from entering the admin channel');

const switched = await handleMessengerAuth(new Request('https://worker.invalid/messenger/admin/switch-user', {
  method: 'POST', headers: { Authorization: `Bearer ${adminResult.sessionToken}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({ username: 'Alice', deviceUserId: 'admin_view_device' })
}), env);
assert.equal(switched.status, 200, 'allow an authenticated admin to switch the viewed user');
const switchedData = await switched.json();
assert.equal(switchedData.username, 'Alice');

const seen = await handleMessengerAuth(new Request('https://worker.invalid/messenger/messages/seen', {
  method: 'POST', headers: { Authorization: `Bearer ${switchedData.sessionToken}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({ messageKeys: ['message_fixture_1'] })
}), env);
assert.equal(seen.status, 200, 'allow an admin to update read receipts');
assert.equal((await seen.json()).updated, 1);
const readsBeforeBulkSeen = receiptReadQueries;
const batchesBeforeBulkSeen = dbBatchCalls;
const bulkSeen = await handleMessengerAuth(new Request('https://worker.invalid/messenger/messages/seen', {
  method: 'POST', headers: { Authorization: `Bearer ${switchedData.sessionToken}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({ messageKeys: Array.from({ length: 45 }, (_, index) => `message_${index}`) })
}), env);
assert.equal(bulkSeen.status, 200, 'allow batched read receipts for a page of messages');
assert.equal((await bulkSeen.json()).updated, 45);
assert.equal(receiptReadQueries - readsBeforeBulkSeen, 3,
  'read receipt batches stay within bounded D1 queries');
assert.equal(dbBatchCalls - batchesBeforeBulkSeen, 3,
  'write receipts in one D1 batch per bounded page chunk');

const passwordChange = await handleMessengerAuth(new Request('https://worker.invalid/messenger/password', {
  method: 'POST', headers: { Authorization: `Bearer ${sharedResult.sessionToken}`, 'Content-Type': 'application/json' },
  body: JSON.stringify({ password: 'new-password-123' })
}), env);
assert.equal(passwordChange.status, 200, 'allow a regular user to set an individual password');

console.log('Messenger auth checks passed: login, session, password, channel/admin controls, read receipts, and reaction permissions/toggle.');
