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

test('chat creation and edits bind channel, author ID and display name', () => {
  const rule = root.chat.$messageId['.write'];
  assert.ok(has(rule, 'newData.child(\'channel\').val() === auth.token.channel'));
  assert.ok(has(rule, 'newData.child(\'userId\').val() === auth.token.deviceUserId'));
  assert.ok(has(rule, 'newData.child(\'name\').val() === auth.token.username'));
  assert.ok(has(rule, 'data.child(\'userId\').val() === auth.token.deviceUserId'));
  assert.ok(has(rule, '!newData.exists()'));
  assert.ok(has(rule, 'data.child(\\'name\\').val() == auth.token.username'));
  assert.ok(has(rule, 'data.child(\\'userId\\').val() == auth.token.deviceUserId'));
  assert.ok(has(rule, 'data.child(\'channel\').val() === auth.token.channel'));
  assert.ok(root.chat['.indexOn'].includes('channel'));
  assert.ok(root.chat['.indexOn'].includes('name'));
});

test('read receipts are limited to the signed-in user and message channel', () => {
  const rule = root.chat.$messageId.seenBy.$userKey['.write'];
  assert.ok(has(rule, 'auth.token.userKey == $userKey'));
  assert.ok(has(rule, 'root.child(\'chat\')'));
  assert.ok(has(rule, 'auth.token.channel'));
});

test('presence and typing writes are bound to the authenticated identity', () => {
  const statusWrite = root.status.$presenceId['.write'];
  const typingWrite = root.typing.$typingId['.write'];
  for (const rule of [statusWrite, typingWrite]) {
    assert.ok(has(rule, 'auth.token.deviceUserId'));
    assert.ok(has(rule, 'auth.token.username'));
    assert.ok(has(rule, 'auth.token.channel'));
  }
  assert.ok(has(statusWrite, 'newData.child(\'isAdmin\').val() === false'));
  assert.ok(has(root.status['.read'], 'query.equalTo == auth.token.channel'));
  assert.ok(has(root.typing['.read'], 'query.equalTo == auth.token.channel'));
});

test('user records do not grant broad reads or writes to the account owner', () => {
  assert.equal(root.users.$userKey['.read'], false);
  assert.notEqual(root.users.$userKey['.write'], false);
  assert.ok(has(root.users.$userKey['.write'], 'auth.token.userKey == $userKey'));
  assert.ok(has(root.users.$userKey['.write'], "newData.child('loginCredential').val() == data.child('loginCredential').val()"));
  assert.ok(has(root.users.$userKey['.write'], "newData.child('messengerUid').val() == data.child('messengerUid').val()"));
  assert.ok(has(root.users['.read'], 'auth.token.admin == true'));
  assert.ok(has(root.users.$userKey.settings['.read'], 'auth.token.userKey == $userKey'));
  assert.ok(has(root.users.$userKey.devices['.write'], 'auth.token.userKey == $userKey'));
  assert.ok(has(root.users.$userKey.settings.profileImage['.read'], 'auth.token.messenger == true'));
  assert.ok(has(root.users.$userKey.username['.write'], 'auth.token.username'));
  assert.ok(has(root.users.$userKey.channel['.write'], 'auth.token.channel'));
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
