'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const {
  getFirebaseSafeUserKey,
  getMessengerChannel,
  getMessengerUid,
  hashLegacyPassword,
  timingSafeTextEqual,
  validateLoginInput,
  verifyLegacyPassword
} = require('./messenger-auth');

test('maps the existing login ID formats to their established channels', () => {
  assert.equal(getMessengerChannel(''), 'general');
  assert.equal(getMessengerChannel('ch-123'), '123');
  assert.equal(getMessengerChannel('CH-007'), '007');
  assert.equal(getMessengerChannel('p-123'), 'p-123');
  assert.equal(getMessengerChannel('invalid'), 'general');
});

test('uses the same Firebase-safe username normalization as the existing server', () => {
  assert.equal(getFirebaseSafeUserKey(' Alice.Smith#123 '), 'alice_smith_123');
});

test('creates a stable Firebase-compatible UID without exposing the username', () => {
  const first = getMessengerUid('alice');
  assert.equal(first, getMessengerUid('alice'));
  assert.match(first, /^messenger_[a-f0-9]{48}$/);
  assert.notEqual(first, getMessengerUid('bob'));
});

test('verifies existing SHA-256 salted user credentials', () => {
  const password = 'correct horse';
  const credential = { salt: '001122', passwordHash: hashLegacyPassword(password, '001122') };
  assert.equal(verifyLegacyPassword(password, credential), true);
  assert.equal(verifyLegacyPassword('wrong', credential), false);
  assert.equal(verifyLegacyPassword(password, { salt: '001122', passwordHash: 'bad' }), false);
});

test('compares secrets without ordinary string equality', () => {
  assert.equal(timingSafeTextEqual('secret', 'secret'), true);
  assert.equal(timingSafeTextEqual('secret', 'secrets'), false);
  assert.equal(timingSafeTextEqual('', ''), true);
});

test('validates only the expected login fields and preserves the password exactly', () => {
  assert.deepEqual(validateLoginInput({
    username: ' Alice ',
    password: ' pass ',
    robo_id: 'ch-123',
    neuralink_no: 'ignored'
  }), { username: 'Alice', password: ' pass ', roboId: 'ch-123' });
  assert.equal(validateLoginInput({ username: 'Alice', password: '' }), null);
  assert.equal(validateLoginInput({ username: 'x'.repeat(101), password: 'p' }), null);
});
