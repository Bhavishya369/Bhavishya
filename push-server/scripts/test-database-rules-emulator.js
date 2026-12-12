const assert = require('node:assert/strict');
const fs = require('node:fs');
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require('@firebase/rules-unit-testing');
const {
  ref,
  get,
  set,
  remove,
  query,
  orderByChild,
  equalTo
} = require('firebase/database');

async function main() {
  const testEnv = await initializeTestEnvironment({
    projectId: 'demo-bhavishya-messenger-rules',
    database: {
      host: '127.0.0.1',
      port: 9000,
      rules: fs.readFileSync('../database.rules.json', 'utf8')
    }
  });

  try {
    await testEnv.withSecurityRulesDisabled(async context => {
      const db = context.database();
      await set(ref(db, 'chat'), {
        g1: { channel: 'general', userId: 'device_1', name: 'Alice', text: 'Alice message' },
        g2: { channel: 'general', userId: 'device_2', name: 'Bob', text: 'Bob message' },
        c1: { channel: '042', userId: 'device_3', name: 'Charlie', text: 'Channel message' }
      });
      await set(ref(db, 'users'), {
        alice: { username: 'Alice', settings: { profileImage: 'https://example.test/alice.png' } },
        bob: { username: 'Bob', settings: { profileImage: 'https://example.test/bob.png' } }
      });
      await set(ref(db, 'reactions'), {
        g1: { '👍': ['Alice:device_1'] },
        c1: { '🔥': ['Charlie:device_3'] }
      });
      await set(ref(db, 'status'), {
        s1: { username: 'Alice', userId: 'device_1', channel: 'general', isAdmin: false, online: true },
        s2: { username: 'Charlie', userId: 'device_3', channel: '042', isAdmin: false, online: true }
      });
      await set(ref(db, 'typing'), {
        t1: { username: 'Alice', userId: 'device_1', channel: 'general' },
        t2: { username: 'Charlie', userId: 'device_3', channel: '042' }
      });
      await set(ref(db, 'crazyMode/users/alice'), { active: true });
      await set(ref(db, 'secretCode'), 'do-not-expose');
      await set(ref(db, 'secretCode2'), 'admin-secret');
      await set(ref(db, 'messengerCredentials/alice'), { loginCredential: { passwordHash: 'private' } });
      await set(ref(db, 'calling/calls/call1'), { status: 'ringing' });
      await set(ref(db, 'privateChannelMessages/123/message1'), { text: 'private' });
    });

    const alice = testEnv.authenticatedContext('uid-alice', {
      messenger: true, userKey: 'alice', username: 'Alice',
      channel: 'general', deviceUserId: 'device_1', admin: false
    }).database();
    const admin = testEnv.authenticatedContext('messenger_admin', {
      messenger: true, userKey: 'admin', username: 'Administrator',
      channel: 'admin', deviceUserId: 'admin_device', admin: true
    }).database();

    await assertSucceeds(get(query(ref(alice, 'chat'), orderByChild('channel'), equalTo('general'))));
    await assertFails(get(ref(alice, 'chat')));
    await assertSucceeds(get(ref(alice, 'chat/g1')));
    await assertFails(get(ref(alice, 'chat/c1')));

    await assertSucceeds(set(ref(alice, 'chat/new1'), {
      channel: 'general', userId: 'device_1', name: 'Alice', text: 'New message'
    }));
    await assertFails(set(ref(alice, 'chat/new2'), {
      channel: '042', userId: 'device_1', name: 'Alice', text: 'Wrong channel'
    }));
    await assertFails(set(ref(alice, 'chat/new3'), {
      channel: 'general', userId: 'device_2', name: 'Bob', text: 'Impersonation'
    }));
    await assertSucceeds(set(ref(alice, 'chat/g1/text'), 'Edited by Alice'));
    await assertFails(set(ref(alice, 'chat/g2/text'), 'Edited by Alice'));
    await assertSucceeds(set(ref(alice, 'chat/g2/seenBy/alice'), { name: 'Alice' }));
    await assertFails(set(ref(alice, 'chat/g1/seenBy/bob'), { name: 'Bob' }));

    await assertSucceeds(get(ref(alice, 'reactions/g1')));
    await assertFails(get(ref(alice, 'reactions/c1')));
    await assertFails(set(ref(alice, 'reactions/g1/👍/alice'), 'forged'));

    await assertFails(remove(ref(alice, 'chat/g2')));
    await assertSucceeds(remove(ref(alice, 'chat/g1')));
    await assertFails(remove(ref(alice, 'chat/c1')));

    await assertSucceeds(get(query(ref(alice, 'status'), orderByChild('channel'), equalTo('general'))));
    await assertFails(get(ref(alice, 'status')));
    await assertSucceeds(set(ref(alice, 'status/alice-session'), {
      username: 'Alice', userId: 'device_1', channel: 'general', isAdmin: false, online: true
    }));
    await assertFails(set(ref(alice, 'status/fake-admin'), {
      username: 'Alice', userId: 'device_1', channel: 'general', isAdmin: true, online: true
    }));

    await assertSucceeds(get(query(ref(alice, 'typing'), orderByChild('channel'), equalTo('general'))));
    await assertFails(get(ref(alice, 'typing')));
    await assertSucceeds(set(ref(alice, 'typing/device_1_general'), {
      username: 'Alice', userId: 'device_1', channel: 'general'
    }));
    await assertFails(set(ref(alice, 'typing/device_2_general'), {
      username: 'Bob', userId: 'device_2', channel: 'general'
    }));

    await assertSucceeds(get(ref(alice, 'users/alice/settings')));
    await assertFails(get(ref(alice, 'users/alice')));
    await assertFails(get(ref(alice, 'users/alice/loginCredential')));
    await assertFails(get(ref(alice, 'users/alice/messengerUid')));
    await assertFails(get(ref(alice, 'users')));
    await assertFails(get(ref(alice, 'users/bob/settings')));
    await assertSucceeds(get(ref(alice, 'users/bob/settings/profileImage')));
    await assertSucceeds(set(ref(alice, 'users/alice/settings'), { theme: 'dark' }));
    await assertFails(set(ref(alice, 'users/bob/settings'), { theme: 'dark' }));
    await assertSucceeds(set(ref(alice, 'users/alice/username'), 'Alice'));
    await assertFails(set(ref(alice, 'users/alice/username'), 'Bob'));
    await assertSucceeds(set(ref(alice, 'users/alice/channel'), 'general'));
    await assertFails(set(ref(alice, 'users/alice/channel'), '042'));
    await assertSucceeds(set(ref(alice, 'users/alice/devices/tablet'), { playerId: 'new-token' }));
    await assertFails(set(ref(alice, 'users/bob/devices/tablet'), { playerId: 'forged-token' }));
    await assertFails(set(ref(alice, 'users/alice/loginCredential'), { passwordHash: 'forged' }));
    await assertFails(set(ref(alice, 'users/alice/messengerUid'), 'forged-uid'));

    await assertSucceeds(set(ref(alice, 'register/alice/session1'), { active: true }));
    await assertFails(set(ref(alice, 'register/bob/session1'), { active: true }));
    await assertSucceeds(remove(ref(alice, 'crazyMode/users/alice')));
    await assertFails(set(ref(alice, 'crazyMode/users/bob'), { active: true }));

    for (const path of [
      'secretCode', 'secretCode2', 'loginAttempts',
      'messengerCredentials/alice', 'messengerSecrets/sharedPassword', '_private',
      'calling/calls/call1', 'privateChannelMessages/123/message1'
    ]) {
      await assertFails(get(ref(alice, path)));
    }

    await assertSucceeds(get(ref(admin, 'chat')));
    await assertSucceeds(get(ref(admin, 'users')));
    await assertSucceeds(get(ref(admin, 'status')));
    await assertFails(get(ref(admin, 'messengerCredentials')));
    await assertFails(get(ref(admin, 'secretCode')));
  } finally {
    await testEnv.cleanup();
  }
}

main().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
