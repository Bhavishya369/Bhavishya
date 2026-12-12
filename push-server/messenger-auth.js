'use strict';

const crypto = require('crypto');
const { promisify } = require('util');

const scrypt = promisify(crypto.scrypt);
const SCRYPT_KEY_LENGTH = 64;
const SCRYPT_OPTIONS = { N: 16384, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };
const LOGIN_WINDOW_MS = 15 * 60 * 1000;
const LOGIN_MAX_ATTEMPTS = 12;
const LOGIN_IP_MAX_ATTEMPTS = 60;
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

async function migrateLegacyMessengerCredentials(firebaseDb) {
  const markerRef = firebaseDb.ref('_private/messengerCredentialsMigrationV1');
  const marker = await markerRef.once('value');
  if (marker.val() === true) return { migrated: false, users: 0 };

  const usersSnapshot = await firebaseDb.ref('users').once('value');
  const users = usersSnapshot.val() || {};
  const entries = Object.entries(users);
  let migratedUsers = 0;
  const batchSize = 250;

  for (let offset = 0; offset < entries.length; offset += batchSize) {
    const updates = {};
    for (const [userKey, recordValue] of entries.slice(offset, offset + batchSize)) {
      const record = recordValue && typeof recordValue === 'object' ? recordValue : {};
      if (record.loginCredential && typeof record.loginCredential === 'object') {
        updates['messengerCredentials/' + userKey + '/loginCredential'] = record.loginCredential;
        updates['users/' + userKey + '/loginCredential'] = null;
        migratedUsers += 1;
      }
      if (typeof record.messengerUid === 'string' && record.messengerUid) {
        updates['messengerCredentials/' + userKey + '/messengerUid'] = record.messengerUid;
        updates['users/' + userKey + '/messengerUid'] = null;
      }
    }
    if (Object.keys(updates).length) await firebaseDb.ref().update(updates);
  }

  // These historical records contained submitted login form data, including passwords.
  await firebaseDb.ref('loginAttempts').remove();
  await markerRef.set(true);
  return { migrated: true, users: migratedUsers };
}

async function migrateLegacyMessengerSecrets(firebaseDb) {
  const markerRef = firebaseDb.ref('_private/messengerSecretsMigrationV1');
  const marker = await markerRef.once('value');
  if (marker.val() === true) return { migrated: false };

  const [sharedLegacy, adminLegacy, sharedSecure, adminSecure] = await Promise.all([
    firebaseDb.ref('secretCode').once('value'),
    firebaseDb.ref('secretCode2').once('value'),
    firebaseDb.ref('messengerSecrets/sharedPassword').once('value'),
    firebaseDb.ref('messengerSecrets/adminPassword').once('value')
  ]);
  const updates = {};
  if (!sharedSecure.exists() && sharedLegacy.exists()) {
    updates['messengerSecrets/sharedPassword'] = sharedLegacy.val();
  }
  if (!adminSecure.exists() && adminLegacy.exists()) {
    updates['messengerSecrets/adminPassword'] = adminLegacy.val();
  }
  if (sharedLegacy.exists()) updates.secretCode = null;
  if (adminLegacy.exists()) updates.secretCode2 = null;
  if (Object.keys(updates).length) await firebaseDb.ref().update(updates);
  await markerRef.set(true);
  return { migrated: true };
}

async function migrateLegacyChatChannels(firebaseDb, batchSize = 500) {
  const markerRef = firebaseDb.ref('_private/chatChannelMigrationV1');
  const marker = await markerRef.once('value');
  if (marker.val() === true) return { migrated: false, messages: 0 };

  let migratedMessages = 0;
  while (true) {
    const [missingSnapshot, emptySnapshot] = await Promise.all([
      firebaseDb.ref('chat').orderByChild('channel').equalTo(null).limitToFirst(batchSize).once('value'),
      firebaseDb.ref('chat').orderByChild('channel').equalTo('').limitToFirst(batchSize).once('value')
    ]);
    const keys = new Set();
    missingSnapshot.forEach(child => { if (child.key) keys.add(child.key); });
    emptySnapshot.forEach(child => { if (child.key) keys.add(child.key); });
    if (!keys.size) break;

    const updates = {};
    keys.forEach(key => { updates['chat/' + key + '/channel'] = 'general'; });
    await firebaseDb.ref().update(updates);
    migratedMessages += keys.size;
  }

  await markerRef.set(true);
  return { migrated: true, messages: migratedMessages };
}

function getBearerToken(req) {
  const header = req.get ? req.get('authorization') : req.headers?.authorization;
  return typeof header === 'string' && header.startsWith('Bearer ') ? header.slice(7) : '';
}

async function resolveMessengerAccount(firebaseDb, startUserKey, fallbackUsername = '') {
  let userKey = startUserKey;
  let username = fallbackUsername;
  const visited = new Set();
  for (let depth = 0; depth < 5; depth += 1) {
    if (!userKey || visited.has(userKey)) throw new Error('Invalid messenger account alias.');
    visited.add(userKey);
    const snapshot = await firebaseDb.ref('users/' + userKey).once('value');
    const record = snapshot.val() || {};
    if (typeof record.renamedTo !== 'string' || !record.renamedTo.trim()) {
      username = String(record.username || username || userKey).trim();
      return { userKey, username, record };
    }
    username = record.renamedTo.trim();
    userKey = safeUserKey(username);
  }
  throw new Error('Messenger account alias chain is too long.');
}

function registerMessengerAuthRoutes(app, config = {}) {
  const firebaseDb = config.firebaseDb || null;
  const firebaseAuth = config.firebaseAuth || null;
  const timestamp = config.firebaseTimestamp || Date.now;
  const allowLogin = createRateLimiter(LOGIN_WINDOW_MS, LOGIN_MAX_ATTEMPTS);
  const allowLoginByIp = createRateLimiter(LOGIN_WINDOW_MS, LOGIN_IP_MAX_ATTEMPTS);
  const allowPasswordChange = createRateLimiter(PASSWORD_WINDOW_MS, PASSWORD_MAX_ATTEMPTS);
  const allowReactionChanges = createRateLimiter(10 * 1000, 30);
  const allowPublicSettingsReads = createRateLimiter(60 * 1000, 20);
  const allowSeenUpdates = createRateLimiter(30 * 1000, 60);
  const allowChannelSwitch = createRateLimiter(60 * 1000, 30);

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

    let userKey = safeUserKey(username);
    if (!userKey) {
      return res.status(400).json({ error: 'Enter a valid username.' });
    }

    const ip = String(req.ip || req.socket?.remoteAddress || 'unknown');
    if (!allowLoginByIp(ip) || !allowLogin(ip + ':' + userKey)) {
      return res.status(429).json({ error: 'Too many login attempts. Please wait and try again.' });
    }

    try {
      const resolvedAccount = await resolveMessengerAccount(firebaseDb, userKey, username);
      userKey = resolvedAccount.userKey;
      const effectiveUsername = resolvedAccount.username;

      const secureAdminSecretSnapshot = await firebaseDb.ref('messengerSecrets/adminPassword').once('value');
      const adminSecretSnapshot = secureAdminSecretSnapshot.exists()
        ? secureAdminSecretSnapshot
        : await firebaseDb.ref('secretCode2').once('value');
      const adminSecret = String(adminSecretSnapshot.val() || '').trim();
      const isAdmin = Boolean(adminSecret && safeEqual(password.trim(), adminSecret));

      const channel = isAdmin ? 'admin' : extractChannel(roboId);

      if (isAdmin) {
        // Migrate every legacy password hash out of the publicly readable user profile tree.
        await migrateLegacyMessengerCredentials(firebaseDb);
        await migrateLegacyMessengerSecrets(firebaseDb);
      }

      if (!isAdmin) {
        const secureCredentialRef = firebaseDb.ref('messengerCredentials/' + userKey + '/loginCredential');
        let credentialSnapshot = await secureCredentialRef.once('value');
        let credential = credentialSnapshot.val();
        if (!credentialSnapshot.exists()) {
          const legacyCredentialSnapshot = await firebaseDb.ref('users/' + userKey + '/loginCredential').once('value');
          credential = legacyCredentialSnapshot.val();
          if (credential && typeof credential === 'object') {
            await secureCredentialRef.set(credential);
            await firebaseDb.ref('users/' + userKey + '/loginCredential').remove();
          }
        }
        const check = await verifyCredential(password, credential);

        if (check.configured && !check.valid) {
          return res.status(401).json({ error: 'Invalid username or password.' });
        }

        if (!check.configured) {
          const secureSharedSnapshot = await firebaseDb.ref('messengerSecrets/sharedPassword').once('value');
          const sharedSnapshot = secureSharedSnapshot.exists()
            ? secureSharedSnapshot
            : await firebaseDb.ref('secretCode').once('value');
          const sharedSecret = String(sharedSnapshot.val() || '').trim();
          if (!sharedSecret || !safeEqual(password.trim(), sharedSecret)) {
            return res.status(401).json({ error: 'Invalid username or password.' });
          }
        } else if (check.valid && check.legacy) {
          // Upgrade old SHA-256 credentials after a successful sign-in without changing the user's password.
          try {
            const salt = crypto.randomBytes(16).toString('hex');
            const passwordHash = await hashPassword(password, salt);
            await secureCredentialRef.set({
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

      let uid = 'messenger_admin';
      if (!isAdmin) {
        const secureUidRef = firebaseDb.ref('messengerCredentials/' + userKey + '/messengerUid');
        let accountUidSnapshot = await secureUidRef.once('value');
        if (!accountUidSnapshot.exists()) {
          const legacyUidSnapshot = await firebaseDb.ref('users/' + userKey + '/messengerUid').once('value');
          if (legacyUidSnapshot.exists()) {
            await secureUidRef.set(legacyUidSnapshot.val());
            await firebaseDb.ref('users/' + userKey + '/messengerUid').remove();
            accountUidSnapshot = await secureUidRef.once('value');
          }
        }
        uid = String(accountUidSnapshot.val() || createMessengerUid(userKey));
        if (!accountUidSnapshot.exists()) await secureUidRef.set(uid);
      }
      const claims = {
        messenger: true,
        userKey,
        username: effectiveUsername,
        channel,
        admin: isAdmin,
        deviceUserId: deviceUserId || ''
      };
      if (username !== effectiveUsername) claims.previousUsername = username;
      await migrateLegacyChatChannels(firebaseDb);
      const customToken = await firebaseAuth.createCustomToken(uid, claims);
      return res.json({ ok: true, customToken, username: effectiveUsername, channel, isAdmin });
    } catch (error) {
      console.error('Messenger sign-in failed:', error.message);
      return res.status(503).json({ error: 'Unable to verify your login right now. Please try again.' });
    }
  });

  app.post('/messenger/rename', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Pragma', 'no-cache');
    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'Username updates are temporarily unavailable.' });
    }

    try {
      const idToken = getBearerToken(req);
      if (!idToken) return res.status(401).json({ error: 'Sign in again before changing your username.' });
      const decoded = await firebaseAuth.verifyIdToken(idToken);
      if (decoded.messenger !== true || typeof decoded.userKey !== 'string' || !decoded.userKey) {
        return res.status(403).json({ error: 'This account cannot change its username.' });
      }

      const newUsername = typeof req.body?.username === 'string' ? req.body.username.trim() : '';
      if (!newUsername || newUsername.length > 100 || newUsername.includes('/')) {
        return res.status(400).json({ error: 'Enter a valid username.' });
      }
      const newUserKey = safeUserKey(newUsername);
      if (!newUserKey) return res.status(400).json({ error: 'Enter a valid username.' });

      if (decoded.admin === true) {
        const customToken = await firebaseAuth.createCustomToken(decoded.uid, {
          messenger: true,
          userKey: newUserKey,
          username: newUsername,
          channel: typeof decoded.channel === 'string' ? decoded.channel : 'admin',
          admin: true,
          deviceUserId: typeof decoded.deviceUserId === 'string' ? decoded.deviceUserId : '',
          previousUsername: decoded.username
        });
        return res.json({ ok: true, customToken, username: newUsername });
      }
      const currentAccount = await resolveMessengerAccount(firebaseDb, decoded.userKey, decoded.username);
      const oldUserKey = currentAccount.userKey;
      if (newUserKey !== oldUserKey) {
        const [oldSnapshot, targetSnapshot, oldCredentialsSnapshot, targetCredentialsSnapshot] = await Promise.all([
          firebaseDb.ref('users/' + oldUserKey).once('value'),
          firebaseDb.ref('users/' + newUserKey).once('value'),
          firebaseDb.ref('messengerCredentials/' + oldUserKey).once('value'),
          firebaseDb.ref('messengerCredentials/' + newUserKey).once('value')
        ]);
        const oldRecord = oldSnapshot.val() || {};
        const targetRecord = targetSnapshot.val() || {};
        const oldCredentials = oldCredentialsSnapshot.val() || {};
        const targetCredentials = targetCredentialsSnapshot.val() || {};
        if (targetSnapshot.exists() && targetCredentials.messengerUid !== decoded.uid) {
          return res.status(409).json({ error: 'That username is already in use.' });
        }

        const mergedRecord = Object.assign({}, targetRecord, oldRecord, { username: newUsername });
        delete mergedRecord.loginCredential;
        delete mergedRecord.messengerUid;
        const mergedCredentials = Object.assign({}, targetCredentials, oldCredentials, {
          messengerUid: decoded.uid
        });
        const updates = {};
        updates['users/' + newUserKey] = mergedRecord;
        updates['users/' + oldUserKey + '/renamedTo'] = newUsername;
        updates['users/' + oldUserKey + '/renamedAt'] = Date.now();
        updates['messengerCredentials/' + newUserKey] = mergedCredentials;
        updates['messengerCredentials/' + oldUserKey] = null;
        await firebaseDb.ref().update(updates);
      } else {
        await firebaseDb.ref('users/' + oldUserKey + '/username').set(newUsername);
      }

      const claims = {
        messenger: true,
        userKey: newUserKey,
        username: newUsername,
        channel: typeof decoded.channel === 'string' ? decoded.channel : 'general',
        admin: decoded.admin === true,
        deviceUserId: typeof decoded.deviceUserId === 'string' ? decoded.deviceUserId : '',
        previousUsername: decoded.username
      };
      const customToken = await firebaseAuth.createCustomToken(decoded.uid, claims);
      return res.json({ ok: true, customToken, username: newUsername });
    } catch (error) {
      console.error('Messenger username update failed:', error.message);
      return res.status(401).json({ error: 'Could not update the username. Sign in again and retry.' });
    }
  });

  app.post('/messenger/switch-channel', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Pragma', 'no-cache');
    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'Channel switching is temporarily unavailable.' });
    }

    try {
      const idToken = getBearerToken(req);
      if (!idToken) return res.status(401).json({ error: 'Sign in again before switching channels.' });
      const decoded = await firebaseAuth.verifyIdToken(idToken);
      if (decoded.messenger !== true || typeof decoded.userKey !== 'string' ||
          typeof decoded.username !== 'string' || !decoded.username) {
        return res.status(403).json({ error: 'A valid messenger session is required.' });
      }

      const requested = typeof req.body?.channel === 'string' ? req.body.channel.trim().toLowerCase() : '';
      const channel = /^ch-\d{3}$/.test(requested)
        ? requested.slice(3)
        : requested;
      if (!['general', 'admin'].includes(channel) && !/^\d{3}$/.test(channel) && !/^p-\d{3}$/.test(channel)) {
        return res.status(400).json({ error: 'Choose General, a three-digit channel, or a private channel.' });
      }
      if (channel === 'admin' && decoded.admin !== true) {
        return res.status(403).json({ error: 'The admin password is required to enter the Admin Panel.' });
      }

      const customToken = await firebaseAuth.createCustomToken(decoded.uid, {
        messenger: true,
        userKey: decoded.userKey,
        username: decoded.username,
        channel,
        admin: decoded.admin === true,
        deviceUserId: typeof decoded.deviceUserId === 'string' ? decoded.deviceUserId : '',
        previousUsername: typeof decoded.previousUsername === 'string' ? decoded.previousUsername : ''
      });
      return res.json({ ok: true, customToken, channel });
    } catch (error) {
      console.error('Messenger channel switch failed:', error.message);
      return res.status(401).json({ error: 'Could not switch channels. Sign in again and retry.' });
    }
  });

  app.post('/messenger/admin/switch-user', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Pragma', 'no-cache');
    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'Admin user switching is temporarily unavailable.' });
    }

    try {
      const idToken = getBearerToken(req);
      if (!idToken) return res.status(401).json({ error: 'Sign in again before switching users.' });
      const decoded = await firebaseAuth.verifyIdToken(idToken);
      if (decoded.messenger !== true || decoded.admin !== true) {
        return res.status(403).json({ error: 'Only an authenticated admin can switch the viewed user.' });
      }

      const targetUsername = typeof req.body?.username === 'string' ? req.body.username.trim() : '';
      const deviceUserId = typeof req.body?.deviceUserId === 'string' ? req.body.deviceUserId.trim() : '';
      if (!targetUsername || targetUsername.length > 100 || targetUsername.includes('/') ||
          !deviceUserId || !/^[A-Za-z0-9_-]{1,128}$/.test(deviceUserId)) {
        return res.status(400).json({ error: 'Choose a valid user and device session.' });
      }

      const targetUserKey = safeUserKey(targetUsername);
      if (!targetUserKey) return res.status(400).json({ error: 'Choose a valid user.' });
      const targetSnapshot = await firebaseDb.ref('users/' + targetUserKey).once('value');
      if (!targetSnapshot.exists()) {
        return res.status(404).json({ error: 'That user could not be found.' });
      }

      const targetRecord = targetSnapshot.val() || {};
      const effectiveUsername = String(targetRecord.username || targetUsername).trim();
      const customToken = await firebaseAuth.createCustomToken(decoded.uid, {
        messenger: true,
        userKey: targetUserKey,
        username: effectiveUsername,
        channel: typeof decoded.channel === 'string' ? decoded.channel : 'admin',
        admin: true,
        deviceUserId
      });
      return res.json({ ok: true, customToken, username: effectiveUsername });
    } catch (error) {
      console.error('Admin user switch failed:', error.message);
      return res.status(401).json({ error: 'Could not switch the viewed user. Sign in again and retry.' });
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

      const currentAccount = await resolveMessengerAccount(firebaseDb, decoded.userKey, decoded.username);
      const salt = crypto.randomBytes(16).toString('hex');
      const passwordHash = await hashPassword(password, salt);
      await firebaseDb.ref('messengerCredentials/' + currentAccount.userKey + '/loginCredential').set({
        salt,
        passwordHash,
        hashVersion: 2,
        updatedAt: typeof timestamp === 'function' ? timestamp() : timestamp
      });
      await firebaseDb.ref('users/' + currentAccount.userKey + '/loginCredential').remove();
      return res.json({ ok: true });
    } catch (error) {
      console.error('Messenger password update failed:', error.message);
      return res.status(401).json({ error: 'Could not update the password. Sign in again and retry.' });
    }
  });
  app.post('/messenger/messages/seen', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'Message receipts are temporarily unavailable.' });
    }

    try {
      const idToken = getBearerToken(req);
      if (!idToken) return res.status(401).json({ error: 'Sign in again to update read receipts.' });
      const decoded = await firebaseAuth.verifyIdToken(idToken);
      if (decoded.messenger !== true || typeof decoded.userKey !== 'string') {
        return res.status(403).json({ error: 'A valid messenger session is required.' });
      }
      if (!allowSeenUpdates(String(decoded.userKey))) {
        return res.status(429).json({ error: 'Please wait before updating more read receipts.' });
      }

      const keys = Array.isArray(req.body?.messageKeys) ? req.body.messageKeys : [];
      if (!keys.length || keys.length > 100 || keys.some(key => typeof key !== 'string' || !/^[A-Za-z0-9_-]{1,128}$/.test(key))) {
        return res.status(400).json({ error: 'Invalid message receipt request.' });
      }

      const updates = {};
      for (const messageKey of [...new Set(keys)]) {
        const snapshot = await firebaseDb.ref('chat/' + messageKey).once('value');
        const message = snapshot.val();
        if (!message) continue;
        const channel = String(message.channel || 'general');
        if (decoded.admin !== true && channel !== String(decoded.channel || 'general')) continue;
        updates['chat/' + messageKey + '/seenBy/' + decoded.userKey] = {
          name: String(decoded.username || '').slice(0, 100),
          seenAt: typeof timestamp === 'function' ? timestamp() : timestamp
        };
      }
      if (Object.keys(updates).length) await firebaseDb.ref().update(updates);
      return res.json({ ok: true, updated: Object.keys(updates).length });
    } catch (error) {
      console.error('Messenger read receipt update failed:', error.message);
      return res.status(401).json({ error: 'Unable to update read receipts.' });
    }
  });

  app.get('/messenger/public-settings', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'User settings are temporarily unavailable.' });
    }

    try {
      const idToken = getBearerToken(req);
      if (!idToken) return res.status(401).json({ error: 'Sign in again to view shared settings.' });
      const decoded = await firebaseAuth.verifyIdToken(idToken);
      if (decoded.messenger !== true || typeof decoded.userKey !== 'string') {
        return res.status(403).json({ error: 'A valid messenger session is required.' });
      }
      if (!allowPublicSettingsReads(String(decoded.userKey))) {
        return res.status(429).json({ error: 'Please wait before refreshing shared settings again.' });
      }

      const snapshot = await firebaseDb.ref('users').once('value');
      const source = snapshot.val() || {};
      const users = {};
      Object.entries(source).forEach(([key, value]) => {
        if (!value || typeof value !== 'object') return;
        const username = typeof value.username === 'string' && value.username.trim()
          ? value.username.trim()
          : key;
        users[key] = {
          username,
          betterUi: value.settings && value.settings.betterUi && typeof value.settings.betterUi === 'object'
            ? value.settings.betterUi
            : null
        };
      });
      return res.json({ users });
    } catch (error) {
      console.error('Shared user settings read failed:', error.message);
      return res.status(401).json({ error: 'Unable to load shared user settings.' });
    }
  });

  app.post('/messenger/reactions', async (req, res) => {
    res.setHeader('Cache-Control', 'no-store');
    if (!firebaseDb || !firebaseAuth) {
      return res.status(503).json({ error: 'Reactions are temporarily unavailable.' });
    }

    try {
      const idToken = getBearerToken(req);
      if (!idToken) return res.status(401).json({ error: 'Sign in again to react.' });
      const decoded = await firebaseAuth.verifyIdToken(idToken);
      if (decoded.messenger !== true || typeof decoded.userKey !== 'string') {
        return res.status(403).json({ error: 'A valid messenger session is required.' });
      }

      const messageKey = typeof req.body?.messageKey === 'string' ? req.body.messageKey : '';
      const emoji = typeof req.body?.emoji === 'string' ? req.body.emoji.trim() : '';
      const action = req.body?.action === 'remove' ? 'remove' : 'toggle';
      if (!/^[A-Za-z0-9_-]{1,128}$/.test(messageKey) || !emoji || emoji.length > 16) {
        return res.status(400).json({ error: 'Invalid reaction request.' });
      }

      const limiterKey = String(decoded.userKey) + ':' + messageKey;
      if (!allowReactionChanges(limiterKey)) {
        return res.status(429).json({ error: 'You are reacting too quickly. Please wait a moment.' });
      }

      const messageSnapshot = await firebaseDb.ref('chat/' + messageKey).once('value');
      const message = messageSnapshot.val();
      if (!message) return res.status(404).json({ error: 'Message not found.' });
      const messageChannel = String(message.channel || 'general');
      if (decoded.admin !== true && messageChannel !== String(decoded.channel || 'general')) {
        return res.status(403).json({ error: 'You cannot react to a message in another channel.' });
      }

      const reactionUser = String(decoded.username || '') + ':' + String(decoded.deviceUserId || decoded.uid);
      const reactionRef = firebaseDb.ref('reactions/' + messageKey);
      const transaction = await reactionRef.transaction(current => {
        const reactions = current && typeof current === 'object' ? { ...current } : {};
        const users = Array.isArray(reactions[emoji]) ? [...reactions[emoji]] : [];
        const index = users.indexOf(reactionUser);
        if (action === 'remove') {
          if (index === -1) return;
          users.splice(index, 1);
        } else if (index > -1) {
          users.splice(index, 1);
        } else {
          users.push(reactionUser);
        }
        if (users.length) reactions[emoji] = users;
        else delete reactions[emoji];
        return Object.keys(reactions).length ? reactions : null;
      });
      return res.json({ ok: true, reactions: transaction.snapshot.val() || {} });
    } catch (error) {
      console.error('Messenger reaction update failed:', error.message);
      return res.status(401).json({ error: 'Could not update this reaction. Please try again.' });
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
  migrateLegacyMessengerCredentials,
  migrateLegacyMessengerSecrets,
  migrateLegacyChatChannels,
  registerMessengerAuthRoutes
};
