import { retentionApi, cleanupRetainedMessages } from './message-retention.js';
import { createHash } from 'node:crypto';
import { applyDisconnectAction, handleRtdbRequest, validateDisconnectAction } from './rtdb-api.js';
import { handleMessengerAuth } from './messenger-auth.js';
import { handleCallingApi } from './calling-api.js';
import { handlePrivateChannelApi } from './private-channel-api.js';
import { handleNotificationApi } from './notification-api.js';
import { handleCloudflareMonitor } from './cloudflare-monitor.js';
import { verifyWorkerSession, verifyWorkerSessionHash } from './sessions.js';

const DEFAULT_ALLOWED_ORIGINS = ['https://bhavishya369.github.io'];

function allowedOrigins(env) {
  const configured = String(env.ALLOWED_ORIGINS || '').split(',').map(value => value.trim()).filter(Boolean);
  return new Set(configured.length ? configured : DEFAULT_ALLOWED_ORIGINS);
}

function json(data, status = 200, headers = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...headers }
  });
}

export default {
  async scheduled(event, env, ctx) {
    ctx.waitUntil(cleanupRetainedMessages(env).catch(error => {
      console.error('Scheduled message-retention cleanup failed:', error);
    }));
  },
  async fetch(request, env) {
    const origin = request.headers.get('Origin');
    const cors = {};
    if (origin && allowedOrigins(env).has(origin)) {
      cors['Access-Control-Allow-Origin'] = origin;
      cors['Access-Control-Allow-Methods'] = 'GET,POST,PUT,DELETE,OPTIONS';
      cors['Access-Control-Allow-Headers'] = 'Content-Type,Authorization,Accept';
      cors['Access-Control-Max-Age'] = '86400';
      cors.Vary = 'Origin';
    } else if (origin) {
      return json({ error: 'Origin is not allowed.' }, 403);
    }

    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: cors });
    const url = new URL(request.url);
    if (url.pathname === '/message-retention') {
      if (env.MIGRATION_API_ENABLED !== 'true') {
        return json({ error: 'Cloud Messenger is not ready for retention requests.' }, 503, cors);
      }
      let response;
      try {
        response = await retentionApi(request, env);
      } catch (error) {
        console.error('Cloudflare message-retention request failed:', error);
        response = json({ error: 'Message retention is temporarily unavailable.' }, 503);
      }
      const headers = new Headers(response.headers);
      for (const [key, value] of Object.entries(cors)) headers.set(key, value);
      return new Response(response.body, {status: response.status, headers});
    }
    if (url.pathname === '/health' && request.method === 'GET') {
      try {
        await env.DB.prepare('SELECT 1 AS ready').first();
        const migration = await env.DB.prepare(`SELECT
          EXISTS(SELECT 1 FROM sqlite_master WHERE type='table' AND name='private_channel_rooms') AS private_rooms_ready,
          EXISTS(SELECT 1 FROM sqlite_master WHERE type='table' AND name='calling_signals') AS calling_signals_ready,
          EXISTS(SELECT 1 FROM pragma_table_info('message_reactions') WHERE name='is_active') AS reaction_toggle_ready,
          EXISTS(SELECT 1 FROM sqlite_master WHERE type='table' AND name='message_retention_audience') AS audience_retention_ready,
          EXISTS(SELECT 1 FROM sqlite_master WHERE type='table' AND name='retention_check_gate_audience') AS audience_retention_gate_ready,
          EXISTS(SELECT 1 FROM sqlite_master WHERE type='table' AND name='retention_cursor_audience') AS audience_retention_cursor_ready,
          EXISTS(SELECT 1 FROM sqlite_master WHERE type='table' AND name='message_stars_audience') AS audience_stars_ready`).first();
        const migrationsReady = Boolean(migration?.private_rooms_ready && migration?.calling_signals_ready &&
          migration?.reaction_toggle_ready && migration?.audience_retention_ready &&
          migration?.audience_retention_gate_ready && migration?.audience_retention_cursor_ready &&
          migration?.audience_stars_ready);
        return json({
          ok: true,
          api: 'ready',
          database: 'ready',
          migration: migrationsReady ? 'remote-ready' : 'remote-migrations-pending',
          cutover: migrationsReady && env.MIGRATION_API_ENABLED === 'true' ? 'enabled' : 'not-ready'
        }, 200, cors);
      } catch (error) {
        return json({ ok: false, api: 'ready', database: 'unavailable' }, 503, cors);
      }
    }

    if (url.pathname.startsWith('/calling/')) {
      let response;
      try {
        response = await handleCallingApi(request, env);
      } catch (error) {
        console.error('Cloudflare Calling API request failed:', error);
        response = json({ error: 'Calling service is temporarily unavailable.' }, 503);
      }
      const headers = new Headers(response.headers);
      for (const [key, value] of Object.entries(cors)) headers.set(key, value);
      return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
    }

    if (env.MIGRATION_API_ENABLED !== 'true') {
      return json({ error: 'Cloudflare migration routes are not enabled until parity checks are complete.' }, 503, cors);
    }

    if (url.pathname === '/rtdb') {
      try {
        return await handleRtdbRequest(request, env, cors);
      } catch (error) {
        console.error('Cloudflare RTDB request failed:', error);
        return json({ error: 'Messenger database is temporarily unavailable.' }, 503, cors);
      }
    }
    if (url.pathname.startsWith('/messenger/')) {
      let response;
      try {
        response = await handleMessengerAuth(request, env);
      } catch (error) {
        console.error('Cloudflare Messenger API request failed:', error);
        response = json({ error: 'Messenger service is temporarily unavailable.' }, 503);
      }
      const headers = new Headers(response.headers);
      for (const [key, value] of Object.entries(cors)) headers.set(key, value);
      return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
    }
    if (url.pathname === '/messenger-ad-limit') {
      try {
        const claims = await verifyWorkerSession((request.headers.get('Authorization') || '').replace(/^Bearer /, ''), env);
        if (!claims?.messenger) return json({ error: 'Sign in again.' }, 401, cors);
        if (request.method === 'GET') {
          const row = await env.DB.prepare('SELECT revision FROM messenger_ad_limit_reset WHERE id = 1').first();
          return json({ revision: Number(row?.revision || 0) }, 200, cors);
        }
        if (request.method !== 'POST') return json({ error: 'Method not allowed.' }, 405, cors);
        if (claims.admin !== true) return json({ error: 'Admin required.' }, 403, cors);
        const row = await env.DB.prepare('INSERT INTO messenger_ad_limit_reset (id, revision) VALUES (1, 1) ON CONFLICT(id) DO UPDATE SET revision = revision + 1 RETURNING revision').first();
        return json({ revision: Number(row.revision) }, 200, cors);
      } catch (error) {
        console.error('Ad limit reset request failed:', error);
        return json({ error: 'Ad limit service unavailable.' }, 503, cors);
      }
    }
    if (url.pathname === '/admin/cloudflare-monitor') {
      const response = await handleCloudflareMonitor(request, env);
      const headers = new Headers(response.headers);
      for (const [key, value] of Object.entries(cors)) headers.set(key, value);
      return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
    }
    if (url.pathname.startsWith('/private-channels/')) {
      const response = await handlePrivateChannelApi(request, env);
      const headers = new Headers(response.headers);
      for (const [key, value] of Object.entries(cors)) headers.set(key, value);
      return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
    }
    if (['/save-onesignal-id', '/mark-user-offline', '/summon-user', '/send-test'].includes(url.pathname)) {
      const response = await handleNotificationApi(request, env);
      const headers = new Headers(response.headers);
      for (const [key, value] of Object.entries(cors)) headers.set(key, value);
      return new Response(response.body, { status: response.status, statusText: response.statusText, headers });
    }
    if (url.pathname.startsWith('/rooms/')) {
      const roomId = url.pathname.slice('/rooms/'.length).split('/')[0];
      if (!roomId || roomId.length > 128) return json({ error: 'Invalid room.' }, 400, cors);
      const id = env.ROOMS.idFromName(roomId);
      return env.ROOMS.get(id).fetch(request);
    }
    return json({ error: 'This API route is not migrated yet.' }, 503, cors);
  }
};

export class MessengerRoom {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
  }

  async fetch(request) {
    const upgrade = request.headers.get('Upgrade');
    if (upgrade !== 'websocket') return json({ error: 'WebSocket upgrade required.' }, 426);
    const auth = request.headers.get('Authorization') || '';
    const protocols = (request.headers.get('Sec-WebSocket-Protocol') || '').split(',').map(value => value.trim());
    const bearer = auth.startsWith('Bearer ') ? auth.slice(7)
      : protocols[0] === 'bearer' ? protocols[1] || '' : '';
    const claims = await verifyWorkerSession(bearer, this.env);
    if (!claims?.messenger || typeof claims.userKey !== 'string') {
      return json({ error: 'A valid Messenger session is required.' }, 401);
    }
    const roomId = new URL(request.url).pathname.split('/').filter(Boolean).at(-1);
    if (claims.admin !== true) {
      const setting = await this.env.DB.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel = ?').bind(String(claims.channel || 'general')).first();
      let audience = 'all';
      if (Number(setting?.enabled) === 1) {
        const member = await this.env.DB.prepare('SELECT 1 AS allowed FROM channel_whitelist_members WHERE channel = ? AND normalized_username = ? LIMIT 1')
          .bind(String(claims.channel || 'general'), String(claims.username || '').trim().toLowerCase()).first();
        audience = member ? 'main' : 'open';
      }
      if (roomId !== `channel-${claims.channel}-${audience}`) return json({ error: 'Permission denied.' }, 403);
    }
    const pair = new WebSocketPair();
    const [client, server] = [pair[0], pair[1]];
    server.serializeAttachment({
      claims,
      sessionTokenHash: createHash('sha256').update(bearer).digest('hex'),
      sessionVerifiedAt: Date.now(),
      disconnectActions: [],
      windowStartedAt: Date.now(),
      messageCount: 0
    });
    this.ctx.acceptWebSocket(server);
    const headers = {};
    if (!auth.startsWith('Bearer ') && protocols[0] === 'bearer') headers['Sec-WebSocket-Protocol'] = 'bearer';
    return new Response(null, { status: 101, webSocket: client, headers });
  }

  async webSocketMessage(socket, data) {
    let entry = socket.deserializeAttachment();
    if (!entry?.claims?.messenger) return;
    if (Date.now() - Number(entry.sessionVerifiedAt || 0) >= 30_000) {
      const currentClaims = await verifyWorkerSessionHash(entry.sessionTokenHash, this.env);
      if (!currentClaims?.messenger) {
        try { socket.close(1008, 'Messenger session expired or was revoked.'); } catch (_) {}
        return;
      }
      entry.claims = currentClaims;
      entry.sessionVerifiedAt = Date.now();
      socket.serializeAttachment(entry);
    }
    let message;
    try {
      const text = String(data);
      if (text.length > 65_536) throw new Error('Realtime message is too large.');
      message = JSON.parse(text);
    } catch (error) {
      console.warn('Rejected invalid realtime message:', error.message);
      return;
    }
    if (Date.now() - entry.windowStartedAt >= 60_000) {
      entry.windowStartedAt = Date.now();
      entry.messageCount = 0;
    }
    entry.messageCount += 1;
    socket.serializeAttachment(entry);
    if (entry.messageCount > 120) {
      try { socket.close(1008, 'Realtime message rate limit exceeded.'); } catch (_) {}
      return;
    }

    if (message.type === 'disconnect-register' || message.type === 'disconnect-cancel') {
      const requestId = typeof message.requestId === 'string' ? message.requestId.slice(0, 80) : '';
      const action = message.action;
      try {
        if (!requestId || !action || typeof action.path !== 'string' || action.path.length > 2048) {
          throw new Error('Invalid disconnect action.');
        }
        if (message.type === 'disconnect-cancel') {
          if (!await validateDisconnectAction(this.env, entry.claims, { path: action.path, op: 'cancel' })) {
            throw new Error('Disconnect cancellation is not authorized.');
          }
          const path = action.path.split('/').filter(Boolean).join('/');
          entry.disconnectActions = entry.disconnectActions.filter(queued =>
            queued.path !== path && !queued.path.startsWith(`${path}/`));
        } else {
          if (!await validateDisconnectAction(this.env, entry.claims, action)) {
            throw new Error('Disconnect action is not authorized.');
          }
          const normalizedPath = action.path.split('/').filter(Boolean).join('/');
          entry.disconnectActions = entry.disconnectActions.filter(queued => queued.path !== normalizedPath);
          entry.disconnectActions.push({ path: normalizedPath, op: action.op, value: action.value });
        }
        socket.serializeAttachment(entry);
        socket.send(JSON.stringify({ type: 'disconnect-ack', requestId, ok: true }));
      } catch (error) {
        socket.serializeAttachment(entry);
        socket.send(JSON.stringify({ type: 'disconnect-ack', requestId, ok: false, error: error.message }));
      }
      return;
    }

    const sender = entry.claims;
    if (message.type === 'invalidate') {
      if (typeof message.path !== 'string' || message.path.length > 2048) return;
      const path = message.path.split('/').filter(Boolean).join('/');
      const envelope = JSON.stringify({ type: 'invalidate', path });
      this.broadcast(envelope);
      return;
    }
    if (message.type === 'typing' || message.type === 'presence' || message.type === 'message' ||
      message.type === 'reaction' || message.type === 'call') {
      const envelope = JSON.stringify({
        type: message.type,
        userKey: sender.userKey,
        username: sender.username,
        channel: sender.channel,
        data: message.data && typeof message.data === 'object' ? message.data : null,
        timestamp: Date.now()
      });
      this.broadcast(envelope);
    }
    socket.serializeAttachment(entry);
  }

  async webSocketClose(socket) {
    await this.handleDisconnect(socket);
  }

  async webSocketError(socket, error) {
    console.error('Realtime WebSocket failed:', error?.message || 'unknown error');
    await this.handleDisconnect(socket);
  }

  broadcast(message) {
    for (const socket of this.ctx.getWebSockets()) {
      try { socket.send(message); } catch (error) { console.warn('Realtime broadcast failed:', error.message); }
    }
  }

  async handleDisconnect(socket) {
    const entry = socket.deserializeAttachment();
    if (!entry?.claims || !Array.isArray(entry.disconnectActions)) return;
    const actions = entry.disconnectActions;
    entry.disconnectActions = [];
    try { socket.serializeAttachment(entry); }
    catch (error) { console.error('Could not clear realtime disconnect actions:', error.message); }
    for (const action of actions) {
      try {
        await applyDisconnectAction(this.env, entry.claims, action);
        this.broadcast(JSON.stringify({ type: 'invalidate', path: action.path }));
      } catch (error) {
        console.error('Realtime disconnect action failed:', action.path, error.message);
      }
    }
  }
}
