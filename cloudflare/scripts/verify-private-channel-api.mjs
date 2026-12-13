import assert from 'node:assert/strict';
import { handlePrivateChannelApi } from '../src/private-channel-api.js';

const secret = 'private-channel-test-secret-'.repeat(2);
const email = 'owner@example.com';
const roomKey = Buffer.alloc(32, 7).toString('base64url');
const passwordSalt = Buffer.alloc(16, 3).toString('base64url');
const passwordVerifier = Buffer.alloc(32, 4).toString('base64url');
const passwordWrappedKey = {
  iv: Buffer.alloc(12, 5).toString('base64url'),
  ciphertext: Buffer.alloc(32, 6).toString('base64url')
};
const hatchable = new Map();
const otpCodes = new Map();
const authorizedResetTokens = new Set();
const escrow = new Map();
const messages = new Map();

globalThis.fetch = async (input, init = {}) => {
  const url = new URL(input);
  const body = init.body ? JSON.parse(init.body) : {};
  if (url.hostname === 'hatchable.test') {
    const key = `${body.channelId}:${body.purpose}`;
    if (body.action === 'request') {
      otpCodes.set(key, '123456');
      return Response.json({ ok: true });
    }
    if (body.action === 'verify') {
      assert.equal(otpCodes.get(key), body.code, 'check the email verification code');
      if (body.purpose === 'setup') return Response.json({ email: body.email });
      return Response.json({ ok: true });
    }
    if (body.action === 'create-channel') {
      if (hatchable.has(body.channelId)) return Response.json({ error: 'Already configured.' }, { status: 409 });
      hatchable.set(body.channelId, {
        email: body.email,
        password_salt: body.passwordSalt,
        password_verifier: body.passwordVerifier,
        password_wrapped_key: body.passwordWrappedKey
      });
      return Response.json({ created: true });
    }
    if (body.action === 'get-channel') return Response.json({ channel: hatchable.get(body.channelId) || null });
    if (body.action === 'authorize') {
      authorizedResetTokens.add(body.tokenHash);
      return Response.json({ ok: true });
    }
    if (body.action === 'check') {
      if (!authorizedResetTokens.has(body.tokenHash)) return Response.json({ error: 'Expired.' }, { status: 401 });
      return Response.json({ ok: true });
    }
    if (body.action === 'reset-password') {
      if (!authorizedResetTokens.delete(body.tokenHash)) return Response.json({ error: 'Expired.' }, { status: 401 });
      const channel = hatchable.get(body.channelId);
      Object.assign(channel, {
        password_salt: body.passwordSalt,
        password_verifier: body.passwordVerifier,
        password_wrapped_key: body.passwordWrappedKey
      });
      return Response.json({ ok: true });
    }
    return Response.json({ error: 'Unknown action.' }, { status: 400 });
  }
  if (url.hostname === 'supabase.test' && init.method === 'POST') {
    const row = Array.isArray(body) ? body[0] : body;
    escrow.set(row.channel_id, row);
    return new Response(null, { status: 204 });
  }
  if (url.hostname === 'supabase.test' && (!init.method || init.method === 'GET')) {
    const channelId = url.searchParams.get('channel_id')?.replace(/^eq\./, '');
    const row = escrow.get(channelId);
    return Response.json(row ? [{
      encrypted_key: row.encrypted_key,
      nonce: row.nonce,
      auth_tag: row.auth_tag
    }] : []);
  }
  throw new Error(`Unexpected fetch URL: ${url.origin}${url.pathname}`);
};

const db = {
  prepare(sql) {
    return {
      bind(...values) {
        return {
          async first() {
            if (sql.includes('INSERT INTO auth_login_limits')) return { attempt_count: 1 };
            return null;
          },
          async run() {
            if (sql.includes('INSERT OR IGNORE INTO private_channel_messages')) {
              const key = `${values[0]}:${values[1]}`;
              if (messages.has(key)) return { meta: { changes: 0 } };
              messages.set(key, { message_id: values[1], created_at: values[2], iv: values[3], ciphertext: values[4] });
              return { meta: { changes: 1 } };
            }
            if (sql.includes('DELETE FROM private_channel_messages WHERE storage_key=? AND message_id=?')) {
              return { meta: { changes: messages.delete(`${values[0]}:${values[1]}`) ? 1 : 0 } };
            }
            if (sql.includes('DELETE FROM private_channel_messages WHERE storage_key=?')) {
              for (const key of messages.keys()) if (key.startsWith(`${values[0]}:`)) messages.delete(key);
              return { meta: { changes: 1 } };
            }
            return { meta: { changes: 1 } };
          },
          async all() {
            if (sql.includes('FROM private_channel_messages')) {
              const rows = [...messages.values()].filter(row => sql.includes('created_at>?')
                ? (row.created_at > values[1] || (row.created_at === values[2] && row.message_id > values[3]))
                : true);
              return { results: rows };
            }
            return { results: [] };
          }
        };
      }
    };
  }
};

const env = {
  DB: db,
  PRIVATE_CHANNEL_TOKEN_SECRET: secret,
  HATCHABLE_OTP_URL: 'https://hatchable.test',
  HATCHABLE_OTP_API_SECRET: 'test-hatchable-secret',
  SUPABASE_URL: 'https://supabase.test',
  SUPABASE_SERVICE_ROLE_KEY: 'test-supabase-service-key'
};

async function call(path, { method = 'GET', body, token } = {}) {
  return handlePrivateChannelApi(new Request(`https://worker.invalid${path}`, {
    method,
    headers: {
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      'CF-Connecting-IP': '192.0.2.21'
    },
    body: body === undefined ? undefined : JSON.stringify(body)
  }), env);
}

const challenge = await call('/private-channels/challenge', {
  method: 'POST', body: { channelId: 'p-123' }
});
assert.equal(challenge.status, 200);
assert.equal((await challenge.json()).configured, false);

const otpRequest = await call('/private-channels/setup/request-otp', {
  method: 'POST', body: { channelId: 'p-123', email }
});
assert.equal(otpRequest.status, 200, 'send setup OTP through Hatchable');

const otpVerify = await call('/private-channels/recovery/verify', {
  method: 'POST', body: { channelId: 'p-123', code: '123456', purpose: 'setup', email }
});
assert.equal(otpVerify.status, 200, 'verify setup OTP');
const { resetToken: setupToken } = await otpVerify.json();

const setup = await call('/private-channels/setup', {
  method: 'POST',
  body: { channelId: 'p-123', setupToken, email, passwordSalt, passwordVerifier, passwordWrappedKey, roomKey }
});
assert.equal(setup.status, 201, 'create the private room after email verification');
assert.equal((await setup.json()).recoveryReady, true, 'save encrypted recovery key in Supabase');

const configuredChallenge = await call('/private-channels/challenge', {
  method: 'POST', body: { channelId: 'p-123' }
});
assert.equal((await configuredChallenge.json()).configured, true);

const access = await call('/private-channels/access', {
  method: 'POST', body: { channelId: 'p-123', passwordVerifier }
});
assert.equal(access.status, 200, 'allow the correct room password verifier');
const { token: roomToken } = await access.json();
assert.equal((await call('/private-channels/access', {
  method: 'POST', body: { channelId: 'p-123', passwordVerifier: Buffer.alloc(32, 8).toString('base64url') }
})).status, 401, 'reject an incorrect room password verifier');

const messageId = 'message_1';
const iv = Buffer.alloc(12, 9).toString('base64url');
const ciphertext = Buffer.alloc(128, 10).toString('base64url');
assert.equal((await call('/private-channels/messages', {
  method: 'POST', token: roomToken, body: { channelId: 'p-123', messageId, iv, ciphertext }
})).status, 201, 'write encrypted private messages');
const messageList = await call('/private-channels/messages?channelId=p-123', { token: roomToken });
assert.equal((await messageList.json()).messages.length, 1, 'read encrypted private messages');

assert.equal((await call('/private-channels/recovery/request', {
  method: 'POST', body: { channelId: 'p-123' }
})).status, 200, 'request a recovery OTP');
const recoveryVerify = await call('/private-channels/recovery/verify', {
  method: 'POST', body: { channelId: 'p-123', code: '123456', purpose: 'recovery' }
});
assert.equal(recoveryVerify.status, 200);
const { resetToken } = await recoveryVerify.json();
const metadata = await call('/private-channels/recovery/metadata?channelId=p-123', { token: resetToken });
assert.equal((await metadata.json()).roomKey, roomKey, 'decrypt the escrowed room key only after OTP verification');

const reset = await call('/private-channels/recovery/reset', {
  method: 'POST',
  body: {
    channelId: 'p-123',
    resetToken,
    passwordSalt: Buffer.alloc(16, 11).toString('base64url'),
    passwordVerifier: Buffer.alloc(32, 12).toString('base64url'),
    passwordWrappedKey: {
      iv: Buffer.alloc(12, 13).toString('base64url'),
      ciphertext: Buffer.alloc(32, 14).toString('base64url')
    }
  }
});
assert.equal(reset.status, 200, 'replace the room password after verified recovery');
assert.equal((await call('/private-channels/recovery/metadata?channelId=p-123', { token: resetToken })).status, 401,
  'consume recovery authorization after reset');

console.log('Private channel checks passed: OTP setup/recovery, password access/reset, encrypted messages, and room-key escrow.');
