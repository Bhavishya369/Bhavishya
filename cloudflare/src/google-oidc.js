import { createHash, randomBytes } from 'node:crypto';

const GOOGLE_JWKS_URL = 'https://www.googleapis.com/oauth2/v3/certs';
const GOOGLE_ISSUERS = new Set(['accounts.google.com', 'https://accounts.google.com']);
const NONCE_TTL_SECONDS = 5 * 60;

let cachedKeys = null;
let cachedKeysUntil = 0;

const sha256 = value => createHash('sha256').update(String(value)).digest('hex');

function decodeBase64Url(value) {
  const normalized = value.replace(/-/g, '+').replace(/_/g, '/');
  const binary = atob(normalized + '='.repeat((4 - normalized.length % 4) % 4));
  return Uint8Array.from(binary, character => character.charCodeAt(0));
}

async function getGoogleKey(kid, fetchImpl, retryUnknownKid = true) {
  if (!cachedKeys || Date.now() >= cachedKeysUntil) {
    const response = await fetchImpl(GOOGLE_JWKS_URL, { cf: { cacheTtl: 3600, cacheEverything: true } });
    if (!response.ok) throw new Error('Could not load Google signing keys.');
    const body = await response.json();
    cachedKeys = new Map((body.keys || []).filter(key => typeof key.kid === 'string').map(key => [key.kid, key]));
    cachedKeysUntil = Date.now() + 50 * 60 * 1000;
  }
  const jwk = cachedKeys.get(kid);
  if (!jwk) {
    if (!retryUnknownKid) throw new Error('Unknown Google signing key.');
    cachedKeys = null;
    return getGoogleKey(kid, fetchImpl, false);
  }
  return crypto.subtle.importKey('jwk', jwk, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']);
}

export async function createGoogleNonce(env) {
  const nonce = randomBytes(32).toString('base64url');
  const now = Math.floor(Date.now() / 1000);
  await env.DB.prepare('DELETE FROM google_auth_nonces WHERE expires_at <= ?').bind(now).run();
  await env.DB.prepare('INSERT INTO google_auth_nonces (nonce_sha256,created_at,expires_at) VALUES (?,?,?)')
    .bind(sha256(nonce), now, now + NONCE_TTL_SECONDS).run();
  return nonce;
}

export async function consumeGoogleNonce(env, nonce) {
  const now = Math.floor(Date.now() / 1000);
  const result = await env.DB.prepare('DELETE FROM google_auth_nonces WHERE nonce_sha256 = ? AND expires_at > ?')
    .bind(sha256(nonce), now).run();
  return Number(result.meta?.changes) === 1;
}

export async function verifyGoogleIdToken(token, expectedNonce, clientId, fetchImpl = fetch) {
  const parts = String(token || '').split('.');
  if (parts.length !== 3 || token.length > 12_000) return null;
  try {
    const header = JSON.parse(new TextDecoder().decode(decodeBase64Url(parts[0])));
    const claims = JSON.parse(new TextDecoder().decode(decodeBase64Url(parts[1])));
    if (header.alg !== 'RS256' || typeof header.kid !== 'string') return null;
    const key = await getGoogleKey(header.kid, fetchImpl);
    const signatureValid = await crypto.subtle.verify(
      'RSASSA-PKCS1-v1_5',
      key,
      decodeBase64Url(parts[2]),
      new TextEncoder().encode(`${parts[0]}.${parts[1]}`)
    );
    const now = Math.floor(Date.now() / 1000);
    if (!signatureValid ||
        !GOOGLE_ISSUERS.has(claims.iss) ||
        claims.aud !== clientId ||
        (claims.azp !== undefined && claims.azp !== clientId) ||
        typeof claims.sub !== 'string' || !claims.sub || claims.sub.length > 256 ||
        claims.nonce !== expectedNonce ||
        claims.email_verified !== true ||
        typeof claims.email !== 'string' || claims.email.length > 254 ||
        !Number.isFinite(claims.exp) || claims.exp <= now ||
        !Number.isFinite(claims.iat) || claims.iat > now + 60) return null;
    return claims;
  } catch (_) {
    return null;
  }
}
