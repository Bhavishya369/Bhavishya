import { createHash, randomBytes } from 'node:crypto';

const CODE_TTL_MS = 15 * 60 * 1000;
const CODE_PATTERN = /^[A-Za-z0-9_-]{40,50}$/;

const hashCode = code => createHash('sha256').update(code).digest('hex');

export async function issueNativeLinkCode(env, uid, now = Date.now()) {
  const active = await env.DB.prepare(`SELECT code,expires_at FROM calling_native_link_codes
    WHERE uid=? AND expires_at>?`).bind(uid, now).first();
  if (active) return { code: active.code, expiresAt: Number(active.expires_at), serverNow: now };

  const code = randomBytes(32).toString('base64url');
  const expiresAt = now + CODE_TTL_MS;
  await env.DB.prepare('DELETE FROM calling_native_link_codes WHERE expires_at<=?').bind(now).run();
  await env.DB.prepare(`INSERT INTO calling_native_link_codes (uid,code,code_sha256,created_at,expires_at)
    VALUES (?,?,?,?,?) ON CONFLICT(uid) DO UPDATE SET
      code=excluded.code,code_sha256=excluded.code_sha256,created_at=excluded.created_at,expires_at=excluded.expires_at
    WHERE calling_native_link_codes.expires_at<=?`)
    .bind(uid, code, hashCode(code), now, expiresAt, now).run();
  const issued = await env.DB.prepare('SELECT code,expires_at FROM calling_native_link_codes WHERE uid=?')
    .bind(uid).first();
  if (!issued || !CODE_PATTERN.test(issued.code) || Number(issued.expires_at) <= now) {
    throw new Error('Could not create a plugin pairing code.');
  }
  return { code: issued.code, expiresAt: Number(issued.expires_at), serverNow: now };
}

export async function resolveNativeLinkCode(env, code, now = Date.now()) {
  if (typeof code !== 'string' || !CODE_PATTERN.test(code)) return '';
  const row = await env.DB.prepare(`SELECT uid FROM calling_native_link_codes
    WHERE code_sha256=? AND expires_at>?`).bind(hashCode(code), now).first();
  return typeof row?.uid === 'string' ? row.uid : '';
}
