require('dotenv').config();
const express = require('express');
const admin = require('firebase-admin');
const crypto = require('crypto');
const { registerPrivateChannelRoutes } = require('./private-channels');
const { issueNativeLinkCode, resolveNativeLinkCode } = require('./native-link-codes');
const {
  hashDesktopDeviceSecret,
  isDesktopDeviceAuthorized,
  isValidDesktopDeviceSecret
} = require('./desktop-device-auth');

const app = express();
app.set('trust proxy', 1);
app.use(express.json());

// Optional: comma-separated list of allowed origins (e.g. https://your-site.github.io)
const ALLOWED_ORIGINS = process.env.ALLOWED_ORIGINS
  ? process.env.ALLOWED_ORIGINS.split(',').map(s => s.trim()).filter(Boolean)
  : [];

// Basic CORS handling to allow browser clients (GitHub Pages, Netlify) to call this API
app.use((req, res, next) => {
  const origin = req.headers.origin;
  const allowed = !ALLOWED_ORIGINS.length || (origin && ALLOWED_ORIGINS.includes(origin));

  if (allowed) {
    res.setHeader('Access-Control-Allow-Origin', origin || '*');
    res.setHeader('Vary', 'Origin');
    res.setHeader('Access-Control-Allow-Methods', 'GET,POST,PUT,DELETE,OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization, X-API-Key, X-API-KEY, Origin, Accept');
    res.setHeader('Access-Control-Allow-Credentials', 'true');
  }

  if (req.method === 'OPTIONS') return res.sendStatus(204);
  next();
});

const SERVICE_ACCOUNT_BASE64 = process.env.FIREBASE_SERVICE_ACCOUNT_BASE64;
const SERVICE_ACCOUNT_PATH = process.env.FIREBASE_SERVICE_ACCOUNT_PATH || process.env.GOOGLE_APPLICATION_CREDENTIALS;
const DATABASE_URL = process.env.FIREBASE_DATABASE_URL;
const CHAT_DB_PATH = process.env.CHAT_DB_PATH || '/chat';
const STATUS_DB_PATH = process.env.STATUS_DB_PATH || '/status';
const ADMIN_API_KEY = process.env.ADMIN_API_KEY || '';
const NOTIFICATION_ICON_URL = process.env.NOTIFICATION_ICON_URL || '';
const ONESIGNAL_APP_ID = process.env.ONESIGNAL_APP_ID || '';
const ONESIGNAL_REST_API_KEY = process.env.ONESIGNAL_REST_API_KEY || '';
const TURN_SERVER_URLS = (process.env.TURN_SERVER_URL || '').split(',').map(value => value.trim()).filter(Boolean);
const TURN_SHARED_SECRET = process.env.TURN_SHARED_SECRET || '';
const CALLING_APP_URL = process.env.CALLING_APP_URL || 'https://bhavishya369.github.io/Bhavishya/login.html';
const callingLoginAttempts = new Map();
const DUMMY_CALLING_SALT = Buffer.alloc(16, 31).toString('base64url');
const CLOUDINARY_CLOUD_NAME = process.env.CLOUDINARY_CLOUD_NAME || '';
const CLOUDINARY_API_KEY = process.env.CLOUDINARY_API_KEY || '';
const CLOUDINARY_API_SECRET = process.env.CLOUDINARY_API_SECRET || '';
const SUPABASE_URL = process.env.SUPABASE_URL || '';
const SUPABASE_SERVICE_ROLE_KEY = process.env.SUPABASE_SERVICE_ROLE_KEY || '';
const PRIVATE_CHANNEL_TOKEN_SECRET = process.env.PRIVATE_CHANNEL_TOKEN_SECRET || '';
const HATCHABLE_OTP_URL = process.env.HATCHABLE_OTP_URL || '';
const HATCHABLE_OTP_API_SECRET = process.env.HATCHABLE_OTP_API_SECRET || '';

let adminApp = null;
let db = null;

if (!DATABASE_URL) {
  console.warn('Missing FIREBASE_DATABASE_URL environment variable. The server will start in health-only mode.');
}

if (DATABASE_URL) {
  let serviceAccount;
  try {
    if (SERVICE_ACCOUNT_BASE64) {
      serviceAccount = JSON.parse(Buffer.from(SERVICE_ACCOUNT_BASE64, 'base64').toString('utf8'));
    } else if (SERVICE_ACCOUNT_PATH) {
      const fs = require('fs');
      const raw = fs.readFileSync(SERVICE_ACCOUNT_PATH, 'utf8');
      serviceAccount = JSON.parse(raw);
    } else {
      console.warn('Missing Firebase service account credentials. Set FIREBASE_SERVICE_ACCOUNT_BASE64 or FIREBASE_SERVICE_ACCOUNT_PATH to enable push sending.');
    }

    if (serviceAccount) {
      adminApp = admin.initializeApp({
        credential: admin.credential.cert(serviceAccount),
        databaseURL: DATABASE_URL
      });
      db = admin.database();
      console.log('Firebase Admin initialized successfully.');
    }
  } catch (err) {
    console.error('Failed to initialize Firebase Admin:', err.message);
  }
}

async function cleanupInvalidTokens(tokensToRemove) {
  if (!tokensToRemove.length) return;
  console.log('Cleaning up invalid tokens:', tokensToRemove.length);
  const usersSnap = await db.ref('users').once('value');
  usersSnap.forEach(u => {
    const token = u.child('fcmToken').val();
    if (token && tokensToRemove.includes(token)) {
      db.ref(`users/${u.key}/fcmToken`).remove().catch(() => {});
    }
  });
}

async function cleanupInvalidOneSignalPlayerIds(playerIdsToRemove) {
  if (!playerIdsToRemove || !playerIdsToRemove.length || !db) return;

  const uniquePlayerIds = Array.from(new Set(playerIdsToRemove.filter(Boolean)));
  if (!uniquePlayerIds.length) return;

  console.log('Cleaning up invalid OneSignal player IDs:', uniquePlayerIds.length);
  const usersSnap = await db.ref('users').once('value');
  const callingUsersSnap = await db.ref('calling/users').once('value');
  const cleanupPromises = [];

  usersSnap.forEach((u) => {
    const userKey = u.key;
    const devices = u.child('devices').val() || {};
    const deviceEntries = Object.entries(devices || {});

    deviceEntries.forEach(([deviceKey, device]) => {
      if (!device || !device.playerId) return;
      if (uniquePlayerIds.includes(device.playerId)) {
        cleanupPromises.push(db.ref(`users/${userKey}/devices/${deviceKey}`).remove().catch(() => {}));
      }
    });

    const fallbackPid = u.child('oneSignalPlayerId').val();
    if (fallbackPid && uniquePlayerIds.includes(fallbackPid)) {
      cleanupPromises.push(db.ref(`users/${userKey}/oneSignalPlayerId`).remove().catch(() => {}));
    }
  });

  callingUsersSnap.forEach((userSnap) => {
    userSnap.child('devices').forEach((deviceSnap) => {
      if (uniquePlayerIds.includes(deviceSnap.child('playerId').val())) {
        cleanupPromises.push(deviceSnap.ref.remove().catch(() => {}));
      }
    });
  });

  await Promise.allSettled(cleanupPromises);
}

function buildFcmMessage(token, notification, data = {}) {
  const message = { token };

  if (notification) {
    const { title, body } = notification;
    message.notification = { title, body };
  }

  if (NOTIFICATION_ICON_URL) {
    message.webpush = {
      notification: {
        icon: NOTIFICATION_ICON_URL
      }
    };
  }

  if (data && Object.keys(data).length > 0) {
    message.data = data;
  }

  return message;
}

async function sendNotificationsAndCleanup(tokens, notification, data) {
  if (!tokens || tokens.length === 0) return;
  const uniqueTokens = Array.from(new Set(tokens));
  const results = await Promise.allSettled(uniqueTokens.map(async (token) => {
    try {
      await admin.messaging().send(buildFcmMessage(token, notification, data));
      return { token, success: true };
    } catch (err) {
      return { token, success: false, error: err };
    }
  }));

  const tokensToRemove = [];
  let successCount = 0;
  let failureCount = 0;

  results.forEach((result) => {
    if (result.status === 'fulfilled' && result.value.success) {
      successCount += 1;
      return;
    }

    failureCount += 1;
    const err = result.status === 'fulfilled' ? result.value.error : result.reason;
    const tokenValue = result.status === 'fulfilled' ? result.value.token : null;

    console.error('notification failure', {
      token: tokenValue,
      success: result.status === 'fulfilled' ? result.value.success : false,
      errorCode: err?.code,
      errorMessage: err?.message,
      errorInfo: err?.errorInfo || err,
    });

    if (err && err.code && (err.code === 'messaging/registration-token-not-registered' || err.code === 'messaging/invalid-registration-token')) {
      tokensToRemove.push(tokenValue);
    }
  });

  await cleanupInvalidTokens(tokensToRemove.filter(Boolean));
  console.log('send result:', successCount, 'successes,', failureCount, 'failures');
}

// Health check endpoint
app.get('/health', (req, res) => {
  res.json({
    ok: true,
    initialized: !!db,
    databaseUrl: DATABASE_URL || null,
    storageCleanup: {
      cloudinary: !!(CLOUDINARY_CLOUD_NAME && CLOUDINARY_API_KEY && CLOUDINARY_API_SECRET),
      supabase: !!(SUPABASE_URL && SUPABASE_SERVICE_ROLE_KEY)
    },
    privateChannels: !!(
      db &&
      PRIVATE_CHANNEL_TOKEN_SECRET &&
      HATCHABLE_OTP_URL &&
      HATCHABLE_OTP_API_SECRET &&
      SUPABASE_URL &&
      SUPABASE_SERVICE_ROLE_KEY
    ),
    calling: {
      available: !!(adminApp && db),
      pushConfigured: !!(ONESIGNAL_APP_ID && ONESIGNAL_REST_API_KEY),
      turnConfigured: !!(TURN_SERVER_URLS.length && TURN_SHARED_SECRET)
    },
    message: db ? 'Push sender ready' : 'Push sender waiting for Firebase credentials'
  });
});

function getCloudinaryAssetFromMessage(message) {
  const fileData = message?.fileData || {};
  const storage = fileData.storage || message?.storage;
  const url = fileData.url || message?.mediaUrl || message?.voiceMessage?.url || '';
  let publicId = fileData.publicId || message?.publicId || '';
  let resourceType = fileData.resourceType || message?.resourceType || '';

  if ((!publicId || !resourceType) && typeof url === 'string') {
    try {
      const parsedUrl = new URL(url);
      if (!parsedUrl.hostname.endsWith('res.cloudinary.com')) return null;
      const match = parsedUrl.pathname.match(/\/(image|video|raw)\/upload\/(?:v\d+\/)?(.+)$/);
      if (!match) return null;
      resourceType = resourceType || match[1];
      if (!publicId) {
        publicId = decodeURIComponent(match[2]);
        if (resourceType !== 'raw') publicId = publicId.replace(/\.[^.]+$/, '');
      }
    } catch (error) {
      console.warn('Unable to parse Cloudinary asset URL:', error.message);
      return null;
    }
  }

  if (storage && storage !== 'cloudinary') return null;
  if (!publicId || !['image', 'video', 'raw'].includes(resourceType)) return null;
  return { publicId, resourceType };
}

async function deleteCloudinaryAsset(message) {
  if (!CLOUDINARY_CLOUD_NAME || !CLOUDINARY_API_KEY || !CLOUDINARY_API_SECRET) return;
  const asset = getCloudinaryAssetFromMessage(message);
  if (!asset) return;

  const timestamp = Math.floor(Date.now() / 1000);
  const parameters = `invalidate=true&public_id=${asset.publicId}&timestamp=${timestamp}`;
  const signature = require('crypto')
    .createHash('sha1')
    .update(`${parameters}${CLOUDINARY_API_SECRET}`)
    .digest('hex');
  const body = new URLSearchParams({
    api_key: CLOUDINARY_API_KEY,
    timestamp: String(timestamp),
    public_id: asset.publicId,
    invalidate: 'true',
    signature
  });
  const response = await fetch(
    `https://api.cloudinary.com/v1_1/${CLOUDINARY_CLOUD_NAME}/${asset.resourceType}/destroy`,
    { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' }, body }
  );
  const result = await response.json();
  if (!response.ok || !['ok', 'not found'].includes(result.result)) {
    throw new Error(result.error?.message || `Cloudinary delete failed (HTTP ${response.status}).`);
  }
}

function getSupabaseStoragePath(message) {
  const fileData = message?.fileData || {};
  const storage = fileData.storage || message?.storage;
  if (storage && storage !== 'supabase') return null;
  const savedPath = fileData.storagePath || message?.storagePath;
  if (savedPath) return String(savedPath).split('/').filter(Boolean).map(encodeURIComponent).join('/');

  const url = fileData.url || '';
  if (!url || !SUPABASE_URL) return null;
  try {
    const parsedUrl = new URL(url);
    const base = new URL(SUPABASE_URL);
    if (parsedUrl.hostname !== base.hostname) return null;
    const marker = '/storage/v1/object/public/chat-files/';
    const index = parsedUrl.pathname.indexOf(marker);
    return index === -1 ? null : parsedUrl.pathname.slice(index + marker.length);
  } catch (error) {
    console.warn('Unable to parse Supabase storage URL:', error.message);
    return null;
  }
}

async function deleteSupabaseAsset(message) {
  if (!SUPABASE_URL || !SUPABASE_SERVICE_ROLE_KEY) return;
  const storagePath = getSupabaseStoragePath(message);
  if (!storagePath) return;
  const response = await fetch(
    `${SUPABASE_URL.replace(/\/+$/, '')}/storage/v1/object/chat-files/${storagePath}`,
    {
      method: 'DELETE',
      headers: {
        apikey: SUPABASE_SERVICE_ROLE_KEY,
        authorization: `Bearer ${SUPABASE_SERVICE_ROLE_KEY}`
      }
    }
  );
  if (!response.ok) {
    const errorText = await response.text();
    throw new Error(`Supabase delete failed (HTTP ${response.status}): ${errorText}`);
  }
}

async function cleanupDeletedChatAsset(snapshot) {
  const message = snapshot.val();
  if (!message) return;
  const fileData = message.fileData || {};
  const storage = fileData.storage || message.storage;
  if (storage === 'supabase') {
    await deleteSupabaseAsset(message);
  } else {
    await deleteCloudinaryAsset(message);
  }
}

// Listen for new chat messages and send notifications
const pendingOfflineNotifications = new Set();

if (db) {
  if (!(CLOUDINARY_CLOUD_NAME && CLOUDINARY_API_KEY && CLOUDINARY_API_SECRET)) {
    console.warn('Cloudinary deletion is disabled until CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY, and CLOUDINARY_API_SECRET are configured.');
  }
  if (!(SUPABASE_URL && SUPABASE_SERVICE_ROLE_KEY)) {
    console.warn('Supabase deletion is disabled until SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are configured.');
  }
  const listenerStartedAt = Date.now();
  console.log('Listening for new messages at', CHAT_DB_PATH);
  db.ref(CHAT_DB_PATH).on('child_added', async (snap) => {
    const msg = snap.val();
    if (!msg) return;

    const isGeneralMessage = !msg.channel || msg.channel === 'general';
    const msgTimestamp = Number(msg.timestamp || 0);
    if (!isGeneralMessage) {
      console.log(`⏭ Skip non-general channel message ${snap.key} in ${msg.channel || 'general'}`);
      return;
    }

    if (msgTimestamp && msgTimestamp < listenerStartedAt - 5000) {
      console.log(`⏭ Skip historical message ${snap.key} from ${msg.name || 'unknown'} with timestamp ${msgTimestamp}`);
      return;
    }

    const notification = {
      title: 'Bhavishya',
      body: 'Update app for a better experience 🚀'
    };
    const data = {
      channel: msg.channel || 'general',
      messageId: snap.key,
      messageText: msg.text ? String(msg.text).substring(0, 120) : 'New message',
      sender: msg.name || 'Someone'
    };
    console.log(`📨 New chat message detected - evaluating offline notifications. Message from ${msg.name} in channel ${msg.channel || 'general'}`);

    const usersSnap = await db.ref('users').once('value');
    const oneSignalRecipients = [];
    const offlineUserUpdates = [];
    const pendingUsers = [];

    usersSnap.forEach(u => {
      const userId = u.key;
      const notifyWhenOffline = u.child('notifyWhenOffline').val() === true;
      const settings = u.child('settings').val() || {};
      const notificationsEnabled = settings.notificationsEnabled !== false;
      const devices = u.child('devices').val() || {};
      const enabledDeviceIds = [];

      Object.keys(devices).forEach((deviceKey) => {
        const device = devices[deviceKey];
        if (device && device.playerId && device.enabled !== false) {
          enabledDeviceIds.push(device.playerId);
        }
      });

      const fallbackPid = u.child('oneSignalPlayerId').val();
      if (!enabledDeviceIds.length && fallbackPid) {
        enabledDeviceIds.push(fallbackPid);
      }

      const hasChatNotificationSent = u.child('chatNotificationSentSinceLastVisit').val() === true;
      const shouldNotify = enabledDeviceIds.length > 0 && notifyWhenOffline && notificationsEnabled && !hasChatNotificationSent;

      if (shouldNotify) {
        if (pendingOfflineNotifications.has(userId)) {
          console.log(`  ⏭ Skip ${userId}: already pending offline notification`);
          return;
        }

        enabledDeviceIds.forEach((pid) => {
          oneSignalRecipients.push(pid);
        });
        offlineUserUpdates.push(userId);
        pendingUsers.push(userId);
        pendingOfflineNotifications.add(userId);
        console.log(`  ✅ Will notify ${userId}: deviceCount=${enabledDeviceIds.length}, offline=${notifyWhenOffline}, enabled=${notificationsEnabled}`);
      } else {
        if (hasChatNotificationSent) console.log(`  ⏭ Skip ${userId}: already notified since last visit`);
        if (!enabledDeviceIds.length) console.log(`  ⚠️ Skip ${userId}: no enabled devices for notification`);
        if (!notifyWhenOffline || !notificationsEnabled) console.log(`  ⚠️ Skip ${userId}: offline=${notifyWhenOffline}, enabled=${notificationsEnabled}`);
      }
    });

    if (ONESIGNAL_REST_API_KEY && oneSignalRecipients.length > 0) {
      try {
        console.log(`🚀 Sending notification to ${oneSignalRecipients.length} device(s)...`);
        await sendOneSignalNotification(oneSignalRecipients, notification, data);
        console.log('✅ Notification sent successfully');
        
        console.log('🔄 Clearing offline flags for notified users...');
        await Promise.all(offlineUserUpdates.map((userId) => db.ref(`users/${userId}`).update({
          notifyWhenOffline: false,
          chatNotificationSentSinceLastVisit: true
        })));
      } catch (err) {
        console.error('❌ OneSignal send error', err);
      } finally {
        pendingUsers.forEach((userId) => pendingOfflineNotifications.delete(userId));
      }
    } else {
      if (!ONESIGNAL_REST_API_KEY) {
        console.warn('⚠️ OneSignal REST API key not configured');
      }
      if (oneSignalRecipients.length === 0) {
        console.log('⚠️ No users to notify (nobody offline with notifications enabled)');
      }
    }
  });

  db.ref(CHAT_DB_PATH).on('child_removed', (snap) => {
    cleanupDeletedChatAsset(snap).catch(error => {
      console.error(`Unable to remove storage asset for deleted chat message ${snap.key}:`, error);
    });
  });
}

async function sendOneSignalNotification(playerIds, notification, data = {}) {
  const uniquePlayerIds = Array.from(new Set((Array.isArray(playerIds) ? playerIds : [playerIds]).filter(Boolean)));
  if (!uniquePlayerIds.length) return;
  if (!ONESIGNAL_REST_API_KEY || !ONESIGNAL_APP_ID) {
    throw new Error('OneSignal app id or rest api key missing');
  }

  // Use global fetch if available (Node 18+), otherwise try node-fetch
  let fetchFn = global.fetch;
  if (!fetchFn) {
    try {
      // eslint-disable-next-line global-require
      fetchFn = require('node-fetch');
    } catch (e) {
      throw new Error('fetch is not available; install node-fetch or use Node 18+');
    }
  }

  const payload = {
    app_id: ONESIGNAL_APP_ID,
    include_player_ids: uniquePlayerIds,
    headings: { en: notification.title || 'Secret Messenger' },
    contents: { en: notification.body || 'New message' },
    data: data || {}
  };
  if (data?.callId) payload.priority = 10;
  if (data?.url) payload.url = data.url;
  if (data?.icon && /^https:\/\//i.test(data.icon)) payload.chrome_web_icon = data.icon;

  const res = await fetchFn('https://onesignal.com/api/v1/notifications', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json; charset=utf-8',
      Authorization: `Basic ${ONESIGNAL_REST_API_KEY}`
    },
    body: JSON.stringify(payload)
  });

  if (!res.ok) {
    const text = await res.text();
    throw new Error(`OneSignal error: ${res.status} - ${text}`);
  }

  const json = await res.json();
  console.log('OneSignal send result', json);

  if (json?.errors?.invalid_player_ids?.length) {
    await cleanupInvalidOneSignalPlayerIds(json.errors.invalid_player_ids);
  }

  return json;
}

// Calling is deliberately mediated by this API. The legacy chat database rules
// are public, so call records and SDP data must never be written by clients.
async function callingUser(req) {
  if (!adminApp || !db) throw Object.assign(new Error('Calling service is unavailable'), { status: 503 });
  const match = String(req.headers.authorization || '').match(/^Bearer\s+(.+)$/i);
  if (!match) throw Object.assign(new Error('Sign in to calling first'), { status: 401 });
  let user;
  try { user = await admin.auth(adminApp).verifyIdToken(match[1]); }
  catch (error) {
    throw Object.assign(new Error('Calling sign-in expired. Sign in again.'), { status: 401 });
  }
  if (!user.email_verified && typeof user.callingUsername !== 'string') throw Object.assign(new Error('Verify your Google calling account before using calls'), { status: 403 });
  return user;
}

function allowCallingPasswordAttempt(req, mode) {
  const address = crypto.createHash('sha256').update(String(req.ip || req.socket?.remoteAddress || 'unknown')).digest('hex');
  const key = `${mode}:${address}`;
  const now = Date.now();
  const record = callingLoginAttempts.get(key);
  const max = mode === 'create' ? 5 : 12;
  if (!record || now - record.startedAt > 15 * 60 * 1000) {
    callingLoginAttempts.set(key, { startedAt: now, count: 1 });
    return true;
  }
  if (record.count >= max) return false;
  record.count += 1;
  return true;
}

function hashCallingPassword(password, salt) {
  return new Promise((resolve, reject) => crypto.scrypt(password, salt, 64, {
    N: 32768, r: 8, p: 1, maxmem: 64 * 1024 * 1024
  }, (error, key) => error ? reject(error) : resolve(key.toString('base64url'))));
}

function callError(res, error) {
  console.error('calling API error:', error.message);
  res.status(error.status || 500).json({ error: error.message || 'Calling request failed' });
}

async function participantCall(uid, callId) {
  if (!/^[A-Za-z0-9_-]{8,80}$/.test(String(callId || ''))) throw Object.assign(new Error('Invalid call id'), { status: 400 });
  const ref = db.ref(`calling/calls/${callId}`);
  const snap = await ref.once('value');
  const call = snap.val();
  if (!call) throw Object.assign(new Error('Call not found'), { status: 404 });
  if (![call.callerUid, call.recipientUid].includes(uid)) throw Object.assign(new Error('You are not a participant in this call'), { status: 403 });
  return { ref, call };
}

async function activeCallForUser(uid) {
  const activeRef = db.ref(`calling/active/${uid}`);
  const activeId = (await activeRef.once('value')).val();
  if (!activeId) return null;
  const call = (await db.ref(`calling/calls/${activeId}`).once('value')).val();
  if (call && ['ringing', 'accepted'].includes(call.status) && call.expiresAt > Date.now()) return call;
  if (call && ['ringing', 'accepted'].includes(call.status)) {
    const now = Date.now();
    const status = call.status === 'ringing' ? 'missed' : 'ended';
    await Promise.all([
      db.ref(`calling/calls/${activeId}`).update({ status, endedAt: now, updatedAt: now }),
      releaseCallIndexes({ ...call, callId: activeId }),
      db.ref(`calling/signals/${activeId}`).remove()
    ]);
    return null;
  }
  await activeRef.transaction(current => current === activeId ? null : current);
  return null;
}

async function reserveCallUser(uid, callId, busyMessage = 'You are already on another call') {
  if (await activeCallForUser(uid)) throw Object.assign(new Error(busyMessage), { status: 409 });
  const result = await db.ref(`calling/active/${uid}`).transaction(current => current == null ? callId : undefined);
  if (!result.committed) throw Object.assign(new Error(busyMessage), { status: 409 });
}

async function releaseCallUser(uid, callId) {
  await db.ref(`calling/active/${uid}`).transaction(current => current === callId ? null : current);
}

async function releaseCallIndexes(call) {
  if (!call) return;
  await Promise.all([
    releaseCallUser(call.callerUid, call.callId),
    releaseCallUser(call.recipientUid, call.callId),
    db.ref(`calling/incoming/${call.recipientUid}/${call.callId}`).remove()
  ]);
}

async function incomingCallsForUser(uid) {
  const index = (await db.ref(`calling/incoming/${uid}`).once('value')).val() || {};
  const entries = await Promise.all(Object.keys(index).map(async callId => [
    callId,
    (await db.ref(`calling/calls/${callId}`).once('value')).val()
  ]));
  const calls = [];
  const now = Date.now();
  for (const [callId, call] of entries) {
    if (call?.status === 'ringing' && call.expiresAt > now) calls.push(call);
    else {
      if (call?.status === 'ringing' && call.expiresAt <= now) {
        await db.ref(`calling/calls/${callId}`).update({ status: 'missed', endedAt: now, updatedAt: now });
        if (call) await releaseCallIndexes({ ...call, callId });
        await db.ref(`calling/signals/${callId}`).remove();
      } else await db.ref(`calling/incoming/${uid}/${callId}`).remove();
    }
  }
  return calls;
}

async function usernameCallingAuth(req, res, mode) {
  try {
    if (!adminApp || !db) throw Object.assign(new Error('Calling service is unavailable'), { status: 503 });
    if (!allowCallingPasswordAttempt(req, mode)) throw Object.assign(new Error('Too many attempts. Please wait 15 minutes and try again.'), { status: 429 });
    const userId = String(req.body?.userId || '').trim();
    const password = String(req.body?.password || '');
    if (!/^[A-Za-z0-9][A-Za-z0-9_-]{2,23}$/.test(userId) || Buffer.byteLength(password, 'utf8') > 1024) {
      throw Object.assign(new Error('Enter a valid User ID and password.'), { status: 400 });
    }
    if (mode === 'create' && password.length < 12) throw Object.assign(new Error('Choose a password with at least 12 characters.'), { status: 400 });
    if (password.length < 6) throw Object.assign(new Error('User ID or password is incorrect.'), { status: 401 });
    const canonicalUserId = userId.toLowerCase();
    const accountRef = db.ref(`calling/credentials/${canonicalUserId}`);
    let account;
    if (mode === 'create') {
      const salt = crypto.randomBytes(16).toString('base64url');
      const passwordHash = await hashCallingPassword(password, salt);
      account = {
        uid: `call_${crypto.randomBytes(18).toString('hex')}`,
        userId,
        passwordSalt: salt,
        passwordHash,
        createdAt: Date.now()
      };
      const created = await accountRef.transaction(current => current == null ? account : undefined);
      if (!created.committed) throw Object.assign(new Error('That User ID is already taken. Choose another.'), { status: 409 });
      account = created.snapshot.val();
    } else {
      const snapshot = await accountRef.once('value');
      account = snapshot.val();
      const salt = account?.passwordSalt || DUMMY_CALLING_SALT;
      const candidateHash = await hashCallingPassword(password, salt);
      const expectedHash = account?.passwordHash || Buffer.alloc(64).toString('base64url');
      const candidate = Buffer.from(candidateHash, 'base64url');
      const expected = Buffer.from(expectedHash, 'base64url');
      if (!account || candidate.length !== expected.length || !crypto.timingSafeEqual(candidate, expected)) {
        throw Object.assign(new Error('User ID or password is incorrect.'), { status: 401 });
      }
    }
    const token = await admin.auth(adminApp).createCustomToken(account.uid, {
      callingUsername: account.userId
    });
    res.json({ token, userId: account.userId });
  } catch (error) { callError(res, error); }
}

app.post('/calling/auth/username/create', (req, res) => usernameCallingAuth(req, res, 'create'));
app.post('/calling/auth/username/signin', (req, res) => usernameCallingAuth(req, res, 'signin'));

app.post('/calling/native-link/code', async (req, res) => {
  try {
    const user = await callingUser(req);
    const profile = (await db.ref(`calling/users/${user.uid}`).once('value')).val();
    if (!profile?.uid) throw Object.assign(new Error('Finish setting up Calling before linking this device'), { status: 409 });
    const pairing = await issueNativeLinkCode(db, user.uid);
    res.json(pairing);
  } catch (error) { callError(res, error); }
});

app.post('/calling/native-link/claim', async (req, res) => {
  try {
    if (!adminApp || !db) throw Object.assign(new Error('Calling service is unavailable'), { status: 503 });
    const { deviceId, playerId, platform, deviceSecret } = req.body || {};
    const isWindows = platform === 'windows';
    const code = typeof req.body?.code === 'string' ? req.body.code.replace(/\s+/g, '') : '';
    if (typeof code !== 'string' || !/^[A-Za-z0-9_-]{40,50}$/.test(code)) throw Object.assign(new Error('Invalid or expired pairing code'), { status: 400 });
    if (typeof deviceId !== 'string' || !/^[a-zA-Z0-9_-]{12,80}$/.test(deviceId)) throw Object.assign(new Error('Invalid calling device'), { status: 400 });
    if (isWindows) {
      if (!isValidDesktopDeviceSecret(deviceSecret)) throw Object.assign(new Error('Invalid Windows device credentials'), { status: 400 });
    } else if (typeof playerId !== 'string' || !/^[0-9a-f-]{20,80}$/i.test(playerId)) {
      throw Object.assign(new Error('Enable notifications before pairing this device'), { status: 400 });
    }

    const uid = await resolveNativeLinkCode(db, code);
    if (!uid) throw Object.assign(new Error('Invalid or expired pairing code'), { status: 400 });

    const userRef = db.ref(`calling/users/${uid}`);
    const user = (await userRef.once('value')).val();
    if (!user?.uid) throw Object.assign(new Error('Calling account is no longer available'), { status: 404 });
    const deviceKey = getFirebaseSafeDeviceKey(deviceId);
    const now = Date.now();
    const device = {
      deviceId,
      ...(isWindows ? {} : { playerId }),
      native: true,
      platform: isWindows ? 'windows' : 'android',
      deviceName: isWindows ? 'Bhavishya Calling Plugin for Windows' : 'Bhavishya Calling Plugin',
      preferences: { notifications: true, ringtone: true, vibration: true, tone: 'classic' },
      updatedAt: now
    };
    const updates = {
      [`calling/users/${uid}/devices/${deviceKey}`]: device
    };
    if (isWindows) {
      updates[`calling/desktopDevices/${deviceKey}`] = {
        uid,
        deviceId,
        secretHash: hashDesktopDeviceSecret(deviceSecret),
        updatedAt: now
      };
    }
    await db.ref().update(updates);
    res.json({ ok: true, name: user.name || 'Calling account' });
  } catch (error) { callError(res, error); }
});

app.post('/calling/desktop/incoming', async (req, res) => {
  try {
    if (!adminApp || !db) throw Object.assign(new Error('Calling service is unavailable'), { status: 503 });
    const { deviceId, deviceSecret } = req.body || {};
    if (typeof deviceId !== 'string' || !/^[a-zA-Z0-9_-]{12,80}$/.test(deviceId)
      || !isValidDesktopDeviceSecret(deviceSecret)) {
      throw Object.assign(new Error('Invalid Windows device credentials'), { status: 400 });
    }
    const deviceKey = getFirebaseSafeDeviceKey(deviceId);
    const device = (await db.ref(`calling/desktopDevices/${deviceKey}`).once('value')).val();
    if (!isDesktopDeviceAuthorized(device, deviceId, deviceSecret)) {
      throw Object.assign(new Error('This PC is not linked. Pair it from Calling settings again.'), { status: 401 });
    }

    const calls = await incomingCallsForUser(device.uid);
    res.json({
      calls: calls.map(call => {
        return {
          callId: call.callId,
          callerName: call.callerName,
          callerPhoto: call.callerPhoto || '',
          type: call.type,
          expiresAt: call.expiresAt
        };
      })
    });
  } catch (error) { callError(res, error); }
});

app.post('/calling/desktop/unlink', async (req, res) => {
  try {
    if (!adminApp || !db) throw Object.assign(new Error('Calling service is unavailable'), { status: 503 });
    const { deviceId, deviceSecret } = req.body || {};
    if (typeof deviceId !== 'string' || !/^[a-zA-Z0-9_-]{12,80}$/.test(deviceId)
      || !isValidDesktopDeviceSecret(deviceSecret)) {
      throw Object.assign(new Error('Invalid Windows device credentials'), { status: 400 });
    }
    const deviceKey = getFirebaseSafeDeviceKey(deviceId);
    const device = (await db.ref(`calling/desktopDevices/${deviceKey}`).once('value')).val();
    if (!isDesktopDeviceAuthorized(device, deviceId, deviceSecret)) {
      throw Object.assign(new Error('This PC is not linked.'), { status: 401 });
    }
    await db.ref().update({
      [`calling/desktopDevices/${deviceKey}`]: null,
      [`calling/users/${device.uid}/devices/${deviceKey}`]: null
    });
    res.json({ ok: true });
  } catch (error) { callError(res, error); }
});

app.post('/calling/profile', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { playerId, deviceId, preferences = {} } = req.body || {};
    if (typeof deviceId !== 'string' || !/^[a-zA-Z0-9_-]{12,80}$/.test(deviceId)) throw Object.assign(new Error('Invalid calling device'), { status: 400 });
    const ref = db.ref(`calling/users/${user.uid}`);
    const allowedRingtones = ['classic', 'soft', 'chime', 'custom'];
    const cleanPreferences = {
      notifications: preferences.notifications !== false,
      ringtone: preferences.ringtone !== false,
      vibration: preferences.vibration !== false,
      tone: allowedRingtones.includes(preferences.tone) ? preferences.tone : 'classic'
    };
    const profile = {
      uid: user.uid,
      name: String(user.name || user.callingUsername || user.email || 'Bhavishya user').slice(0, 100),
      photoURL: /^https:\/\//.test(user.picture || '') ? String(user.picture).slice(0, 1000) : '',
      email: String(user.email || '').slice(0, 254),
      updatedAt: Date.now()
    };
    const deviceRef = ref.child(`devices/${getFirebaseSafeDeviceKey(deviceId)}`);
    const oldDevice = (await deviceRef.once('value')).val() || {};
    const validPlayerId = typeof playerId === 'string' && /^[0-9a-f-]{20,80}$/i.test(playerId);
    await Promise.all([
      ref.update(profile),
      deviceRef.set({ deviceId, playerId: validPlayerId ? playerId : (oldDevice.playerId || ''), preferences: cleanPreferences, updatedAt: Date.now() })
    ]);
    res.json({ profile: { uid: profile.uid, name: profile.name, photoURL: profile.photoURL, preferences: cleanPreferences } });
  } catch (error) { callError(res, error); }
});

app.delete('/calling/profile/device', async (req, res) => {
  try {
    const user = await callingUser(req);
    const deviceId = req.body?.deviceId;
    if (typeof deviceId !== 'string' || !/^[a-zA-Z0-9_-]{12,80}$/.test(deviceId)) throw Object.assign(new Error('Invalid calling device'), { status: 400 });
    await db.ref(`calling/users/${user.uid}/devices/${getFirebaseSafeDeviceKey(deviceId)}`).remove();
    res.json({ ok: true });
  } catch (error) { callError(res, error); }
});

app.get('/calling/users', async (req, res) => {
  try {
    const user = await callingUser(req);
    const snap = await db.ref('calling/users').once('value');
    const users = Object.values(snap.val() || {}).filter(item => item && item.uid !== user.uid && Object.keys(item.devices || {}).length > 0)
      .map(({ uid, name, photoURL }) => ({ uid, name, photoURL }));
    res.json({ users });
  } catch (error) { callError(res, error); }
});

app.get('/calling/ice', async (req, res) => {
  try {
    const user = await callingUser(req);
    const iceServers = [{ urls: ['stun:stun.l.google.com:19302', 'stun:stun1.l.google.com:19302'] }];
    if (TURN_SERVER_URLS.length && TURN_SHARED_SECRET) {
      const username = `${Math.floor(Date.now() / 1000) + 3600}:${user.uid}`;
      const credential = crypto.createHmac('sha1', TURN_SHARED_SECRET).update(username).digest('base64');
      iceServers.push({ urls: TURN_SERVER_URLS, username, credential });
    }
    res.json({ iceServers, turnConfigured: iceServers.length > 1 });
  } catch (error) { callError(res, error); }
});

app.post('/calling/calls', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { recipientUid, type } = req.body || {};
    if (!['audio', 'video'].includes(type) || typeof recipientUid !== 'string' || !/^[A-Za-z0-9_-]{20,128}$/.test(recipientUid) || recipientUid === user.uid) {
      throw Object.assign(new Error('Choose a valid recipient and call type'), { status: 400 });
    }
    const [callerSnap, recipientSnap] = await Promise.all([
      db.ref(`calling/users/${user.uid}`).once('value'),
      db.ref(`calling/users/${recipientUid}`).once('value')
    ]);
    const caller = callerSnap.val();
    const recipient = recipientSnap.val();
    if (!caller || !recipient || !Object.keys(recipient.devices || {}).length) throw Object.assign(new Error('Both people need to enable calling first'), { status: 404 });
    const now = Date.now();
    const rateRef = db.ref(`calling/rate/${user.uid}`);
    const rateResult = await rateRef.transaction(current => {
      const recent = (Array.isArray(current) ? current : []).filter(timestamp => Number(timestamp) > now - 300000);
      if (recent.length >= 8) return undefined;
      recent.push(now);
      return recent;
    });
    if (!rateResult.committed) throw Object.assign(new Error('Too many calls in a short time. Try again in a few minutes.'), { status: 429 });
    const callId = db.ref('calling/calls').push().key;
    const call = {
      callId, callerUid: user.uid, callerName: caller.name, callerPhoto: caller.photoURL || '',
      recipientUid, recipientName: recipient.name, recipientPhoto: recipient.photoURL || '',
      type, status: 'ringing', createdAt: now, updatedAt: now, expiresAt: now + 45000
    };
    await reserveCallUser(user.uid, callId);
    try { await reserveCallUser(recipientUid, callId, 'Recipient is already on another call'); }
    catch (error) { await releaseCallUser(user.uid, callId); throw error; }
    try {
      const updates = {};
      updates[`calling/calls/${callId}`] = call;
      updates[`calling/historyByUser/${user.uid}/${callId}`] = true;
      updates[`calling/historyByUser/${recipientUid}/${callId}`] = true;
      updates[`calling/incoming/${recipientUid}/${callId}`] = true;
      await db.ref().update(updates);
    } catch (error) {
      await Promise.all([releaseCallUser(user.uid, callId), releaseCallUser(recipientUid, callId)]);
      throw error;
    }
    const recipientDevices = Object.values(recipient.devices || {}).filter(device => device?.playerId && device.preferences?.notifications !== false);
    if (recipientDevices.length) {
      const callUrl = new URL(CALLING_APP_URL);
      callUrl.searchParams.set('incomingCall', callId);
      const url = callUrl.toString();
      try {
        await sendOneSignalNotification(recipientDevices.map(device => device.playerId), {
          title: `${caller.name} is calling`,
          body: `Incoming ${type === 'video' ? 'video' : 'voice'} call`
        }, { callId, callType: type, url, icon: caller.photoURL || '' });
      } catch (error) { console.warn('Call push could not be sent:', error.message); }
    }
    res.status(201).json({ call });
  } catch (error) { callError(res, error); }
});

app.get('/calling/incoming', async (req, res) => {
  try {
    const user = await callingUser(req);
    res.json({ calls: await incomingCallsForUser(user.uid) });
  } catch (error) { callError(res, error); }
});

app.get('/calling/history', async (req, res) => {
  try {
    const user = await callingUser(req);
    const index = (await db.ref(`calling/historyByUser/${user.uid}`).orderByKey().limitToLast(100).once('value')).val() || {};
    const now = Date.now();
    const entries = await Promise.all(Object.keys(index).map(async callId => [callId, (await db.ref(`calling/calls/${callId}`).once('value')).val()]));
    const calls = [];
    for (const [callId, call] of entries) {
      if (!call) continue;
      if (['ringing', 'accepted'].includes(call.status) && call.expiresAt <= now) {
        const status = call.status === 'ringing' ? 'missed' : 'ended';
        call.status = status; call.endedAt = now;
        await Promise.all([
          db.ref(`calling/calls/${callId}`).update({ status, endedAt: now, updatedAt: now }),
          db.ref(`calling/signals/${callId}`).remove(),
          releaseCallIndexes({ ...call, callId })
        ]);
      }
      calls.push(call);
    }
    calls.sort((a, b) => b.createdAt - a.createdAt);
    calls.splice(100);
    res.json({ calls });
  } catch (error) { callError(res, error); }
});

app.post('/calling/calls/:callId/ringing', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { ref, call } = await participantCall(user.uid, req.params.callId);
    if (call.recipientUid !== user.uid || call.status !== 'ringing' || call.expiresAt <= Date.now()) throw Object.assign(new Error('This call is no longer ringing'), { status: 409 });
    if (call.recipientRingingAt) return res.json({ call });
    const updated = { ...call, recipientRingingAt: Date.now(), updatedAt: Date.now() };
    await ref.update({ recipientRingingAt: updated.recipientRingingAt, updatedAt: updated.updatedAt });
    res.json({ call: updated });
  } catch (error) { callError(res, error); }
});

app.post('/calling/calls/:callId/respond', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { ref, call } = await participantCall(user.uid, req.params.callId);
    if (call.recipientUid !== user.uid || call.status !== 'ringing' || call.expiresAt <= Date.now()) throw Object.assign(new Error('This call is no longer available'), { status: 409 });
    const accepted = req.body?.action === 'accept';
    if (!accepted && req.body?.action !== 'reject') throw Object.assign(new Error('Invalid call response'), { status: 400 });
    const now = Date.now();
    const updated = { ...call, status: accepted ? 'accepted' : 'rejected', answeredAt: accepted ? now : null, endedAt: accepted ? null : now, expiresAt: accepted ? now + 21600000 : call.expiresAt, updatedAt: now };
    await ref.set(updated);
    if (accepted) await db.ref(`calling/incoming/${call.recipientUid}/${call.callId}`).remove();
    else {
      await releaseCallIndexes(call);
      await db.ref(`calling/signals/${req.params.callId}`).remove();
    }
    res.json({ call: updated });
  } catch (error) { callError(res, error); }
});

app.post('/calling/calls/:callId/end', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { ref, call } = await participantCall(user.uid, req.params.callId);
    if (['ended', 'rejected', 'missed', 'cancelled'].includes(call.status)) return res.json({ call });
    const status = call.status === 'ringing' ? (call.callerUid === user.uid ? 'cancelled' : 'missed') : 'ended';
    const updated = { ...call, status, endedAt: Date.now(), updatedAt: Date.now() };
    await ref.set(updated);
    await Promise.all([releaseCallIndexes(call), db.ref(`calling/signals/${req.params.callId}`).remove()]);
    res.json({ call: updated });
  } catch (error) { callError(res, error); }
});

app.get('/calling/calls/:callId', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { call } = await participantCall(user.uid, req.params.callId);
    if (['ringing', 'accepted'].includes(call.status) && call.expiresAt <= Date.now()) {
      const now = Date.now();
      const updated = { ...call, status: call.status === 'ringing' ? 'missed' : 'ended', endedAt: now, updatedAt: now };
      await db.ref(`calling/calls/${req.params.callId}`).set(updated);
      await Promise.all([releaseCallIndexes(call), db.ref(`calling/signals/${req.params.callId}`).remove()]);
      return res.json({ call: updated });
    }
    res.json({ call });
  } catch (error) { callError(res, error); }
});

app.post('/calling/calls/:callId/signals', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { call } = await participantCall(user.uid, req.params.callId);
    if (call.status !== 'accepted') throw Object.assign(new Error('Call is not active'), { status: 409 });
    const { kind, payload } = req.body || {};
    if (!['offer', 'answer', 'candidate'].includes(kind) || !payload || JSON.stringify(payload).length > 20000) throw Object.assign(new Error('Invalid call signal'), { status: 400 });
    if (kind === 'offer' && user.uid !== call.callerUid || kind === 'answer' && user.uid !== call.recipientUid) throw Object.assign(new Error('Invalid signaling participant'), { status: 403 });
    const signalRef = db.ref(`calling/signals/${req.params.callId}`).push();
    await signalRef.set({ fromUid: user.uid, kind, payload, createdAt: Date.now() });
    res.status(201).json({ id: signalRef.key });
  } catch (error) { callError(res, error); }
});

app.get('/calling/calls/:callId/signals', async (req, res) => {
  try {
    const user = await callingUser(req);
    const { call } = await participantCall(user.uid, req.params.callId);
    if (call.status !== 'accepted') return res.json({ signals: [] });
    const snap = await db.ref(`calling/signals/${req.params.callId}`).once('value');
    const signals = Object.entries(snap.val() || {}).filter(([, signal]) => signal?.fromUid !== user.uid && (!req.query.after || Number(signal.createdAt) > Number(req.query.after)))
      .map(([id, signal]) => ({ id, ...signal }));
    res.json({ signals });
  } catch (error) { callError(res, error); }
});

// Protected test endpoint to send to a single token
app.post('/send-test', async (req, res) => {
  const key = req.headers['x-api-key'] || req.query.api_key || req.body.api_key;
  // If ADMIN_API_KEY is set, only reject when an API key is provided but incorrect.
  if (ADMIN_API_KEY && key && key !== ADMIN_API_KEY) return res.status(401).json({ error: 'unauthorized' });

  const { token, title, body } = req.body;
  if (!token) return res.status(400).json({ error: 'token required' });

  const notification = {
    title: title || 'Bhavishya',
    body: body || 'Update app for a better experience 🚀'
  };
  const data = {};

  if (!adminApp) {
    return res.status(503).json({ error: 'Firebase Admin is not initialized. Set credentials first.' });
  }

  try {
    const r = await admin.messaging().send(buildFcmMessage(token, notification, data));
    res.json({ ok: true, result: r });
  } catch (err) {
    console.error('send-test error', err);
    res.status(500).json({ error: err.message });
  }
});

// Helper: Get Firebase-safe user key from username/email
function getFirebaseSafeUserKey(username) {
  if (!username || typeof username !== 'string') return 'unknown';
  return String(username)
    .trim()
    .toLowerCase()
    .replace(/\.+/g, '_')  // Replace . with _
    .replace(/[#$\[\]]/g, '_')  // Replace invalid Firebase chars with _
    .replace(/\s+/g, '_')  // Replace spaces with _
    .substring(0, 100);  // Limit length
}


const messengerLoginAttempts = new Map();
const MESSENGER_LOGIN_WINDOW_MS = 15 * 60 * 1000;
const MESSENGER_LOGIN_MAX_ATTEMPTS = 10;

function allowMessengerLoginAttempt(req, username) {
  const address = crypto.createHash('sha256')
    .update(String(req.ip || req.socket?.remoteAddress || 'unknown'))
    .digest('hex');
  const key = `${address}:${String(username || '').trim().toLowerCase()}`;
  const now = Date.now();
  const record = messengerLoginAttempts.get(key);
  if (!record || now - record.startedAt >= MESSENGER_LOGIN_WINDOW_MS) {
    messengerLoginAttempts.set(key, { startedAt: now, count: 1 });
    return true;
  }
  if (record.count >= MESSENGER_LOGIN_MAX_ATTEMPTS) return false;
  record.count += 1;
  return true;
}

function hashMessengerPassword(password, salt) {
  return new Promise((resolve, reject) => crypto.scrypt(
    password, salt, 64,
    { N: 32768, r: 8, p: 1, maxmem: 64 * 1024 * 1024 },
    (error, key) => error ? reject(error) : resolve(key.toString('base64url'))
  ));
}

function safeCredentialEqual(first, second) {
  if (typeof first !== 'string' || typeof second !== 'string') return false;
  const a = Buffer.from(first);
  const b = Buffer.from(second);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

async function verifyMessengerCredential(credential, password) {
  if (!credential || typeof credential.salt !== 'string' || typeof credential.passwordHash !== 'string') return false;
  if (credential.algorithm === 'scrypt') {
    const candidate = await hashMessengerPassword(password, credential.salt);
    return safeCredentialEqual(candidate, credential.passwordHash);
  }
  const legacy = crypto.createHash('sha256').update(`${credential.salt}:${password}`).digest('hex');
  return safeCredentialEqual(legacy, credential.passwordHash);
}

function messengerChannelFromRoboId(roboId) {
  const value = String(roboId || '').trim();
  const privateMatch = value.match(/^p-(\d{3})$/i);
  if (privateMatch) return `p-${privateMatch[1]}`;
  const channelMatch = value.match(/^ch-(\d{3})$/i);
  return channelMatch ? channelMatch[1] : 'general';
}

app.post('/auth/login', async (req, res) => {
  try {
    if (!adminApp || !db) return res.status(503).json({ error: 'Messenger sign-in is temporarily unavailable.' });
    const body = req.body || {};
    const username = typeof body.username === 'string' ? body.username.trim() : '';
    const password = typeof body.password === 'string' ? body.password.trim() : '';
    const roboId = typeof body.robo_id === 'string' ? body.robo_id.trim() : '';
    if (!username || username.length > 100 || !password || Buffer.byteLength(password, 'utf8') > 1024) {
      return res.status(400).json({ error: 'Enter a valid username and password.' });
    }
    if (!allowMessengerLoginAttempt(req, username)) {
      return res.status(429).json({ error: 'Too many sign-in attempts. Wait 15 minutes and try again.' });
    }

    const safeKey = getFirebaseSafeUserKey(username);
    const channel = messengerChannelFromRoboId(roboId);
    const adminSecretSnapshot = await db.ref('secretCode2').once('value');
    const adminSecret = adminSecretSnapshot.exists() ? String(adminSecretSnapshot.val() || '').trim() : '';
    const isAdmin = Boolean(adminSecret && password === adminSecret);
    if (isAdmin) {
      const token = await admin.auth(adminApp).createCustomToken('messenger_admin', {
        username, channel: 'admin', admin: true
      });
      return res.json({ allowed: true, username, channel: 'admin', isAdmin: true, token });
    }

    const credentialRef = db.ref(`authCredentials/${safeKey}`);
    let credential = (await credentialRef.once('value')).val();
    let legacyCredential = false;
    if (!credential) {
      credential = (await db.ref(`users/${safeKey}/loginCredential`).once('value')).val();
      legacyCredential = Boolean(credential);
    }

    if (credential) {
      if (!await verifyMessengerCredential(credential, password)) return res.json({ allowed: false });
      if (legacyCredential) {
        const salt = crypto.randomBytes(16).toString('base64url');
        const passwordHash = await hashMessengerPassword(password, salt);
        await credentialRef.set({ algorithm: 'scrypt', salt, passwordHash, updatedAt: Date.now() });
        await db.ref(`users/${safeKey}/loginCredential`).remove();
      }
    } else {
      const commonSnapshot = await db.ref('secretCode').once('value');
      const commonSecret = commonSnapshot.exists() ? String(commonSnapshot.val() || '').trim() : '';
      if (!commonSecret || password !== commonSecret) return res.json({ allowed: false });
    }

    if (/^p-\d{3}$/i.test(roboId)) {
      return res.json({ allowed: true, username, channel, isAdmin: false, privateChannel: true });
    }
    const token = await admin.auth(adminApp).createCustomToken(`messenger_${safeKey}`, {
      username, channel, admin: false
    });
    return res.json({ allowed: true, username, channel, isAdmin: false, token });
  } catch (error) {
    console.error('Messenger sign-in failed:', error.message);
    res.status(500).json({ error: 'Unable to sign in right now. Please try again.' });
  }
});

app.post('/auth/change-password', async (req, res) => {
  try {
    if (!adminApp || !db) return res.status(503).json({ error: 'Password service is temporarily unavailable.' });
    const match = String(req.headers.authorization || '').match(/^Bearer\s+(.+)$/i);
    if (!match) return res.status(401).json({ error: 'Sign in again before changing your password.' });
    let user;
    try { user = await admin.auth(adminApp).verifyIdToken(match[1]); }
    catch { return res.status(401).json({ error: 'Your sign-in expired. Sign in again.' }); }
    if (user.admin === true || typeof user.username !== 'string') {
      return res.status(403).json({ error: 'This account cannot change a messenger password here.' });
    }
    const safeKey = getFirebaseSafeUserKey(user.username);
    if (user.uid !== `messenger_${safeKey}`) return res.status(403).json({ error: 'Account identity mismatch.' });
    const password = typeof req.body?.password === 'string' ? req.body.password : '';
    if (!password || Buffer.byteLength(password, 'utf8') > 1024) {
      return res.status(400).json({ error: 'Enter a valid new password.' });
    }
    const salt = crypto.randomBytes(16).toString('base64url');
    const passwordHash = await hashMessengerPassword(password, salt);
    await db.ref(`authCredentials/${safeKey}`).set({
      algorithm: 'scrypt', salt, passwordHash, updatedAt: Date.now()
    });
    await db.ref(`users/${safeKey}/loginCredential`).remove();
    res.json({ ok: true });
  } catch (error) {
    console.error('Messenger password update failed:', error.message);
    res.status(500).json({ error: 'Unable to update your password right now.' });
  }
});

function getFirebaseSafeDeviceKey(deviceId) {
  if (!deviceId || typeof deviceId !== 'string') return 'unknown_device';
  return deviceId
    .trim()
    .replace(/\.+/g, '_')
    .replace(/[#$\[\]]/g, '_')
    .replace(/\s+/g, '_')
    .substring(0, 100);
}

// Endpoint to save OneSignal player id for a user
app.post('/save-onesignal-id', async (req, res) => {
  const key = req.headers['x-api-key'] || req.query.api_key || req.body.api_key;
  if (ADMIN_API_KEY && key && key !== ADMIN_API_KEY) return res.status(401).json({ error: 'unauthorized' });

  const { username, playerId, label } = req.body || {};
  if (!username || !playerId) return res.status(400).json({ error: 'username and playerId required' });

  if (!db) return res.status(503).json({ error: 'Firebase Admin is not initialized. Set credentials first.' });

  try {
    const safeKey = getFirebaseSafeUserKey(username);
    const safeDeviceKey = getFirebaseSafeDeviceKey(playerId);
    const deviceRef = db.ref(`users/${safeKey}/devices/${safeDeviceKey}`);
    await deviceRef.update({
      playerId,
      label: label || 'Device',
      enabled: true,
      lastUpdated: admin.database.ServerValue.TIMESTAMP
    });
    res.json({ ok: true });
  } catch (err) {
    console.error('save-onesignal-id error', err);
    res.status(500).json({ error: err.message || String(err) });
  }
});

app.post('/mark-user-offline', async (req, res) => {
  const { username } = req.body || {};
  if (!username || !db) {
    return res.json({ ok: true, skipped: true });
  }

  try {
    const safeKey = getFirebaseSafeUserKey(username);
    await db.ref(`users/${safeKey}/notifyWhenOffline`).set(true);
    await db.ref(`users/${safeKey}/lastSeen`).set(Date.now());
    res.json({ ok: true });
  } catch (err) {
    console.error('mark-user-offline error', err);
    res.status(500).json({ error: err.message || String(err) });
  }
});

// Debug helper: respond to GET so we can diagnose deployment mismatches from the browser
app.get('/summon-user', (req, res) => {
  res.json({ ok: false, method: 'GET', message: 'This endpoint expects POST with JSON { username }. If you see this, the server is reachable but the client may be sending the wrong method or path.' });
});

// Summon endpoint - send OneSignal notification to user's devices (requires ADMIN_API_KEY and OneSignal configured)
app.post('/summon-user', async (req, res) => {
  const key = req.headers['x-api-key'] || req.query.api_key || req.body.api_key;
  if (ADMIN_API_KEY && key && key !== ADMIN_API_KEY) return res.status(401).json({ error: 'unauthorized' });
  const { username, fromUsername, reason } = req.body || {};
  if (!username) return res.status(400).json({ error: 'username required' });
  if (!db) return res.status(503).json({ error: 'Firebase Admin not initialized' });

  try {
    const safeKey = getFirebaseSafeUserKey(username);
    const userSnap = await db.ref(`users/${safeKey}`).once('value');
    const user = userSnap.val();
    if (!user) return res.status(404).json({ error: 'user not found' });

    let pids = [];
    const devices = user.devices || {};
    if (devices && typeof devices === 'object') {
      Object.values(devices).forEach((device) => {
        if (device && device.playerId && device.enabled !== false) {
          pids.push(device.playerId);
        }
      });
    }

    if (!pids.length) {
      if (Array.isArray(user.oneSignalPlayerId)) pids = user.oneSignalPlayerId;
      else if (typeof user.oneSignalPlayerId === 'string' && user.oneSignalPlayerId) pids = [user.oneSignalPlayerId];
      else if (user.oneSignalPlayerIds && Array.isArray(user.oneSignalPlayerIds)) pids = user.oneSignalPlayerIds;
    }

    if (!pids.length) {
      const fallbackPid = user.oneSignalPlayerId;
      if (fallbackPid) pids.push(fallbackPid);
      else if (Array.isArray(user.oneSignalPlayerIds)) pids.push(...user.oneSignalPlayerIds);
    }

    if (!pids || pids.length === 0) return res.status(404).json({ error: 'no player id for user' });

    const senderName = fromUsername || 'Someone';
    const reasonText = reason ? ` [ Reason : ${reason} ]` : '';
    const notification = {
      title: 'Bhavishya',
      body: `Update app for a better experience 🚀${reasonText}`
    };
    const data = {
      summon: true,
      fromUsername: senderName,
      reason: reason || ''
    };
    const result = await sendOneSignalNotification(pids, notification, data);
    return res.json({ ok: true, playerIds: pids, result });
  } catch (err) {
    console.error('summon-user error', err);
    res.status(500).json({ error: err.message || String(err) });
  }
});

const port = process.env.PORT || 3000;
registerPrivateChannelRoutes(app, {
  firebaseDb: db,
  firebaseTimestamp: admin.database.ServerValue.TIMESTAMP,
  tokenSecret: PRIVATE_CHANNEL_TOKEN_SECRET,
  hatchableOtpUrl: HATCHABLE_OTP_URL,
  hatchableOtpApiSecret: HATCHABLE_OTP_API_SECRET,
  supabaseUrl: SUPABASE_URL,
  supabaseServiceRoleKey: SUPABASE_SERVICE_ROLE_KEY
});

app.listen(port, () => console.log('Push server listening on port', port));


