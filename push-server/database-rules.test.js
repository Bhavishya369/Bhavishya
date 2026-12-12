'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { rules } = require('../database.rules.json');

const root = rules;
const has = (value, fragment) => String(value || '').includes(fragment);

test('Firebase access is denied by default', () => {
  assert.equal(root['.read'], false);
  assert.equal(root['.write'], false);
});

test('chat reads require an exact channel-scoped query', () => {
  const rule = root.chat['.read'];
  assert.ok(has(rule, 'auth.token.messenger == true'));
  assert.ok(has(rule, "query.orderByChild == 'channel'"));
  assert.ok(has(rule, 'query.equalTo == auth.token.channel'));
  assert.ok(has(rule, 'auth.token.admin == true'));
  assert.ok(!has(rule, 'query.equalTo == null'));
  assert.ok(!has(root.chat.$messageId['.read'], '!data.child'));
});

test('chat writes bind creation, edits and deletion to the signed-in author', () => {
  const rule = root.chat.$messageId['.write'];
  for (const fragment of [
    "newData.child('channel').val() == auth.token.channel",
    "newData.child('userId').val() == auth.token.deviceUserId",
    "newData.child('name').val() == auth.token.username",
    "data.child('userId').val() == auth.token.deviceUserId",
    "data.child('name').val() == auth.token.username",
    "data.child('channel').val() == auth.token.channel"
  ]) assert.ok(has(rule, fragment), fragment);
  assert.ok(root.chat['.indexOn'].includes('channel'));
  assert.ok(root.chat['.indexOn'].includes('name'));
});

test('read receipts are limited to the signed-in user and message channel', () => {
  const receipt = root.chat.$messageId.seenBy.$userKey;
  const rule = receipt['.write'];
  assert.ok(has(rule, 'auth.token.userKey == $userKey'));
  assert.ok(has(rule, "root.child('chat')"));
  assert.ok(has(rule, 'auth.token.channel'));
  assert.ok(has(receipt['.validate'], 'newData.val() == data.val()'));
  assert.ok(has(receipt['.validate'], 'auth.token.userKey == $userKey'));
});

test('presence and typing writes are bound to the authenticated identity', () => {
  const statusWrite = root.status.$presenceId['.write'];
  const typingWrite = root.typing.$typingId['.write'];
  for (const rule of [statusWrite, typingWrite]) {
    assert.ok(has(rule, 'auth.token.deviceUserId'));
    assert.ok(has(rule, 'auth.token.username'));
    assert.ok(has(rule, 'auth.token.channel'));
  }
  assert.ok(has(statusWrite, "newData.child('isAdmin').val() == false"));
  assert.ok(has(root.status['.read'], 'query.equalTo == auth.token.channel'));
  assert.ok(has(root.typing['.read'], 'query.equalTo == auth.token.channel'));
});

test('user records protect credentials and roles without exposing whole records', () => {
  assert.equal(root.users.$userKey['.read'], false);
  const write = root.users.$userKey['.write'];
  assert.ok(has(write, 'auth.token.userKey == $userKey'));
  for (const field of ['loginCredential', 'messengerUid', 'isAdmin', 'renamedTo', 'renamedAt']) {
    assert.ok(has(write, `newData.child('${field}').val() == data.child('${field}').val()`), field);
  }
  assert.ok(has(write, 'auth.token.username'));
  assert.ok(has(write, 'auth.token.channel'));
  assert.ok(has(root.users['.read'], 'auth.token.admin == true'));
  assert.ok(has(root.users.$userKey.settings['.read'], 'auth.token.userKey == $userKey'));
  assert.ok(has(root.users.$userKey.devices['.write'], 'auth.token.userKey == $userKey'));
  assert.ok(has(root.users.$userKey.settings.profileImage['.read'], 'auth.token.messenger == true'));
});

test('credential and server-only paths are inaccessible to clients', () => {
  for (const path of [
    'loginAttempts', 'secretCode', 'secretCode2', 'messengerCredentials',
    'messengerSecrets', '_private', 'privateChannelMessages', 'calling'
  ]) {
    assert.equal(root[path]['.read'], false, path + ' read');
    assert.equal(root[path]['.write'], false, path + ' write');
  }
});
