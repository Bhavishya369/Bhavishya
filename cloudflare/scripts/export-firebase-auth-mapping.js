#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(__dirname, '..', '..');

function sqlString(value) {
  return `'${String(value).replace(/'/g, "''")}'`;
}

function createMappingSql(exportedAuth) {
  const users = Array.isArray(exportedAuth) ? exportedAuth : exportedAuth?.users;
  if (!Array.isArray(users)) throw new Error('Firebase Auth export does not contain a users array.');
  const mappings = [];
  const firebaseUids = new Set();
  const providerSubjects = new Set();
  let noGoogleProvider = 0;

  for (const user of users) {
    const firebaseUid = typeof user.localId === 'string' ? user.localId : '';
    if (!firebaseUid || firebaseUid.length > 128) throw new Error('Firebase Auth export contains an invalid user ID.');
    const googleAccounts = (user.providerUserInfo || []).filter(provider => provider.providerId === 'google.com');
    if (googleAccounts.length === 0) {
      noGoogleProvider++;
      continue;
    }
    if (googleAccounts.length !== 1) throw new Error(`Firebase UID ${firebaseUid} has ambiguous Google provider mappings.`);
    const providerSubject = googleAccounts[0].rawId || googleAccounts[0].providerUid || '';
    if (!providerSubject || providerSubject.length > 256) throw new Error(`Firebase UID ${firebaseUid} has an invalid Google provider subject.`);
    if (firebaseUids.has(firebaseUid) || providerSubjects.has(providerSubject)) {
      throw new Error('Firebase Auth export contains duplicate Google identity mappings.');
    }
    firebaseUids.add(firebaseUid);
    providerSubjects.add(providerSubject);
    mappings.push({ firebaseUid, providerSubject });
  }

  const values = mappings.map(({ firebaseUid, providerSubject }) =>
    `(${sqlString(firebaseUid)}, 'google.com', ${sqlString(providerSubject)}, unixepoch())`);
  const sql = values.length
    ? `INSERT INTO firebase_auth_identities (firebase_uid, provider, provider_subject, created_at)\nVALUES\n${values.join(',\n')}\nON CONFLICT(firebase_uid, provider) DO UPDATE SET provider_subject=excluded.provider_subject;\n`
    : '';
  return { sql, totalUsers: users.length, googleMappings: mappings.length, noGoogleProvider };
}

function main() {
  const args = process.argv.slice(2);
  const inputArgument = args.find((argument, index) =>
    !argument.startsWith('--') && args[index - 1] !== '--out');
  const inputPath = path.resolve(inputArgument || path.join(repoRoot, 'cloudflare', 'imports', 'firebase-auth-users.json'));
  const outputIndex = args.indexOf('--out');
  const outputPath = outputIndex >= 0 ? path.resolve(args[outputIndex + 1] || '') : '';
  const allowedDirectory = `${path.resolve(repoRoot, 'cloudflare', 'imports')}${path.sep}`;
  if (!outputPath.startsWith(allowedDirectory)) throw new Error('Output must remain inside the git-ignored cloudflare/imports directory.');

  const exportedAuth = JSON.parse(fs.readFileSync(inputPath, 'utf8'));
  const result = createMappingSql(exportedAuth);
  fs.writeFileSync(outputPath, result.sql, { encoding: 'utf8', flag: 'wx' });
  console.log(JSON.stringify({
    firebaseAuthUsers: result.totalUsers,
    googleMappings: result.googleMappings,
    usersWithoutGoogleProvider: result.noGoogleProvider,
    outputBytes: Buffer.byteLength(result.sql),
    outputPath,
    note: 'Only Firebase UID and Google provider subject are included; email and credential fields are omitted.'
  }, null, 2));
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try { main(); }
  catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
