const test = require('node:test');
const assert = require('node:assert/strict');
const {
  createDesktopDeviceSecret,
  hashDesktopDeviceSecret,
  isDesktopDeviceAuthorized,
  isValidDesktopDeviceSecret
} = require('./desktop-device-auth');

test('creates an unguessable URL-safe desktop device secret', () => {
  const first = createDesktopDeviceSecret();
  const second = createDesktopDeviceSecret();

  assert.match(first, /^[A-Za-z0-9_-]{43}$/);
  assert.notEqual(first, second);
  assert.equal(isValidDesktopDeviceSecret(first), true);
});

test('authorizes only the device with the matching secret hash', () => {
  const secret = createDesktopDeviceSecret();
  const record = { deviceId: 'device-1234567890', secretHash: hashDesktopDeviceSecret(secret) };

  assert.equal(isDesktopDeviceAuthorized(record, record.deviceId, secret), true);
  assert.equal(isDesktopDeviceAuthorized(record, 'another-device-1234', secret), false);
  assert.equal(isDesktopDeviceAuthorized(record, record.deviceId, createDesktopDeviceSecret()), false);
  assert.equal(isDesktopDeviceAuthorized({ ...record, secretHash: 'invalid' }, record.deviceId, secret), false);
});
