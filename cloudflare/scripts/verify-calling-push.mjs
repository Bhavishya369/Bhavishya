import assert from 'node:assert/strict';
import { sendIncomingCallPush } from '../src/calling-api.js';

const playerA = '11111111-2222-4333-8444-555555555555';
const playerB = 'aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee';
let deviceRows = [
  { device_json: JSON.stringify({ playerId: playerA, platform: 'android' }) },
  { device_json: JSON.stringify({ playerId: playerA, platform: 'android' }) },
  { device_json: JSON.stringify({ playerId: playerB, platform: 'android' }) },
  { device_json: JSON.stringify({ playerId: 'not-a-player-id', platform: 'android' }) },
  { device_json: '{invalid json' }
];
const requests = [];
const originalFetch = globalThis.fetch;
globalThis.fetch = async (url, init) => {
  requests.push({ url: String(url), init });
  return Response.json({ id: 'mock-notification', recipients: 2 });
};

const env = {
  DB: {
    prepare(sql) {
      assert.match(sql, /SELECT device_json FROM calling_devices WHERE uid=\?/);
      return {
        bind(uid) {
          assert.equal(uid, 'recipient-user');
          return { async all() { return { results: deviceRows }; } };
        }
      };
    }
  },
  ONESIGNAL_APP_ID: 'test-app-id',
  ONESIGNAL_REST_API_KEY: 'test-rest-key',
  CALLING_APP_URL: 'https://example.invalid/login.html'
};

try {
  const call = {
    callId: 'call_1234567890',
    callerName: 'Caller',
    recipientUid: 'recipient-user',
    type: 'video'
  };
  const result = await sendIncomingCallPush(env, call);
  assert.deepEqual(result, { sent: true, recipients: 2 });
  assert.equal(requests.length, 1);
  assert.equal(requests[0].url, 'https://onesignal.com/api/v1/notifications');
  assert.equal(requests[0].init.headers.Authorization, 'Basic test-rest-key');
  const payload = JSON.parse(requests[0].init.body);
  assert.equal(payload.app_id, 'test-app-id');
  assert.deepEqual(payload.include_player_ids, [playerA, playerB]);
  assert.equal(payload.headings.en, 'Caller is calling');
  assert.equal(payload.contents.en, 'Incoming video call');
  assert.deepEqual(payload.data, {
    callId: 'call_1234567890',
    callType: 'video',
    url: 'https://example.invalid/login.html'
  });
  assert.equal(payload.url, 'https://example.invalid/login.html');
  assert.equal(payload.priority, 10);
  assert.equal(payload.ttl, 45);

  deviceRows = [];
  const noDevices = await sendIncomingCallPush(env, call);
  assert.deepEqual(noDevices, { sent: false, reason: 'no_registered_devices' });
  assert.equal(requests.length, 1, 'do not contact OneSignal without registered devices');

  deviceRows = [{ device_json: JSON.stringify({ playerId: playerA, platform: 'android' }) }];
  const noConfig = await sendIncomingCallPush({
    ...env,
    ONESIGNAL_APP_ID: '',
    ONESIGNAL_REST_API_KEY: ''
  }, call);
  assert.deepEqual(noConfig, { sent: false, reason: 'push_not_configured' });
  assert.equal(requests.length, 1);
} finally {
  globalThis.fetch = originalFetch;
}

console.log('Incoming call push checks passed: Android player lookup, de-duplication, high priority payload, and safe missing-device/config handling.');
