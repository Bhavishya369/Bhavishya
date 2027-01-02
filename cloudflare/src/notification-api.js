import { verifyWorkerSession } from './sessions.js';
import { limitBucket } from './messenger-auth.js';

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', Pragma: 'no-cache' }
  });
}

async function readBody(request) {
  const text = await request.text();
  return JSON.parse(text || '{}');
}

function bearer(request) {
  const header = request.headers.get('Authorization') || '';
  return header.startsWith('Bearer ') ? header.slice(7) : '';
}

function validPlayerId(value) {
  return typeof value === 'string' && /^[0-9a-f-]{20,80}$/i.test(value);
}

function legacyUserKey(username) {
  return String(username || 'unknown')
    .trim()
    .toLowerCase()
    .replace(/\.+/g, '_')
    .replace(/[#$\[\]]/g, '_')
    .replace(/\s+/g, '_')
    .slice(0, 100);
}

async function messengerClaims(request, env) {
  const claims = await verifyWorkerSession(bearer(request), env);
  return claims?.messenger === true ? claims : null;
}

async function audienceForUser(db, channel, username) {
  const setting = await db.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel=?').bind(channel).first();
  if (Number(setting?.enabled) !== 1) return 'all';
  const member = await db.prepare('SELECT 1 AS allowed FROM channel_whitelist_members WHERE channel=? AND normalized_username=? LIMIT 1')
    .bind(channel, String(username || '').trim().toLowerCase()).first();
  return member ? 'main' : 'open';
}

export async function handleNotificationApi(request, env) {
  const url = new URL(request.url);
  if (url.pathname === '/send-test') return json({ error: 'Notification test endpoint is not enabled.' }, 503);
  const claims = await messengerClaims(request, env);
  if (!claims) return json({ error: 'Sign in again to continue.' }, 401);

  if (url.pathname === '/save-onesignal-id' && request.method === 'POST') {
    const body = await readBody(request).catch(() => null);
    if (typeof body?.playerId !== 'string' || !/^[0-9a-f-]{20,80}$/i.test(body.playerId)) {
      return json({ error: 'A valid OneSignal player ID is required.' }, 400);
    }
    const now = Date.now();
    await env.DB.prepare(`INSERT INTO user_devices
      (user_key,device_key,provider,token,enabled,device_json,updated_at)
      VALUES (?,?,?,?,1,?,?)
      ON CONFLICT(user_key,device_key,provider) DO UPDATE SET token=excluded.token,enabled=1,device_json=excluded.device_json,updated_at=excluded.updated_at`)
      .bind(claims.userKey, String(body.playerId).slice(0, 100), 'onesignal', String(body.playerId), JSON.stringify({
        playerId: body.playerId, label: String(body.label || 'Device').slice(0, 80), lastUpdated: now
      }), now).run();
    return json({ ok: true });
  }

  if (url.pathname === '/mark-user-offline' && request.method === 'POST') {
    const now = Date.now();
    await env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at)
      VALUES (?,?,1,?) ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
      .bind(`users/${claims.userKey}/notifyWhenOffline`, 'true', now).run();
    await env.DB.prepare(`INSERT INTO rtdb_records (path,value_json,revision,updated_at)
      VALUES (?,?,1,?) ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json,revision=rtdb_records.revision+1,updated_at=excluded.updated_at`)
      .bind(`users/${claims.userKey}/lastSeen`, JSON.stringify(now), now).run();
    return json({ ok: true });
  }

  if (url.pathname === '/summon-user' && request.method === 'POST') {
    const body = await readBody(request).catch(() => null);
    const username = typeof body?.username === 'string' ? body.username.trim() : '';
    if (!username) return json({ error: 'username required' }, 400);
    const row = await env.DB.prepare(`SELECT user_key,username,notification_json,profile_json
      FROM app_users WHERE user_key=?`).bind(legacyUserKey(username)).first();
    if (!row) return json({ error: 'user not found' }, 404);
    let profile = {};
    let notification = {};
    try { profile = JSON.parse(row.profile_json || '{}'); } catch (_) {}
    try { notification = JSON.parse(row.notification_json || '{}'); } catch (_) {}
    const targetChannel = String(profile.channel || 'general');
    if (claims.admin !== true) {
      const callerChannel = String(claims.channel || 'general');
      if (targetChannel !== callerChannel) {
        return json({ error: 'You can only summon users in your channel.' }, 403);
      }
      const [callerAudience, targetAudience] = await Promise.all([
        audienceForUser(env.DB, callerChannel, claims.username),
        audienceForUser(env.DB, callerChannel, row.username)
      ]);
      if (callerAudience !== targetAudience) {
        return json({ error: 'You can only summon users in your audience.' }, 403);
      }
    }
    const ip = request.headers.get('CF-Connecting-IP') || 'unknown';
    if (!await limitBucket(env, `summon:${claims.userKey}:${row.user_key}:${ip}`, 10, 60)) {
      return json({ error: 'You are summoning users too quickly. Please wait a moment.' }, 429);
    }
    const devices = await env.DB.prepare(`SELECT token FROM user_devices
      WHERE user_key=? AND provider='onesignal' AND enabled=1`).bind(row.user_key).all();
    const ids = new Set(devices.results.map(device => device.token).filter(validPlayerId));
    for (const legacyDevices of [notification.devices, profile.devices]) {
      if (legacyDevices && typeof legacyDevices === 'object') {
        for (const device of Object.values(legacyDevices)) {
          if (device?.enabled !== false && validPlayerId(device?.playerId)) ids.add(device.playerId);
        }
      }
    }
    for (const legacyIds of [notification.oneSignalPlayerId, notification.oneSignalPlayerIds,
      profile.oneSignalPlayerId, profile.oneSignalPlayerIds]) {
      for (const playerId of Array.isArray(legacyIds) ? legacyIds : [legacyIds]) {
        if (validPlayerId(playerId)) ids.add(playerId);
      }
    }
    if (!ids.size) return json({ error: 'no player id for user' }, 404);
    const restApiKey = String(env.ONESIGNAL_REST_API_KEY || env.ONE_SIGNAL_REST_API_KEY || '');
    const appId = String(env.ONESIGNAL_APP_ID || env.ONE_SIGNAL_APP_ID || '');
    if (!restApiKey || !appId) return json({ error: 'OneSignal is not configured.' }, 503);
    const senderName = String(claims.username || 'Bhavishya').slice(0, 100);
    const reason = typeof body.reason === 'string' ? body.reason.slice(0, 240) : '';
    const response = await fetch('https://onesignal.com/api/v1/notifications', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json; charset=utf-8', Authorization: `Basic ${restApiKey}` },
      body: JSON.stringify({
        app_id: appId,
        include_player_ids: [...ids],
        headings: { en: 'Bhavishya' },
        contents: { en: `Update app for a better experience 🚀${reason ? ` [ Reason : ${reason} ]` : ''}` },
        data: { summon: true, fromUsername: senderName, reason }
      })
    });
    const result = await response.json().catch(() => ({}));
    if (!response.ok) return json({ error: 'Unable to send the summon notification.' }, 502);
    return json({ ok: true, result });
  }

  return json({ error: 'Notification route not found.' }, 404);
}
