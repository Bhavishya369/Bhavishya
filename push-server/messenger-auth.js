'use strict';

const crypto = require('crypto');
const { promisify } = require('util');

const scrypt = promisify(crypto.scrypt);
const SCRYPT_KEY_LENGTH = 64;
const SCRYPT_OPTIONS = { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };
const LOGIN_WINDOW_MS = 15 * 60 * 1000;
const LOGIN_MAX_ATTEMPTS = 12;
const PASSWORD_WINDOW_MS = 15 * 60 * 1000;
const PASSWORD_MAX_ATTEMPTS = 5;

function safeUserKey(username) {
  return String(username || '')
    .trim()
    .toLowerCase()
    .replace(/\.+/g, '_')
    .replace(/[#$\[\]]/g, '_')
    .replace(/\s+/g, '_')
    .slice(0, 100);
}

function extractChannel(roboId) {
  const value = String(roboId || '').trim();
  const privateMatch = value.match(/^p-(\d{3})$/i);
  if (privateMatch) return 'p-' + privateMatch[1];
  const channelMatch = value.match(/^ch-(\d{3})$/i);
  if (channelMatch) return channelMatch[1];
  return 'general';
}

function safeEqual(first, second) {
  if (typeof first !== 'string' || typeof second !== 'string') return false;
  const a = Buffer.from(first);
  const b = Buffer.from(second);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function hashLegacyPassword(password, salt) {
  return crypto.createHash('sha256').update(String(salt) + ':' + String(password), 'utf8').digest('hex');
}

async function hashPassword(password, salt) {
  const derived = await scrypt(String(password), String(salt), SCRYPT_KEY_LENGTH, SCRYPT_OPTIONS);
  return derived.toString('hex');
}

async function verifyCredential(password, credential) {
  if (!credential || typeof credential !== 'object' ||
      typeof credential.salt !== 'string' || !credential.salt ||
      typeof credential.passwordHash !== 'string' || !credential.passwordHash) {
    return { configured: false, valid: false, legacy: false };
  }

  const version = Number(credential.hashVersion) || 1;
  if (version === 1) {
    const actual = hashLegacyPassword(password, credential.salt);
    return {
      configured: true,
      valid: safeEqual(actual, credential.passwordHash.toLowerCase()),
      legacy: true
    };
  }

  if (version === 2) {
    try {
      const actual = await hashPassword(password, credential.salt);
      return {
        configured: true,
        valid: safeEqual(actual, credential.passwordHash.toLowerCase()),
        legacy: false
      };
    } catch (_) {
      return { configured: true, valid: false, legacy: false };
    }
  }

  return { configured: true, valid: false, legacy: false };
}

function createRateLimiter(windowMs, maxRequests) {
  const attempts = new Map();
  return key => {
    const now = Date.now();
    const current = attempts.get(key);
    if (!current || now - current.startedAt >= windowMs) {
      attempts.set(key, { startedAt: now, count: 1 });
      return true;
    }
    if (current.count >= maxRequests) return false;
    current.count += 1;
    return true;
  };
}

function createMessengerUid(userKey) {
  return 'msg_' + crypto.createHash('sha256').update(userKey).digest('hex');
}

function getBearerToken(req) {
  const header = req.get ? req.get('authorization') : req.headers?.authorization;
  return typeof header === 'string' && header.startsWith('Bearer ') ? header.slice(7) : '';
}

function registerMessengerAuthRoutes(app, config = {}) {
  const firebaseDb = config.firebaseDb || null;
  const firebaseAuth = config.firebaseAuth || null;
  const timestamp = config.firebaseTimestamp || Date.now;
  const allowLogin = createRateLimiter(LOGIN_WINDOW_MS, LOGIN_MAX_ATTEMPTS);
  const allowPasswordChange = createRateLimiter(PASSWORD_WINDOW_MS, PASSWORD_MAX_ATTEMPTS);

  app.post('/messenger/login', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Pragma', 'no-cache');

    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'Messenger sign-in is temporarily unavailable.' });
    }

    const body = req.body || {};
    const username = typeof body.username === 'string' ? body.username.trim() : '';
    const password = typeof body.password === 'string' ? body.password : '';
    const roboId = typeof body.robo_id === 'string' ? body.robo_id.trim() : '';
    const deviceUserId = typeof body.deviceUserId === 'string' ? body.deviceUserId.trim() : '';

    if (!username || username.length > 100 || username.includes('/') ||
        !password || password.length > 1024 ||
        (deviceUserId && !/^[A-Za-z0-9_-]{1,128}$/.test(deviceUserId))) {
      return res.status(400).json({ error: 'Enter a valid username and password.' });
    }

    const userKey = safeUserKey(username);
    if (!userKey || userKey === 'unknown') {
      return res.status(400).json({ error: 'Enter a valid username.' });
    }

    const ip = String(req.ip || req.socket?.remoteAddress || 'unknown');
    if (!allowLogin(ip + ':' + userKey)) {
      return res.status(429).json({ error: 'Too many login attempts. Please wait and try again.' });
    }

    try {
      const adminSecretSnapshot = await firebaseDb.ref('secretCode2').once('value');
      const adminSecret = String(adminSecretSnapshot.val() || '').trim();
      const isAdmin = Boolean(adminSecret && safeEqual(password.trim(), adminSecret));

      const channel = isAdmin ? 'admin' : extractChannel(roboId);

      if (!isAdmin) {
        const credentialSnapshot = await firebaseDb.ref('users/' + userKey + '/loginCredential').once('value');
        const credential = credentialSnapshot.val();
        const check = await verifyCredential(password, credential);

        if (check.configured && !check.valid) {
          return res.status(401).json({ error: 'Invalid username or password.' });
        }

        if (!check.configured) {
          const sharedSnapshot = await firebaseDb.ref('secretCode').once('value');
          const sharedSecret = String(sharedSnapshot.val() || '').trim();
          if (!sharedSecret || !safeEqual(password.trim(), sharedSecret)) {
            return res.status(401).json({ error: 'Invalid username or password.' });
          }
        } else if (check.valid && check.legacy) {
          // Upgrade old SHA-256 credentials after a successful sign-in without changing the user's password.
          try {
            const salt = crypto.randomBytes(16).toString('hex');
            const passwordHash = await hashPassword(password, salt);
            await firebaseDb.ref('users/' + userKey + '/loginCredential').set({
              salt,
              passwordHash,
              hashVersion: 2,
              updatedAt: typeof timestamp === 'function' ? timestamp() : timestamp
            });
          } catch (error) {
            console.warn('Could not upgrade a legacy messenger password hash:', error.message);
          }
        }
      }

      const uid = createMessengerUid(userKey);
      const claims = {
        messenger: true,
        userKey,
        username,
        channel,
        admin: isAdmin,
        deviceUserId: deviceUserId || ''
      };
      const customToken = await firebaseAuth.createCustomToken(uid, claims);
      return res.json({ ok: true, customToken, username, channel, isAdmin });
    } catch (error) {
      console.error('Messenger sign-in failed:', error.message);
      return res.status(503).json({ error: 'Unable to verify your login right now. Please try again.' });
    }
  });

  app.post('/messenger/password', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Pragma', 'no-cache');

    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'Password updates are temporarily unavailable.' });
    }

    try {
      const idToken = getBearerToken(req);
      if (!idToken) return res.status(401).json({ error: 'Sign in again before changing your password.' });
      const decoded = await firebaseAuth.verifyIdToken(idToken);
      if (decoded.messenger !== true || decoded.admin === true ||
          typeof decoded.userKey !== 'string' || !decoded.userKey) {
        return res.status(403).json({ error: 'This account cannot change a messenger password.' });
      }

      const ip = String(req.ip || req.socket?.remoteAddress || 'unknown');
      if (!allowPasswordChange(ip + ':' + decoded.userKey)) {
        return res.status(429).json({ error: 'Too many password changes. Please wait and try again.' });
      }

      const password = typeof req.body?.password === 'string' ? req.body.password : '';
      if (password.length < 8 || password.length > 128) {
        return res.status(400).json({ error: 'Choose a password between 8 and 128 characters.' });
      }

      const salt = crypto.randomBytes(16).toString('hex');
      const passwordHash = await hashPassword(password, salt);
      await firebaseDb.ref('users/' + decoded.userKey + '/loginCredential').set({
        salt,
        passwordHash,
        hashVersion: 2,
        updatedAt: typeof timestamp === 'function' ? timestamp() : timestamp
      });
      return res.json({ ok: true });
    } catch (error) {
      console.error('Messenger password update failed:', error.message);
      return res.status(401).json({ error: 'Could not update the password. Sign in again and retry.' });
    }
  });
}

module.exports = {
  safeUserKey,
  extractChannel,
  hashLegacyPassword,
  hashPassword,
  verifyCredential,
  createRateLimiter,
  createMessengerUid,
  registerMessengerAuthRoutes
};
