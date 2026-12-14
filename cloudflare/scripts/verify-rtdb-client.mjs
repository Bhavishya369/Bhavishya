import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptPath = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', 'db-client.js');
const source = fs.readFileSync(scriptPath, 'utf8');
const intervals = [];
const sockets = [];
const requests = [];
let transientWriteConflicts = 0;
let transientTransactionConflicts = 0;
let forceUnauthorized = false;
const countReadsAt = path => requests.filter(({ url }) =>
  new URL(url).pathname === '/rtdb' && new URL(url).searchParams.get('path') === path
).length;
const countChatReads = () => countReadsAt('chat');
const state = {
  a: { channel: 'general', text: 'first', timestamp: 1 },
  b: { channel: 'general', text: 'second', timestamp: 2 }
};
const reactionState = new Map([['a', { '✨': ['Alice:device'] }]]);
const window = { addEventListener() {} };
class FakeWebSocket {
  constructor(url, protocols) {
    this.url = String(url);
    this.protocols = protocols;
    this.readyState = 0;
    this.listeners = new Map();
    this.sent = [];
    sockets.push(this);
    queueMicrotask(() => {
      this.readyState = FakeWebSocket.OPEN;
      this.dispatch('open', {});
    });
  }
  addEventListener(event, callback, options = {}) {
    const listeners = this.listeners.get(event) || [];
    listeners.push({ callback, once: options.once === true });
    this.listeners.set(event, listeners);
  }
  dispatch(event, data) {
    const listeners = this.listeners.get(event) || [];
    this.listeners.set(event, listeners.filter(listener => !listener.once));
    for (const listener of listeners) listener.callback(data);
  }
  send(text) {
    const message = JSON.parse(text);
    this.sent.push(message);
    if (message.type === 'disconnect-register' || message.type === 'disconnect-cancel') {
      queueMicrotask(() => this.dispatch('message', {
        data: JSON.stringify({ type: 'disconnect-ack', requestId: message.requestId, ok: true })
      }));
    }
  }
  close() {
    this.readyState = 3;
    this.dispatch('close', {});
  }
}
FakeWebSocket.OPEN = 1;
const context = {
  window,
  URL,
  JSON,
  Math,
  Date,
  WebSocket: FakeWebSocket,
  setTimeout,
  clearTimeout,
  queueMicrotask,
  setInterval(callback) { intervals.push(callback); return intervals.length; },
  clearInterval() {},
  fetch: async (url, init) => {
    requests.push({ url: String(url), method: init?.method || 'GET' });
    if (forceUnauthorized && ['/rtdb', '/messenger/session'].includes(new URL(String(url)).pathname)) {
      return { ok: false, status: 401, json: async () => ({ error: 'Sign in again to continue.' }) };
    }
    if (String(url).endsWith('/messenger/session')) {
      return { ok: true, json: async () => ({ claims: { messenger: true, channel: 'general' } }) };
    }
    if (String(url).includes('/messenger/reactions?')) {
      const requestUrl = new URL(String(url));
      const keys = requestUrl.searchParams.get('messageKeys').split(',');
      return {
        ok: true,
        json: async () => ({ reactions: Object.fromEntries(keys.map(key => [key, reactionState.get(key) || {}])) })
      };
    }
    if (init?.method === 'POST') {
      const body = JSON.parse(init.body);
      if (body.path === 'status/stale-presence' && transientTransactionConflicts > 0) {
        transientTransactionConflicts--;
        return { ok: false, status: 409, json: async () => ({ error: 'Concurrent update; retry.' }) };
      }
      if (body.path === 'typing/alice_general' && transientWriteConflicts > 0) {
        transientWriteConflicts--;
        return { ok: false, status: 409, json: async () => ({ error: 'Concurrent update; retry.' }) };
      }
      return { ok: true, json: async () => ({ ok: true, revision: 2 }) };
    }
    const requestUrl = new URL(String(url));
    const path = requestUrl.searchParams.get('path') || '';
    let value;
    if (path.startsWith('chat/')) {
      value = state[path.slice('chat/'.length)] || null;
    } else if (path.startsWith('reactions/')) {
      value = reactionState.get(path.slice('reactions/'.length)) || {};
    } else if (path === 'chat' && requestUrl.searchParams.get('orderBy') === 'channel') {
      const entries = Object.entries(state)
        .filter(([, message]) => message.channel === requestUrl.searchParams.get('equalTo'))
        .sort((a, b) => a[1].channel.localeCompare(b[1].channel) || a[0].localeCompare(b[0]));
      const limit = Number(requestUrl.searchParams.get('limitToLast')) || entries.length;
      value = Object.fromEntries(entries.slice(-limit));
    } else {
      value = state;
    }
    return { ok: true, json: async () => ({ value: JSON.parse(JSON.stringify(value)), revision: 1 }) };
  }
};
vm.runInNewContext(source, context);

const database = new window.CloudflareRealtimeDatabase(async () => 'worker-session', 'https://worker.invalid');
const connectionStates = [];
const connectionRef = database.ref('.info/connected');
const connectionHandler = snapshot => connectionStates.push(snapshot.val());
connectionRef.on('value', connectionHandler);
const added = [];
const changed = [];
const removed = [];
const chatQuery = database.ref('chat').orderByChild('channel').equalTo('general').limitToLast(3);
chatQuery.on('child_added', (snapshot, previousKey) => added.push([snapshot.key, snapshot.val(), previousKey]));
chatQuery.on('child_changed', (snapshot, previousKey) => changed.push([snapshot.key, snapshot.val(), previousKey]));
chatQuery.on('child_removed', (snapshot, previousKey) => removed.push([snapshot.key, snapshot.val(), previousKey]));
const reactionUpdates = [];
const unsubscribeReaction = database.onInvalidate('reactions/a', () => {
  database.readReactions(['a']).then(result => reactionUpdates.push(result.a));
});

await new Promise(resolve => setTimeout(resolve, 10));
assert.equal(sockets.length, 1, 'open a channel WebSocket for realtime updates');
assert.equal(sockets[0].url, 'wss://worker.invalid/rooms/channel-general');
assert.deepEqual(Array.from(sockets[0].protocols), ['bearer', 'worker-session'], 'pass the session via WebSocket subprotocols, not the URL');
assert.deepEqual(connectionStates, [false, true],
  'notify Firebase-compatible connection listeners when the WebSocket opens');
assert.deepEqual(added.map(([key]) => key), ['a', 'b'], 'emit initial child_added events in order');
assert.equal(changed.length, 0, 'do not emit child_changed events for the initial snapshot');
assert.equal(removed.length, 0, 'do not emit child_removed events for the initial snapshot');
assert.equal(countChatReads(), 1, 'share an in-flight snapshot read across event types on the same query');
const requestsBeforeInfoReads = requests.length;
assert.equal((await database.ref('.info/connected').once('value')).val(), true,
  'resolve Firebase connection info from the local WebSocket state');
assert.equal((await database.ref('.info/serverTimeOffset').once('value')).val(), 0,
  'resolve Firebase server time offset locally');
assert.equal(requests.length, requestsBeforeInfoReads, 'do not send Firebase .info paths to the Worker');
const requestsBeforeConnectedPolling = requests.length;
for (const poll of intervals) await poll();
assert.equal(requests.length, requestsBeforeConnectedPolling,
  'skip database fallback polls while realtime WebSocket is connected');
assert.deepEqual(await database.readReactions(['a', 'b']), {
  a: { '✨': ['Alice:device'] },
  b: {}
}, 'read reactions in one authenticated batch');
assert.equal(new URL(requests.at(-1).url).searchParams.get('messageKeys'), 'a,b');
await assert.rejects(database.readReactions(Array.from({ length: 51 }, (_, index) => `message_${index}`)),
  /Invalid reaction message keys/, 'bound reaction read batches below the D1 parameter limit');

await database.ref('chat').orderByChild('channel').startAt('general')
  .endAt('general', 'message_cursor').limitToLast(51).once('value');
const historyQuery = new URL(requests.at(-1).url);
assert.equal(historyQuery.searchParams.get('startAt'), 'general');
assert.equal(historyQuery.searchParams.get('endAt'), 'general');
assert.equal(historyQuery.searchParams.get('endAtKey'), 'message_cursor',
  'preserve the child-key cursor for Firebase-compatible range queries');
assert.equal(historyQuery.searchParams.get('limitToLast'), '51');

state.a = { channel: 'general', text: 'updated', timestamp: 3 };
delete state.b;
state.c = { channel: 'general', text: 'third', timestamp: 4 };
const chatReadsBeforeInvalidation = countChatReads();
for (const childKey of ['b', 'a', 'c']) {
  const childReadsBeforeInvalidation = countReadsAt(`chat/${childKey}`);
  sockets[0].dispatch('message', {
    data: JSON.stringify({ type: 'invalidate', path: `chat/${childKey}` })
  });
  await new Promise(resolve => setTimeout(resolve, 10));
  assert.equal(countReadsAt(`chat/${childKey}`), childReadsBeforeInvalidation + 1,
    `read changed chat/${childKey} once for all matching listeners`);
}
assert.equal(countChatReads(), chatReadsBeforeInvalidation,
  'avoid re-reading the full chat snapshot for a message invalidation');
reactionState.set('a', { '🎉': ['Bob:device'] });
database._signalChange('reactions/a');
assert.equal(sockets[0].sent.at(-1).path, 'reactions/a',
  'notify the room immediately after a successful reaction write');
sockets[0].dispatch('message', {
  data: JSON.stringify({ type: 'invalidate', path: 'reactions/a' })
});
await new Promise(resolve => setTimeout(resolve, 10));
assert.deepEqual(reactionUpdates, [{ '🎉': ['Bob:device'] }],
  'refresh only the changed reactions immediately on its WebSocket invalidation');
assert.deepEqual(added.map(([key]) => key), ['a', 'b', 'c'],
  'emit only the newly added child during incremental refresh');
sockets[0].close();
await new Promise(resolve => setTimeout(resolve, 0));
assert.equal(connectionStates.at(-1), false,
  'notify Firebase-compatible connection listeners when the WebSocket closes');
connectionRef.off('value', connectionHandler);
unsubscribeReaction();
for (const poll of intervals) await poll();

assert.deepEqual(added.map(([key]) => key), ['a', 'b', 'c'], 'emit only newly added children after initialization');
assert.equal(changed.length, 1, 'emit one child_changed event');
assert.equal(changed[0][0], 'a', 'identify the changed child');
assert.equal(changed[0][1].text, 'updated', 'provide the latest child value');
assert.equal(changed[0][2], null, 'provide the prior sibling key for the changed child');
assert.equal(removed.length, 1, 'emit one child_removed event');
assert.equal(removed[0][0], 'b', 'identify the removed child');
assert.equal(removed[0][1].text, 'second', 'provide the removed child value');

await database.ref('users/alice/online').onDisconnect().set(false);
assert.deepEqual(sockets.at(-1).sent.at(-1).action, { path: 'users/alice/online', op: 'set', value: false },
  'register a server-side set-on-disconnect operation');
await database.ref('users/alice/online').onDisconnect().cancel();
assert.equal(sockets.at(-1).sent.at(-1).type, 'disconnect-cancel', 'cancel registered disconnect operations');
transientWriteConflicts = 2;
const typingWritesBeforeRetry = requests.filter(request => request.method === 'POST').length;
await database.ref('typing/alice_general').set({ username: 'Alice', userId: 'alice', channel: 'general' });
assert.equal(requests.filter(request => request.method === 'POST').length - typingWritesBeforeRetry, 3,
  'retry transient concurrent update responses for ordinary writes');
assert.equal(transientWriteConflicts, 0, 'complete the write after bounded retries');
assert.equal(sockets.at(-1).sent.at(-1).type, 'invalidate', 'notify room listeners after a successful database write');
transientTransactionConflicts = 2;
const transactionWritesBeforeRetry = requests.filter(request => request.method === 'POST').length;
const stalePresenceTransaction = await database.ref('status/stale-presence').transaction(() => null);
assert.equal(stalePresenceTransaction.committed, true, 'commit a transaction after transient revision conflicts');
assert.equal(requests.filter(request => request.method === 'POST').length - transactionWritesBeforeRetry, 3,
  'retry conditional transactions with a short backoff');
assert.equal(transientTransactionConflicts, 0, 'complete the conditional transaction after bounded retries');
database.close();
assert.equal(database._listeners.size, 0, 'stop polling listeners when the Messenger session closes');

const fallbackDatabase = new window.CloudflareRealtimeDatabase(async () => 'worker-session', 'https://worker.invalid');
const fallbackQuery = fallbackDatabase.ref('chat').orderByChild('channel').equalTo('general').limitToLast(2);
const fallbackAdded = [];
const fallbackRemoved = [];
fallbackQuery.on('child_added', snapshot => fallbackAdded.push(snapshot.key));
fallbackQuery.on('child_removed', snapshot => fallbackRemoved.push(snapshot.key));
await new Promise(resolve => setTimeout(resolve, 10));
const fallbackSocket = sockets.at(-1);
assert.deepEqual(fallbackAdded, ['a', 'c'], 'initialize a full limited query window');

state.d = { channel: 'general', text: 'fourth', timestamp: 5 };
let fullReadsBeforeUpdate = countChatReads();
fallbackSocket.dispatch('message', {
  data: JSON.stringify({ type: 'invalidate', path: 'chat/d' })
});
await new Promise(resolve => setTimeout(resolve, 10));
assert.deepEqual(fallbackAdded, ['a', 'c', 'd'], 'add the new child and evict the oldest limited child');
assert.deepEqual(fallbackRemoved, ['a'], 'remove the child evicted from the limited query window');
assert.equal(countChatReads(), fullReadsBeforeUpdate, 'update the full query window incrementally');

delete state.c;
fullReadsBeforeUpdate = countChatReads();
const childReadsBeforeDelete = countReadsAt('chat/c');
fallbackSocket.dispatch('message', {
  data: JSON.stringify({ type: 'invalidate', path: 'chat/c' })
});
await new Promise(resolve => setTimeout(resolve, 10));
assert.deepEqual(fallbackAdded, ['a', 'c', 'd', 'a'],
  'fetch a full limited snapshot when deleting a window child requires backfilling');
assert.deepEqual(fallbackRemoved, ['a', 'c'],
  'remove deleted and evicted children while backfilling');
assert.equal(countReadsAt('chat/c'), childReadsBeforeDelete + 1,
  'read the deleted child once for all matching listeners');
assert.equal(countChatReads(), fullReadsBeforeUpdate + 1,
  'share the backfill snapshot across listeners');
fallbackDatabase.close();

const expiredDatabase = new window.CloudflareRealtimeDatabase(async () => 'worker-session', 'https://worker.invalid');
let authExpiredNotifications = 0;
expiredDatabase.onAuthExpired(() => { authExpiredNotifications++; });
forceUnauthorized = true;
await assert.rejects(expiredDatabase.ref('chat').once('value'), /Sign in again/,
  'surface a revoked Messenger session to the auth handler');
await new Promise(resolve => setTimeout(resolve, 0));
assert.equal(authExpiredNotifications, 1, 'notify the auth handler only once for repeated 401s');
const requestsAfterUnauthorized = requests.length;
await assert.rejects(expiredDatabase.ref('chat').once('value'), /session expired/i,
  'stop issuing requests with a known-expired session');
assert.equal(requests.length, requestsAfterUnauthorized, 'avoid repeated unauthorized network requests');
forceUnauthorized = false;
expiredDatabase.close();

const expiredRealtimeDatabase = new window.CloudflareRealtimeDatabase(async () => 'worker-session', 'https://worker.invalid');
let realtimeAuthExpiredNotifications = 0;
expiredRealtimeDatabase.onAuthExpired(() => { realtimeAuthExpiredNotifications++; });
forceUnauthorized = true;
const sessionChecksBeforeExpiry = requests.filter(({ url }) => url.endsWith('/messenger/session')).length;
expiredRealtimeDatabase.onInvalidate('chat', () => {});
await new Promise(resolve => setTimeout(resolve, 0));
await new Promise(resolve => setTimeout(resolve, 10));
assert.equal(realtimeAuthExpiredNotifications, 1, 'handle realtime-session 401s once');
assert.equal(requests.filter(({ url }) => url.endsWith('/messenger/session')).length, sessionChecksBeforeExpiry + 1,
  'do not reconnect repeatedly after realtime authentication expires');
forceUnauthorized = false;
expiredRealtimeDatabase.close();

console.log('Realtime adapter checks passed: WebSocket channel auth, invalidations, bounded recovery, and expired-session handling.');
