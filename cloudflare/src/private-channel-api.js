import { createCipheriv, createDecipheriv, createHash, createHmac, randomBytes, timingSafeEqual } from 'node:crypto';
import { limitBucket } from './messenger-auth.js';

const ROOM_TOKEN_TTL_MS = 8 * 60 * 60 * 1000;
const RECOVERY_TOKEN_TTL_MS = 15 * 60 * 1000;
const MESSAGE_LIMIT = 500;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', Pragma: 'no-cache' }
  });
}

async function readBody(request) {
  const text = await request.text();
  if (new TextEncoder().encode(text).byteLength > 128_000) throw new Error('Request body is too large.');
  return JSON.parse(text || '{}');
}

function validEmail(value) {
  return typeof value === 'string' && value.length <= 254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value);
}

function isWrappedKey(value) {
  return value && typeof value === 'object' &&
    isBase64Url(value.iv, 16, 32) &&
    isBase64Url(value.ciphertext, 40, 128);
}

function createToken(channelId, scope, secret, additionalClaims = {}) {
  const ttl = scope === 'room' ? ROOM_TOKEN_TTL_MS : RECOVERY_TOKEN_TTL_MS;
  const payload = Buffer.from(JSON.stringify({
    channelId,
    scope,
    expiresAt: Date.now() + ttl,
    ...additionalClaims
  })).toString('base64url');
  const signature = createHmac('sha256', secret).update(payload).digest('base64url');
  return `${payload}.${signature}`;
}

function readTokenClaims(token, channelId, scope, secret) {
  if (typeof token !== 'string') return null;
  const [payload, signature, extra] = token.split('.');
  if (!payload || !signature || extra) return null;
  const expected = createHmac('sha256', secret).update(payload).digest();
  const actual = Buffer.from(signature, 'base64url');
  if (actual.length !== expected.length || !timingSafeEqual(actual, expected)) return null;
  try {
    const claims = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    return claims.channelId === channelId && claims.scope === scope &&
      Number.isFinite(claims.expiresAt) && claims.expiresAt > Date.now() ? claims : null;
  } catch (_) {
    return null;
  }
}

function roomToken(channelId, secret) {
  return createToken(channelId, 'room', secret, { nonce: randomBytes(24).toString('base64url') });
}

function verifyRoomToken(token, channelId, secret) {
  return Boolean(readTokenClaims(token, channelId, 'room', secret));
}

function recoveryEncryptionKey(secret) {
  return createHash('sha256').update('bhavishya-private-channel-key-escrow-v1:').update(secret).digest();
}

function encryptRoomKey(roomKey, secret) {
  const rawKey = Buffer.from(roomKey, 'base64url');
  if (rawKey.length !== 32) throw new Error('Invalid private channel encryption key.');
  const nonce = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', recoveryEncryptionKey(secret), nonce);
  const encrypted = Buffer.concat([cipher.update(rawKey), cipher.final()]);
  return {
    encrypted_key: encrypted.toString('base64url'),
    nonce: nonce.toString('base64url'),
    auth_tag: cipher.getAuthTag().toString('base64url')
  };
}

function decryptRoomKey(row, secret) {
  const decipher = createDecipheriv('aes-256-gcm', recoveryEncryptionKey(secret), Buffer.from(row.nonce, 'base64url'));
  decipher.setAuthTag(Buffer.from(row.auth_tag, 'base64url'));
  const key = Buffer.concat([
    decipher.update(Buffer.from(row.encrypted_key, 'base64url')),
    decipher.final()
  ]);
  if (key.length !== 32) throw new Error('Stored private channel key is invalid.');
  return key.toString('base64url');
}

function bearer(request) {
  const value = request.headers.get('Authorization') || '';
  return value.startsWith('Bearer ') ? value.slice(7) : '';
}

function validRoomId(channelId) {
  return /^p-\d{3}$/.test(String(channelId || ''));
}

function isBase64Url(value, min, max) {
  return typeof value === 'string' && value.length >= min && value.length <= max &&
    /^[A-Za-z0-9_-]+$/.test(value);
}

function timingSafeStringEqual(first, second) {
  if (typeof first !== 'string' || typeof second !== 'string') return false;
  const left = Buffer.from(first);
  const right = Buffer.from(second);
  return left.length === right.length && timingSafeEqual(left, right);
}

export async function handlePrivateChannelApi(request, env) {
  const secret = String(env.PRIVATE_CHANNEL_TOKEN_SECRET || '');
  const hatchableUrl = String(env.HATCHABLE_OTP_URL || '').replace(/\/+$/, '');
  const hatchableSecret = String(env.HATCHABLE_OTP_API_SECRET || '');
  const supabaseUrl = String(env.SUPABASE_URL || '').replace(/\/+$/, '');
  const supabaseKey = String(env.SUPABASE_SERVICE_ROLE_KEY || '');
  const url = new URL(request.url);
  const body = request.method === 'POST' || request.method === 'PUT'
    ? await readBody(request).catch(error => ({ __invalid: true, __message: error.message }))
    : null;
  if (secret.length < 32 || !hatchableUrl || !hatchableSecret) {
    return json({ error: 'Private channel service is not configured.' }, 503);
  }
  if (body?.__invalid) {
    const tooLarge = body.__message === 'Request body is too large.';
    return json({ error: tooLarge ? body.__message : 'Invalid private channel request.' }, tooLarge ? 413 : 400);
  }

  const clientIp = request.headers.get('CF-Connecting-IP') || 'unknown';
  async function rateLimit(key, maximum, message = 'Too many requests. Try again later.') {
    if (await limitBucket(env, `private:${key}:${clientIp}`, maximum)) return null;
    return json({ error: message, retryAfterSeconds: 900 }, 429);
  }
  async function hatchableOtp(action, channelId, purpose, fields = {}) {
    const response = await fetch(`${hatchableUrl}/api/otp`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${hatchableSecret}` },
      body: JSON.stringify({ action, channelId, purpose, ...fields })
    });
    const result = await response.json().catch(() => ({}));
    if (!response.ok) {
      const error = new Error(result.error || `Email verification service failed (${response.status}).`);
      error.status = response.status;
      error.retryAfterSeconds = Number(result.retryAfterSeconds) || 0;
      throw error;
    }
    return result;
  }
  async function getChannel(channelId, columns) {
    const result = await hatchableOtp('get-channel', channelId, null, { columns });
    return result.channel || null;
  }
  async function saveEscrow(channelId, roomKey, replaceExisting = false) {
    if (!supabaseUrl || !supabaseKey) throw new Error('Private channel recovery storage is not configured.');
    const wrapped = encryptRoomKey(roomKey, secret);
    const response = await fetch(`${supabaseUrl}/rest/v1/private_channel_key_escrow?on_conflict=channel_id`, {
      method: 'POST',
      headers: {
        apikey: supabaseKey,
        Authorization: `Bearer ${supabaseKey}`,
        'Content-Type': 'application/json',
        Prefer: replaceExisting ? 'resolution=merge-duplicates,return=minimal' : 'resolution=ignore-duplicates,return=minimal'
      },
      body: JSON.stringify({ channel_id: channelId, ...wrapped })
    });
    if (!response.ok) throw new Error(`Private channel recovery storage failed (${response.status}).`);
  }
  async function loadEscrow(channelId) {
    if (!supabaseUrl || !supabaseKey) throw new Error('Private channel recovery storage is not configured.');
    const response = await fetch(`${supabaseUrl}/rest/v1/private_channel_key_escrow?channel_id=eq.${encodeURIComponent(channelId)}&select=encrypted_key,nonce,auth_tag&limit=1`, {
      headers: { apikey: supabaseKey, Authorization: `Bearer ${supabaseKey}` },
      cache: 'no-store'
    });
    if (!response.ok) throw new Error(`Private channel recovery storage failed (${response.status}).`);
    const rows = await response.json();
    if (!Array.isArray(rows) || !rows[0]) {
      throw new Error('No recoverable key is saved for this channel yet. Open the channel with its current password once, then try again.');
    }
    return decryptRoomKey(rows[0], secret);
  }

  if (url.pathname === '/private-channels/challenge' && request.method === 'POST') {
    const channelId = body?.channelId;
    if (!validRoomId(channelId)) return json({ error: 'Invalid private channel code.' }, 400);
    const limited = await rateLimit(`challenge:${channelId}`, 30);
    if (limited) return limited;
    try {
      const channel = await getChannel(channelId, 'password_salt');
      return json({
        configured: Boolean(channel?.password_salt),
        salt: channel?.password_salt || createHmac('sha256', secret).update(`private-channel-challenge:${channelId}`).digest().subarray(0, 16).toString('base64url')
      });
    } catch (error) {
      console.error('Unable to prepare private channel access:', error.message);
      return json({ error: 'Unable to open this private channel.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/access' && request.method === 'POST') {
    const channelId = body?.channelId;
    const passwordVerifier = body?.passwordVerifier;
    if (!validRoomId(channelId) || !isBase64Url(passwordVerifier, 40, 128)) return json({ error: 'Invalid private channel credentials.' }, 400);
    const limited = await rateLimit(`password:${channelId}`, 10, 'Too many password attempts. Try again later.');
    if (limited) return limited;
    try {
      const channel = await getChannel(channelId, 'password_salt,password_verifier,password_wrapped_key');
      if (!channel || !timingSafeStringEqual(channel.password_verifier, passwordVerifier)) {
        return json({ error: 'Incorrect private channel password.' }, 401);
      }
      return json({
        ok: true,
        token: roomToken(channelId, secret),
        channel: { passwordSalt: channel.password_salt, passwordWrappedKey: channel.password_wrapped_key }
      });
    } catch (error) {
      console.error('Unable to authorize private channel:', error.message);
      return json({ error: 'Unable to open this private channel.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/setup/request-otp' && request.method === 'POST') {
    const channelId = body?.channelId;
    const email = typeof body?.email === 'string' ? body.email.trim().toLowerCase() : '';
    if (!validRoomId(channelId) || !validEmail(email)) return json({ error: 'Enter a valid email address.' }, 400);
    const limited = await rateLimit('request-otp', 8, 'Too many OTP requests. Try again later.');
    if (limited) return limited;
    try {
      await hatchableOtp('request', channelId, 'setup', { email });
      return json({ ok: true });
    } catch (error) {
      if (error.status === 429) return json({ error: error.message, retryAfterSeconds: error.retryAfterSeconds || 900 }, 429);
      console.error('Unable to send private channel setup OTP:', error.message);
      return json({ error: 'Unable to send the verification email.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/recovery/request' && request.method === 'POST') {
    const channelId = body?.channelId;
    if (!validRoomId(channelId)) return json({ error: 'Invalid private channel code.' }, 400);
    const limited = await rateLimit('request-otp', 8, 'Too many OTP requests. Try again later.');
    if (limited) return limited;
    try {
      const channel = await getChannel(channelId, 'email');
      if (channel) await hatchableOtp('request', channelId, 'recovery', { email: channel.email });
      return json({ ok: true });
    } catch (error) {
      if (error.status === 429) return json({ error: error.message, retryAfterSeconds: error.retryAfterSeconds || 900 }, 429);
      console.error('Unable to request private channel recovery:', error.message);
      return json({ error: 'Unable to request password recovery.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/recovery/verify' && request.method === 'POST') {
    const channelId = body?.channelId;
    const code = typeof body?.code === 'string' ? body.code : '';
    const purpose = body?.purpose || 'recovery';
    const email = typeof body?.email === 'string' ? body.email.trim().toLowerCase() : '';
    if (!validRoomId(channelId) || !['setup', 'recovery'].includes(purpose) || !/^\d{6}$/.test(code)) {
      return json({ error: 'Invalid verification code.' }, 400);
    }
    const limited = await rateLimit(`otp:${channelId}`, 10, 'Too many verification attempts. Try again later.');
    if (limited) return limited;
    try {
      const verification = await hatchableOtp('verify', channelId, purpose, { code, email });
      const resetToken = createToken(channelId, purpose === 'setup' ? 'setup' : 'recovery', secret,
        purpose === 'setup' ? { email: verification.email } : {});
      if (purpose === 'recovery') {
        const tokenHash = createHash('sha256').update(resetToken).digest('hex');
        await hatchableOtp('authorize', channelId, purpose, { tokenHash });
      }
      return json({ ok: true, resetToken });
    } catch (error) {
      if (error.status === 429) return json({ error: error.message, retryAfterSeconds: error.retryAfterSeconds || 900 }, 429);
      console.error('Unable to verify private channel OTP:', error.message);
      return json({ error: 'Unable to verify the code.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/setup' && request.method === 'POST') {
    const channelId = body?.channelId;
    const email = typeof body?.email === 'string' ? body.email.trim().toLowerCase() : '';
    const setupClaims = readTokenClaims(body?.setupToken, channelId, 'setup', secret);
    if (!validRoomId(channelId) || !setupClaims || setupClaims.email !== email ||
      !validEmail(email) ||
      !isBase64Url(body.passwordSalt, 16, 64) ||
      !isBase64Url(body.passwordVerifier, 40, 128) ||
      !isWrappedKey(body.passwordWrappedKey) ||
      !isBase64Url(body.roomKey, 43, 43) ||
      Buffer.from(body.roomKey, 'base64url').length !== 32) {
      return json({ error: 'Invalid private channel setup details.' }, 400);
    }
    try {
      const creation = await hatchableOtp('create-channel', channelId, 'setup', {
        email,
        passwordSalt: body.passwordSalt,
        passwordVerifier: body.passwordVerifier,
        passwordWrappedKey: body.passwordWrappedKey
      });
      if (!creation.created) return json({ ok: true, created: false });
      let recoveryReady = true;
      try { await saveEscrow(channelId, body.roomKey, true); }
      catch (error) {
        recoveryReady = false;
        console.error('Unable to save private channel recovery key:', error.message);
      }
      return json({ ok: true, created: true, recoveryReady }, 201);
    } catch (error) {
      if (error.status === 409) return json({ ok: true, created: false });
      console.error('Unable to set up private channel:', error.message);
      return json({ error: 'Unable to set up this private channel.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/key-escrow' && request.method === 'POST') {
    const channelId = body?.channelId;
    if (!validRoomId(channelId) || !isBase64Url(body?.roomKey, 43, 43) || !verifyRoomToken(bearer(request), channelId, secret)) {
      return json({ error: 'Invalid private channel key.' }, 400);
    }
    try {
      await saveEscrow(channelId, body.roomKey);
      return json({ ok: true });
    } catch (error) {
      console.error('Unable to escrow private channel key:', error.message);
      return json({ error: 'Unable to enable private channel password recovery.' }, 503);
    }
  }

  if (url.pathname === '/private-channels/recovery/metadata' && request.method === 'GET') {
    const channelId = url.searchParams.get('channelId') || '';
    const resetToken = bearer(request);
    if (!validRoomId(channelId) || !readTokenClaims(resetToken, channelId, 'recovery', secret)) {
      return json({ error: 'Recovery authorization expired. Verify your email again.' }, 401);
    }
    try {
      const tokenHash = createHash('sha256').update(resetToken).digest('hex');
      try { await hatchableOtp('check', channelId, 'recovery', { tokenHash }); }
      catch (_) { return json({ error: 'Recovery authorization expired. Verify your email again.' }, 401); }
      return json({ roomKey: await loadEscrow(channelId) });
    } catch (error) {
      console.error('Unable to load private channel recovery metadata:', error.message);
      return json({ error: 'Unable to recover this private channel.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/recovery/reset' && request.method === 'POST') {
    const channelId = body?.channelId;
    const resetToken = typeof body?.resetToken === 'string' ? body.resetToken : '';
    if (!validRoomId(channelId) || !readTokenClaims(resetToken, channelId, 'recovery', secret) ||
      !isBase64Url(body?.passwordSalt, 16, 64) ||
      !isBase64Url(body?.passwordVerifier, 40, 128) ||
      !isWrappedKey(body?.passwordWrappedKey)) {
      return json({ error: 'Invalid password reset details.' }, 400);
    }
    try {
      const tokenHash = createHash('sha256').update(resetToken).digest('hex');
      await hatchableOtp('reset-password', channelId, 'recovery', {
        tokenHash,
        passwordSalt: body.passwordSalt,
        passwordVerifier: body.passwordVerifier,
        passwordWrappedKey: body.passwordWrappedKey
      });
      return json({ ok: true, token: roomToken(channelId, secret) });
    } catch (error) {
      if (error.status === 401) return json({ error: 'Recovery authorization expired. Verify your email again.' }, 401);
      console.error('Unable to reset private channel password:', error.message);
      return json({ error: 'Unable to reset the private channel password.' }, 502);
    }
  }

  if (url.pathname === '/private-channels/messages' && request.method === 'GET') {
    const channelId = url.searchParams.get('channelId') || '';
    if (!validRoomId(channelId) || !verifyRoomToken(bearer(request), channelId, secret)) {
      return json({ error: 'Private channel authorization expired. Enter the room password again.' }, 401);
    }
    const after = url.searchParams.get('after') || '';
    const afterId = url.searchParams.get('afterId') || '';
    const requestedLimit = Number(url.searchParams.get('limit') || MESSAGE_LIMIT);
    if (!Number.isInteger(requestedLimit) || requestedLimit < 1 || requestedLimit > MESSAGE_LIMIT) {
      return json({ error: 'Invalid message limit.' }, 400);
    }
    const limit = requestedLimit;
    const afterTime = after ? Date.parse(after) : 0;
    if (after && !Number.isFinite(afterTime)) return json({ error: 'Invalid message cursor.' }, 400);
    if (afterId && !/^[A-Za-z0-9_-]{1,120}$/.test(afterId)) return json({ error: 'Invalid message cursor.' }, 400);
    const rows = after
      ? await env.DB.prepare(`SELECT message_id,created_at,iv,ciphertext FROM private_channel_messages
          WHERE storage_key=? AND (created_at>? OR (created_at=? AND message_id>?))
          ORDER BY created_at ASC,message_id ASC LIMIT ?`)
          .bind(channelId, afterTime, afterTime, afterId || '', limit).all()
      : await env.DB.prepare(`SELECT message_id,created_at,iv,ciphertext FROM private_channel_messages
          WHERE storage_key=? ORDER BY created_at DESC,message_id DESC LIMIT ?`)
          .bind(channelId, limit).all();
    const messages = [...rows.results].reverse().map(row => ({
      message_id: row.message_id,
      iv: row.iv,
      ciphertext: row.ciphertext,
      created_at: new Date(row.created_at).toISOString()
    }));
    return json({ messages });
  }

  if (url.pathname === '/private-channels/messages' && request.method === 'POST') {
    const channelId = body?.channelId;
    if (!validRoomId(channelId) || !verifyRoomToken(bearer(request), channelId, secret)) return json({ error: 'Private channel authorization expired.' }, 401);
    if (typeof body.messageId !== 'string' || !/^[A-Za-z0-9_-]{1,120}$/.test(body.messageId) ||
      !isBase64Url(body.iv, 16, 32) || !isBase64Url(body.ciphertext, 1, 90000)) {
      return json({ error: 'Invalid encrypted message.' }, 400);
    }
    const now = Date.now();
    const result = await env.DB.prepare(`INSERT OR IGNORE INTO private_channel_messages
      (storage_key,message_id,created_at,iv,ciphertext) VALUES (?,?,?,?,?)`)
      .bind(channelId, body.messageId, now, body.iv, body.ciphertext).run();
    if (!result.meta?.changes) return json({ error: 'A message with this id already exists.' }, 409);
    return json({ ok: true }, 201);
  }

  const messageMatch = url.pathname.match(/^\/private-channels\/messages\/([^/]+)$/);
  if (messageMatch) {
    const channelId = request.method === 'DELETE'
      ? url.searchParams.get('channelId') || ''
      : body?.channelId || '';
    const messageId = messageMatch[1];
    if (!validRoomId(channelId) || !verifyRoomToken(bearer(request), channelId, secret)) return json({ error: 'Private channel authorization expired.' }, 401);
    if (request.method === 'PUT' && (!isBase64Url(body?.iv, 16, 32) || !isBase64Url(body?.ciphertext, 1, 90000))) {
      return json({ error: 'Invalid encrypted message.' }, 400);
    }
    if (request.method === 'PUT') {
      const result = await env.DB.prepare('UPDATE private_channel_messages SET iv=?,ciphertext=? WHERE storage_key=? AND message_id=?')
        .bind(body.iv, body.ciphertext, channelId, messageId).run();
      return result.meta?.changes ? json({ ok: true }) : json({ error: 'Private message not found.' }, 404);
    }
    if (request.method === 'DELETE') {
      const result = await env.DB.prepare('DELETE FROM private_channel_messages WHERE storage_key=? AND message_id=?')
        .bind(channelId, messageId).run();
      return result.meta?.changes ? json({ ok: true }) : json({ error: 'Private message not found.' }, 404);
    }
  }

  if (url.pathname === '/private-channels/messages' && request.method === 'DELETE') {
    const channelId = url.searchParams.get('channelId') || '';
    if (!validRoomId(channelId) || !verifyRoomToken(bearer(request), channelId, secret)) return json({ error: 'Private channel authorization expired.' }, 401);
    await env.DB.prepare('DELETE FROM private_channel_messages WHERE storage_key=?').bind(channelId).run();
    return json({ ok: true });
  }

  return json({ error: 'Private channel route not found.' }, 404);
}
