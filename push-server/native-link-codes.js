const crypto = require('crypto');

const NATIVE_LINK_CODE_TTL_MS = 15 * 60 * 1000;
const NATIVE_LINK_CODE_PATTERN = /^[A-Za-z0-9_-]{40,50}$/;

function hashNativeLinkCode(code) {
  return crypto.createHash('sha256').update(code).digest('hex');
}

function isActiveNativeLinkCode(record, now) {
  return !!record
    && typeof record.code === 'string'
    && NATIVE_LINK_CODE_PATTERN.test(record.code)
    && record.codeHash === hashNativeLinkCode(record.code)
    && Number(record.expiresAt) > now;
}

async function issueNativeLinkCode(db, uid, now = Date.now()) {
  const code = crypto.randomBytes(32).toString('base64url');
  const proposed = {
    code,
    codeHash: hashNativeLinkCode(code),
    expiresAt: now + NATIVE_LINK_CODE_TTL_MS
  };
  const userCodeRef = db.ref(`calling/nativeLinkCodesByUser/${uid}`);
  const transaction = await userCodeRef.transaction(current => (
    isActiveNativeLinkCode(current, now) ? current : proposed
  ));
  const current = transaction.snapshot.val();
  if (!transaction.committed || !isActiveNativeLinkCode(current, now)) {
    throw new Error('Could not create a plugin pairing code');
  }

  await db.ref(`calling/nativeLinkCodes/${current.codeHash}`).set({
    uid,
    expiresAt: current.expiresAt
  });
  return { code: current.code, expiresAt: current.expiresAt };
}

async function resolveNativeLinkCode(db, code, now = Date.now()) {
  if (typeof code !== 'string' || !NATIVE_LINK_CODE_PATTERN.test(code)) return '';
  const codeHash = hashNativeLinkCode(code);
  const record = (await db.ref(`calling/nativeLinkCodes/${codeHash}`).once('value')).val();
  return record?.uid && Number(record.expiresAt) > now ? record.uid : '';
}

module.exports = {
  NATIVE_LINK_CODE_TTL_MS,
  issueNativeLinkCode,
  resolveNativeLinkCode
};
