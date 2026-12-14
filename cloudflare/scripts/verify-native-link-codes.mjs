import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { handleCallingApi } from '../src/calling-api.js';
import { issueNativeLinkCode, resolveNativeLinkCode } from '../src/native-link-codes.js';

const CODE_TTL_MS = 15 * 60 * 1000;

function makeDb() {
  const rows = new Map();
  const byHash = new Map();
  return {
    prepare(sql) {
      return {
        bind(...values) {
          return {
            async first() {
              if (sql.includes('WHERE uid=? AND expires_at>?')) {
                const row = rows.get(values[0]);
                return row && row.expires_at > values[1] ? row : null;
              }
              if (sql.includes('SELECT code,expires_at FROM calling_native_link_codes WHERE uid=?')) {
                return rows.get(values[0]) || null;
              }
              if (sql.includes('WHERE code_sha256=? AND expires_at>?')) {
                const row = byHash.get(values[0]);
                return row && row.expires_at > values[1] ? { uid: row.uid } : null;
              }
              return null;
            },
            async run() {
              if (sql.startsWith('DELETE FROM calling_native_link_codes WHERE expires_at<=')) {
                for (const [uid, row] of rows) {
                  if (row.expires_at <= values[0]) {
                    rows.delete(uid);
                    byHash.delete(row.code_sha256);
                  }
                }
              } else if (sql.startsWith('INSERT INTO calling_native_link_codes')) {
                const [uid, code, code_sha256, created_at, expires_at, updateBefore] = values;
                const previous = rows.get(uid);
                if (!previous || previous.expires_at <= updateBefore) {
                  if (previous) byHash.delete(previous.code_sha256);
                  const row = { uid, code, code_sha256, created_at, expires_at };
                  rows.set(uid, row);
                  byHash.set(code_sha256, row);
                }
              }
              return { meta: { changes: 1 } };
            }
          };
        }
      };
    }
  };
}

const env = { DB: makeDb() };
const issuedAt = 1_800_000_000_000;
const first = await issueNativeLinkCode(env, 'calling-user', issuedAt);
assert.match(first.code, /^[A-Za-z0-9_-]{43}$/, 'issue a high-entropy pairing code');
assert.equal(first.expiresAt, issuedAt + CODE_TTL_MS, 'expire the code after 15 minutes');
assert.equal(first.serverNow, issuedAt, 'return server time with the pairing expiry');

const repeated = await issueNativeLinkCode(env, 'calling-user', issuedAt + 60_000);
assert.equal(repeated.code, first.code, 'reuse the active code for repeated pairing requests');
assert.equal(repeated.serverNow, issuedAt + 60_000, 'return current server time when reusing an active code');
assert.equal(repeated.expiresAt - repeated.serverNow, CODE_TTL_MS - 60_000,
  'report the remaining lifetime rather than restarting the 15-minute timer');
assert.equal(await resolveNativeLinkCode(env, first.code, issuedAt + 60_000), 'calling-user',
  'resolve the pairing code to its Calling account');

const replacement = await issueNativeLinkCode(env, 'calling-user', first.expiresAt);
assert.notEqual(replacement.code, first.code, 'issue a new code once the earlier code expires');
assert.equal(await resolveNativeLinkCode(env, first.code, first.expiresAt), '', 'reject an expired code');
assert.equal(await resolveNativeLinkCode(env, replacement.code, first.expiresAt), 'calling-user',
  'accept the replacement code');
assert.equal(await resolveNativeLinkCode(env, 'invalid', first.expiresAt), '', 'reject malformed codes');

function makeApiDb() {
  const codes = new Map();
  const codesByHash = new Map();
  const devices = new Map();
  const desktopDevices = new Map();
  return {
    devices,
    desktopDevices,
    prepare(sql) {
      return {
        bind(...values) {
          return {
            async first() {
              if (sql.includes('WHERE uid=? AND expires_at>?')) {
                const row = codes.get(values[0]);
                return row && row.expires_at > values[1] ? row : null;
              }
              if (sql.includes('SELECT code,expires_at FROM calling_native_link_codes WHERE uid=?')) {
                return codes.get(values[0]) || null;
              }
              if (sql.includes('WHERE code_sha256=? AND expires_at>?')) {
                const row = codesByHash.get(values[0]);
                return row && row.expires_at > values[1] ? { uid: row.uid } : null;
              }
              if (sql.includes('SELECT name FROM calling_profiles')) return { name: 'Calling Test' };
              if (sql.includes('FROM calling_desktop_devices')) return desktopDevices.get(values[0]) || null;
              return null;
            },
            async all() { return { results: [] }; },
            async run() {
              if (sql.startsWith('DELETE FROM calling_native_link_codes WHERE expires_at<=')) {
                for (const [uid, row] of codes) {
                  if (row.expires_at <= values[0]) {
                    codes.delete(uid);
                    codesByHash.delete(row.code_sha256);
                  }
                }
              } else if (sql.startsWith('INSERT INTO calling_native_link_codes')) {
                const [uid, code, code_sha256, created_at, expires_at, updateBefore] = values;
                const previous = codes.get(uid);
                if (!previous || previous.expires_at <= updateBefore) {
                  if (previous) codesByHash.delete(previous.code_sha256);
                  const row = { uid, code, code_sha256, created_at, expires_at };
                  codes.set(uid, row);
                  codesByHash.set(code_sha256, row);
                }
              } else if (sql.startsWith('INSERT INTO calling_devices')) {
                devices.set(values[0] + ':' + values[1], JSON.parse(values[2]));
              } else if (sql.startsWith('INSERT INTO calling_desktop_devices')) {
                desktopDevices.set(values[0], {
                  device_key: values[0], uid: values[1], device_id: values[2], secret_hash: values[3]
                });
              } else if (sql.startsWith('DELETE FROM calling_desktop_devices')) {
                desktopDevices.delete(values[0]);
              } else if (sql.startsWith('DELETE FROM calling_devices')) {
                devices.delete(values[0] + ':' + values[1]);
              }
              return { meta: { changes: 1 } };
            }
          };
        }
      };
    },
    async batch(statements) {
      for (const statement of statements) await statement.run();
    }
  };
}

const apiDb = makeApiDb();
const apiEnv = { DB: apiDb };
const pairCode = await issueNativeLinkCode(apiEnv, 'calling-user');
const desktopId = 'Desktop_Device_123';
const desktopSecret = 'Z'.repeat(43);
const claim = await handleCallingApi(new Request('https://worker.invalid/calling/native-link/claim', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ code: pairCode.code, deviceId: desktopId, platform: 'windows', deviceSecret: desktopSecret })
}), apiEnv);
assert.equal(claim.status, 200, 'claim a Windows device pairing code');
assert.equal((await claim.json()).name, 'Calling Test', 'return the Calling profile name');
assert.ok(apiDb.devices.has('calling-user:' + desktopId.toLowerCase()), 'store the Windows device in Calling devices');

const androidId = 'Android_Device_456';
const androidPlayerId = '123e4567-e89b-12d3-a456-426614174000';
const androidClaim = await handleCallingApi(new Request('https://worker.invalid/calling/native-link/claim', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({
    code: pairCode.code,
    deviceId: androidId,
    playerId: androidPlayerId,
    platform: 'android'
  })
}), apiEnv);
assert.equal(androidClaim.status, 200, 'claim an Android device pairing code');
const androidDevice = apiDb.devices.get('calling-user:' + androidId.toLowerCase());
assert.equal(androidDevice?.platform, 'android', 'store Android as the explicit device platform');
assert.equal(androidDevice?.playerId, androidPlayerId, 'store the Android OneSignal subscription');

const incoming = await handleCallingApi(new Request('https://worker.invalid/calling/desktop/incoming', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ deviceId: desktopId, deviceSecret: desktopSecret })
}), apiEnv);
assert.equal(incoming.status, 200, 'authorize a linked Windows device');
assert.deepEqual((await incoming.json()).calls, [], 'return no calls when none are ringing');

const invalidDesktopSecret = await handleCallingApi(new Request('https://worker.invalid/calling/desktop/incoming', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ deviceId: desktopId, deviceSecret: 'Y'.repeat(43) })
}), apiEnv);
assert.equal(invalidDesktopSecret.status, 401, 'reject an invalid Windows device secret');

const unlink = await handleCallingApi(new Request('https://worker.invalid/calling/desktop/unlink', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ deviceId: desktopId, deviceSecret: desktopSecret })
}), apiEnv);
assert.equal(unlink.status, 200, 'unlink a Windows device with its secret');
assert.equal(apiDb.devices.has('calling-user:' + desktopId.toLowerCase()), false, 'remove its Calling device record');

console.log('Native pairing checks passed: code entropy, 15-minute expiry, reuse, and expired/malformed-code rejection.');
