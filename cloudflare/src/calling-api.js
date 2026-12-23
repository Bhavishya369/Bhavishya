import { createHash, createHmac, randomBytes, scrypt as scryptCallback } from 'node:crypto';
import { promisify } from 'node:util';
import { constantTimeEqual, issueSession, revokeSession, verifyWorkerSession } from './sessions.js';
import { verifyFirebaseIdToken } from './rtdb-api.js';
import { createGoogleNonce, consumeGoogleNonce, verifyGoogleIdToken } from './google-oidc.js';
import { limitBucket } from './messenger-auth.js';
import { issueNativeLinkCode, resolveNativeLinkCode } from './native-link-codes.js';

const scrypt = promisify(scryptCallback);
const SCRYPT_OPTIONS = { N: 32768, r: 8, p: 1, maxmem: 64 * 1024 * 1024 };
const DUMMY_CALLING_SALT = Buffer.alloc(16, 31).toString('base64url');
const DUMMY_CALLING_HASH = Buffer.alloc(64).toString('base64url');
const DESKTOP_DEVICE_SECRET_PATTERN = /^[A-Za-z0-9_-]{43}$/;
const CALLING_DEVICE_ID_PATTERN = /^[a-zA-Z0-9_-]{12,80}$/;

function validOneSignalPlayerId(value) {
  return typeof value === 'string' && /^[0-9a-f-]{20,80}$/i.test(value);
}

export async function sendIncomingCallPush(env, call) {
  const rows = await env.DB.prepare('SELECT device_json FROM calling_devices WHERE uid=?')
    .bind(call.recipientUid).all();
  const playerIds = new Set();
  for (const row of rows.results || []) {
    try {
      const device = JSON.parse(row.device_json || '{}');
      if (validOneSignalPlayerId(device.playerId)) playerIds.add(device.playerId);
    } catch (_) {}
  }
  if (!playerIds.size) {
    console.warn('Incoming call push skipped: recipient has no registered OneSignal device.');
    return { sent: false, reason: 'no_registered_devices' };
  }

  const appId = String(env.ONESIGNAL_APP_ID || env.ONE_SIGNAL_APP_ID || '');
  const restApiKey = String(env.ONESIGNAL_REST_API_KEY || env.ONE_SIGNAL_REST_API_KEY || '');
  if (!appId || !restApiKey) {
    console.error('Incoming call push unavailable: OneSignal is not configured.');
    return { sent: false, reason: 'push_not_configured' };
  }

  const callUrl = String(env.CALLING_APP_URL || 'https://bhavishya369.github.io/Bhavishya/login.html');
  const payload = {
    app_id: appId,
    include_player_ids: [...playerIds],
    headings: { en: `${call.callerName || 'Bhavishya user'} is calling` },
    contents: { en: `Incoming ${call.type === 'video' ? 'video' : 'voice'} call` },
    data: {
      callId: call.callId,
      callType: call.type,
      url: callUrl
    },
    url: callUrl,
    priority: 10,
    ttl: 45
  };

  const response = await fetch('https://onesignal.com/api/v1/notifications', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      Authorization: `Basic ${restApiKey}`
    },
    body: JSON.stringify(payload)
  });
  const result = await response.json().catch(() => ({}));
  if (!response.ok || result.errors) {
    console.error('OneSignal rejected incoming call push:', response.status);
    return { sent: false, reason: 'provider_rejected' };
  }
  return { sent: true, recipients: Number(result.recipients || playerIds.size) };
}

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', Pragma: 'no-cache' }
  });
}

async function readBody(request) {
  const text = await request.text();
  if (new TextEncoder().encode(text).byteLength > 32_768) throw new Error('Request body is too large.');
  return JSON.parse(text || '{}');
}

function getBearer(request) {
  const header = request.headers.get('Authorization') || '';
  return header.startsWith('Bearer ') ? header.slice(7) : '';
}

async function sessionClaims(request, env) {
  const token = getBearer(request);
  const worker = await verifyWorkerSession(token, env);
  if (worker?.calling === true && typeof worker.uid === 'string') return worker;
  const firebase = await verifyFirebaseIdToken(token);
  if (firebase?.sub) return {
    calling: true,
    uid: String(firebase.uid || firebase.sub),
    name: String(firebase.name || firebase.email || 'Bhavishya user').slice(0, 100),
    email: String(firebase.email || '').slice(0, 254),
    picture: String(firebase.picture || '').slice(0, 1000)
  };
  return null;
}

function hashDesktopDeviceSecret(secret) {
  return createHash('sha256').update(secret).digest('hex');
}

function isDesktopDeviceAuthorized(device, deviceId, secret) {
  return Boolean(device && device.device_id === deviceId && DESKTOP_DEVICE_SECRET_PATTERN.test(secret) &&
    typeof device.secret_hash === 'string' && /^[a-f0-9]{64}$/.test(device.secret_hash) &&
    constantTimeEqual(hashDesktopDeviceSecret(secret), device.secret_hash));
}

async function handleNativeLinkClaim(request, env) {
  let body;
  try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid device-pairing request.' }, 400); }
  const code = typeof body.code === 'string' ? body.code.replace(/\s+/g, '') : '';
  const deviceId = typeof body.deviceId === 'string' ? body.deviceId : '';
  const platform = body.platform === 'windows' ? 'windows' : body.platform === 'android' ? 'android' : '';
  const playerId = typeof body.playerId === 'string' ? body.playerId : '';
  const deviceSecret = typeof body.deviceSecret === 'string' ? body.deviceSecret : '';
  if (!/^[A-Za-z0-9_-]{40,50}$/.test(code)) return json({ error: 'Invalid or expired pairing code.' }, 400);
  if (!CALLING_DEVICE_ID_PATTERN.test(deviceId) || !platform) return json({ error: 'Invalid calling device.' }, 400);
  if (platform === 'windows' && !DESKTOP_DEVICE_SECRET_PATTERN.test(deviceSecret)) {
    return json({ error: 'Invalid Windows device credentials.' }, 400);
  }
  if (platform === 'android' && !/^[0-9a-f-]{20,80}$/i.test(playerId)) {
    return json({ error: 'Enable notifications before pairing this device.' }, 400);
  }
  const uid = await resolveNativeLinkCode(env, code);
  if (!uid) return json({ error: 'Invalid or expired pairing code.' }, 400);
  const profile = await env.DB.prepare('SELECT name FROM calling_profiles WHERE uid=?').bind(uid).first();
  if (!profile) return json({ error: 'Calling account is no longer available.' }, 404);
  const deviceKey = deviceId.toLowerCase();
  const now = Date.now();
  const device = {
    deviceId,
    ...(platform === 'android' ? { playerId } : {}),
    native: true,
    platform,
    deviceName: platform === 'windows' ? 'Bhavishya Calling Plugin for Windows' : 'Bhavishya Calling Plugin',
    preferences: { notifications: true, ringtone: true, vibration: true, tone: 'classic' },
    updatedAt: now
  };
  const statements = [
    env.DB.prepare(`INSERT INTO calling_devices (uid,device_key,device_json,updated_at) VALUES (?,?,?,?)
      ON CONFLICT(uid,device_key) DO UPDATE SET device_json=excluded.device_json,updated_at=excluded.updated_at`)
      .bind(uid, deviceKey, JSON.stringify(device), now)
  ];
  if (platform === 'windows') {
    statements.push(env.DB.prepare(`INSERT INTO calling_desktop_devices (device_key,uid,device_id,secret_hash,updated_at)
      VALUES (?,?,?,?,?) ON CONFLICT(device_key) DO UPDATE SET uid=excluded.uid,device_id=excluded.device_id,
      secret_hash=excluded.secret_hash,updated_at=excluded.updated_at`)
      .bind(deviceKey, uid, deviceId, hashDesktopDeviceSecret(deviceSecret), now));
  }
  await env.DB.batch(statements);
  return json({ ok: true, name: profile.name || 'Calling account' });
}

async function handleGoogleAuth(request, env, url) {
  const googlePath = url.pathname;
  if (!['/calling/auth/google/config', '/calling/auth/google/nonce', '/calling/auth/google/signin'].includes(googlePath)) return null;
  if (env.GOOGLE_IDENTITY_MIGRATION_READY !== 'true' || typeof env.GOOGLE_OAUTH_CLIENT_ID !== 'string' || !env.GOOGLE_OAUTH_CLIENT_ID) {
    return json({ error: 'Google sign-in is not configured for Cloudflare yet.' }, 503);
  }
  if (googlePath === '/calling/auth/google/config' && request.method === 'GET') {
    return json({ clientId: env.GOOGLE_OAUTH_CLIENT_ID });
  }
  if (googlePath === '/calling/auth/google/nonce' && request.method === 'POST') {
    const ip = request.headers.get('CF-Connecting-IP') || 'unknown';
    if (!await limitBucket(env, `google-nonce:${ip}`, 20)) return json({ error: 'Please wait before trying Google sign-in again.' }, 429);
    return json({ nonce: await createGoogleNonce(env) });
  }
  if (googlePath === '/calling/auth/google/signin' && request.method === 'POST') {
    const ip = request.headers.get('CF-Connecting-IP') || 'unknown';
    if (!await limitBucket(env, `google-signin:${ip}`, 30)) return json({ error: 'Please wait before trying Google sign-in again.' }, 429);
    let body;
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid Google sign-in request.' }, 400); }
    const credential = typeof body.credential === 'string' ? body.credential : '';
    const nonce = typeof body.nonce === 'string' ? body.nonce : '';
    if (!credential || credential.length > 12_000 || !/^[A-Za-z0-9_-]{32,64}$/.test(nonce)) {
      return json({ error: 'Invalid Google sign-in request.' }, 400);
    }
    const google = await verifyGoogleIdToken(credential, nonce, env.GOOGLE_OAUTH_CLIENT_ID);
    if (!google || !await consumeGoogleNonce(env, nonce)) {
      return json({ error: 'Google sign-in could not be verified. Please try again.' }, 401);
    }
    const now = Math.floor(Date.now() / 1000);
    const legacyIdentity = await env.DB.prepare(`SELECT firebase_uid FROM firebase_auth_identities
      WHERE provider='google.com' AND provider_subject=?`).bind(google.sub).first();
    const existingIdentity = await env.DB.prepare('SELECT calling_uid FROM calling_google_identities WHERE google_subject=?')
      .bind(google.sub).first();
    if (!legacyIdentity && !existingIdentity && env.GOOGLE_NEW_CALLING_ACCOUNTS_ENABLED !== 'true') {
      return json({ error: 'This Google account is not linked to an existing Calling account.' }, 403);
    }
    const candidateUid = existingIdentity?.calling_uid || legacyIdentity?.firebase_uid ||
      `google_${createHash('sha256').update(google.sub).digest('hex').slice(0, 40)}`;
    await env.DB.prepare(`INSERT INTO calling_google_identities (google_subject,calling_uid,created_at)
      VALUES (?,?,?) ON CONFLICT(google_subject) DO NOTHING`)
      .bind(google.sub, candidateUid, now).run();
    const identity = existingIdentity || await env.DB.prepare('SELECT calling_uid FROM calling_google_identities WHERE google_subject=?')
      .bind(google.sub).first();
    if (!identity?.calling_uid) return json({ error: 'Google account could not be linked to a Calling identity.' }, 403);
    const uid = String(identity.calling_uid);
    const name = String(google.name || google.email || 'Bhavishya user').slice(0, 100);
    const user = {
      uid,
      name,
      email: google.email,
      picture: typeof google.picture === 'string' ? google.picture.slice(0, 1000) : ''
    };
    const token = await issueSession(env, 'caller', uid, {
      calling: true,
      uid,
      name: user.name,
      email: user.email,
      picture: user.picture,
      google: true
    });
    return json({ token, user });
  }
  return json({ error: 'Google sign-in route not found.' }, 404);
}

export async function handleCallingApi(request, env) {
  const url = new URL(request.url);
  const googleAuthResponse = await handleGoogleAuth(request, env, url);
  if (googleAuthResponse) return googleAuthResponse;
  if (url.pathname === '/calling/native-link/claim' && request.method === 'POST') {
    return handleNativeLinkClaim(request, env);
  }
  if (url.pathname === '/calling/desktop/incoming' && request.method === 'POST') {
    let body;
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid Windows device credentials.' }, 400); }
    const deviceId = typeof body.deviceId === 'string' ? body.deviceId : '';
    const secret = typeof body.deviceSecret === 'string' ? body.deviceSecret : '';
    if (!CALLING_DEVICE_ID_PATTERN.test(deviceId) || !DESKTOP_DEVICE_SECRET_PATTERN.test(secret)) {
      return json({ error: 'Invalid Windows device credentials.' }, 400);
    }
    const device = await env.DB.prepare(`SELECT uid,device_id,secret_hash FROM calling_desktop_devices
      WHERE device_key=?`).bind(deviceId.toLowerCase()).first();
    if (!isDesktopDeviceAuthorized(device, deviceId, secret)) {
      return json({ error: 'This PC is not linked. Pair it from Calling settings again.' }, 401);
    }
    const rows = await env.DB.prepare(`SELECT call_json FROM calling_calls
      WHERE recipient_uid=? AND status='ringing' AND expires_at>? ORDER BY created_at DESC LIMIT 100`)
      .bind(device.uid, Date.now()).all();
    const calls = rows.results.map(row => {
      try { return JSON.parse(row.call_json); } catch (_) { return null; }
    }).filter(Boolean).map(call => ({
      callId: call.callId,
      callerName: call.callerName,
      callerPhoto: call.callerPhoto || '',
      type: call.type,
      expiresAt: call.expiresAt
    }));
    return json({ calls });
  }
  if (url.pathname === '/calling/desktop/unlink' && request.method === 'POST') {
    let body;
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid Windows device credentials.' }, 400); }
    const deviceId = typeof body.deviceId === 'string' ? body.deviceId : '';
    const secret = typeof body.deviceSecret === 'string' ? body.deviceSecret : '';
    if (!CALLING_DEVICE_ID_PATTERN.test(deviceId) || !DESKTOP_DEVICE_SECRET_PATTERN.test(secret)) {
      return json({ error: 'Invalid Windows device credentials.' }, 400);
    }
    const deviceKey = deviceId.toLowerCase();
    const device = await env.DB.prepare(`SELECT uid,device_id,secret_hash FROM calling_desktop_devices
      WHERE device_key=?`).bind(deviceKey).first();
    if (!isDesktopDeviceAuthorized(device, deviceId, secret)) return json({ error: 'This PC is not linked.' }, 401);
    await env.DB.batch([
      env.DB.prepare('DELETE FROM calling_desktop_devices WHERE device_key=?').bind(deviceKey),
      env.DB.prepare('DELETE FROM calling_devices WHERE uid=? AND device_key=?').bind(device.uid, deviceKey)
    ]);
    return json({ ok: true });
  }
  if (url.pathname === '/calling/auth/username/create' || url.pathname === '/calling/auth/username/signin') {
    let body;
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid calling account request.' }, 400); }
    const userId = typeof body.userId === 'string' ? body.userId.trim() : '';
    const password = typeof body.password === 'string' ? body.password : '';
    const createAccount = url.pathname.endsWith('/create');
    if (!/^[a-zA-Z0-9][a-zA-Z0-9_-]{2,23}$/.test(userId) ||
        (createAccount ? password.length < 12 : password.length < 6) || password.length > 128) {
      return json({ error: 'Invalid User ID or password.' }, 400);
    }
    const ip = request.headers.get('CF-Connecting-IP') || 'unknown';
    const attemptLimit = createAccount ? 5 : 12;
    if (!await limitBucket(env, `calling-password:${createAccount ? 'create' : 'signin'}:${ip}`, attemptLimit)) {
      return json({ error: 'Too many attempts. Please wait 15 minutes and try again.' }, 429);
    }
    const existing = await env.DB.prepare('SELECT uid,user_id,password_salt,password_hash FROM calling_credentials WHERE user_id = ?')
      .bind(userId).first();
    if (createAccount) {
      if (existing) return json({ error: 'That User ID is already in use.' }, 409);
      const uid = `call_${randomBytes(18).toString('hex')}`;
      const salt = randomBytes(16).toString('base64url');
      const hash = Buffer.from(await scrypt(password, salt, 64, SCRYPT_OPTIONS)).toString('base64url');
      const now = Date.now();
      await env.DB.batch([
        env.DB.prepare('INSERT INTO calling_credentials (uid,user_id,password_salt,password_hash,created_at,updated_at) VALUES (?,?,?,?,?,?)')
          .bind(uid, userId, salt, hash, now, now),
        env.DB.prepare('INSERT INTO calling_profiles (uid,name,updated_at) VALUES (?,?,?)')
          .bind(uid, userId, now)
      ]);
      const token = await issueSession(env, 'caller', uid, { calling: true, uid, userId, name: userId });
      return json({ token, userId, uid });
    }
    const salt = existing?.password_salt || DUMMY_CALLING_SALT;
    const derived = Buffer.from(await scrypt(password, salt, 64, SCRYPT_OPTIONS)).toString('base64url');
    if (!existing || !constantTimeEqual(derived, existing.password_hash || DUMMY_CALLING_HASH)) {
      return json({ error: 'User ID or password is incorrect.' }, 401);
    }
    const accountUserId = String(existing.user_id || userId);
    const token = await issueSession(env, 'caller', existing.uid, {
      calling: true, uid: existing.uid, userId: accountUserId, name: accountUserId
    });
    return json({ token, userId: accountUserId, uid: existing.uid });
  }

  const claims = await sessionClaims(request, env);
  if (!claims) return json({ error: 'Sign in again to continue.' }, 401);

  if (url.pathname === '/calling/session' && request.method === 'GET') {
    return json({
      user: {
        uid: claims.uid,
        name: String(claims.name || claims.userId || claims.email || 'Calling account').slice(0, 100),
        email: String(claims.email || '').slice(0, 254),
        picture: String(claims.picture || '').slice(0, 1000),
        userId: typeof claims.userId === 'string' ? claims.userId : ''
      }
    });
  }

  if (url.pathname === '/calling/native-link/code' && request.method === 'POST') {
    const profile = await env.DB.prepare('SELECT uid FROM calling_profiles WHERE uid=?').bind(claims.uid).first();
    if (!profile) return json({ error: 'Finish setting up Calling before linking this device.' }, 409);
    const pairing = await issueNativeLinkCode(env, claims.uid);
    return json(pairing);
  }

  if (url.pathname === '/calling/logout' && request.method === 'POST') {
    const header = request.headers.get('Authorization') || '';
    const token = header.startsWith('Bearer ') ? header.slice(7) : '';
    if (claims.sessionIdentityType !== 'caller' || !await revokeSession(token, env)) {
      return json({ error: 'Calling session is already signed out.' }, 401);
    }
    return json({ ok: true });
  }

  if (url.pathname === '/calling/users' && request.method === 'GET') {
    const rows = await env.DB.prepare(`SELECT uid,name,photo_url FROM calling_profiles
      WHERE uid != ? LIMIT 500`).bind(claims.uid).all();
    return json({ users: rows.results.map(row => ({ uid: row.uid, name: row.name, photoURL: row.photo_url || '' })) });
  }

  if (url.pathname === '/calling/profile' && request.method === 'POST') {
    let body;
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid profile request.' }, 400); }
    const deviceId = typeof body.deviceId === 'string' ? body.deviceId : '';
    if (!/^[a-zA-Z0-9_-]{12,80}$/.test(deviceId)) return json({ error: 'Invalid calling device.' }, 400);
    const preferences = body.preferences && typeof body.preferences === 'object' ? body.preferences : {};
    const playerId = typeof body.playerId === 'string' && /^[0-9a-f-]{20,80}$/i.test(body.playerId) ? body.playerId : '';
    const now = Date.now();
    const accountName = String(claims.name || claims.userId || 'Bhavishya user').slice(0, 100);\n    const accountPhoto = /^https:\\/\\//i.test(claims.picture || '') ? String(claims.picture).slice(0, 1000) : '';\n    const useCustom = preferences.callProfileMode === 'custom';\n    const customName = typeof preferences.customCallName === 'string' ? preferences.customCallName.trim().slice(0, 100) : '';\n    const customPhoto = typeof preferences.customCallPhoto === 'string' && /^https:\\/\\//i.test(preferences.customCallPhoto) ? preferences.customCallPhoto.slice(0, 1000) : '';\n    const name = useCustom && customName ? customName : accountName;\n    const photoURL = useCustom ? customPhoto : accountPhoto;
    const cleanPreferences = {
      notifications: preferences.notifications !== false,
      ringtone: preferences.ringtone !== false,
      vibration: preferences.vibration !== false,
      tone: ['classic', 'soft', 'chime', 'custom'].includes(preferences.tone) ? preferences.tone : 'classic'
    };
    await env.DB.batch([
      env.DB.prepare(`INSERT INTO calling_profiles (uid,name,email,photo_url,updated_at) VALUES (?,?,?,?,?)
        ON CONFLICT(uid) DO UPDATE SET name=excluded.name,email=excluded.email,photo_url=excluded.photo_url,updated_at=excluded.updated_at`)
        .bind(claims.uid, name, claims.email || '', photoURL, now),
      env.DB.prepare(`INSERT INTO calling_devices (uid,device_key,device_json,updated_at) VALUES (?,?,?,?)
        ON CONFLICT(uid,device_key) DO UPDATE SET device_json=excluded.device_json,updated_at=excluded.updated_at`)
        .bind(claims.uid, deviceId, JSON.stringify({ deviceId, playerId, preferences: cleanPreferences, updatedAt: now }), now)
    ]);
    return json({ profile: { uid: claims.uid, name, photoURL, preferences: cleanPreferences } });
  }

  if (url.pathname === '/calling/profile/device' && request.method === 'DELETE') {
    let body;
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid device request.' }, 400); }
    const deviceId = typeof body.deviceId === 'string' ? body.deviceId : '';
    if (!/^[a-zA-Z0-9_-]{12,80}$/.test(deviceId)) return json({ error: 'Invalid calling device.' }, 400);
    await env.DB.prepare('DELETE FROM calling_devices WHERE uid=? AND device_key=?').bind(claims.uid, deviceId).run();
    return json({ ok: true });
  }

  if (url.pathname === '/calling/ice' && request.method === 'GET') {
    const urls = String(env.TURN_SERVER_URL || env.TURN_SERVER_URLS || '').split(',').map(value => value.trim()).filter(Boolean);
    const iceServers = [{ urls: ['stun:stun.l.google.com:19302', 'stun:stun1.l.google.com:19302'] }];
    if (urls.length && env.TURN_SHARED_SECRET) {
      const username = `${Math.floor(Date.now() / 1000) + 3600}:${claims.uid}`;
      const credential = createHmac('sha1', env.TURN_SHARED_SECRET).update(username).digest('base64');
      iceServers.push({ urls, username, credential });
    }
    return json({ iceServers, turnConfigured: iceServers.length > 1 });
  }

  if (url.pathname === '/calling/history' && request.method === 'GET') {
    const rows = await env.DB.prepare(`SELECT call_json FROM calling_calls
      WHERE caller_uid=? OR recipient_uid=? ORDER BY created_at DESC LIMIT 100`).bind(claims.uid, claims.uid).all();
    const calls = rows.results.map(row => { try { return JSON.parse(row.call_json); } catch (_) { return null; } }).filter(Boolean);
    return json({ calls });
  }

  if (url.pathname === '/calling/incoming' && request.method === 'GET') {
    const rows = await env.DB.prepare(`SELECT call_json FROM calling_calls
      WHERE recipient_uid=? AND status='ringing' AND expires_at > ? ORDER BY created_at DESC LIMIT 100`)
      .bind(claims.uid, Date.now()).all();
    const calls = rows.results.map(row => { try { return JSON.parse(row.call_json); } catch (_) { return null; } }).filter(Boolean);
    return json({ calls });
  }

  if (url.pathname === '/calling/calls' && request.method === 'POST') {
    let body;
    try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid call request.' }, 400); }
    const recipientUid = typeof body.recipientUid === 'string' ? body.recipientUid : '';
    if (!['audio', 'video'].includes(body.type) || !/^[A-Za-z0-9_-]{20,128}$/.test(recipientUid) || recipientUid === claims.uid) {
      return json({ error: 'Choose a valid recipient and call type.' }, 400);
    }
    const recipient = await env.DB.prepare('SELECT uid,name,photo_url FROM calling_profiles WHERE uid=?').bind(recipientUid).first();
    if (!recipient) return json({ error: 'Both people need to enable calling first.' }, 404);
    const caller = await env.DB.prepare('SELECT uid,name,photo_url FROM calling_profiles WHERE uid=?').bind(claims.uid).first();
    const now = Date.now();
    const callId = randomBytes(18).toString('base64url');
    const call = {
      callId, callerUid: claims.uid, callerName: caller?.name || claims.name || 'Bhavishya user',
      callerPhoto: caller?.photo_url || '', recipientUid, recipientName: recipient.name,
      recipientPhoto: recipient.photo_url || '', type: body.type, status: 'ringing',
      createdAt: now, updatedAt: now, expiresAt: now + 45000
    };
    await env.DB.prepare(`INSERT INTO calling_calls
      (call_id,caller_uid,recipient_uid,status,created_at,expires_at,updated_at,call_json)
      VALUES (?,?,?,?,?,?,?,?)`).bind(callId, claims.uid, recipientUid, 'ringing', now, now + 45000, now, JSON.stringify(call)).run();
    let push;
    try {
      push = await sendIncomingCallPush(env, call);
    } catch (error) {
      console.error('Incoming call push failed:', error?.message || 'unknown error');
      push = { sent: false, reason: 'delivery_error' };
    }
    return json({ call, push }, 201);
  }

  const callMatch = url.pathname.match(/^\/calling\/calls\/([^/]+)(?:\/([^/]+))?$/);
  if (callMatch) {
    const callId = callMatch[1];
    const action = callMatch[2];
    const row = await env.DB.prepare('SELECT call_json,status,caller_uid,recipient_uid FROM calling_calls WHERE call_id=?').bind(callId).first();
    if (!row || (row.caller_uid !== claims.uid && row.recipient_uid !== claims.uid)) return json({ error: 'Call not found.' }, 404);
    let call;
    try { call = JSON.parse(row.call_json); } catch (_) { return json({ error: 'Call record is invalid.' }, 500); }
    if (!action && request.method === 'GET') return json({ call });
    if (action === 'respond' && request.method === 'POST') {
      let body;
      try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid call response.' }, 400); }
      if (call.recipientUid !== claims.uid || !['accept', 'reject'].includes(body.action)) return json({ error: 'Invalid call response.' }, 403);
      const accepted = body.action === 'accept';
      const now = Date.now();
      call.status = accepted ? 'accepted' : 'rejected';
      call.answeredAt = now;
      call.updatedAt = now;
      call.expiresAt = accepted ? now + 21600000 : call.expiresAt;
      await env.DB.prepare('UPDATE calling_calls SET status=?,expires_at=?,updated_at=?,call_json=? WHERE call_id=?')
        .bind(call.status, call.expiresAt, now, JSON.stringify(call), callId).run();
      return json({ call });
    }
    if (action === 'end' && request.method === 'POST') {
      const now = Date.now();
      call.status = call.status === 'ringing'
        ? (call.callerUid === claims.uid ? 'cancelled' : 'missed')
        : 'ended';
      call.endedAt = now;
      call.updatedAt = now;
      await env.DB.prepare('UPDATE calling_calls SET status=?,updated_at=?,call_json=? WHERE call_id=?')
        .bind(call.status, now, JSON.stringify(call), callId).run();
      await env.DB.prepare('DELETE FROM calling_signals WHERE call_id=?').bind(callId).run();
      return json({ call });
    }
    if (action === 'ringing' && request.method === 'POST') {
      if (call.recipientUid !== claims.uid || call.status !== 'ringing' || call.expiresAt <= Date.now()) {
        return json({ error: 'This call is no longer ringing.' }, 409);
      }
      if (call.recipientRingingAt) return json({ call });
      call.recipientRingingAt = Date.now();
      call.updatedAt = call.recipientRingingAt;
      await env.DB.prepare('UPDATE calling_calls SET updated_at=?,call_json=? WHERE call_id=?')
        .bind(call.updatedAt, JSON.stringify(call), callId).run();
      return json({ call });
    }
    if (action === 'signals') {
      if (call.status !== 'accepted') return json({ signals: [] });
      if (request.method === 'POST') {
        let body;
        try { body = await readBody(request); } catch (_) { return json({ error: 'Invalid call signal.' }, 400); }
        if (!['offer', 'answer', 'candidate'].includes(body.kind) ||
          !body.payload || JSON.stringify(body.payload).length > 20_000) {
          return json({ error: 'Invalid call signal.' }, 400);
        }
        if (body.kind === 'offer' && claims.uid !== call.callerUid ||
          body.kind === 'answer' && claims.uid !== call.recipientUid) {
          return json({ error: 'Invalid signaling participant.' }, 403);
        }
        const signalId = randomBytes(12).toString('base64url');
        await env.DB.prepare(`INSERT INTO calling_signals
          (call_id,signal_id,from_uid,kind,payload_json,created_at) VALUES (?,?,?,?,?,?)`)
          .bind(callId, signalId, claims.uid, body.kind, JSON.stringify(body.payload), Date.now()).run();
        return json({ id: signalId }, 201);
      }
      if (request.method === 'GET') {
        const after = Number(url.searchParams.get('after') || 0);
        const rows = await env.DB.prepare(`SELECT signal_id,from_uid,kind,payload_json,created_at
          FROM calling_signals WHERE call_id=? AND from_uid!=? AND created_at>? ORDER BY created_at ASC LIMIT 500`)
          .bind(callId, claims.uid, after).all();
        const signals = rows.results.map(row => {
          let payload = null;
          try { payload = JSON.parse(row.payload_json); } catch (_) {}
          return { id: row.signal_id, fromUid: row.from_uid, kind: row.kind, payload, createdAt: row.created_at };
        });
        return json({ signals });
      }
    }
  }

  return json({ error: 'Calling route not found.' }, 404);
}
