const crypto = require('crypto');

const CHANNEL_ID_PATTERN = /^p-\d{3}$/;
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const MAX_OTP_ATTEMPTS = 5;
const ROOM_TOKEN_LIFETIME_MS = 8 * 60 * 60 * 1000;
const RECOVERY_TOKEN_LIFETIME_MS = 15 * 60 * 1000;
const MESSAGE_LIMIT = 500;

function isBase64Url(value, minLength, maxLength) {
  return typeof value === 'string' &&
    value.length >= minLength &&
    value.length <= maxLength &&
    /^[A-Za-z0-9_-]+$/.test(value);
}

function isWrappedKey(value) {
  return value && typeof value === 'object' &&
    isBase64Url(value.iv, 16, 32) &&
    isBase64Url(value.ciphertext, 40, 128);
}

function timingSafeStringEqual(first, second) {
  if (typeof first !== 'string' || typeof second !== 'string') return false;
  const firstBuffer = Buffer.from(first);
  const secondBuffer = Buffer.from(second);
  return firstBuffer.length === secondBuffer.length &&
    crypto.timingSafeEqual(firstBuffer, secondBuffer);
}

function encodeTokenPart(value) {
  return Buffer.from(JSON.stringify(value)).toString('base64url');
}

function createToken(channelId, scope, secret, additionalClaims = {}) {
  const payload = encodeTokenPart({
    channelId,
    scope,
    expiresAt: Date.now() + (scope === 'room' ? ROOM_TOKEN_LIFETIME_MS : RECOVERY_TOKEN_LIFETIME_MS),
    ...additionalClaims
  });
  const signature = crypto.createHmac('sha256', secret).update(payload).digest('base64url');
  return `${payload}.${signature}`;
}

function readTokenClaims(token, channelId, scope, secret) {
  if (typeof token !== 'string') return false;
  const [payload, signature, extra] = token.split('.');
  if (!payload || !signature || extra) return false;

  const expected = crypto.createHmac('sha256', secret).update(payload).digest('base64url');
  if (!timingSafeStringEqual(signature, expected)) return false;

  try {
    const claims = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    return claims.channelId === channelId &&
      claims.scope === scope &&
      Number.isFinite(claims.expiresAt) &&
      claims.expiresAt > Date.now()
      ? claims
      : false;
  } catch {
    return false;
  }
}

function verifyToken(token, channelId, scope, secret) {
  return Boolean(readTokenClaims(token, channelId, scope, secret));
}

function getBearerToken(req) {
  const header = req.get('authorization') || '';
  return header.startsWith('Bearer ') ? header.slice(7) : '';
}

function validRoomId(value) {
  return typeof value === 'string' && CHANNEL_ID_PATTERN.test(value);
}

function getClientIp(req) {
  return String(req.ip || req.socket?.remoteAddress || 'unknown');
}

function createRateLimiter(windowMs, maxRequests) {
  const requests = new Map();
  return (key) => {
    const now = Date.now();
    const current = requests.get(key);
    if (!current || now - current.startedAt >= windowMs) {
      requests.set(key, { startedAt: now, count: 1 });
      return true;
    }
    if (current.count >= maxRequests) return false;
    current.count += 1;
    return true;
  };
}

function registerPrivateChannelRoutes(app, config) {
  const request = config.fetch || global.fetch;
  const firebaseDb = config.firebaseDb || null;
  const firebaseTimestamp = config.firebaseTimestamp;
  const tokenSecret = config.tokenSecret || '';
  const hatchableOtpUrl = String(config.hatchableOtpUrl || '').replace(/\/+$/, '');
  const hatchableOtpApiSecret = config.hatchableOtpApiSecret || '';
  const supabaseUrl = String(config.supabaseUrl || '').replace(/\/+$/, '');
  const supabaseServiceRoleKey = config.supabaseServiceRoleKey || '';
  const checkPasswordRate = createRateLimiter(15 * 60 * 1000, 10);
  const checkOtpRate = createRateLimiter(15 * 60 * 1000, 10);
  const requestOtpRate = createRateLimiter(15 * 60 * 1000, 8);
  const challengeRate = createRateLimiter(15 * 60 * 1000, 30);

  function isConfigured() {
    return Boolean(
      typeof request === 'function' &&
      hatchableOtpUrl &&
      hatchableOtpApiSecret &&
      firebaseDb &&
      tokenSecret.length >= 32
    );
  }

  function requireConfig(res) {
    res.setHeader('Cache-Control', 'no-store');
    res.setHeader('Pragma', 'no-cache');
    if (isConfigured()) return true;
    res.status(503).json({ error: 'Private channels are not configured on the server.' });
    return false;
  }

  function requireSupabaseEscrow(res) {
    if (supabaseUrl && supabaseServiceRoleKey && tokenSecret.length >= 32) return true;
    res.status(503).json({ error: 'Private channel recovery storage is not configured on the server.' });
    return false;
  }

  function escrowEncryptionKey() {
    return crypto.createHash('sha256')
      .update('bhavishya-private-channel-key-escrow-v1:')
      .update(tokenSecret)
      .digest();
  }

  function encryptRoomKey(roomKey) {
    const rawKey = Buffer.from(roomKey, 'base64url');
    if (rawKey.length !== 32) throw new Error('Invalid private channel encryption key.');
    const nonce = crypto.randomBytes(12);
    const cipher = crypto.createCipheriv('aes-256-gcm', escrowEncryptionKey(), nonce);
    const encryptedKey = Buffer.concat([cipher.update(rawKey), cipher.final()]);
    return {
      encrypted_key: encryptedKey.toString('base64url'),
      nonce: nonce.toString('base64url'),
      auth_tag: cipher.getAuthTag().toString('base64url')
    };
  }

  async function supabaseRest(path, { method = 'GET', body, prefer } = {}) {
    const headers = {
      apikey: supabaseServiceRoleKey,
      Authorization: `Bearer ${supabaseServiceRoleKey}`
    };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (prefer) headers.Prefer = prefer;
    const response = await request(`${supabaseUrl}/rest/v1/${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    if (!response.ok) throw new Error(`Supabase key storage request failed (${response.status}).`);
    if (response.status === 204) return null;
    if (typeof response.text === 'function') {
      const text = await response.text();
      return text ? JSON.parse(text) : null;
    }
    return response.json();
  }

  async function storeRoomKey(channelId, roomKey, replaceExisting = false) {
    const wrapped = encryptRoomKey(roomKey);
    await supabaseRest('private_channel_key_escrow?on_conflict=channel_id', {
      method: 'POST',
      body: { channel_id: channelId, ...wrapped },
      prefer: replaceExisting
        ? 'resolution=merge-duplicates,return=minimal'
        : 'resolution=ignore-duplicates,return=minimal'
    });
  }

  async function loadRoomKey(channelId) {
    const rows = await supabaseRest(
      `private_channel_key_escrow?channel_id=eq.${encodeURIComponent(channelId)}&select=encrypted_key,nonce,auth_tag&limit=1`
    );
    const row = Array.isArray(rows) ? rows[0] : null;
    if (!row) throw new Error('No recoverable key is saved for this channel yet. Open the channel with its current password once, then try again.');
    const decipher = crypto.createDecipheriv(
      'aes-256-gcm',
      escrowEncryptionKey(),
      Buffer.from(row.nonce, 'base64url')
    );
    decipher.setAuthTag(Buffer.from(row.auth_tag, 'base64url'));
    const rawKey = Buffer.concat([
      decipher.update(Buffer.from(row.encrypted_key, 'base64url')),
      decipher.final()
    ]);
    if (rawKey.length !== 32) throw new Error('Stored private channel key is invalid.');
    return rawKey.toString('base64url');
  }

  async function hatchableOtp(action, channelId, purpose, fields = {}) {
    const response = await request(`${hatchableOtpUrl}/api/otp`, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${hatchableOtpApiSecret}`
      },
      body: JSON.stringify({ action, channelId, purpose, ...fields })
    });
    const body = await response.json().catch(() => ({}));
    if (!response.ok) {
      const error = new Error(body.error || `Hatchable OTP request failed (${response.status}).`);
      error.status = response.status;
      error.retryAfterSeconds = Number(body.retryAfterSeconds) || 0;
      throw error;
    }
    return body;
  }

  async function getChannel(channelId, columns = '*') {
    const result = await hatchableOtp('get-channel', channelId, null, { columns });
    return result.channel || null;
  }

  function getPrivateMessagesRef(channelId) {
    const storageKey = crypto.createHmac('sha256', tokenSecret)
      .update(`private-channel-messages:${channelId}`)
      .digest('base64url');
    return firebaseDb.ref(`privateChannelMessages/${storageKey}`);
  }

  async function sendOtp(channelId, email, purpose) {
    await hatchableOtp('request', channelId, purpose, { email });
  }

  function requireRoomToken(req, res, channelId, scope = 'room') {
    if (!validRoomId(channelId)) {
      res.status(400).json({ error: 'Invalid private channel code.' });
      return false;
    }
    if (!verifyToken(getBearerToken(req), channelId, scope, tokenSecret)) {
      res.status(401).json({ error: 'Private channel authorization expired. Enter the room password again.' });
      return false;
    }
    return true;
  }

  app.post('/private-channels/setup', async (req, res) => {
    if (!requireConfig(res)) return;
    const body = req.body || {};
    const channelId = body.channelId;
    const email = typeof body.email === 'string' ? body.email.trim().toLowerCase() : '';
    const setupClaims = readTokenClaims(body.setupToken, channelId, 'setup', tokenSecret);

    if (!validRoomId(channelId) || !setupClaims || setupClaims.email !== email ||
      !EMAIL_PATTERN.test(email) || email.length > 254 ||
      !isBase64Url(body.passwordSalt, 16, 64) ||
      !isBase64Url(body.passwordVerifier, 40, 128) ||
      !isWrappedKey(body.passwordWrappedKey) ||
      !isBase64Url(body.roomKey, 43, 43) ||
      Buffer.from(body.roomKey, 'base64url').length !== 32) {
      return res.status(400).json({ error: 'Invalid private channel setup details.' });
    }
    if (!requireSupabaseEscrow(res)) return;

    try {
      const creation = await hatchableOtp('create-channel', channelId, 'setup', {
        email,
        passwordSalt: body.passwordSalt,
        passwordVerifier: body.passwordVerifier,
        passwordWrappedKey: body.passwordWrappedKey
      });
      if (!creation.created) return res.json({ ok: true, created: false });
      let recoveryReady = true;
      try {
        await storeRoomKey(channelId, body.roomKey, true);
      } catch (error) {
        recoveryReady = false;
        console.error('Unable to save private channel recovery key:', error.message);
      }
      return res.status(201).json({ ok: true, created: true, recoveryReady });
    } catch (error) {
      if (error.status === 409) {
        return res.json({ ok: true, created: false });
      }
      console.error('Unable to set up private channel:', error.message);
      return res.status(500).json({ error: 'Unable to set up this private channel.' });
    }
  });

  app.post('/private-channels/key-escrow', async (req, res) => {
    if (!requireConfig(res) || !requireSupabaseEscrow(res)) return;
    const body = req.body || {};
    const channelId = body.channelId;
    if (!validRoomId(channelId) || !isBase64Url(body.roomKey, 43, 43) ||
      Buffer.from(body.roomKey, 'base64url').length !== 32) {
      return res.status(400).json({ error: 'Invalid private channel key.' });
    }
    if (!requireRoomToken(req, res, channelId)) return;

    try {
      await storeRoomKey(channelId, body.roomKey);
      return res.json({ ok: true });
    } catch (error) {
      console.error('Unable to escrow private channel key:', error.message);
      return res.status(500).json({ error: 'Unable to enable private channel password recovery.' });
    }
  });

  app.post('/private-channels/access', async (req, res) => {
    if (!requireConfig(res)) return;
    const { channelId, passwordVerifier } = req.body || {};
    if (!validRoomId(channelId) || !isBase64Url(passwordVerifier, 40, 128)) {
      return res.status(400).json({ error: 'Invalid private channel credentials.' });
    }
    if (!checkPasswordRate(`${getClientIp(req)}:${channelId}`)) {
      return res.status(429).json({ error: 'Too many password attempts. Try again later.' });
    }

    try {
      const channel = await getChannel(
        channelId,
        'password_salt,password_verifier,password_wrapped_key'
      );
      if (!channel || !timingSafeStringEqual(passwordVerifier, channel.password_verifier)) {
        return res.status(401).json({ error: 'Incorrect private channel password.' });
      }
      return res.json({
        ok: true,
        token: createToken(channelId, 'room', tokenSecret),
        channel: {
          passwordSalt: channel.password_salt,
          passwordWrappedKey: channel.password_wrapped_key
        }
      });
    } catch (error) {
      console.error('Unable to authorize private channel:', error.message);
      return res.status(500).json({ error: 'Unable to open this private channel.' });
    }
  });

  app.post('/private-channels/challenge', async (req, res) => {
    if (!requireConfig(res)) return;
    const { channelId } = req.body || {};
    if (!validRoomId(channelId)) {
      return res.status(400).json({ error: 'Invalid private channel code.' });
    }
    if (!challengeRate(getClientIp(req))) {
      return res.status(429).json({ error: 'Too many requests. Try again later.' });
    }

    try {
      const channel = await getChannel(channelId, 'password_salt');
      return res.json({
        // Hatchable may have an OTP record before a private channel is set up.
        // A password salt is only written when the private-channel setup finishes.
        configured: Boolean(channel?.password_salt),
        salt: channel?.password_salt || crypto.createHmac('sha256', tokenSecret)
          .update(`private-channel-challenge:${channelId}`)
          .digest()
          .subarray(0, 16)
          .toString('base64url')
      });
    } catch (error) {
      console.error('Unable to prepare private channel access:', error.message);
      return res.status(500).json({ error: 'Unable to open this private channel.' });
    }
  });

  app.post('/private-channels/setup/request-otp', async (req, res) => {
      if (!requireConfig(res)) return;
    const body = req.body || {};
    const channelId = body.channelId;
    const email = typeof body.email === 'string' ? body.email.trim().toLowerCase() : '';
    if (!validRoomId(channelId) || !EMAIL_PATTERN.test(email) || email.length > 254) {
      return res.status(400).json({ error: 'Enter a valid email address.' });
    }
    if (!requestOtpRate(getClientIp(req))) {
      return res.status(429).json({ error: 'Too many OTP requests. Try again later.', retryAfterSeconds: 900 });
    }

    try {
      await sendOtp(channelId, email, 'setup');
      return res.json({ ok: true });
    } catch (error) {
      if (error.status === 429) {
        return res.status(429).json({ error: error.message, retryAfterSeconds: error.retryAfterSeconds });
      }
      console.error('Unable to send private channel setup OTP:', error.message);
      return res.status(502).json({ error: 'Unable to send the verification email.' });
    }
  });

  app.post('/private-channels/recovery/request', async (req, res) => {
    if (!requireConfig(res)) return;
    const { channelId } = req.body || {};
    if (!validRoomId(channelId)) {
      return res.status(400).json({ error: 'Invalid private channel code.' });
    }
    if (!requestOtpRate(getClientIp(req))) {
      return res.status(429).json({ error: 'Too many OTP requests. Try again later.', retryAfterSeconds: 900 });
    }

    try {
      const channel = await getChannel(channelId, 'email');
      if (channel) await sendOtp(channelId, channel.email, 'recovery');
      return res.json({ ok: true });
    } catch (error) {
      if (error.status === 429) {
        return res.status(429).json({ error: error.message, retryAfterSeconds: error.retryAfterSeconds });
      }
      console.error('Unable to request private channel recovery:', error.message);
      return res.status(500).json({ error: 'Unable to request password recovery.' });
    }
  });

  app.post('/private-channels/recovery/verify', async (req, res) => {
    if (!requireConfig(res)) return;
    const { channelId, code, purpose = 'recovery', email } = req.body || {};
    const normalizedEmail = typeof email === 'string' ? email.trim().toLowerCase() : '';
    if (!validRoomId(channelId) || !['setup', 'recovery'].includes(purpose) ||
      typeof code !== 'string' || !/^\d{6}$/.test(code)) {
      return res.status(400).json({ error: 'Invalid verification code.' });
    }
    if (!checkOtpRate(`${getClientIp(req)}:${channelId}`)) {
      return res.status(429).json({ error: 'Too many verification attempts. Try again later.' });
    }

    try {
      const verification = await hatchableOtp('verify', channelId, purpose, {
        code,
        email: normalizedEmail
      });
      const resetToken = createToken(
        channelId,
        purpose === 'setup' ? 'setup' : 'recovery',
        tokenSecret,
        purpose === 'setup' ? { email: verification.email } : {}
      );
      const tokenHash = crypto.createHash('sha256').update(resetToken).digest('hex');
      if (purpose === 'recovery') {
        await hatchableOtp('authorize', channelId, purpose, { tokenHash });
      }
      return res.json({
        ok: true,
        resetToken
      });
    } catch (error) {
      console.error('Unable to verify private channel OTP:', error.message);
      return res.status(500).json({ error: 'Unable to verify the code.' });
    }
  });

  app.get('/private-channels/recovery/metadata', async (req, res) => {
    if (!requireConfig(res) || !requireSupabaseEscrow(res)) return;
    const channelId = String(req.query.channelId || '');
    const resetToken = getBearerToken(req);
    if (!validRoomId(channelId) || !verifyToken(resetToken, channelId, 'recovery', tokenSecret)) {
      return res.status(401).json({ error: 'Recovery authorization expired. Verify your email again.' });
    }

    try {
      const tokenHash = crypto.createHash('sha256').update(resetToken).digest('hex');
      try {
        await hatchableOtp('check', channelId, 'recovery', { tokenHash });
      } catch {
        return res.status(401).json({ error: 'Recovery authorization expired. Verify your email again.' });
      }

      const roomKey = await loadRoomKey(channelId);
      return res.json({ roomKey });
    } catch (error) {
      console.error('Unable to load private channel recovery metadata:', error.message);
      return res.status(500).json({ error: 'Unable to recover this private channel.' });
    }
  });

  app.post('/private-channels/recovery/reset', async (req, res) => {
    if (!requireConfig(res)) return;
    const body = req.body || {};
    const { channelId } = body;
    if (!validRoomId(channelId) ||
      !verifyToken(body.resetToken, channelId, 'recovery', tokenSecret) ||
      !isBase64Url(body.passwordSalt, 16, 64) ||
      !isBase64Url(body.passwordVerifier, 40, 128) ||
      !isWrappedKey(body.passwordWrappedKey)) {
      return res.status(400).json({ error: 'Invalid password reset details.' });
    }

    try {
      const resetTokenHash = crypto.createHash('sha256').update(body.resetToken).digest('hex');
      try {
        await hatchableOtp('reset-password', channelId, 'recovery', {
          tokenHash: resetTokenHash,
          passwordSalt: body.passwordSalt,
          passwordVerifier: body.passwordVerifier,
          passwordWrappedKey: body.passwordWrappedKey
        });
      } catch {
        return res.status(401).json({ error: 'Recovery authorization expired. Verify your email again.' });
      }
      return res.json({ ok: true, token: createToken(channelId, 'room', tokenSecret) });
    } catch (error) {
      console.error('Unable to reset private channel password:', error.message);
      return res.status(500).json({ error: 'Unable to reset the private channel password.' });
    }
  });

  app.get('/private-channels/messages', async (req, res) => {
    if (!requireConfig(res)) return;
    const channelId = String(req.query.channelId || '');
    if (!requireRoomToken(req, res, channelId)) return;
    const after = String(req.query.after || '');
    const afterId = String(req.query.afterId || '');
    if (after && !Number.isFinite(Date.parse(after))) {
      return res.status(400).json({ error: 'Invalid message cursor.' });
    }
    if (afterId && !/^[A-Za-z0-9_-]{1,120}$/.test(afterId)) {
      return res.status(400).json({ error: 'Invalid message cursor.' });
    }
    const requestedLimit = req.query.limit === undefined ? MESSAGE_LIMIT : Number(req.query.limit);
    if (!Number.isInteger(requestedLimit) || requestedLimit < 1 || requestedLimit > MESSAGE_LIMIT) {
      return res.status(400).json({ error: 'Invalid message limit.' });
    }

    try {
      const hasCursor = Boolean(after);
      const afterTimestamp = hasCursor ? Date.parse(after) : 0;
      let query = getPrivateMessagesRef(channelId).orderByChild('createdAt');
      if (hasCursor) {
        query = afterId
          ? query.startAt(afterTimestamp, afterId).limitToFirst(requestedLimit)
          : query.startAt(afterTimestamp).limitToFirst(requestedLimit);
      } else {
        query = query.limitToLast(requestedLimit);
      }
      const snapshot = await query.once('value');
      const messages = [];
      snapshot.forEach(child => {
        const message = child.val();
        const createdAt = Number(message?.createdAt);
        const isAfterCursor = !hasCursor || createdAt > afterTimestamp ||
          (createdAt === afterTimestamp && (!afterId || String(child.key) > afterId));
        if (!message || !Number.isFinite(createdAt) || !isAfterCursor ||
          !isBase64Url(message.iv, 16, 32) ||
          !isBase64Url(message.ciphertext, 1, 90000)) {
          return;
        }
        messages.push({
          message_id: child.key,
          iv: message.iv,
          ciphertext: message.ciphertext,
          created_at: new Date(createdAt).toISOString()
        });
      });
      return res.json({ messages });
    } catch (error) {
      console.error('Unable to load private channel messages:', error.message);
      return res.status(500).json({ error: 'Unable to load private channel messages.' });
    }
  });

  app.post('/private-channels/messages', async (req, res) => {
    if (!requireConfig(res)) return;
    const body = req.body || {};
    if (!requireRoomToken(req, res, body.channelId)) return;
    if (typeof body.messageId !== 'string' || !/^[A-Za-z0-9_-]{1,120}$/.test(body.messageId) ||
      !isBase64Url(body.iv, 16, 32) ||
      !isBase64Url(body.ciphertext, 1, 90000)) {
      return res.status(400).json({ error: 'Invalid encrypted message.' });
    }

    try {
      const messageRef = getPrivateMessagesRef(body.channelId).child(body.messageId);
      const result = await messageRef.transaction(current => current ? undefined : {
        iv: body.iv,
        ciphertext: body.ciphertext,
        createdAt: firebaseTimestamp || Date.now()
      });
      if (!result.committed) return res.status(409).json({ error: 'A message with this id already exists.' });
      return res.status(201).json({ ok: true });
    } catch (error) {
      console.error('Unable to save private channel message:', error.message);
      return res.status(500).json({ error: 'Unable to send the private message.' });
    }
  });

  app.put('/private-channels/messages/:messageId', async (req, res) => {
    if (!requireConfig(res)) return;
    const channelId = String(req.body?.channelId || '');
    const messageId = String(req.params.messageId || '');
    if (!requireRoomToken(req, res, channelId)) return;
    if (!/^[A-Za-z0-9_-]{1,120}$/.test(messageId) ||
      !isBase64Url(req.body?.iv, 16, 32) ||
      !isBase64Url(req.body?.ciphertext, 1, 90000)) {
      return res.status(400).json({ error: 'Invalid encrypted message.' });
    }
    try {
      const messageRef = getPrivateMessagesRef(channelId).child(messageId);
      const existing = await messageRef.once('value');
      if (!existing.exists()) return res.status(404).json({ error: 'Private message not found.' });
      await messageRef.update({ iv: req.body.iv, ciphertext: req.body.ciphertext });
      return res.json({ ok: true });
    } catch (error) {
      console.error('Unable to edit private channel message:', error.message);
      return res.status(500).json({ error: 'Unable to update the private message.' });
    }
  });

  app.delete('/private-channels/messages/:messageId', async (req, res) => {
    if (!requireConfig(res)) return;
    const channelId = String(req.query.channelId || '');
    const messageId = String(req.params.messageId || '');
    if (!requireRoomToken(req, res, channelId)) return;
    if (!/^[A-Za-z0-9_-]{1,120}$/.test(messageId)) {
      return res.status(400).json({ error: 'Invalid private message id.' });
    }
    try {
      const messageRef = getPrivateMessagesRef(channelId).child(messageId);
      const existing = await messageRef.once('value');
      if (!existing.exists()) return res.status(404).json({ error: 'Private message not found.' });
      await messageRef.remove();
      return res.json({ ok: true });
    } catch (error) {
      console.error('Unable to delete private channel message:', error.message);
      return res.status(500).json({ error: 'Unable to delete the private message.' });
    }
  });

  app.delete('/private-channels/messages', async (req, res) => {
    if (!requireConfig(res)) return;
    const channelId = String(req.query.channelId || '');
    if (!requireRoomToken(req, res, channelId)) return;
    try {
      await getPrivateMessagesRef(channelId).remove();
      return res.json({ ok: true });
    } catch (error) {
      console.error('Unable to clear private channel messages:', error.message);
      return res.status(500).json({ error: 'Unable to clear private channel messages.' });
    }
  });
}

module.exports = {
  registerPrivateChannelRoutes,
  validRoomId,
  verifyToken
};
