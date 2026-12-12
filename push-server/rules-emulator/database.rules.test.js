'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require('@firebase/rules-unit-testing');
const {
  ref,
  get,
  set,
  update,
  remove,
  query,
  orderByChild,
  equalTo
} = require('firebase/database');

let testEnv;

const aliceClaims = {
  messenger: true,
  userKey: 'alice',
  username: 'Alice',
  channel: 'general',
  admin: false,
  deviceUserId: 'device_alice'
};

const bobClaims = {
  messenger: true,
  userKey: 'bob',
  username: 'Bob',
  channel: '042',
  admin: false,
  deviceUserId: 'device_bob'
};

function aliceDb() {
  return testEnv.authenticatedContext('alice-auth', aliceClaims).database();
}

function bobDb() {
  return testEnv.authenticatedContext('bob-auth', bobClaims).database();
}

function adminDb() {
  return testEnv.authenticatedContext('admin-auth', {
    messenger: true,
    userKey: 'operator',
    username: 'Operator',
    channel: 'admin',
    admin: true,
    deviceUserId: 'device_admin'
  }).database();
}

test.before(async () => {
  const fs = require('node:fs');
  const path = require('node:path');
  const rules = fs.readFileSync(path.join(__dirname, '../../database.rules.json'), 'utf8');
  testEnv = await initializeTestEnvironment({
    projectId: 'demo-bhavishya',
    database: { rules }
  });
});

test.after(async () => {
  if (testEnv) await testEnv.cleanup();
});

test.beforeEach(async () => {
  await testEnv.clearDatabase();
  await testEnv.withSecurityRulesDisabled(async context => {
    await set(ref(context.database()), {
      users: {
        alice: {
          username: 'Alice',
          loginCredential: { salt: 'legacy-salt', passwordHash: 'legacy-hash' },
          messengerUid: 'legacy-uid',
          fcmToken: 'alice-fcm-token',
          settings: { theme: 'dark', profileImage: 'https://example.test/alice.png' },
          devices: { phone: { playerId: 'alice-device-token' } }
        },
        bob: {
          username: 'Bob',
          loginCredential: { salt: 'bob-salt', passwordHash: 'bob-hash' },
          messengerUid: 'bob-uid',
          settings: { theme: 'light', profileImage: 'https://example.test/bob.png' },
          devices: { phone: { playerId: 'bob-device-token' } }
        }
      },
      chat: {
        generalAlice: { channel: 'general', userId: 'device_alice', name: 'Alice', text: 'hello' },
        generalBob: { channel: 'general', userId: 'device_bob', name: 'Bob', text: 'hi' },
        channelBob: { channel: '042', userId: 'device_bob', name: 'Bob', text: 'private to 042' }
      },
      reactions: {
        generalAlice: { '👍': ['Alice'] },
        channelBob: { '🔥': ['Bob'] }
      },
      status: {
        aliceSession: { username: 'Alice', userId: 'device_alice', channel: 'general', online: true, isAdmin: false }
      },
      typing: {
        aliceGeneral: { username: 'Alice', userId: 'device_alice', channel: 'general', timestamp: 1 }
      },
      register: {
        alice: { session1: { username: 'Alice', startedAt: 1 } },
        bob: { session2: { username: 'Bob', startedAt: 2 } }
      },
      crazyMode: {
        users: {
          alice: { active: true },
          bob: { active: true }
        }
      },
      secretCode: 'legacy-shared-secret',
      secretCode2: 'legacy-admin-secret',
      loginAttempts: { attempt1: { password: 'legacy-plaintext' } },
      messengerCredentials: { alice: { loginCredential: { passwordHash: 'private-hash' } } },
      messengerSecrets: { sharedPassword: 'private-shared-secret', adminPassword: 'private-admin-secret' },
      _private: { migrationMarker: true },
      privateChannelMessages: { p123: { message1: { ciphertext: 'encrypted' } } },
      calling: { calls: { call1: { status: 'ringing' } } }
    });
  });
});

test('chat access is channel-scoped and message writes are identity-bound', async () => {
  const db = aliceDb();
  await assertSucceeds(get(query(ref(db, 'chat'), orderByChild('channel'), equalTo('general'))));
  await assertFails(get(query(ref(db, 'chat'), orderByChild('channel'), equalTo('042'))));
  await assertFails(get(ref(db, 'chat')));
  await assertSucceeds(get(ref(db, 'chat/generalAlice')));
  await assertFails(get(ref(db, 'chat/channelBob')));

  await assertSucceeds(set(ref(db, 'chat/newAlice'), {
    channel: 'general', userId: 'device_alice', name: 'Alice', text: 'new message'
  }));
  await assertFails(set(ref(db, 'chat/wrongChannel'), {
    channel: '042', userId: 'device_alice', name: 'Alice', text: 'wrong channel'
  }));
  await assertFails(set(ref(db, 'chat/wrongName'), {
    channel: 'general', userId: 'device_alice', name: 'Bob', text: 'spoofed name'
  }));

  await assertSucceeds(update(ref(db, 'chat/generalAlice'), { text: 'edited by author' }));
  await assertFails(update(ref(db, 'chat/generalBob'), { text: 'edited by another user' }));
  await assertFails(remove(ref(db, 'chat/generalBob')));
  await assertSucceeds(remove(ref(db, 'chat/generalAlice')));
  await assertFails(remove(ref(db, 'chat/channelBob')));

  await assertSucceeds(set(ref(db, 'chat/generalBob/seenBy/alice'), Date.now()));
  await assertFails(set(ref(db, 'chat/channelBob/seenBy/alice'), Date.now()));
});

test('profile access does not expose full user records or credentials', async () => {
  const db = aliceDb();
  await assertFails(get(ref(db, 'users')));
  await assertFails(get(ref(db, 'users/alice')));
  await assertSucceeds(get(ref(db, 'users/alice/settings/theme')));
  await assertFails(get(ref(db, 'users/bob/settings/theme')));
  await assertSucceeds(get(ref(db, 'users/bob/settings/profileImage')));
  await assertFails(get(ref(db, 'users/alice/loginCredential')));
  await assertFails(get(ref(db, 'users/alice/messengerUid')));
  await assertFails(get(ref(db, 'messengerCredentials/alice')));
  await assertFails(get(ref(db, 'messengerSecrets/sharedPassword')));
  await assertFails(get(ref(db, 'secretCode')));
  await assertFails(get(ref(db, 'secretCode2')));
  await assertFails(get(ref(db, 'loginAttempts')));
  await assertFails(get(ref(db, '_private')));
  await assertFails(get(ref(db, 'calling')));
  await assertFails(get(ref(db, 'privateChannelMessages')));

  await assertSucceeds(set(ref(db, 'users/alice/settings/theme'), 'light'));
  await assertFails(set(ref(db, 'users/bob/settings/theme'), 'dark'));
  await assertSucceeds(set(ref(db, 'users/alice/username'), 'Alice'));
  await assertFails(set(ref(db, 'users/alice/username'), 'Bob'));
  await assertSucceeds(set(ref(db, 'users/alice/channel'), 'general'));
  await assertFails(set(ref(db, 'users/alice/channel'), '042'));
  await assertSucceeds(set(ref(db, 'users/alice/devices/tablet'), { playerId: 'new-device-token' }));
  await assertFails(set(ref(db, 'users/bob/devices/tablet'), { playerId: 'stolen-device-token' }));
});

test('presence, typing, activity and reactions stay within the signed-in channel', async () => {
  const db = aliceDb();
  await assertSucceeds(get(query(ref(db, 'status'), orderByChild('channel'), equalTo('general'))));
  await assertFails(get(query(ref(db, 'status'), orderByChild('channel'), equalTo('042'))));
  await assertSucceeds(set(ref(db, 'status/aliceSession'), {
    username: 'Alice', userId: 'device_alice', channel: 'general', online: true, isAdmin: false
  }));
  await assertFails(set(ref(db, 'status/fakeAdmin'), {
    username: 'Alice', userId: 'device_alice', channel: 'general', online: true, isAdmin: true
  }));
  await assertFails(set(ref(db, 'status/fakeUser'), {
    username: 'Bob', userId: 'device_alice', channel: 'general', online: true, isAdmin: false
  }));

  await assertSucceeds(get(query(ref(db, 'typing'), orderByChild('channel'), equalTo('general'))));
  await assertFails(get(query(ref(db, 'typing'), orderByChild('channel'), equalTo('042'))));
  await assertSucceeds(set(ref(db, 'typing/aliceGeneral'), {
    username: 'Alice', userId: 'device_alice', channel: 'general', timestamp: 2
  }));
  await assertFails(set(ref(db, 'typing/bobGeneral'), {
    username: 'Bob', userId: 'device_alice', channel: 'general', timestamp: 2
  }));

  await assertSucceeds(get(ref(db, 'reactions/generalAlice')));
  await assertFails(get(ref(db, 'reactions/channelBob')));
  await assertFails(set(ref(db, 'reactions/generalAlice/👍'), ['Alice', 'Mallory']));

  await assertSucceeds(set(ref(db, 'register/alice/session3'), { username: 'Alice', startedAt: 3 }));
  await assertFails(set(ref(db, 'register/bob/session3'), { username: 'Alice', startedAt: 3 }));
  await assertSucceeds(get(ref(db, 'register/alice')));
  await assertFails(get(ref(db, 'register/bob')));

  await assertSucceeds(get(ref(db, 'crazyMode/users/alice')));
  await assertFails(get(ref(db, 'crazyMode/users/bob')));
  await assertFails(set(ref(db, 'crazyMode/users/alice'), { active: true }));
  await assertSucceeds(remove(ref(db, 'crazyMode/users/alice')));
});

test('admin claims retain cross-channel moderation access', async () => {
  const db = adminDb();
  await assertSucceeds(get(ref(db, 'chat')));
  await assertSucceeds(get(ref(db, 'users')));
  await assertSucceeds(get(ref(db, 'register')));
  await assertSucceeds(get(ref(db, 'status')));
  await assertSucceeds(get(ref(db, 'typing')));
  await assertSucceeds(get(ref(db, 'crazyMode/users')));
  await assertSucceeds(set(ref(db, 'chat/adminMessage'), {
    channel: '042', userId: 'device_admin', name: 'Operator', text: 'admin message'
  }));
  await assertSucceeds(set(ref(db, 'crazyMode/users/bob'), { active: true }));
});
