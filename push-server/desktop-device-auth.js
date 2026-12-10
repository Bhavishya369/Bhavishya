const crypto = require('crypto');

const DESKTOP_DEVICE_SECRET_PATTERN = /^[A-Za-z0-9_-]{43}$/;

function createDesktopDeviceSecret() {
  return crypto.randomBytes(32).toString('base64url');
}

function hashDesktopDeviceSecret(secret) {
  return crypto.createHash('sha256').update(secret).digest('hex');
}

function isValidDesktopDeviceSecret(secret) {
  return typeof secret === 'string' && DESKTOP_DEVICE_SECRET_PATTERN.test(secret);
}

function isDesktopDeviceAuthorized(record, deviceId, secret) {
  if (!record || record.deviceId !== deviceId || !isValidDesktopDeviceSecret(secret)) return false;
  if (typeof record.secretHash !== 'string' || !/^[a-f0-9]{64}$/.test(record.secretHash)) return false;

  const expected = Buffer.from(record.secretHash, 'hex');
  const actual = Buffer.from(hashDesktopDeviceSecret(secret), 'hex');
  return crypto.timingSafeEqual(expected, actual);
}

module.exports = {
  createDesktopDeviceSecret,
  hashDesktopDeviceSecret,
  isDesktopDeviceAuthorized,
  isValidDesktopDeviceSecret
};
