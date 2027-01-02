import { verifyWorkerSession } from './sessions.js';

const defaults = { enabled: false, hours: 24, excludeCode: true, excludeStarred: true };
const schema = [
  'CREATE TABLE IF NOT EXISTS retention_check_gate_audience (channel TEXT NOT NULL, audience TEXT NOT NULL CHECK(audience IN (\'main\',\'open\')), checked_at INTEGER NOT NULL, PRIMARY KEY(channel,audience))',
  'CREATE TABLE IF NOT EXISTS message_retention_audience (channel TEXT NOT NULL, audience TEXT NOT NULL CHECK(audience IN (\'main\',\'open\')), settings TEXT NOT NULL, PRIMARY KEY(channel,audience))',
  'CREATE TABLE IF NOT EXISTS retention_cursor_audience (channel TEXT NOT NULL, audience TEXT NOT NULL CHECK(audience IN (\'main\',\'open\')), ts INTEGER NOT NULL, id TEXT NOT NULL, PRIMARY KEY(channel,audience))',
  'CREATE TABLE IF NOT EXISTS message_stars_audience (channel TEXT NOT NULL, audience TEXT NOT NULL CHECK(audience IN (\'main\',\'open\')), message_id TEXT NOT NULL, user_key TEXT NOT NULL, PRIMARY KEY(channel,audience,message_id,user_key))'
];
async function init(db) { await db.batch(schema.map(s => db.prepare(s))); }
function json(value, status = 200) {
  return new Response(JSON.stringify(value), {status, headers:{'Content-Type':'application/json','Cache-Control':'no-store'}});
}
function channelOf(claims) { return String(claims.channel || 'general'); }
function codeLike(text) {
  return /\`\`\`|<\/?(?:html|script|style|div|span|body|head|pre|code)\b|(?:^|\n)\s*(?:def |class |import |from \S+ import |function\s|const\s|let\s|var\s|#include\s|public\s|private\s|using\s|package\s|fn\s|func\s|SELECT\s|INSERT\s|CREATE\s|console\.|if\s*\(|for\s*\(|while\s*\(|return\s|#!|\$\w+\s*=)/im.test(text);
}
export async function retentionApi(request, env) {
  const token = (request.headers.get('Authorization') || '').replace(/^Bearer /, '');
  const claims = await verifyWorkerSession(token, env);
  if (!claims?.messenger || !claims.userKey) return json({error:'Sign in required.'},401);
  const db = env.DB, channel = channelOf(claims);
  const audience = await resolveAudience(db, claims, channel);
  const settingsAudience = audience === 'open' ? 'open' : 'main';
  await init(db);
  const url = new URL(request.url);
  const row = await db.prepare('SELECT settings FROM message_retention_audience WHERE channel=? AND audience=?').bind(channel,settingsAudience).first();
  const settings = row ? JSON.parse(row.settings) : defaults;
  if (request.method === 'GET') {
    const stars = audience === 'all'
      ? await db.prepare('SELECT message_id FROM message_stars_audience WHERE channel=? AND user_key=?').bind(channel,claims.userKey).all()
      : await db.prepare('SELECT message_id FROM message_stars_audience WHERE channel=? AND audience=? AND user_key=?').bind(channel,audience,claims.userKey).all();
    return json({settings, stars:stars.results.map(r=>r.message_id), canManage:true});
  }
  if (request.method !== 'POST') return json({error:'Method not allowed.'},405);
  let body; try { body = await request.json(); } catch { return json({error:'Invalid JSON.'},400); }
  if (body.action === 'cleanup') {
    // Channel comes exclusively from the verified session, never the request body.
    if (!settings.enabled) return json({ok:true, skipped:true});
    // Atomic shared cooldown prevents every connected device from scanning the channel.
    const now=Date.now();
    const gate=await db.prepare(`INSERT INTO retention_check_gate_audience(channel,audience,checked_at) VALUES(?,?,?)
      ON CONFLICT(channel,audience) DO UPDATE SET checked_at=excluded.checked_at
      WHERE retention_check_gate_audience.checked_at <= ? RETURNING channel`).bind(channel,settingsAudience,now,now-3600000).first();
    if (!gate) return json({ok:true, skipped:true});
    await cleanupRetainedMessages(env, channel, audience === 'all' ? null : audience);
    return json({ok:true});
  }
  if (body.action === 'settings') {
    const s = body.settings || {};
    if (!Number.isInteger(s.hours) || s.hours < 1 || s.hours > 8760 || typeof s.enabled !== 'boolean' || typeof s.excludeCode !== 'boolean' || typeof s.excludeStarred !== 'boolean') return json({error:'Invalid settings.'},400);
    const next = {enabled:s.enabled,hours:s.hours,excludeCode:s.excludeCode,excludeStarred:s.excludeStarred};
    await db.prepare('INSERT INTO message_retention_audience(channel,audience,settings) VALUES(?,?,?) ON CONFLICT(channel,audience) DO UPDATE SET settings=excluded.settings').bind(channel,settingsAudience,JSON.stringify(next)).run();
    return json({settings:next});
  }
  if (body.action === 'star') {
    const id = body.id;
    if (typeof id !== 'string' || !/^[A-Za-z0-9_-]{1,128}$/.test(id) || typeof body.starred !== 'boolean') return json({error:'Invalid message.'},400);
    // Only messages in the caller's channel may be starred.
    const msg = await db.prepare('SELECT channel,audience FROM chat_messages WHERE message_id=?').bind(id).first();
    if (!msg || msg.channel !== channel) return json({error:'Message not found.'},404);
    if (claims.admin !== true) {
      const flag = await db.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel=?').bind(channel).first();
      if (Number(flag?.enabled) === 1) {
        const member = await db.prepare('SELECT 1 AS ok FROM channel_whitelist_members WHERE channel=? AND normalized_username=? LIMIT 1').bind(channel,String(claims.username || '').trim().toLowerCase()).first();
        if (msg.audience !== (member ? 'main' : 'open')) return json({error:'Permission denied.'},403);
      }
    }
    const messageAudience = msg.audience === 'open' ? 'open' : 'main';
    if (audience !== 'all' && messageAudience !== audience) return json({error:'Permission denied.'},403);
    if (body.starred) await db.prepare('INSERT OR IGNORE INTO message_stars_audience(channel,audience,message_id,user_key) VALUES(?,?,?,?)').bind(channel,messageAudience,id,claims.userKey).run();
    else await db.prepare('DELETE FROM message_stars_audience WHERE channel=? AND audience=? AND message_id=? AND user_key=?').bind(channel,messageAudience,id,claims.userKey).run();
    return json({ok:true});
  }
  return json({error:'Unknown action.'},400);
}
async function resolveAudience(db, claims, channel) {
  if (claims.admin === true) return 'all';
  const flag = await db.prepare('SELECT enabled FROM channel_whitelist_settings WHERE channel=?').bind(channel).first();
  if (Number(flag?.enabled) !== 1) return 'all';
  const member = await db.prepare('SELECT 1 AS ok FROM channel_whitelist_members WHERE channel=? AND normalized_username=? LIMIT 1')
    .bind(channel,String(claims.username || '').trim().toLowerCase()).first();
  return member ? 'main' : 'open';
}
export async function cleanupRetainedMessages(env, channel = null, onlyAudience = null) {
  const db = env.DB;
  await init(db);
  const configs = channel === null
    ? await db.prepare('SELECT channel,audience,settings FROM message_retention_audience').all()
    : await db.prepare('SELECT channel,audience,settings FROM message_retention_audience WHERE channel=?').bind(channel).all();
  for (const row of configs.results) {
    const s = JSON.parse(row.settings);
    if (!s.enabled || !Number.isInteger(s.hours) || s.hours < 1) continue;
    const cutoff = Date.now() - s.hours*3600000;
    if (onlyAudience && row.audience !== onlyAudience) continue;
    const cursor = await db.prepare('SELECT ts,id FROM retention_cursor_audience WHERE channel=? AND audience=?').bind(row.channel,row.audience).first();
    const batch = await db.prepare(`SELECT message_id,message_timestamp,payload_json FROM chat_messages
      WHERE channel=? AND audience=? AND message_timestamp>0 AND message_timestamp<=?
      AND (message_timestamp>? OR (message_timestamp=? AND message_id>?))
      ORDER BY message_timestamp,message_id LIMIT 200`)
      .bind(row.channel,row.audience,cutoff,cursor?.ts || 0,cursor?.ts || 0,cursor?.id || '').all();
    for (const msg of batch.results) {
      let payload; try { payload = JSON.parse(msg.payload_json); } catch { continue; }
      if (s.excludeCode && codeLike(String(payload.text || payload.message || payload.content || ''))) continue;
      const id=msg.message_id, path='chat/'+id;
      const guard = ` AND EXISTS (SELECT 1 FROM message_retention_audience WHERE channel=? AND audience=? AND settings=?)` +
        (s.excludeStarred ? ' AND NOT EXISTS (SELECT 1 FROM message_stars_audience WHERE channel=? AND audience=? AND message_id=?)' : '');
      const args = [row.channel,row.audience,row.settings,...(s.excludeStarred ? [row.channel,row.audience,id] : [])];
      // Require an exact mirrored record. Legacy parent records are never removed.
      await db.batch([
        db.prepare(`DELETE FROM chat_messages WHERE message_id=? AND channel=? AND audience=? AND payload_json=?
          AND EXISTS (SELECT 1 FROM rtdb_records WHERE path=? AND value_json=?)`+guard)
          .bind(id,row.channel,row.audience,msg.payload_json,path,msg.payload_json,...args),
        db.prepare(`DELETE FROM rtdb_records WHERE path=? AND value_json=?
          AND NOT EXISTS (SELECT 1 FROM chat_messages WHERE message_id=?)`+guard)
          .bind(path,msg.payload_json,id,...args),
        db.prepare(`DELETE FROM message_stars_audience WHERE channel=? AND audience=? AND message_id=?
          AND NOT EXISTS (SELECT 1 FROM chat_messages WHERE message_id=?)`).bind(row.channel,row.audience,id,id)
      ]);
    }
    const last=batch.results.at(-1);
    if (last && batch.results.length===200) {
      await db.prepare('INSERT INTO retention_cursor_audience(channel,audience,ts,id) VALUES(?,?,?,?) ON CONFLICT(channel,audience) DO UPDATE SET ts=excluded.ts,id=excluded.id')
        .bind(row.channel,row.audience,last.message_timestamp,last.message_id).run();
    } else await db.prepare('DELETE FROM retention_cursor_audience WHERE channel=? AND audience=?').bind(row.channel,row.audience).run();
  }
}
