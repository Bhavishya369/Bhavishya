import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { handleNotificationApi } from '../src/notification-api.js';

const userToken = `user-session-${'x'.repeat(48)}`;
const adminToken = `admin-session-${'y'.repeat(48)}`;
const visitorToken = `visitor-session-${'z'.repeat(48)}`;
const sessionHash = token => createHash('sha256').update(token).digest('hex');
const sessionTokens = new Map([
  [sessionHash(userToken), {
    identity_type: 'messenger',
    identity_key: 'alice',
    claims_json: JSON.stringify({ messenger: true, userKey: 'alice', username: 'Alice', channel: 'general' }),
    expires_at: Math.floor(Date.now() / 1000) + 3600,
    last_seen_at: Math.floor(Date.now() / 1000)
  }],
  [sessionHash(visitorToken), {
    identity_type: 'messenger',
    identity_key: 'visitor',
    claims_json: JSON.stringify({ messenger: true, userKey: 'visitor', username: 'Visitor', channel: 'general' }),
    expires_at: Math.floor(Date.now() / 1000) + 3600,
    last_seen_at: Math.floor(Date.now() / 1000)
  }],
  [sessionHash(adminToken), {
    identity_type: 'messenger',
    identity_key: 'admin',
    claims_json: JSON.stringify({ messenger: true, userKey: 'admin', username: 'Admin', channel: 'admin', admin: true }),
    expires_at: Math.floor(Date.now() / 1000) + 3600,
    last_seen_at: Math.floor(Date.now() / 1000)
  }]
]);
const users = new Map([
  ['alice', { user_key: 'alice', username: 'Alice', profile_json: JSON.stringify({ channel: 'general' }), notification_json: '{}' }],
  ['bob', {
    user_key: 'bob',
    username: 'Shared Display Name',
    profile_json: JSON.stringify({ channel: 'general' }),
    notification_json: JSON.stringify({
      devices: { legacy: { playerId: '66666666-7777-4888-8999-aaaaaaaaaaaa', enabled: true } },
      oneSignalPlayerIds: ['bbbbbbbb-cccc-4ddd-8eee-ffffffffffff']
    })
  }],
  ['guest', { user_key: 'guest', username: 'Guest', profile_json: JSON.stringify({ channel: 'general' }), notification_json: '{}' }],
  ['bob_2', {
    user_key: 'bob_2',
    username: 'Shared Display Name',
    profile_json: JSON.stringify({ channel: 'private-channel' }),
    notification_json: '{}'
  }],
  ['privateuser', { user_key: 'privateuser', username: 'PrivateUser', profile_json: JSON.stringify({ channel: 'p-123' }), notification_json: '{}' }]
]);
const sent = [];
const deviceWrites = [];
globalThis.fetch = async (url, init) => {
  sent.push({ url: String(url), init });
  return Response.json({ id: 'onesignal-message-id', recipients: 1 });
};

const db = {
  prepare(sql) {
    return {
      bind(...values) {
        return {
          async first() {
            if (sql.includes('FROM worker_sessions')) return sessionTokens.get(values[0]) || null;
            if (sql.includes('INSERT INTO auth_login_limits')) return { attempt_count: 1 };
            if (sql.includes('FROM app_users WHERE user_key=')) return users.get(values[0]) || null;
            if (sql.includes('SELECT enabled FROM channel_whitelist_settings')) return { enabled: 1 };
            if (sql.includes('SELECT 1 AS allowed FROM channel_whitelist_members')) {
              return ['alice', 'shared display name'].includes(values[1]) ? { allowed: 1 } : null;
            }
            return null;
          },
          async all() {
            if (sql.includes('FROM user_devices')) {
              return { results: [{ token: '11111111-2222-4333-8444-555555555555' }] };
            }
            return { results: [] };
          },
          async run() {
            if (sql.includes('INSERT INTO user_devices')) deviceWrites.push(values);
            return { meta: { changes: 1 } };
          }
        };
      }
    };
  }
};

const env = {
  DB: db,
  ONESIGNAL_APP_ID: '453e37ab-e655-4aee-a716-1234072cf2a8',
  ONESIGNAL_REST_API_KEY: 'test-key-not-a-real-secret'
};

async function call(path, { token = userToken, method = 'POST', body = {} } = {}) {
  return handleNotificationApi(new Request(`https://worker.invalid${path}`, {
    method,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json', 'CF-Connecting-IP': '192.0.2.31' },
    body: method === 'GET' ? undefined : JSON.stringify(body)
  }), env);
}

const invalidPlayer = await call('/save-onesignal-id', { body: { playerId: 'not-an-id' } });
assert.equal(invalidPlayer.status, 400, 'reject malformed OneSignal device IDs');

const saved = await call('/save-onesignal-id', {
  body: { playerId: 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee', label: 'Browser' }
});
assert.equal(saved.status, 200, 'save a valid OneSignal device for the current Messenger identity');
assert.equal(deviceWrites.length, 1);
assert.equal(deviceWrites[0][0], 'alice');

const crossChannel = await call('/summon-user', { body: { username: 'PrivateUser', reason: 'hello' } });
assert.equal(crossChannel.status, 403, 'prevent cross-channel user summons');
assert.equal(sent.length, 0, 'do not call OneSignal for a forbidden target');

const crossAudienceMainToOpen = await call('/summon-user', { body: { username: 'Guest', reason: 'hello' } });
assert.equal(crossAudienceMainToOpen.status, 403, 'prevent whitelisted users from summoning open-audience users in the same parent channel');
assert.equal(sent.length, 0, 'do not send cross-audience notifications');

const crossAudienceOpenToMain = await call('/summon-user', {
  token: visitorToken,
  body: { username: 'Bob', reason: 'hello' }
});
assert.equal(crossAudienceOpenToMain.status, 403, 'prevent open-audience users from summoning whitelisted users in the same parent channel');
assert.equal(sent.length, 0, 'do not send notifications across audience boundaries in either direction');

const sameChannel = await call('/summon-user', { body: { username: 'Bob', reason: 'come online' } });
assert.equal(sameChannel.status, 200, `send a same-channel summon: ${await sameChannel.clone().text()}`);
assert.equal(sent.length, 1);
assert.equal(sent[0].url, 'https://onesignal.com/api/v1/notifications', 'preserve the existing OneSignal API contract');
assert.equal(sent[0].init.headers.Authorization, 'Basic test-key-not-a-real-secret', 'use the existing OneSignal authorization format');
const notificationBody = JSON.parse(sent[0].init.body);
assert.equal(notificationBody.app_id, env.ONESIGNAL_APP_ID);
assert.deepEqual(notificationBody.include_player_ids, [
  '11111111-2222-4333-8444-555555555555',
  '66666666-7777-4888-8999-aaaaaaaaaaaa',
  'bbbbbbbb-cccc-4ddd-8eee-ffffffffffff'
]);
assert.equal(notificationBody.data.fromUsername, 'Alice');

const adminCrossChannel = await call('/summon-user', {
  token: adminToken,
  body: { username: 'PrivateUser' }
});
assert.equal(adminCrossChannel.status, 200, 'allow an authenticated admin to summon across channels');

console.log('Notification checks passed: device registration, channel and audience authorization, admin override, and OneSignal delivery contract.');
