'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { rules } = require('../database.rules.json');

const root = rules;
const has = (value, fragment) => String(value || '').includes(fragment);

test('Firebase root access is denied by default', () => {
  assert.equal(root['.read'], false);
  assert.equal(root['.write'], false);
});

test('chat reads are channel-scoped and admin-only root reads are supported', () => {
  const rule = root.chat['.read'];
  assert.ok(has(rule, 'auth != null'));
  assert.ok(has(rule, "query.orderByChild === 'channel'"));
  assert.ok(has(rule, 'query.equalTo === auth.token.channel'));
  assert.ok(has(rule, 'auth.token.admin === true'));
  assert.ok(Array.isArray(root.chat['.indexOn']) && root.chat['.indexOn'].includes('channel'));
});

test('new chat messages are bound to the signed-in username, device and channel', () => {
  const rule = root.chat.$messageId['.write'];
  assert.ok(has(rule, "newData.child('userId').val() === auth.token.deviceUserId"));
  assert.ok(has(rule, "newData.child('name').val() === auth.token.username"));
  assert.ok(has(rule, "newData.child('channel').val() === auth.token.channel"));
  assert.ok(has(rule, "data.child('channel').val() === auth.token.channel"));
});

test('message edits are limited to owned fields and read receipts are not client-writable', () => {
  const message = root.chat.$messageId;
  for (const field of ['text', 'time', 'edited']) {
    assert.ok(has(message[field]['.write'], "auth.token.deviceUserId"));
  }
  assert.ok(has(message.name['.write'], 'auth.token.username'));
  assert.equal(message.seenBy, undefined);
});

test('presence and typing are channel-scoped and identity-bound', () => {
  for (const path of ['status', 'typing']) {
    const section = root[path];
    assert.ok(has(section['.read'], 'query.orderByChild'));
    assert.ok(has(section['.read'], 'query.equalTo === auth.token.channel'));
    assert.ok(has(section.$sessionId?.['.write'] || section.$typingId?.['.write'], 'auth.token.deviceUserId'));
  }
});

test('user records expose only explicitly permitted fields', () => {
  assert.ok(has(root.users['.read'], 'auth.token.admin === true'));
  assert.ok(has(root.users.$userKey.settings['.write'], 'auth.token.userKey === $userKey'));
  assert.equal(root.users.$userKey.loginCredential['.read'], false);
  assert.equal(root.users.$userKey.loginCredential['.write'], false);
  assert.equal(root.users.$userKey.messengerUid['.read'], false);
  assert.equal(root.users.$userKey.messengerUid['.write'], false);
});

test('reactions are readable per message and writable only by trusted server/admin', () => {
  assert.ok(has(root.reactions.$messageId['.read'], "root.child('chat')"));
  assert.ok(has(root.reactions.$messageId['.write'], 'auth.token.admin === true'));
});

test('credentials, secrets, private messages, calling and login logs are server-only', () => {
  for (const path of ['loginAttempts', 'secretCode', 'secretCode2', 'privateChannelMessages', 'calling', 'messengerCredentials', '_private']) {
    assert.equal(root[path]['.read'], false, path + ' read');
    assert.equal(root[path]['.write'], false, path + ' write');
  }
});
