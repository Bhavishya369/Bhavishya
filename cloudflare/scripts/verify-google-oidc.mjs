import assert from 'node:assert/strict';
import { createSign, generateKeyPairSync, webcrypto } from 'node:crypto';
import { handleCallingApi } from '../src/calling-api.js';
import { verifyGoogleIdToken } from '../src/google-oidc.js';
import worker from '../src/index.js';

if (!globalThis.crypto) globalThis.crypto = webcrypto;

const clientId = 'calling-client.apps.googleusercontent.com';
const nonce = 'a'.repeat(43);
const now = Math.floor(Date.now() / 1000);
const { privateKey, publicKey } = generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'google-test-key', alg: 'RS256', use: 'sig' };
const fetchKeys = async () => new Response(JSON.stringify({ keys: [jwk] }), { status: 200 });

function signedToken(overrides = {}) {
  const header = Buffer.from(JSON.stringify({ alg: 'RS256', kid: jwk.kid, typ: 'JWT' })).toString('base64url');
  const payload = Buffer.from(JSON.stringify({
    iss: 'https://accounts.google.com',
    aud: clientId,
    sub: '109876543210987654321',
    nonce,
    email: 'person@example.com',
    email_verified: true,
    name: 'Calling User',
    exp: now + 300,
    iat: now,
    ...overrides
  })).toString('base64url');
  const data = `${header}.${payload}`;
  const signature = createSign('RSA-SHA256').update(data).sign(privateKey).toString('base64url');
  return `${data}.${signature}`;
}

function makeDb(legacyIdentity = null) {
  const nonces = new Map();
  const identities = new Map();
  const sessions = [];
  return {
    nonces,
    identities,
    sessions,
    prepare(sql) {
      return {
        bind(...values) {
          return {
            async first() {
              if (sql.includes('INSERT INTO auth_login_limits')) return { attempt_count: 1 };
              if (sql.includes('SELECT firebase_uid FROM firebase_auth_identities')) return legacyIdentity;
              if (sql.includes('SELECT calling_uid FROM calling_google_identities')) {
                return identities.has(values[0]) ? { calling_uid: identities.get(values[0]) } : null;
              }
              return null;
            },
            async run() {
              if (sql.startsWith('INSERT INTO google_auth_nonces')) {
                nonces.set(values[0], Number(values[2]));
                return { meta: { changes: 1 } };
              }
              if (sql.startsWith('DELETE FROM google_auth_nonces WHERE nonce_sha256')) {
                const expiry = nonces.get(values[0]);
                const deleted = expiry && expiry > values[1] ? 1 : 0;
                if (deleted) nonces.delete(values[0]);
                return { meta: { changes: deleted } };
              }
              if (sql.startsWith('INSERT INTO calling_google_identities')) {
                if (!identities.has(values[0])) identities.set(values[0], values[1]);
                return { meta: { changes: 1 } };
              }
              if (sql.startsWith('INSERT INTO worker_sessions')) {
                sessions.push(values);
                return { meta: { changes: 1 } };
              }
              return { meta: { changes: 0 } };
            }
          };
        }
      };
    }
  };
}

async function post(path, body, env) {
  return handleCallingApi(new Request(`https://worker.invalid${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'CF-Connecting-IP': '192.0.2.10' },
    body: JSON.stringify(body)
  }), env);
}

const verified = await verifyGoogleIdToken(signedToken(), nonce, clientId, fetchKeys);
assert.equal(verified?.sub, '109876543210987654321', 'accept a valid Google OIDC token');
assert.equal(await verifyGoogleIdToken(signedToken({ aud: 'another-client' }), nonce, clientId, fetchKeys), null,
  'reject an ID token issued to a different OAuth client');
assert.equal(await verifyGoogleIdToken(signedToken({ nonce: 'wrong-nonce' }), nonce, clientId, fetchKeys), null,
  'reject a nonce mismatch');
assert.equal(await verifyGoogleIdToken(signedToken({ email_verified: false }), nonce, clientId, fetchKeys), null,
  'reject unverified Google email addresses');
assert.equal(await verifyGoogleIdToken(signedToken({ exp: now - 1 }), nonce, clientId, fetchKeys), null,
  'reject expired Google ID tokens');

const db = makeDb({ firebase_uid: 'legacy-calling-uid' });
const env = {
  DB: db,
  GOOGLE_OAUTH_CLIENT_ID: clientId,
  GOOGLE_IDENTITY_MIGRATION_READY: 'true'
};
const nonceResponse = await post('/calling/auth/google/nonce', {}, env);
assert.equal(nonceResponse.status, 200, 'issue a one-time Google OIDC nonce');
const issuedNonce = (await nonceResponse.json()).nonce;
assert.match(issuedNonce, /^[A-Za-z0-9_-]{43}$/, 'return a cryptographically random nonce');

const loginResponse = await post('/calling/auth/google/signin', {
  credential: signedToken({ nonce: issuedNonce }),
  nonce: issuedNonce
}, env);
assert.equal(loginResponse.status, 200, 'exchange a verified Google ID token for a Worker session');
const login = await loginResponse.json();
assert.equal(login.user.uid, 'legacy-calling-uid', 'preserve the mapped legacy Calling identity');
assert.equal(typeof login.token, 'string', 'return a Worker-issued session token');
assert.equal(db.identities.get('109876543210987654321'), 'legacy-calling-uid', 'persist the Google subject mapping');

const replayResponse = await post('/calling/auth/google/signin', {
  credential: signedToken({ nonce: issuedNonce }),
  nonce: issuedNonce
}, env);
assert.equal(replayResponse.status, 401, 'reject replay of a consumed nonce');

const unlinkedDb = makeDb();
const unlinkedEnv = {
  DB: unlinkedDb,
  GOOGLE_OAUTH_CLIENT_ID: clientId,
  GOOGLE_IDENTITY_MIGRATION_READY: 'true',
  GOOGLE_NEW_CALLING_ACCOUNTS_ENABLED: 'false'
};
const unlinkedNonce = (await (await post('/calling/auth/google/nonce', {}, unlinkedEnv)).json()).nonce;
const unlinkedResponse = await post('/calling/auth/google/signin', {
  credential: signedToken({ nonce: unlinkedNonce }),
  nonce: unlinkedNonce
}, unlinkedEnv);
assert.equal(unlinkedResponse.status, 403, 'do not silently create a replacement Calling account for an unmapped Google identity');
assert.equal(unlinkedDb.identities.size, 0, 'leave unknown Google identities unmapped when new account creation is disabled');
assert.equal(unlinkedDb.sessions.length, 0, 'do not issue a session to an unmapped identity');

const newAccountDb = makeDb();
const newAccountEnv = {
  DB: newAccountDb,
  GOOGLE_OAUTH_CLIENT_ID: clientId,
  GOOGLE_IDENTITY_MIGRATION_READY: 'true',
  GOOGLE_NEW_CALLING_ACCOUNTS_ENABLED: 'true'
};
const newAccountNonce = (await (await post('/calling/auth/google/nonce', {}, newAccountEnv)).json()).nonce;
const newAccountResponse = await post('/calling/auth/google/signin', {
  credential: signedToken({ nonce: newAccountNonce }),
  nonce: newAccountNonce
}, newAccountEnv);
assert.equal(newAccountResponse.status, 200, 'allow new Calling account creation only when explicitly enabled');
assert.match((await newAccountResponse.json()).user.uid, /^google_[0-9a-f]{40}$/);

const closedApi = await worker.fetch(new Request('https://worker.invalid/calling/auth/google/config', {
  headers: { Origin: 'https://bhavishya369.github.io' }
}), { MIGRATION_API_ENABLED: 'false' });
assert.equal(closedApi.status, 503, 'keep all application routes fail-closed by default');

const unreadyGoogle = await worker.fetch(new Request('https://worker.invalid/calling/auth/google/config', {
  headers: { Origin: 'https://bhavishya369.github.io' }
}), {
  MIGRATION_API_ENABLED: 'true',
  GOOGLE_OAUTH_CLIENT_ID: clientId,
  GOOGLE_IDENTITY_MIGRATION_READY: 'false'
});
assert.equal(unreadyGoogle.status, 503, 'keep Google sign-in disabled until identity setup is explicitly ready');

console.log('Google OIDC checks passed: token verification, nonce replay protection, legacy identity preservation, fail-closed unmapped identities, and opt-in new Calling accounts.');
