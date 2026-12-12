'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const {
  safeUserKey,
  extractChannel,
  hashLegacyPassword,
  hashPassword,
  verifyCredential,
  createMessengerUid,
  registerMessengerAuthRoutes
} = require('./messenger-auth');

function makeDb(initial = {}) {
  const values = structuredClone(initial);
  const writes = [];
  return {
    values,
    writes,
    ref(path) {
      return {
        async once() {
          const value = path.split('/').reduce((current, key) => current && current[key], values);
          return { val: () => value ?? null, exists: () => value !== undefined && value !== null };
        },
        async set(value) {
          writes.push({ path, value });
          const parts = path.split('/');
          let node = values;
          for (const part of parts.slice(0, -1)) node = node[part] ||= {};
          node[parts[parts.length - 1]] = value;
        }
      };
    }
  };
}

function makeApp(config) {
  const routes = new Map();
  registerMessengerAuthRoutes({ post: (path, handler) => routes.set(path, handler) }, config);
  return routes;
}

function makeResponse() {
  return {
    statusCode: 200,
    headers: {},
    body: null,
    setHeader(name, value) { this.headers[name] = value; },
    status(code) { this.statusCode = code; return this; },
    json(body) { this.body = body; return this; }
  };
}

async function call(handler, body = {}, extra = {}) {
  const res = makeResponse();
  await handler({
    body,
    ip: extra.ip || '203.0.113.10',
    socket: { remoteAddress: extra.ip || '203.0.113.10' },
    headers: extra.headers || {},
    get(name) {
      return this.headers[name.toLowerCase()] || this.headers[name] || '';
    }
  }, res);
  return res;
}

test('normalizes usernames and maps all supported channel forms', () => {
  assert.equal(safeUserKey('  Alice.Smith  '), 'alice_smith');
  assert.equal(extractChannel(''), 'general');
  assert.equal(extractChannel('ch-042'), '042');
  assert.equal(extractChannel('P-123'), 'p-123');
  assert.equal(extractChannel('not-a-channel'), 'general');
  assert.match(createMessengerUid('alice'), /^msg_[a-f0-9]{64}$/);
});

test('verifies legacy and scrypt password credentials', async () => {
  const salt = 'legacy-salt';
  const legacy = { salt, passwordHash: hashLegacyPassword('old-pass', salt) };
  assert.deepEqual(await verifyCredential('old-pass', legacy), { configured: true, valid: true, legacy: true });
  assert.equal((await verifyCredential('wrong', legacy)).valid, false);

  const newSalt = crypto.randomBytes(16).toString('hex');
  const modern = { salt: newSalt, passwordHash: await hashPassword('new-pass-123', newSalt), hashVersion: 2 };
  assert.deepEqual(await verifyCredential('new-pass-123', modern), { configured: true, valid: true, legacy: false });
  assert.equal((await verifyCredential('wrong', modern)).valid, false);
});

test('common password signs in to the requested channel and issues scoped claims', async () => {
  const db = makeDb({ secretCode: 'shared-secret', secretCode2: 'admin-secret', users: {} });
  let issued;
  const auth = { async createCustomToken(uid, claims) { issued = { uid, claims }; return 'custom-token'; } };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/login'), {
    username: 'Alice',
    password: 'shared-secret',
    robo_id: 'ch-042',
    deviceUserId: 'device_123'
  });

  assert.equal(response.statusCode, 200);
  assert.equal(response.body.customToken, 'custom-token');
  assert.equal(response.body.channel, '042');
  assert.equal(issued.claims.channel, '042');
  assert.equal(issued.claims.userKey, 'alice');
  assert.equal(issued.claims.admin, false);
  assert.equal(issued.claims.deviceUserId, 'device_123');
  assert.equal(db.writes.length, 1);
  assert.equal(db.writes[0].path, 'users/alice/messengerUid');
});

test('does not accept the shared password in another form field', async () => {
  const db = makeDb({ secretCode: 'shared-secret', secretCode2: 'admin-secret', users: {} });
  const auth = { async createCustomToken() { return 'unused'; } };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/login'), {
    username: 'Alice',
    password: 'wrong',
    robo_id: 'shared-secret',
    neuralink_no: 'shared-secret',
    teleportation_id: 'shared-secret'
  });
  assert.equal(response.statusCode, 401);
});

test('individual password overrides the common password', async () => {
  const salt = 'user-salt';
  const db = makeDb({
    secretCode: 'shared-secret',
    secretCode2: 'admin-secret',
    users: { alice: { loginCredential: { salt, passwordHash: hashLegacyPassword('personal-pass', salt) } } }
  });
  const auth = { async createCustomToken() { return 'token'; } };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });

  const common = await call(routes.get('/messenger/login'), { username: 'Alice', password: 'shared-secret' });
  assert.equal(common.statusCode, 401);

  const personal = await call(routes.get('/messenger/login'), { username: 'Alice', password: 'personal-pass' });
  assert.equal(personal.statusCode, 200);
  assert.equal(db.writes.filter(write => write.path.endsWith('/loginCredential')).length, 1);
  assert.equal(db.writes.find(write => write.path.endsWith('/loginCredential')).value.hashVersion, 2);
});

test('admin password issues an admin token for the admin channel', async () => {
  const db = makeDb({ secretCode: 'shared-secret', secretCode2: 'admin-secret', users: {} });
  let claims;
  const auth = { async createCustomToken(uid, value) { claims = value; return 'admin-token'; } };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/login'), { username: 'Operator', password: 'admin-secret', robo_id: 'ch-042' });
  assert.equal(response.statusCode, 200);
  assert.equal(response.body.channel, 'admin');
  assert.equal(claims.admin, true);
  assert.equal(claims.channel, 'admin');
});

test('password change requires a messenger token and stores a scrypt hash', async () => {
  const db = makeDb({ users: { alice: {} } });
  const auth = {
    async verifyIdToken(token) {
      assert.equal(token, 'valid-id-token');
      return { messenger: true, admin: false, userKey: 'alice' };
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/password'), { password: 'strong-pass-123' }, {
    headers: { authorization: 'Bearer valid-id-token' }
  });
  assert.equal(response.statusCode, 200);
  assert.equal(db.values.users.alice.loginCredential.hashVersion, 2);
  assert.equal((await verifyCredential('strong-pass-123', db.values.users.alice.loginCredential)).valid, true);
});

test('login endpoint rate-limits repeated attempts for one username and IP', async () => {
  const db = makeDb({ secretCode: 'right', secretCode2: '', users: {} });
  const auth = { async createCustomToken() { return 'token'; } };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  let last;
  for (let i = 0; i < 13; i++) {
    last = await call(routes.get('/messenger/login'), { username: 'Alice', password: 'wrong' });
  }
  assert.equal(last.statusCode, 429);
});
