'use strict';

const crypto = require('crypto');

function getFirebaseSafeUserKey(username) {
  if (!username || typeof username !== 'string') return 'unknown';
  return String(username)
    .trim()
    .toLowerCase()
    .replace(/\.+/g, '_')
    .replace(/[#$\[\]]/g, '_')
    .replace(/\s+/g, '_')
    .substring(0, 100);
}

function getMessengerChannel(roboId) {
  const value = typeof roboId === 'string' ? roboId.trim() : '';
  const privateMatch = value.match(/^p-(\d{3})$/i);
  if (privateMatch) return `p-${privateMatch[1]}`;
  const channelMatch = value.match(/^ch-(\d{3})$/i);
  if (channelMatch) return channelMatch[1];
  return 'general';
}

function hashLegacyPassword(password, salt) {
  return crypto.createHash('sha256').update(`${salt}:${password}`, 'utf8').digest('hex');
}

function timingSafeTextEqual(actual, expected) {
  if (typeof actual !== 'string' || typeof expected !== 'string') return false;
  const actualBuffer = Buffer.from(actual, 'utf8');
  const expectedBuffer = Buffer.from(expected, 'utf8');
  return actualBuffer.length === expectedBuffer.length &&
    crypto.timingSafeEqual(actualBuffer, expectedBuffer);
}

function verifyLegacyPassword(password, credential) {
  if (typeof password !== 'string' || !credential ||
    typeof credential.salt !== 'string' ||
    typeof credential.passwordHash !== 'string') return false;
  return timingSafeTextEqual(hashLegacyPassword(password, credential.salt), credential.passwordHash);
}

function getMessengerUid(userKey) {
  const digest = crypto.createHash('sha256').update(String(userKey), 'utf8').digest('hex');
  return `messenger_${digest.slice(0, 48)}`;
}

function validateLoginInput(body) {
  const username = typeof body?.username === 'string'
    ? body.username.trim()
    : typeof body?.robo_id === 'string' ? body.robo_id.trim() : '';
  const password = typeof body?.password === 'string' ? body.password : '';
  const roboId = typeof body?.robo_id === 'string' ? body.robo_id.trim() : '';

  if (!username || username.length > 100 || !password || password.length > 1024 || roboId.length > 20) {
    return null;
  }
  return { username, password, roboId };
}

module.exports = {
  getFirebaseSafeUserKey,
  getMessengerChannel,
  getMessengerUid,
  hashLegacyPassword,
  timingSafeTextEqual,
  validateLoginInput,
  verifyLegacyPassword
};
