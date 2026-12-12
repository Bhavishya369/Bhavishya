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

test('chat reads require a messenger token and a channel-scoped query', () => {
  const rule = root.chat['.read'];
  assert.ok(has(rule, 'auth.token.messenger == true'));
  assert.ok(has(rule, "query.orderByChild == 'channel'"));
  assert.ok(has(rule, 'query.equalTo == auth.token.channel'));
  assert.ok(has(rule, 'auth.token.admin == true'));
});

test('chat writes bind messages to the signed-in user and prevent cross-user deletion', () => {
  const rule = root.chat.$messageId['.write'];
  assert.ok(has(rule, 'newData.child(\'userId\').val() == auth.token.deviceUserId'));
  assert.ok(has(rule, 'newData.child(\'name\').val() == auth.token.username'));
  assert.ok(has(rule, 'data.child(\'userId\').val() == auth.token.deviceUserId'));
  assert.ok(has(rule, 'data.child(\'name\').val() == auth.token.username'));
  assert.ok(has(rule, 'newData.child(\'channel\').val() == auth.token.channel'));
});

test('presence and typing writes are bound to the authenticated identity', () => {
  const statusWrite = root.status.$presenceId['.write'];
  const typingWrite = root.typing.$typingId['.write'];
  for (const rule of [statusWrite, typingWrite]) {
    assert.ok(has(rule, 'auth.token.deviceUserId'));
    assert.ok(has(rule, 'auth.token.username'));
    assert.ok(has(rule, 'auth.token.channel'));
  }
  assert.ok(has(statusWrite, 'auth.token.admin'));
});

test('users can update their own profile without changing credentials or roles', () => {
  const rule = root.users.$userKey['.write'];
  assert.notEqual(rule, false);
  assert.ok(has(rule, 'auth.token.userKey == $userKey'));
  assert.ok(has(rule, "newData.child('loginCredential').val() == data.child('loginCredential').val()"));
  assert.ok(has(rule, "newData.child('messengerUid').val() == data.child('messengerUid').val()"));
  assert.ok(has(rule, "newData.child('isAdmin').val() == data.child('isAdmin').val()"));
});

test('direct username and channel changes must match signed-in claims', () => {
  assert.ok(has(root.users.$userKey.username['.validate'], 'auth.token.username'));
  assert.ok(has(root.users.$userKey.channel['.validate'], 'auth.token.channel'));
});

test('credentials, private messages, calling data and login logs are server-only', () => {
  for (const path of ['loginAttempts', 'secretCode', 'secretCode2', 'privateChannelMessages', 'calling', 'messengerCredentials']) {
    assert.equal(root[path]['.read'], false, path + ' read');
    assert.equal(root[path]['.write'], false, path + ' write');
  }
});
