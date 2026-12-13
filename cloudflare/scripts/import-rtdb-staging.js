#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { collectRecords } from './export-rtdb-to-staging-sql.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const ACCOUNT_ID = 'c4443d35d58bb531693bc11ff24df77e';
const DATABASE_ID = 'ff028b3a-f26a-4196-9f0f-4e84a8174565';
const API_URL = `https://api.cloudflare.com/client/v4/accounts/${ACCOUNT_ID}/d1/database/${DATABASE_ID}/query`;
const BATCH_SIZE = 20;

async function main() {
  const token = process.env.CLOUDFLARE_API_TOKEN;
  const input = process.argv[2] || path.join(__dirname, '..', 'imports', 'firebase-rtdb-export.json');
  if (!token) throw new Error('CLOUDFLARE_API_TOKEN is required in the process environment.');
  const tree = JSON.parse(fs.readFileSync(path.resolve(input), 'utf8'));
  const { records, excludedRoots, splitPaths } = collectRecords(tree);
  let imported = 0;

  for (let offset = 0; offset < records.length; offset += BATCH_SIZE) {
    const batch = records.slice(offset, offset + BATCH_SIZE).map(([recordPath, valueJson]) => {
      const bytes = Buffer.byteLength(valueJson, 'utf8');
      if (bytes > 1_900_000) throw new Error(`A record exceeds the D1 staging row limit (${bytes} bytes).`);
      return {
        sql: 'INSERT INTO migration_staging_records (path, value_json, source_sha256) VALUES (?, ?, ?) ON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json, source_sha256=excluded.source_sha256',
        params: [recordPath, valueJson, crypto.createHash('sha256').update(valueJson).digest('hex')]
      };
    });

    const response = await fetch(API_URL, {
      method: 'POST',
      headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
      body: JSON.stringify({ batch })
    });
    const result = await response.json();
    if (!response.ok || !result.success || result.result?.some(item => !item.success)) {
      throw new Error(`D1 import failed at record ${offset + 1}/${records.length} (HTTP ${response.status}).`);
    }
    imported += batch.length;
    console.log(`Imported ${imported}/${records.length} records.`);
  }

  if (splitPaths.size) {
    const parents = [...splitPaths];
    await fetch(API_URL, {
      method: 'POST',
      headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
      body: JSON.stringify({
        sql: `DELETE FROM migration_staging_records WHERE path IN (${parents.map(() => '?').join(',')})`,
        params: parents
      })
    }).then(async response => {
      const result = await response.json();
      if (!response.ok || !result.success || result.result?.[0]?.success !== true) {
        throw new Error(`D1 staging cleanup failed (HTTP ${response.status}).`);
      }
    });
  }

  const verification = await fetch(API_URL, {
    method: 'POST',
    headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
    body: JSON.stringify({ sql: 'SELECT path, source_sha256 FROM migration_staging_records ORDER BY path' })
  });
  const result = await verification.json();
  if (!verification.ok || !result.success || result.result?.[0]?.success !== true) {
    throw new Error(`D1 verification query failed (HTTP ${verification.status}).`);
  }

  const expected = new Map(records.map(([recordPath, valueJson]) => {
    return [recordPath, crypto.createHash('sha256').update(valueJson).digest('hex')];
  }));
  const rows = result.result[0].results;
  const mismatches = [];
  if (rows.length !== expected.size) mismatches.push('row count');
  for (const row of rows) {
    if (expected.get(row.path) !== row.source_sha256) mismatches.push('source checksum');
  }
  if (mismatches.length) throw new Error(`D1 staging verification failed (${[...new Set(mismatches)].join(', ')}).`);

  console.log(`Staged and checksum-verified ${imported} Firebase records. Sensitive credentials and short-lived pairing codes were excluded.`);
  console.log(`Skipped ${excludedRoots.length} sensitive or short-lived roots.`);
}

main().catch(error => {
  console.error(error.message);
  process.exitCode = 1;
});
