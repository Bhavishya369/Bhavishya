import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { retentionApi } from '../src/message-retention.js';

const now = Math.floor(Date.now() / 1000);
const tokenFor = name => `session-${name}-${'x'.repeat(48)}`;
const sessions = new Map();
for (const [token, claims] of [
  [tokenFor('alice'), { messenger: true, userKey: 'alice-key', username: 'Alice', channel: 'general' }],
  [tokenFor('visitor'), { messenger: true, userKey: 'visitor-key', username: 'Visitor', channel: 'general' }]
]) {
  sessions.set(createHash('sha256').update(token).digest('hex'), {
    identity_type: 'messenger',
    identity_key: claims.userKey,
    claims_json: JSON.stringify(claims),
    last_seen_at: now
  });
}

const settings = new Map([
  ['general|main', { enabled: true, hours: 24, excludeCode: true, excludeStarred: true }],
  ['general|open', { enabled: true, hours: 48, excludeCode: false, excludeStarred: true }]
]);
const messages = new Map([
  ['main-message', { channel: 'general', audience: 'main' }],
  ['open-message', { channel: 'general', audience: 'open' }]
]);
const clearedCursors = [];
const clearedGates = [];
const stars = new Map([
  ['general|main|alice-key', new Set(['main-message'])],
  ['general|open|visitor-key', new Set(['open-message'])]
]);

const db = {
  async batch(statements) {
    for (const statement of statements) await statement.run();
  },
  prepare(sql) {
    return {
      bind(...values) {
        return {
          async first() {
            if (sql.includes('FROM worker_sessions')) return sessions.get(values[0]) || null;
            if (sql.includes('SELECT enabled FROM channel_whitelist_settings')) return { enabled: 1 };
            if (sql.includes('SELECT 1 AS ok FROM channel_whitelist_members')) {
              return values[1] === 'alice' ? { ok: 1 } : null;
            }
            if (sql.includes('SELECT settings FROM message_retention_audience')) {
              const value = settings.get(`${values[0]}|${values[1]}`);
              return value ? { settings: JSON.stringify(value) } : null;
            }
            if (sql.includes('SELECT channel,audience FROM chat_messages')) return messages.get(values[0]) || null;
            return null;
          },
          async all() {
            if (sql.includes('FROM message_stars_audience')) {
              const set = stars.get(`${values[0]}|${values[1]}|${values[2]}`) || new Set();
              return { results: [...set].map(message_id => ({ message_id })) };
            }
            return { results: [] };
          },
          async run() {
            if (sql.includes('INSERT INTO message_stars_audience')) {
              const key = `${values[0]}|${values[1]}|${values[3]}`;
              if (!stars.has(key)) stars.set(key, new Set());
              stars.get(key).add(values[2]);
            } else if (sql.includes('DELETE FROM message_stars_audience')) {
              stars.get(`${values[0]}|${values[1]}|${values[3]}`)?.delete(values[2]);
            } else if (sql.includes('INSERT INTO message_retention_audience')) {
              settings.set(`${values[0]}|${values[1]}`, JSON.parse(values[2]));
            } else if (sql.includes('DELETE FROM retention_cursor_audience')) {
              clearedCursors.push(`${values[0]}|${values[1]}`);
            } else if (sql.includes('DELETE FROM retention_check_gate_audience')) {
              clearedGates.push(`${values[0]}|${values[1]}`);
            }
            return { meta: { changes: 1 } };
          }
        };
      }
    };
  }
};

const env = { DB: db };
async function call(token, method = 'GET', body) {
  return retentionApi(new Request('https://worker.invalid/message-retention', {
    method,
    headers: { Authorization: `Bearer ${token}`, ...(body ? { 'Content-Type': 'application/json' } : {}) },
    ...(body ? { body: JSON.stringify(body) } : {})
  }), env);
}

const mainToken = tokenFor('alice');
const openToken = tokenFor('visitor');
const mainView = await call(mainToken);
const openView = await call(openToken);
assert.equal(mainView.status, 200);
assert.equal(openView.status, 200);
assert.equal((await mainView.json()).settings.hours, 24, 'main audience receives its own retention policy');
assert.equal((await openView.json()).settings.hours, 48, 'open audience receives its independent retention policy');

const crossMainToOpen = await call(mainToken, 'POST', { action: 'star', id: 'open-message', starred: true });
assert.equal(crossMainToOpen.status, 403, 'main users cannot star open-audience messages');
const crossOpenToMain = await call(openToken, 'POST', { action: 'star', id: 'main-message', starred: true });
assert.equal(crossOpenToMain.status, 403, 'open users cannot star main-audience messages');

const mainStar = await call(mainToken, 'POST', { action: 'star', id: 'main-message', starred: true });
const openStar = await call(openToken, 'POST', { action: 'star', id: 'open-message', starred: true });
assert.equal(mainStar.status, 200);
assert.equal(openStar.status, 200);

const updateMain = await call(mainToken, 'POST', {
  action: 'settings',
  settings: { enabled: false, hours: 12, excludeCode: true, excludeStarred: true }
});
assert.equal(updateMain.status, 200);
assert.deepEqual(clearedCursors, ['general|main'], 'changing main retention resets only the main cleanup cursor');
assert.deepEqual(clearedGates, ['general|main'], 'changing main retention resets only the main cleanup cooldown');
const unchangedOpen = await call(openToken);
assert.equal((await unchangedOpen.json()).settings.hours, 48,
  'updating main retention settings must not change open retention settings');

console.log('Retention checks passed: independent settings and stars; cross-audience star writes denied in both directions.');
