#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);
const admin = require(path.resolve(__dirname, '../../push-server/node_modules/firebase-admin'));
const dotenv = require(path.resolve(__dirname, '../../push-server/node_modules/dotenv'));

const repoRoot = path.resolve(__dirname, '..', '..');
const envFile = path.join(repoRoot, 'push-server', '.env');
const expectedProjectId = 'secret-notes-6c2ca';

function topLevelCounts(tree) {
  return Object.fromEntries(Object.entries(tree || {}).map(([root, value]) => [
    root,
    value && typeof value === 'object' ? Object.keys(value).length : 1
  ]));
}

async function main() {
  const requestedOutput = process.argv[2] || 'cloudflare/imports/firebase-rtdb-export.json';
  const outputPath = path.resolve(repoRoot, requestedOutput);
  const allowedDirectory = path.resolve(repoRoot, 'cloudflare', 'imports') + path.sep;
  if (!outputPath.startsWith(allowedDirectory)) {
    throw new Error('Export destination must be inside cloudflare/imports/.');
  }

  dotenv.config({ path: envFile, quiet: true });
  const databaseURL = process.env.FIREBASE_DATABASE_URL || '';
  if (!databaseURL.includes(expectedProjectId)) {
    throw new Error('Configured Firebase database does not match the expected source project.');
  }

  let serviceAccount;
  if (process.env.FIREBASE_SERVICE_ACCOUNT_BASE64) {
    serviceAccount = JSON.parse(Buffer.from(process.env.FIREBASE_SERVICE_ACCOUNT_BASE64, 'base64').toString('utf8'));
  } else {
    const configuredPath = process.env.FIREBASE_SERVICE_ACCOUNT_PATH || process.env.GOOGLE_APPLICATION_CREDENTIALS;
    if (!configuredPath) throw new Error('Firebase service-account credentials are not configured.');
    const serviceAccountPath = path.isAbsolute(configuredPath)
      ? configuredPath
      : path.resolve(path.dirname(envFile), configuredPath);
    serviceAccount = JSON.parse(fs.readFileSync(serviceAccountPath, 'utf8'));
  }
  if (serviceAccount.project_id !== expectedProjectId) {
    throw new Error('Configured service account does not match the expected source project.');
  }

  const app = admin.initializeApp({
    credential: admin.credential.cert(serviceAccount),
    databaseURL
  }, `migration-export-${Date.now()}`);
  const snapshot = await admin.database(app).ref('/').once('value');
  if (!snapshot.exists()) throw new Error('Firebase returned an empty database export.');

  const tree = snapshot.val();
  const serialized = `${JSON.stringify(tree)}\n`;
  fs.mkdirSync(path.dirname(outputPath), { recursive: true });
  fs.writeFileSync(outputPath, serialized, { encoding: 'utf8', flag: 'wx' });
  console.log(JSON.stringify({
    projectId: expectedProjectId,
    outputPath,
    bytes: Buffer.byteLength(serialized),
    topLevelRecordCounts: topLevelCounts(tree),
    note: 'Export includes credentials and private data. File is gitignored; do not share or commit it.'
  }, null, 2));
  await app.delete();
}

main().catch(error => {
  console.error(`Firebase export failed: ${error.message}`);
  process.exitCode = 1;
});
