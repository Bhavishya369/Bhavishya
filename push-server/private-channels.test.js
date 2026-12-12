const test = require('node:test');
const assert = require('node:assert/strict');
const { registerPrivateChannelRoutes, validRoomId } = require('./private-channels');

function createHarness() {
  const routes = new Map();
  const data = {
    private_channels: [],
    private_channel_otps: []
  };
  const firebaseRooms = {};
  const supabaseKeys = [];
  let nextMessageKey = 0;
  const emailCodes = [];
  const app = {
    post(path, handler) { routes.set(`POST ${path}`, handler); },
    get(path, handler) { routes.set(`GET ${path}`, handler); },
    put(path, handler) { routes.set(`PUT ${path}`, handler); },
    delete(path, handler) { routes.set(`DELETE ${path}`, handler); }
  };

  function matches(row, params) {
    for (const [key, condition] of params) {
      if (['select', 'order', 'limit', 'on_conflict'].includes(key)) continue;
      if (condition.startsWith('eq.') && String(row[key]) !== condition.slice(3)) return false;
      if (condition.startsWith('gte.') && String(row[key]) < condition.slice(4)) return false;
      if (condition.startsWith('gt.') && !(String(row[key]) > condition.slice(3))) return false;
    }
    return true;
  }

  async function fakeFetch(url, options = {}) {
    if (String(url).startsWith('https://supabase.test/rest/v1/private_channel_key_escrow')) {
      if (options.method === 'POST') {
        const row = JSON.parse(options.body);
        const index = supabaseKeys.findIndex(item => item.channel_id === row.channel_id);
        if (index >= 0) supabaseKeys[index] = row;
        else supabaseKeys.push(row);
        return new Response(null, { status: 204 });
      }
      const channelMatch = String(url).match(/channel_id=eq\.([^&]+)/);
      const channelId = channelMatch ? decodeURIComponent(channelMatch[1]) : '';
      return Response.json(supabaseKeys.filter(item => item.channel_id === channelId));
    }
    if (url === 'https://hatchable.test/api/otp') {
      const body = JSON.parse(options.body);
      const rows = data.private_channel_otps;
      let row = rows.find(item => item.channel_id === body.channelId && item.purpose === body.purpose);
      if (body.action === 'get-channel') {
        const channel = data.private_channels.find(item => item.channel_id === body.channelId);
        if (!channel) return Response.json({ channel: null });
        const columns = body.columns === '*' ? Object.keys(channel) : body.columns.split(',');
        return Response.json({
          channel: Object.fromEntries(columns.map(column => [column, channel[column.trim()]]))
        });
      }
      if (body.action === 'create-channel') {
        const existing = data.private_channels.some(item => item.channel_id === body.channelId);
        if (!existing) {
          data.private_channels.push({
            channel_id: body.channelId,
            email: body.email,
            password_salt: body.passwordSalt,
            password_verifier: body.passwordVerifier,
            password_wrapped_key: body.passwordWrappedKey,
            recovery_salt: body.recoverySalt,
            recovery_wrapped_key: body.recoveryWrappedKey
          });
        }
        return Response.json({ ok: true, created: !existing });
      }
      if (body.action === 'request') {
        const code = String(100000 + emailCodes.length);
        emailCodes.push(code);
        const next = {
          channel_id: body.channelId,
          purpose: body.purpose,
          email: body.email,
          code,
          expires_at: new Date(Date.now() + 10 * 60 * 1000).toISOString(),
          verified_at: null,
          verification_token_hash: null,
          consumed: false
        };
        if (row) Object.assign(row, next);
        else rows.push(next);
        return Response.json({ ok: true });
      }
      if (!row || Date.parse(row.expires_at) <= Date.now()) {
        return Response.json({ error: 'The verification code is invalid or expired.' }, { status: 400 });
      }
      if (body.action === 'verify') {
        if (row.code !== body.code || (body.purpose === 'setup' && row.email !== body.email) || row.verified_at) {
          return Response.json({ error: 'The verification code is invalid or expired.' }, { status: 400 });
        }
        row.verified_at = new Date().toISOString();
        return Response.json({ ok: true, email: row.email });
      }
      if (body.action === 'authorize') {
        if (!row.verified_at || row.consumed) return Response.json({ error: 'Verification expired.' }, { status: 401 });
        row.verification_token_hash = body.tokenHash;
        return Response.json({ ok: true });
      }
      if (body.action === 'check') {
        return row.verified_at && !row.consumed && row.verification_token_hash === body.tokenHash
          ? Response.json({ ok: true })
          : Response.json({ error: 'Verification expired.' }, { status: 401 });
      }
      if (body.action === 'consume') {
        if (!row.verified_at || row.consumed || row.verification_token_hash !== body.tokenHash) {
          return Response.json({ error: 'Verification expired.' }, { status: 401 });
        }
        row.consumed = true;
        return Response.json({ ok: true });
      }
      if (body.action === 'reset-password') {
        if (!row.verified_at || row.consumed || row.verification_token_hash !== body.tokenHash) {
          return Response.json({ error: 'Recovery authorization expired.' }, { status: 401 });
        }
        const channel = data.private_channels.find(item => item.channel_id === body.channelId);
        if (!channel) return Response.json({ error: 'Private channel not found.' }, { status: 404 });
        row.consumed = true;
        channel.password_salt = body.passwordSalt;
        channel.password_verifier = body.passwordVerifier;
        channel.password_wrapped_key = body.passwordWrappedKey;
        return Response.json({ ok: true });
      }
      return Response.json({ error: 'Unknown OTP action.' }, { status: 400 });
    }

    const parsedUrl = new URL(url);
    const table = parsedUrl.pathname.split('/').pop();
    const rows = data[table];
    if (!rows) return new Response('unknown table', { status: 404 });
    const params = parsedUrl.searchParams;
    const method = options.method || 'GET';

    if (method === 'POST') {
      const body = JSON.parse(options.body);
      const existing = rows.find(row =>
        row.channel_id === body.channel_id && row.purpose === body.purpose
      );
      if (table === 'private_channels' && rows.some(row => row.channel_id === body.channel_id)) {
        return new Response('duplicate key', { status: 409 });
      }
      if (existing && parsedUrl.searchParams.has('on_conflict')) {
        Object.assign(existing, body);
        return new Response(null, { status: 204 });
      }
      if (existing) return new Response('duplicate key', { status: 409 });
      rows.push(body);
      const responseRows = options.headers?.Prefer?.includes('return=representation') ? [body] : [];
      return new Response(JSON.stringify(responseRows), { status: 201 });
    }

    if (method === 'PATCH') {
      const changes = JSON.parse(options.body);
      const selected = rows.filter(row => matches(row, params));
      selected.forEach(row => Object.assign(row, changes));
      const responseRows = options.headers?.Prefer?.includes('return=representation') ? selected : [];
      return new Response(JSON.stringify(responseRows), { status: 200 });
    }

    if (method === 'DELETE') {
      const remaining = rows.filter(row => !matches(row, params));
      rows.splice(0, rows.length, ...remaining);
      return new Response(null, { status: 204 });
    }

    let selected = rows.filter(row => matches(row, params));
    const order = params.get('order');
    if (order) {
      const [column, direction] = order.split('.');
      selected.sort((first, second) =>
        ((Date.parse(first[column]) || Number(first[column])) -
          (Date.parse(second[column]) || Number(second[column]))) *
          (direction === 'desc' ? -1 : 1)
      );
    }
    if (params.has('limit')) selected = selected.slice(0, Number(params.get('limit')));
    const fields = params.get('select');
    if (fields && fields !== '*') {
      const columns = fields.split(',');
      selected = selected.map(row => Object.fromEntries(columns.map(column => [column, row[column]])));
    }
    return new Response(JSON.stringify(selected), { status: 200 });
  }

  const firebaseDb = {
    ref(path) {
      const roomKey = path.split('/')[1];
      let limit = Infinity;
      const reference = {
        orderByChild() { return this; },
        limitToLast(value) { limit = value; return this; },
        child(messageId) {
          return {
            async transaction(update) {
              firebaseRooms[roomKey] = firebaseRooms[roomKey] || {};
              const current = firebaseRooms[roomKey][messageId] || null;
              const next = update(current);
              if (next === undefined) return { committed: false };
              firebaseRooms[roomKey][messageId] = next;
              return { committed: true };
            }
          };
        },
        async once() {
          const entries = Object.entries(firebaseRooms[roomKey] || {})
            .sort(([, first], [, second]) => first.createdAt - second.createdAt)
            .slice(-limit);
          return {
            forEach(callback) {
              entries.forEach(([key, value]) => {
                callback({ key, val: () => value });
              });
            }
          };
        },
        push() {
          const key = `firebase_message_${++nextMessageKey}`;
          return {
            key,
            async set(value) {
              firebaseRooms[roomKey] = firebaseRooms[roomKey] || {};
              firebaseRooms[roomKey][key] = {
                ...value,
                createdAt: Date.now()
              };
            }
          };
        }
      };
      return reference;
    }
  };

  registerPrivateChannelRoutes(app, {
    firebaseDb,
    firebaseTimestamp: Date.now(),
    tokenSecret: 'test-secret-with-more-than-thirty-two-characters',
    hatchableOtpUrl: 'https://hatchable.test',
    hatchableOtpApiSecret: 'test-hatchable-secret-with-more-than-thirty-two-characters',
    supabaseUrl: 'https://supabase.test',
    supabaseServiceRoleKey: 'test-supabase-service-role-key',
    fetch: fakeFetch
  });

  async function invoke(method, path, { body = {}, query = {}, authorization = '' } = {}) {
    const handler = routes.get(`${method} ${path}`);
    assert.ok(handler, `route not found: ${method} ${path}`);
    const response = {
      statusCode: 200,
      body: null,
      status(code) { this.statusCode = code; return this; },
      setHeader() {},
      json(value) { this.body = value; return this; }
    };
    await handler({
      body,
      query,
      ip: '192.0.2.1',
      get(name) { return name.toLowerCase() === 'authorization' ? authorization : ''; }
    }, response);
    return response;
  }

  return { data, emailCodes, firebaseRooms, invoke };
}

function wrappedKeyFixture() {
  return {
    iv: Buffer.alloc(12).toString('base64url'),
    ciphertext: Buffer.alloc(48).toString('base64url')
  };
}

function setupFixture(channelId) {
  return {
    channelId,
    email: 'member@example.com',
    passwordSalt: Buffer.alloc(16, 1).toString('base64url'),
    passwordVerifier: Buffer.alloc(32, 2).toString('base64url'),
    passwordWrappedKey: wrappedKeyFixture(),
    recoverySalt: Buffer.alloc(16, 3).toString('base64url'),
    recoveryWrappedKey: wrappedKeyFixture(),
    roomKey: Buffer.alloc(32, 4).toString('base64url')
  };
}

test('private room IDs are limited to p- followed by exactly three digits', () => {
  assert.equal(validRoomId('p-123'), true);
  assert.equal(validRoomId('P-123'), false);
  assert.equal(validRoomId('p-12'), false);
  assert.equal(validRoomId('p-1234'), false);
});

test('room challenges do not reveal whether an uninitialized code exists', async () => {
  const harness = createHarness();
  const first = await harness.invoke('POST', '/private-channels/challenge', {
    body: { channelId: 'p-314' }
  });
  const second = await harness.invoke('POST', '/private-channels/challenge', {
    body: { channelId: 'p-314' }
  });
  assert.equal(first.statusCode, 200);
  assert.equal(first.body.salt, second.body.salt);
  assert.equal(Buffer.from(first.body.salt, 'base64url').length, 16);
});

test('setup requires verified email OTP and stores only encrypted key material', async () => {
  const harness = createHarness();
  const setup = setupFixture('p-123');
  const otpResult = await harness.invoke('POST', '/private-channels/setup/request-otp', {
    body: { channelId: setup.channelId, email: setup.email }
  });
  assert.equal(otpResult.statusCode, 200);
  assert.equal(harness.emailCodes.length, 1);

  const verification = await harness.invoke('POST', '/private-channels/recovery/verify', {
    body: {
      channelId: setup.channelId,
      email: setup.email,
      purpose: 'setup',
      code: harness.emailCodes[0]
    }
  });
  assert.equal(verification.statusCode, 200);

  const withoutOtp = await harness.invoke('POST', '/private-channels/setup', { body: setup });
  assert.equal(withoutOtp.statusCode, 400);

  const setupBody = { ...setup, setupToken: verification.body.resetToken };
  const created = await harness.invoke('POST', '/private-channels/setup', { body: setupBody });
  assert.equal(created.statusCode, 201);
  const duplicateSetup = await harness.invoke('POST', '/private-channels/setup', { body: setupBody });
  assert.equal(duplicateSetup.statusCode, 200);
  assert.deepEqual(duplicateSetup.body, { ok: true, created: false });
  assert.equal(harness.data.private_channels[0].email, setup.email);
  assert.equal(harness.data.private_channels[0].password_verifier, setup.passwordVerifier);
  assert.equal(Object.hasOwn(harness.data.private_channels[0], 'password'), false);
});

test('private messages require a room token and persist ciphertext without plaintext', async () => {
  const harness = createHarness();
  const setup = setupFixture('p-456');
  const otp = await harness.invoke('POST', '/private-channels/setup/request-otp', {
    body: { channelId: setup.channelId, email: setup.email }
  });
  assert.equal(otp.statusCode, 200);
  const verified = await harness.invoke('POST', '/private-channels/recovery/verify', {
    body: {
      channelId: setup.channelId,
      email: setup.email,
      purpose: 'setup',
      code: harness.emailCodes[0]
    }
  });
  const created = await harness.invoke('POST', '/private-channels/setup', {
    body: { ...setup, setupToken: verified.body.resetToken }
  });
  assert.equal(created.statusCode, 201);
  const challenge = await harness.invoke('POST', '/private-channels/challenge', {
    body: { channelId: setup.channelId }
  });
  assert.equal(challenge.statusCode, 200);
  assert.equal(challenge.body.salt, setup.passwordSalt);
  const access = await harness.invoke('POST', '/private-channels/access', {
    body: { channelId: setup.channelId, passwordVerifier: setup.passwordVerifier }
  });
  assert.equal(access.statusCode, 200);
  const message = {
    channelId: setup.channelId,
    messageId: 'msg_1',
    iv: Buffer.alloc(12, 4).toString('base64url'),
    ciphertext: Buffer.from('encrypted-only').toString('base64url')
  };

  const unauthorized = await harness.invoke('POST', '/private-channels/messages', { body: message });
  assert.equal(unauthorized.statusCode, 401);

  const sent = await harness.invoke('POST', '/private-channels/messages', {
    body: message,
    authorization: `Bearer ${access.body.token}`
  });
  assert.equal(sent.statusCode, 201);
  const storedRoom = Object.values(harness.firebaseRooms)[0];
  const storedMessage = Object.values(storedRoom)[0];
  assert.equal(storedMessage.ciphertext, message.ciphertext);
  assert.equal(Object.hasOwn(storedMessage, 'text'), false);
  assert.equal(Object.keys(harness.firebaseRooms)[0].includes(setup.channelId), false);

  const loaded = await harness.invoke('GET', '/private-channels/messages', {
    query: { channelId: setup.channelId, after: '' },
    authorization: `Bearer ${access.body.token}`
  });
  assert.equal(loaded.statusCode, 200);
  assert.equal(loaded.body.messages.length, 1);
  assert.equal(loaded.body.messages[0].ciphertext, message.ciphertext);

});

test('private message reads honor the requested initial load limit', async () => {
  const harness = createHarness();
  const setup = setupFixture('p-321');
  harness.data.private_channels.push({
    channel_id: setup.channelId,
    email: setup.email,
    password_salt: setup.passwordSalt,
    password_verifier: setup.passwordVerifier,
    password_wrapped_key: setup.passwordWrappedKey
  });
  const access = await harness.invoke('POST', '/private-channels/access', {
    body: { channelId: setup.channelId, passwordVerifier: setup.passwordVerifier }
  });
  assert.equal(access.statusCode, 200);

  const message = {
    channelId: setup.channelId,
    iv: Buffer.alloc(12, 4).toString('base64url'),
    ciphertext: Buffer.from('encrypted-only').toString('base64url')
  };
  for (let index = 1; index <= 51; index += 1) {
    const sentMessage = await harness.invoke('POST', '/private-channels/messages', {
      body: { ...message, messageId: `limit_test_${index}` },
      authorization: `Bearer ${access.body.token}`
    });
    assert.equal(sentMessage.statusCode, 201);
  }

  const limited = await harness.invoke('GET', '/private-channels/messages', {
    query: { channelId: setup.channelId, after: '', limit: '50' },
    authorization: `Bearer ${access.body.token}`
  });
  assert.equal(limited.statusCode, 200);
  assert.equal(limited.body.messages.length, 50);
  assert.equal(limited.body.messages.some(item => item.message_id === 'limit_test_1'), false);

  const invalidLimit = await harness.invoke('GET', '/private-channels/messages', {
    query: { channelId: setup.channelId, after: '', limit: '501' },
    authorization: `Bearer ${access.body.token}`
  });
  assert.equal(invalidLimit.statusCode, 400);
});

test('email OTP recovery returns encrypted key metadata and consumes reset authorization', async () => {
  const harness = createHarness();
  const setup = setupFixture('p-789');
  const setupOtp = await harness.invoke('POST', '/private-channels/setup/request-otp', {
    body: { channelId: setup.channelId, email: setup.email }
  });
  assert.equal(setupOtp.statusCode, 200);
  const setupVerification = await harness.invoke('POST', '/private-channels/recovery/verify', {
    body: {
      channelId: setup.channelId,
      email: setup.email,
      purpose: 'setup',
      code: harness.emailCodes[0]
    }
  });
  const created = await harness.invoke('POST', '/private-channels/setup', {
    body: { ...setup, setupToken: setupVerification.body.resetToken }
  });
  assert.equal(created.statusCode, 201);

  await harness.invoke('POST', '/private-channels/recovery/request', {
    body: { channelId: setup.channelId }
  });
  const recoveryCode = harness.emailCodes[1];
  const verified = await harness.invoke('POST', '/private-channels/recovery/verify', {
    body: { channelId: setup.channelId, code: recoveryCode, purpose: 'recovery' }
  });
  assert.equal(verified.statusCode, 200);

  const metadata = await harness.invoke('GET', '/private-channels/recovery/metadata', {
    query: { channelId: setup.channelId },
    authorization: `Bearer ${verified.body.resetToken}`
  });
  assert.equal(metadata.statusCode, 200);
  assert.equal(metadata.body.roomKey, setup.roomKey);
  assert.equal(Object.hasOwn(metadata.body, 'passwordWrappedKey'), false);

  const reset = await harness.invoke('POST', '/private-channels/recovery/reset', {
    body: {
      channelId: setup.channelId,
      resetToken: verified.body.resetToken,
      passwordSalt: Buffer.alloc(16, 8).toString('base64url'),
      passwordVerifier: Buffer.alloc(32, 9).toString('base64url'),
      passwordWrappedKey: wrappedKeyFixture()
    }
  });
  assert.equal(reset.statusCode, 200);
  assert.equal(harness.data.private_channels[0].password_verifier, Buffer.alloc(32, 9).toString('base64url'));

  const reusedReset = await harness.invoke('POST', '/private-channels/recovery/reset', {
    body: {
      channelId: setup.channelId,
      resetToken: verified.body.resetToken,
      passwordSalt: Buffer.alloc(16, 8).toString('base64url'),
      passwordVerifier: Buffer.alloc(32, 9).toString('base64url'),
      passwordWrappedKey: wrappedKeyFixture()
    }
  });
  assert.equal(reusedReset.statusCode, 401);
});
