#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const MAX_ROW_BYTES = 1_900_000;
const MAX_SQL_BYTES = 90_000;
const EXCLUDED_ROOTS = new Set(['secretCode', 'secretCode2', 'messengerSecrets', 'loginAttempts']);
const EXCLUDED_NESTED_ROOTS = new Set(['calling/nativeLinkCodes', 'calling/nativeLinkCodesByUser']);

function sqlString(value) {
  return `'${String(value).replace(/'/g, "''")}'`;
}

export function collectRecords(tree) {
  if (!tree || typeof tree !== 'object' || Array.isArray(tree)) {
    throw new Error('Expected the Firebase JSON export root to be an object.');
  }
  const records = [];
  const excludedRoots = [];
  const splitPaths = new Set();
  function addRecord(recordPath, value) {
    const valueJson = JSON.stringify(value);
    if (Buffer.byteLength(valueJson, 'utf8') > MAX_ROW_BYTES) {
      throw new Error(`Record ${recordPath} exceeds the D1 maximum row size; source data remains unchanged.`);
    }
    const record = [recordPath, valueJson];
    if (Buffer.byteLength(insertStatement([record]), 'utf8') <= MAX_SQL_BYTES) {
      records.push(record);
      return;
    }
    if (!value || typeof value !== 'object' || Array.isArray(value) || !Object.keys(value).length) {
      throw new Error(`Record ${recordPath} cannot fit in a D1 SQL import statement; source data remains unchanged.`);
    }
    splitPaths.add(recordPath);
    for (const [key, child] of Object.entries(value)) addRecord(`${recordPath}/${key}`, child);
  }

  for (const [rootKey, rootValue] of Object.entries(tree)) {
    if (EXCLUDED_ROOTS.has(rootKey)) {
      excludedRoots.push(rootKey);
      continue;
    }
    if (rootValue && typeof rootValue === 'object' && !Array.isArray(rootValue)) {
      for (const [childKey, childValue] of Object.entries(rootValue)) {
        const recordPath = `${rootKey}/${childKey}`;
        if (EXCLUDED_NESTED_ROOTS.has(recordPath)) {
          excludedRoots.push(recordPath);
          continue;
        }
        addRecord(recordPath, childValue);
      }
    } else {
      addRecord(rootKey, rootValue);
    }
  }
  return { records, excludedRoots, splitPaths };
}

function insertStatement(records) {
  const rows = records.map(([recordPath, valueJson]) => {
    const hash = crypto.createHash('sha256').update(valueJson).digest('hex');
    return `(${sqlString(recordPath)}, ${sqlString(valueJson)}, ${sqlString(hash)})`;
  });
  return 'INSERT INTO migration_staging_records (path, value_json, source_sha256) VALUES\n' +
    rows.join(',\n') +
    '\nON CONFLICT(path) DO UPDATE SET value_json=excluded.value_json, source_sha256=excluded.source_sha256;';
}

function toSql(records, splitPaths) {
  const statements = [];
  let batch = [];
  for (const record of records) {
    const candidate = [...batch, record];
    if (batch.length && Buffer.byteLength(insertStatement(candidate), 'utf8') > MAX_SQL_BYTES) {
      statements.push(insertStatement(batch));
      batch = [record];
    } else {
      batch = candidate;
    }
  }
  if (batch.length) statements.push(insertStatement(batch));
  const paths = [...splitPaths];
  let deleteBatch = [];
  for (const splitPath of paths) {
    const candidate = [...deleteBatch, splitPath];
    const sql = `DELETE FROM migration_staging_records WHERE path IN (${candidate.map(sqlString).join(',')});`;
    if (deleteBatch.length && Buffer.byteLength(sql, 'utf8') > MAX_SQL_BYTES) {
      statements.push(`DELETE FROM migration_staging_records WHERE path IN (${deleteBatch.map(sqlString).join(',')});`);
      deleteBatch = [splitPath];
    } else {
      deleteBatch = candidate;
    }
  }
  if (deleteBatch.length) statements.push(`DELETE FROM migration_staging_records WHERE path IN (${deleteBatch.map(sqlString).join(',')});`);
  return `${statements.join('\n\n')}\n`;
}

function main() {
  const args = process.argv.slice(2);
  const inputPath = args.find(arg => !arg.startsWith('--'));
  const outputIndex = args.indexOf('--out');
  const outputPath = outputIndex >= 0 ? args[outputIndex + 1] : '';
  if (!inputPath || !outputPath || !outputPath.trim()) {
    console.error('Usage: node cloudflare/scripts/export-rtdb-to-staging-sql.js <rtdb-export.json> --out <staging.sql>');
    process.exitCode = 2;
    return;
  }
  const absoluteInput = path.resolve(inputPath);
  const absoluteOutput = path.resolve(outputPath);
  const tree = JSON.parse(fs.readFileSync(absoluteInput, 'utf8'));
  const { records, excludedRoots, splitPaths } = collectRecords(tree);
  const sql = toSql(records, splitPaths);
  const maxStatementBytes = Math.max(...sql.split(/;\s*(?:\r?\n|$)/).filter(Boolean).map(statement => Buffer.byteLength(statement, 'utf8')));
  if (maxStatementBytes > MAX_SQL_BYTES) throw new Error(`Generated SQL statement exceeds the ${MAX_SQL_BYTES}-byte import target.`);
  fs.mkdirSync(path.dirname(absoluteOutput), { recursive: true });
  fs.writeFileSync(absoluteOutput, sql, { encoding: 'utf8', flag: 'wx' });
  console.log(`Prepared ${records.length} staging records (${Buffer.byteLength(sql)} SQL bytes; largest SQL statement ${maxStatementBytes} bytes).`);
  if (splitPaths.size) console.log(`Split ${splitPaths.size} oversized object records into child paths without changing their reconstructed JSON value.`);
  if (excludedRoots.length) {
    console.log(`Skipped sensitive or short-lived roots for separate secure handling: ${excludedRoots.join(', ')}.`);
  }
  console.log('The SQL contains private user data. Keep it out of Git and delete it securely after import and verification.');
  console.log(`Output: ${absoluteOutput}`);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main();
