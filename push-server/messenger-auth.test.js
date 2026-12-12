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
  registerMessengerAuthRoutes,
  migrateLegacyMessengerSecrets,
  migrateLegacyChatChannels
} = require('./messenger-auth');

function makeDb(initial = {}) {
  const values = structuredClone(initial);
  const writes = [];
  const readPath = path => path ? path.split('/').reduce((current, key) => current && current[key], values) : values;
  const makeSnapshot = value => ({
    val: () => value ?? null,
    exists: () => value !== undefined && value !== null,
    forEach(callback) {
      Object.entries(value || {}).forEach(([key, childValue]) => callback({ key, val: () => childValue }));
    }
  });
  return {
    values,
    writes,
    ref(path = '') {
      const queryOptions = {};
      const ref = {
        async once() {
          let value = readPath(path);
          if (queryOptions.orderByChild && queryOptions.hasEqualTo) {
            const entries = Object.entries(value || {}).filter(([, childValue]) =>
              ((childValue && childValue[queryOptions.orderByChild]) ?? null) === queryOptions.equalTo
            ).slice(0, queryOptions.limitToFirst || Infinity);
            value = Object.fromEntries(entries);
          }
          return makeSnapshot(value);
        },
        orderByChild(child) { queryOptions.orderByChild = child; return ref; },
        equalTo(value) { queryOptions.equalTo = value; queryOptions.hasEqualTo = true; return ref; },
        limitToFirst(limit) { queryOptions.limitToFirst = limit; return ref; },
        async set(value) {
          writes.push({ path, value });
          const parts = path.split('/');
          let node = values;
          for (const part of parts.slice(0, -1)) node = node[part] ||= {};
          if (value === null) delete node[parts[parts.length - 1]];
          else node[parts[parts.length - 1]] = value;
        },
        async remove() {
          writes.push({ path, value: null });
          const parts = path.split('/');
          let node = values;
          for (const part of parts.slice(0, -1)) node = node && node[part];
          if (node) delete node[parts[parts.length - 1]];
        },
        async update(updates) {
          writes.push({ path, value: updates });
          for (const [relativePath, value] of Object.entries(updates)) {
            const fullPath = [path, relativePath].filter(Boolean).join('/');
            const parts = fullPath.split('/');
            let node = values;
            for (const part of parts.slice(0, -1)) node = node[part] ||= {};
            if (value === null) delete node[parts[parts.length - 1]];
            else node[parts[parts.length - 1]] = value;
          }
        },
        transaction: async function (updater) {
          const parts = path.split('/');
          let node = values;
          for (const part of parts.slice(0, -1)) node = node[part] ||= {};
          const key = parts[parts.length - 1];
          const current = node[key] ?? null;
          const next = updater(current);
          if (next === undefined) return { committed: false, snapshot: { val: () => current } };
          writes.push({ path, value: next });
          if (next === null) delete node[key];
          else node[key] = next;
          return { committed: true, snapshot: { val: () => next } };
        }
      };
      return ref;
    }
  };
}

function makeApp(config) {
  const routes = new Map();
  registerMessengerAuthRoutes({ post: (path, handler) => routes.set(path, handler), get: (path, handler) => routes.set('GET ' + path, handler) }, config);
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

test('migrates legacy messenger secrets to server-only storage', async () => {
  const db = makeDb({ secretCode: 'shared-secret', secretCode2: 'admin-secret' });
  const result = await migrateLegacyMessengerSecrets(db);
  assert.equal(result.migrated, true);
  assert.equal(db.values.messengerSecrets.sharedPassword, 'shared-secret');
  assert.equal(db.values.messengerSecrets.adminPassword, 'admin-secret');
  assert.equal(db.values.secretCode, undefined);
  assert.equal(db.values.secretCode2, undefined);
  assert.equal(db.values._private.messengerSecretsMigrationV1, true);
  assert.equal((await migrateLegacyMessengerSecrets(db)).migrated, false);
});

test('migrates legacy messages without a channel into General in bounded batches', async () => {
  const db = makeDb({
    chat: {
      old1: { text: 'legacy one' },
      old2: { text: 'legacy two', channel: '' },
      channel42: { text: 'private channel', channel: '042' }
    }
  });
  const result = await migrateLegacyChatChannels(db, 1);
  assert.equal(result.migrated, true);
  assert.equal(result.messages, 2);
  assert.equal(db.values.chat.old1.channel, 'general');
  assert.equal(db.values.chat.old2.channel, 'general');
  assert.equal(db.values.chat.channel42.channel, '042');
  assert.equal(db.values._private.chatChannelMigrationV1, true);
  assert.equal((await migrateLegacyChatChannels(db)).migrated, false);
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
  assert.equal(db.writes.length, 2);
  assert.ok(db.writes.some(write => write.path === 'messengerCredentials/alice/messengerUid'));
  assert.ok(db.writes.some(write => write.path === '_private/chatChannelMigrationV1'));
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
  assert.equal(db.values.messengerCredentials.alice.loginCredential.hashVersion, 2);
  assert.equal(db.values.users.alice.loginCredential, undefined);
});

test('admin login uses a separate Firebase identity and migrates public credentials', async () => {
  const legacySalt = 'legacy-account-salt';
  const db = makeDb({
    secretCode: 'shared-secret',
    secretCode2: 'admin-secret',
    users: {
      alice: {
        username: 'Alice',
        loginCredential: {
          salt: legacySalt,
          passwordHash: hashLegacyPassword('personal-pass', legacySalt)
        },
        messengerUid: 'msg_alice_legacy'
      }
    },
    loginAttempts: { old: { username: 'Alice', password: 'old-plaintext' } }
  });
  let issuedUid = '';
  const auth = { async createCustomToken(uid) { issuedUid = uid; return 'admin-token'; } };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/login'), { username: 'Alice', password: 'admin-secret' });
  assert.equal(response.statusCode, 200);
  assert.equal(issuedUid, 'messenger_admin');
  assert.equal(db.values._private.messengerCredentialsMigrationV1, true);
  assert.equal(db.values.messengerCredentials.alice.messengerUid, 'msg_alice_legacy');
  assert.equal(db.values.messengerCredentials.alice.loginCredential.passwordHash,
    hashLegacyPassword('personal-pass', legacySalt));
  assert.equal(db.values.users.alice.loginCredential, undefined);
  assert.equal(db.values.users.alice.messengerUid, undefined);
  assert.equal(db.values.loginAttempts, undefined);
});

test('username rename preserves the password and redirects old username logins', async () => {
  const salt = 'rename-salt';
  const originalUid = 'msg_existing_account';
  const db = makeDb({
    secretCode: 'shared-secret',
    secretCode2: 'admin-secret',
    users: {
      alice: {
        username: 'Alice',
        settings: { theme: 'dark' }
      }
    },
    messengerCredentials: {
      alice: {
        messengerUid: originalUid,
        loginCredential: { salt, passwordHash: hashLegacyPassword('personal-pass', salt) }
      }
    }
  });
  let latestClaims;
  const auth = {
    async verifyIdToken(token) {
      assert.equal(token, 'old-id-token');
      return {
        uid: originalUid,
        messenger: true,
        userKey: 'alice',
        username: 'Alice',
        channel: '042',
        admin: false,
        deviceUserId: 'device_123'
      };
    },
    async createCustomToken(uid, claims) {
      assert.equal(uid, originalUid);
      latestClaims = claims;
      return 'renamed-token';
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const renamed = await call(routes.get('/messenger/rename'), { username: 'Alice New' }, {
    headers: { authorization: 'Bearer old-id-token' }
  });
  assert.equal(renamed.statusCode, 200);
  assert.equal(renamed.body.username, 'Alice New');
  assert.equal(latestClaims.userKey, 'alice_new');
  assert.equal(db.values.users.alice.renamedTo, 'Alice New');
  assert.equal(db.values.messengerCredentials.alice_new.messengerUid, originalUid);
  assert.equal(db.values.messengerCredentials.alice_new.loginCredential.salt, salt);
  assert.equal(db.values.messengerCredentials.alice, undefined);
  assert.equal(db.values.users.alice_new.settings.theme, 'dark');

  const login = await call(routes.get('/messenger/login'), { username: 'Alice', password: 'personal-pass' });
  assert.equal(login.statusCode, 200);
  assert.equal(login.body.username, 'Alice New');
  assert.equal(latestClaims.userKey, 'alice_new');
  assert.equal(latestClaims.username, 'Alice New');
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

test('authenticated users can switch channels but cannot enter the admin channel', async () => {
  const db = makeDb({ users: { alice: { username: 'Alice' } } });
  let issued;
  const auth = {
    async verifyIdToken(token) {
      assert.equal(token, 'user-id-token');
      return {
        uid: 'msg_alice',
        messenger: true,
        admin: false,
        userKey: 'alice',
        username: 'Alice',
        channel: 'general',
        deviceUserId: 'device_123'
      };
    },
    async createCustomToken(uid, claims) {
      issued = { uid, claims };
      return 'channel-token';
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const switched = await call(routes.get('/messenger/switch-channel'), { channel: 'ch-042' }, {
    headers: { authorization: 'Bearer user-id-token' }
  });
  assert.equal(switched.statusCode, 200);
  assert.equal(switched.body.channel, '042');
  assert.equal(issued.uid, 'msg_alice');
  assert.equal(issued.claims.channel, '042');
  assert.equal(issued.claims.userKey, 'alice');
  assert.equal(issued.claims.admin, false);
  assert.equal(issued.claims.deviceUserId, 'device_123');

  const adminDenied = await call(routes.get('/messenger/switch-channel'), { channel: 'admin' }, {
    headers: { authorization: 'Bearer user-id-token' }
  });
  assert.equal(adminDenied.statusCode, 403);
});

test('authenticated users can switch to private channels with normalized IDs', async () => {
  const db = makeDb({ users: { alice: { username: 'Alice' } } });
  let claims;
  const auth = {
    async verifyIdToken() {
      return { uid: 'msg_alice', messenger: true, admin: false, userKey: 'alice', username: 'Alice', channel: 'general', deviceUserId: 'device_123' };
    },
    async createCustomToken(uid, value) { claims = value; return 'private-channel-token'; }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/switch-channel'), { channel: 'P-123' }, {
    headers: { authorization: 'Bearer token' }
  });
  assert.equal(response.statusCode, 200);
  assert.equal(response.body.channel, 'p-123');
  assert.equal(claims.channel, 'p-123');
});

test('admin can switch the viewed username without changing the admin identity', async () => {
  const db = makeDb({ users: { bob: { username: 'Bob' } } });
  let issued;
  const auth = {
    async verifyIdToken(token) {
      assert.equal(token, 'admin-id-token');
      return {
        uid: 'messenger_admin',
        messenger: true,
        admin: true,
        userKey: 'alice',
        username: 'Alice',
        channel: 'admin',
        deviceUserId: 'device_alice'
      };
    },
    async createCustomToken(uid, claims) {
      issued = { uid, claims };
      return 'switched-admin-token';
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/admin/switch-user'), {
    username: 'Bob',
    deviceUserId: 'device_bob'
  }, { headers: { authorization: 'Bearer admin-id-token' } });

  assert.equal(response.statusCode, 200);
  assert.equal(response.body.customToken, 'switched-admin-token');
  assert.equal(response.body.username, 'Bob');
  assert.equal(issued.uid, 'messenger_admin');
  assert.equal(issued.claims.userKey, 'bob');
  assert.equal(issued.claims.username, 'Bob');
  assert.equal(issued.claims.admin, true);
  assert.equal(issued.claims.channel, 'admin');
  assert.equal(issued.claims.deviceUserId, 'device_bob');
});

test('non-admin cannot use admin user switching', async () => {
  const db = makeDb({ users: { bob: { username: 'Bob' } } });
  const auth = {
    async verifyIdToken() {
      return { uid: 'msg_alice', messenger: true, admin: false, userKey: 'alice' };
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/admin/switch-user'), {
    username: 'Bob',
    deviceUserId: 'device_bob'
  }, { headers: { authorization: 'Bearer user-id-token' } });
  assert.equal(response.statusCode, 403);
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
  assert.equal(db.values.messengerCredentials.alice.loginCredential.hashVersion, 2);
  assert.equal((await verifyCredential('strong-pass-123', db.values.messengerCredentials.alice.loginCredential)).valid, true);
});

test('shared Better UI endpoint returns only public names and Better UI preferences', async () => {
  const db = makeDb({
    users: {
      alice: {
        username: 'Alice',
        loginCredential: { salt: 'secret-salt', passwordHash: 'private-hash' },
        fcmToken: 'private-fcm-token',
        devices: { phone: { playerId: 'private-player-id' } },
        settings: { betterUi: { enabled: true, accent: 'blue' }, theme: 'dark' }
      },
      bob: { username: 'Bob', settings: { theme: 'light' } }
    }
  });
  const auth = {
    async verifyIdToken(token) {
      assert.equal(token, 'settings-id-token');
      return { messenger: true, userKey: 'alice' };
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('GET /messenger/public-settings'), {}, {
    headers: { authorization: 'Bearer settings-id-token' }
  });
  assert.equal(response.statusCode, 200);
  assert.deepEqual(response.body.users.alice, { username: 'Alice', betterUi: { enabled: true, accent: 'blue' } });
  assert.deepEqual(response.body.users.bob, { username: 'Bob', betterUi: null });
  assert.equal(JSON.stringify(response.body).includes('private-hash'), false);
  assert.equal(JSON.stringify(response.body).includes('private-fcm-token'), false);
});

test('read receipts are written only for messages in the signed-in channel', async () => {
  const db = makeDb({ chat: { m1: { channel: 'general' }, m2: { channel: '042' } } });
  const auth = {
    async verifyIdToken(token) {
      assert.equal(token, 'seen-id-token');
      return { messenger: true, userKey: 'alice', username: 'Alice', channel: 'general', admin: false };
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth, firebaseTimestamp: 12345 });
  const response = await call(routes.get('/messenger/messages/seen'), { messageKeys: ['m1', 'm2'] }, {
    headers: { authorization: 'Bearer seen-id-token' }
  });
  assert.equal(response.statusCode, 200);
  assert.equal(response.body.updated, 1);
  assert.deepEqual(db.values.chat.m1.seenBy.alice, { name: 'Alice', seenAt: 12345 });
  assert.equal(db.values.chat.m2.seenBy, undefined);
});

test('reaction endpoint rejects messages from another channel', async () => {
  const db = makeDb({ chat: { m1: { channel: '042' } } });
  const auth = {
    async verifyIdToken() {
      return { messenger: true, userKey: 'alice', username: 'Alice', channel: 'general', deviceUserId: 'device_1' };
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const response = await call(routes.get('/messenger/reactions'), {
    messageKey: 'm1', emoji: '👍', action: 'toggle'
  }, { headers: { authorization: 'Bearer token' } });
  assert.equal(response.statusCode, 403);
  assert.equal(db.values.reactions, undefined);
});

test('reaction endpoint toggles only the signed-in user reaction', async () => {
  const db = makeDb({ chat: { m1: { channel: 'general' } } });
  const auth = {
    async verifyIdToken() {
      return { messenger: true, userKey: 'alice', username: 'Alice', channel: 'general', deviceUserId: 'device_1' };
    }
  };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  const options = { headers: { authorization: 'Bearer token' } };
  const first = await call(routes.get('/messenger/reactions'), { messageKey: 'm1', emoji: '👍', action: 'toggle' }, options);
  assert.equal(first.statusCode, 200);
  assert.deepEqual(db.values.reactions.m1['👍'], ['Alice:device_1']);
  const second = await call(routes.get('/messenger/reactions'), { messageKey: 'm1', emoji: '👍', action: 'toggle' }, options);
  assert.equal(second.statusCode, 200);
  assert.equal(db.values.reactions.m1, undefined);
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

test('login endpoint rate-limits attempts across different usernames from one IP', async () => {
  const db = makeDb({ secretCode: 'right', secretCode2: '', users: {} });
  const auth = { async createCustomToken() { return 'token'; } };
  const routes = makeApp({ firebaseDb: db, firebaseAuth: auth });
  let last;
  for (let i = 0; i < 61; i++) {
    last = await call(routes.get('/messenger/login'), {
      username: `Guess${i}`,
      password: 'wrong'
    });
  }
  assert.equal(last.statusCode, 429);
});
