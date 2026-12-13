import assert from 'node:assert/strict';

const apiBase = String(process.env.STAGING_API_BASE || '').replace(/\/+$/, '');
const sessionToken = process.env.STAGING_SESSION_TOKEN || '';
const userKey = process.env.STAGING_TEST_USER_KEY || '';

if (!apiBase || !sessionToken || !/^[a-z0-9_-]{1,100}$/.test(userKey)) {
  throw new Error('Set STAGING_API_BASE, STAGING_SESSION_TOKEN, and STAGING_TEST_USER_KEY for a seeded staging test account.');
}
const baseUrl = new URL(apiBase);
if (baseUrl.protocol !== 'https:' || !baseUrl.hostname.includes('-staging.')) {
  throw new Error('This live test only permits an HTTPS staging Worker URL.');
}
if (sessionToken.length < 40 || sessionToken.length > 256) {
  throw new Error('The staging Worker session token has an invalid length.');
}

const authHeaders = { Authorization: `Bearer ${sessionToken}` };
const onlinePath = `users/${userKey}/online`;
const onlineUrl = `${apiBase}/rtdb?path=${encodeURIComponent(onlinePath)}`;
const initialResponse = await fetch(onlineUrl, { headers: authHeaders, signal: AbortSignal.timeout(15_000) });
const initialText = await initialResponse.text();
assert.equal(initialResponse.status, 200, initialText);
assert.equal(JSON.parse(initialText).value, true, 'staging fixture must start online');

const socket = new WebSocket(`${baseUrl.origin.replace(/^https:/, 'wss:')}/rooms/channel-general`, [
  'bearer',
  sessionToken
]);
let socketClosed = false;

function waitForMessage(predicate) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      socket.removeEventListener('message', onMessage);
      reject(new Error('Timed out waiting for the staging WebSocket response.'));
    }, 10_000);
    const onMessage = event => {
      let message;
      try {
        message = JSON.parse(event.data);
      } catch {
        return;
      }
      if (!predicate(message)) return;
      clearTimeout(timer);
      socket.removeEventListener('message', onMessage);
      resolve(message);
    };
    socket.addEventListener('message', onMessage);
  });
}

try {
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Timed out opening the staging WebSocket.')), 10_000);
    socket.addEventListener('open', () => {
      clearTimeout(timer);
      resolve();
    }, { once: true });
    socket.addEventListener('error', () => {
      clearTimeout(timer);
      reject(new Error('Staging WebSocket authentication or handshake failed.'));
    }, { once: true });
  });

  const invalidation = waitForMessage(message => message.type === 'invalidate' && message.path === onlinePath);
  socket.send(JSON.stringify({ type: 'invalidate', path: onlinePath }));
  await invalidation;

  const disconnectAck = waitForMessage(message =>
    message.type === 'disconnect-ack' && message.requestId === 'staging-disconnect');
  socket.send(JSON.stringify({
    type: 'disconnect-register',
    requestId: 'staging-disconnect',
    action: { path: onlinePath, op: 'set', value: false }
  }));
  assert.equal((await disconnectAck).ok, true, 'Worker must authorize the disconnect action');

  const close = new Promise(resolve => socket.addEventListener('close', resolve, { once: true }));
  socket.close(1000, 'staging test complete');
  await close;
  socketClosed = true;

  let online;
  for (let attempt = 0; attempt < 20; attempt++) {
    const response = await fetch(onlineUrl, { headers: authHeaders, signal: AbortSignal.timeout(15_000) });
    const responseText = await response.text();
    assert.equal(response.status, 200, responseText);
    online = JSON.parse(responseText).value;
    if (online === false) break;
    await new Promise(resolve => setTimeout(resolve, 250));
  }
  assert.equal(online, false, 'Durable Object onDisconnect update must persist to staging D1');

  const logout = await fetch(`${apiBase}/messenger/logout`, {
    method: 'POST',
    headers: authHeaders,
    signal: AbortSignal.timeout(15_000)
  });
  assert.equal(logout.status, 200, await logout.text());
  console.log('Staging live realtime checks passed: authenticated RTDB read, Durable Object invalidation, validated disconnect registration, persisted disconnect update, and logout.');
} finally {
  if (!socketClosed && socket.readyState < WebSocket.CLOSING) {
    socket.close(1000, 'staging test cleanup');
  }
}
