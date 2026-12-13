#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);
const admin = require(path.resolve(__dirname, '../../push-server/node_modules/firebase-admin'));
const dotenv = require(path.resolve(__dirname, '../../push-server/node_modules/dotenv'));

const repoRoot = path.resolve(__dirname, '..', '..');
const baseEnv = { ...process.env };
const envFile = path.join(repoRoot, 'push-server', '.env');
const expectedProjectId = 'secret-notes-6c2ca';
const workerName = 'bhavishya-messenger-api';
const secrets = [
  { name: 'MESSENGER_SHARED_PASSWORD', securePath: 'messengerSecrets/sharedPassword', legacyPath: 'secretCode' },
  { name: 'MESSENGER_ADMIN_PASSWORD', securePath: 'messengerSecrets/adminPassword', legacyPath: 'secretCode2' }
];

function readServiceAccount() {
  if (process.env.FIREBASE_SERVICE_ACCOUNT_BASE64) {
    return JSON.parse(Buffer.from(process.env.FIREBASE_SERVICE_ACCOUNT_BASE64, 'base64').toString('utf8'));
  }
  const configuredPath = process.env.FIREBASE_SERVICE_ACCOUNT_PATH || process.env.GOOGLE_APPLICATION_CREDENTIALS;
  if (!configuredPath) throw new Error('Firebase service-account credentials are not configured.');
  const resolvedPath = path.isAbsolute(configuredPath) ? configuredPath : path.resolve(path.dirname(envFile), configuredPath);
  return JSON.parse(fs.readFileSync(resolvedPath, 'utf8'));
}

function putVersionSecret(name, value) {
  return new Promise((resolve, reject) => {
    const command = `$env:CLOUDFLARE_SECRET_VALUE | & npx.cmd --yes wrangler@latest versions secret put ${name} --name ${workerName} --message 'Stage Firebase login secret' --config cloudflare/wrangler.jsonc; exit $LASTEXITCODE`;
    const childEnv = Object.fromEntries(Object.entries(baseEnv).filter(([key]) => !/(TOKEN|SECRET|PASSWORD|API_KEY|CREDENTIAL|PRIVATE_KEY)/i.test(key)));
    childEnv.CLOUDFLARE_SECRET_VALUE = value;
    const child = spawn('powershell.exe', ['-NoLogo', '-NoProfile', '-NonInteractive', '-Command', command], {
      cwd: repoRoot,
      windowsHide: true,
      env: childEnv,
      stdio: ['ignore', 'ignore', 'ignore']
    });
    child.once('error', () => reject(new Error(`Could not start Wrangler for ${name}.`)));
    child.once('close', code => code === 0 ? resolve() : reject(new Error(`Wrangler could not stage ${name} (exit ${code}).`)));
  });
}

async function main() {
  dotenv.config({ path: envFile, quiet: true });
  const databaseURL = process.env.FIREBASE_DATABASE_URL || '';
  const serviceAccount = readServiceAccount();
  if (!databaseURL.includes(expectedProjectId) || serviceAccount.project_id !== expectedProjectId) {
    throw new Error('Configured Firebase source does not match the expected project.');
  }
  const app = admin.initializeApp({ credential: admin.credential.cert(serviceAccount), databaseURL }, `migration-secrets-${Date.now()}`);
  try {
    const db = admin.database(app);
    let staged = 0;
    for (const item of secrets) {
      const primary = await db.ref(item.securePath).once('value');
      const snapshot = primary.exists() ? primary : await db.ref(item.legacyPath).once('value');
      const value = snapshot.exists() ? String(snapshot.val()).trim() : '';
      if (!value) {
        console.log(`${item.name}: absent; left unset.`);
        continue;
      }
      await putVersionSecret(item.name, value);
      staged++;
      console.log(`${item.name}: staged in an undeployed Worker version.`);
    }
    console.log(`Staged ${staged} Firebase login secret(s). No secret values were printed or written to files.`);
  } finally {
    await app.delete();
  }
}

main().catch(error => {
  console.error(error.message);
  process.exitCode = 1;
});
