import assert from 'node:assert/strict';
import { createHmac, scryptSync } from 'node:crypto';
import { handleCallingApi } from '../src/calling-api.js';
import worker from '../src/index.js';

const userId = 'Legacy_User';
const password = 'correct horse battery staple';
const salt = 'legacy-salt-from-calling';
const passwordHash = scryptSync(password, salt, 64, {
  N: 32768, r: 8, p: 1, maxmem: 64 * 1024 * 1024
}).toString('base64url');
const credential = {
  uid: 'call_existing_user_1234567890',
  user_id: userId,
  password_salt: salt,
  password_hash: passwordHash
};
const sessions = [];
const turnSecret = 'test-turn-shared-secret';
const turnUrls = 'turn:eu-central.turnix.io:3478?transport=udp,turns:eu-central.turnix.io:5349?transport=tcp';
const env = {
  TURN_SERVER_URL: turnUrls,
  TURN_SHARED_SECRET: turnSecret,
  DB: {
    prepare(sql) {
      return {
        bind(...values) {
          return {
            async first() {
              if (sql.includes('INSERT INTO auth_login_limits')) return { attempt_count: 1 };
              if (sql.includes('FROM calling_credentials')) return credential;
              if (sql.includes('FROM worker_sessions')) {
                const session = sessions.find(([tokenHash]) => tokenHash === values[0]);
                if (!session) return null;
                return {
                  identity_type: session[1],
                  identity_key: session[2],
                  claims_json: session[3],
                  last_seen_at: session[4]
                };
              }
              return null;
            },
            async run() {
              if (sql.includes('INSERT INTO worker_sessions')) sessions.push(values);
              return { meta: { changes: 1 } };
            }
          };
        }
      };
    }
  }
};

async function signIn(passwordValue) {
  return handleCallingApi(new Request('https://worker.invalid/calling/auth/username/signin', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': '192.0.2.11' },
    body: JSON.stringify({ userId: userId.toLowerCase(), password: passwordValue })
  }), env);
}

const success = await signIn(password);
assert.equal(success.status, 200, 'accept a legacy Calling password hash');
const result = await success.json();
assert.equal(result.uid, credential.uid, 'preserve the existing Calling UID');
assert.equal(result.userId, userId, 'return the stored display User ID');
assert.equal(typeof result.token, 'string', 'issue a Worker session');
assert.equal(sessions.length, 1, 'persist the issued session');
assert.equal(sessions[0][1], 'caller', 'use the identity type accepted by the D1 worker_sessions constraint');

const iceResponse = await handleCallingApi(new Request('https://worker.invalid/calling/ice', {
  headers: { Authorization: `Bearer ${result.token}` }
}), env);
assert.equal(iceResponse.status, 200, 'authenticate the TURN configuration request');
const ice = await iceResponse.json();
assert.equal(ice.turnConfigured, true, 'enable TURN when both URL and shared secret are configured');
const turnServer = ice.iceServers.find(server => server.username);
assert.ok(turnServer, 'include temporary TURN credentials');
assert.deepEqual(turnServer.urls, turnUrls.split(','));
assert.match(turnServer.username, new RegExp(`^\\d+:${credential.uid}$`));
assert.equal(turnServer.credential, createHmac('sha1', turnSecret).update(turnServer.username).digest('base64'));
assert.ok(!JSON.stringify(ice).includes(turnSecret), 'never return the shared secret');

const invalid = await signIn('incorrect password');
assert.equal(invalid.status, 401, 'reject an incorrect password');
assert.equal((await invalid.json()).error, 'User ID or password is incorrect.', 'avoid disclosing account existence');

const originalConsoleError = console.error;
console.error = () => {};
let failedCallingRequest;
try {
  failedCallingRequest = await worker.fetch(new Request('https://worker.invalid/calling/auth/username/signin', {
    method: 'POST',
    headers: {
      Origin: 'https://bhavishya369.github.io',
      'Content-Type': 'application/json',
      'CF-Connecting-IP': '192.0.2.12'
    },
    body: JSON.stringify({ userId: 'legacy_user', password })
  }), {
    MIGRATION_API_ENABLED: 'true',
    ALLOWED_ORIGINS: 'https://bhavishya369.github.io',
    DB: { prepare() { throw new Error('Simulated D1 failure.'); } }
  });
} finally {
  console.error = originalConsoleError;
}
assert.equal(failedCallingRequest.status, 503, 'return a service error when Calling backend work throws');
assert.equal(failedCallingRequest.headers.get('Access-Control-Allow-Origin'), 'https://bhavishya369.github.io',
  'preserve CORS headers on Calling backend failures');

console.log('Calling auth checks passed: legacy credentials, Worker sessions, TURN credentials, generic failures, and CORS on backend errors.');
