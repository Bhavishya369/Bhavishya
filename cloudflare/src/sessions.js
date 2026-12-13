import { createHash, randomBytes, timingSafeEqual } from 'node:crypto';

const SESSION_TTL_SECONDS = 30 * 24 * 60 * 60;

const sha256 = value => createHash('sha256').update(String(value)).digest('hex');

export async function issueSession(env, identityType, identityKey, claims) {
  const token = randomBytes(32).toString('base64url');
  const now = Math.floor(Date.now() / 1000);
  await env.DB.prepare(`INSERT INTO worker_sessions
      (token_sha256, identity_type, identity_key, claims_json, created_at, expires_at)
    VALUES (?, ?, ?, ?, ?, ?)`)
    .bind(sha256(token), identityType, identityKey, JSON.stringify(claims), now, now + SESSION_TTL_SECONDS)
    .run();
  return token;
}

export async function verifyWorkerSession(token, env) {
  if (typeof token !== 'string' || token.length < 40 || token.length > 256) return null;
  return verifyWorkerSessionHash(sha256(token), env);
}

export async function verifyWorkerSessionHash(tokenHash, env) {
  if (typeof tokenHash !== 'string' || !/^[a-f0-9]{64}$/.test(tokenHash)) return null;
  const row = await env.DB.prepare(`SELECT identity_type, identity_key, claims_json, last_seen_at
    FROM worker_sessions
    WHERE token_sha256 = ? AND revoked_at IS NULL AND expires_at > ?`)
    .bind(tokenHash, Math.floor(Date.now() / 1000)).first();
  if (!row) return null;
  const now = Math.floor(Date.now() / 1000);
  if (now - Number(row.last_seen_at || 0) >= 300) {
    await env.DB.prepare('UPDATE worker_sessions SET last_seen_at = ? WHERE token_sha256 = ? AND revoked_at IS NULL')
      .bind(now, tokenHash).run();
  }
  try {
    const claims = JSON.parse(row.claims_json);
    if (!claims || typeof claims !== 'object' || Array.isArray(claims)) return null;
    return { ...claims, sessionIdentityType: row.identity_type, sessionIdentityKey: row.identity_key };
  } catch (_) {
    return null;
  }
}

export async function revokeSession(token, env) {
  if (typeof token !== 'string' || token.length < 40 || token.length > 256) return false;
  const tokenHash = sha256(token);
  const result = await env.DB.prepare('UPDATE worker_sessions SET revoked_at = ? WHERE token_sha256 = ? AND revoked_at IS NULL')
    .bind(Math.floor(Date.now() / 1000), tokenHash).run();
  return Number(result.meta?.changes) > 0;
}

export function constantTimeEqual(first, second) {
  if (typeof first !== 'string' || typeof second !== 'string') return false;
  const a = Buffer.from(first);
  const b = Buffer.from(second);
  return a.length === b.length && timingSafeEqual(a, b);
}
