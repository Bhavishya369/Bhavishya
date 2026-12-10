const test = require('node:test');
const assert = require('node:assert/strict');
const {
  NATIVE_LINK_CODE_TTL_MS,
  issueNativeLinkCode,
  resolveNativeLinkCode
} = require('./native-link-codes');

function createDatabase() {
  const values = new Map();
  return {
    ref(path) {
      return {
        async transaction(update) {
          const current = values.get(path) || null;
          const next = update(current);
          if (next === undefined) {
            return { committed: false, snapshot: { val: () => current } };
          }
          values.set(path, next);
          return { committed: true, snapshot: { val: () => next } };
        },
        async set(value) {
          values.set(path, value);
        },
        async once() {
          return { val: () => values.get(path) || null };
        }
      };
    }
  };
}

test('reuses the same pairing code until its 15-minute expiry', async () => {
  const db = createDatabase();
  const issuedAt = 1_800_000_000_000;

  const first = await issueNativeLinkCode(db, 'calling-user', issuedAt);
  const repeated = await issueNativeLinkCode(db, 'calling-user', issuedAt + 60_000);

  assert.equal(first.code, repeated.code);
  assert.equal(first.expiresAt, issuedAt + NATIVE_LINK_CODE_TTL_MS);
});

test('pairing code can link multiple devices until expiry, then is rejected', async () => {
  const db = createDatabase();
  const issuedAt = 1_800_000_000_000;
  const pairing = await issueNativeLinkCode(db, 'calling-user', issuedAt);

  assert.equal(await resolveNativeLinkCode(db, pairing.code, issuedAt + 1), 'calling-user');
  assert.equal(await resolveNativeLinkCode(db, pairing.code, issuedAt + 2), 'calling-user');
  assert.equal(await resolveNativeLinkCode(db, pairing.code, pairing.expiresAt), '');
});

test('creates a fresh code after the previous code expires', async () => {
  const db = createDatabase();
  const issuedAt = 1_800_000_000_000;
  const first = await issueNativeLinkCode(db, 'calling-user', issuedAt);
  const second = await issueNativeLinkCode(db, 'calling-user', first.expiresAt);

  assert.notEqual(first.code, second.code);
  assert.equal(await resolveNativeLinkCode(db, first.code, first.expiresAt), '');
  assert.equal(await resolveNativeLinkCode(db, second.code, first.expiresAt), 'calling-user');
});
