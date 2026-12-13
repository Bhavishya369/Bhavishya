#!/usr/bin/env node

import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const ACCOUNT_ID = 'c4443d35d58bb531693bc11ff24df77e';
const DATABASE_ID = 'ff028b3a-f26a-4196-9f0f-4e84a8174565';
const API_URL = `https://api.cloudflare.com/client/v4/accounts/${ACCOUNT_ID}/d1/database/${DATABASE_ID}/query`;
const BATCH_SIZE = 20;
const MAX_ROW_BYTES = 1_900_000;

const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
const json = value => JSON.stringify(value);
const intOrNull = value => Number.isFinite(Number(value)) ? Math.trunc(Number(value)) : null;
const deterministicName = key => `legacy-${crypto.createHash('sha256').update(String(key)).digest('hex').slice(0, 12)}`;

function createPlan(tree) {
  const statements = [];
  const userRows = new Map();
  const stats = { users: 0, placeholders: 0, chatMessages: 0, invalidChatTimestamps: 0, messageReceipts: 0, reactions: 0, orphanReactions: 0, privateChannelMessages: 0, messengerCredentials: 0, callerCredentials: 0, callerProfiles: 0, callerDevices: 0, desktopDevices: 0, calls: 0, activitySessions: 0, skipped: { messengerCredentials: 0, callerCredentials: 0, callerProfiles: 0, desktopDevices: 0, calls: 0 } };

  function ensureUser(key, profile = null) {
    const userKey = String(key || 'legacy-unknown');
    if (userRows.has(userKey)) return;
    const value = object(profile) ? profile : {};
    const username = typeof value.username === 'string' && value.username.trim() ? value.username.trim() : deterministicName(userKey);
    const settings = object(value.settings) ? value.settings : {};
    const notificationKeys = ['notificationsEnabled', 'notifyWhenOffline', 'fcmToken', 'devices'];
    const notification = Object.fromEntries(notificationKeys.filter(k => Object.hasOwn(value, k)).map(k => [k, value[k]]));
    const profileFields = Object.fromEntries(Object.entries(value).filter(([k]) => k !== 'settings'));
    userRows.set(userKey, { userKey, username, profile: profileFields, settings, notification, createdAt: intOrNull(value.createdAt || value.created_at) });
  }

  for (const [key, profile] of Object.entries(tree.users || {})) ensureUser(key, profile);

  const messages = new Map();
  for (const [sourceKey, message] of Object.entries(tree.chat || {})) {
    if (!object(message)) continue;
    const id = String(sourceKey);
    if (messages.has(id)) throw new Error('Duplicate chat message IDs prevent a lossless normalized import.');
    const timestamp = intOrNull(message.timestamp) ?? intOrNull(Date.parse(message.time || ''));
    messages.set(id, message);
    if (timestamp === null) stats.invalidChatTimestamps++;
    if (message.userId) ensureUser(message.userId);
    for (const [userKey, receipt] of Object.entries(object(message.seenBy) ? message.seenBy : {})) {
      ensureUser(userKey, tree.users?.[userKey] || { username: receipt?.name });
    }
  }

  for (const [messageId, emojis] of Object.entries(tree.reactions || {})) {
    if (!messages.has(String(messageId))) { stats.orphanReactions++; continue; }
  }

  for (const [userKey, record] of Object.entries(tree.messengerCredentials || {})) {
    if (object(record) && object(record.loginCredential) && record.loginCredential.passwordHash && record.loginCredential.salt && record.messengerUid) ensureUser(userKey);
  }

  const sessions = [];
  for (const [outerKey, collection] of Object.entries(tree.register || {})) {
    if (!object(collection)) continue;
    for (const [sessionKey, record] of Object.entries(collection)) {
      if (!object(record)) continue;
      const sessionId = String(record.sessionId || sessionKey);
      const userKey = String(record.userId || outerKey);
      ensureUser(userKey);
      sessions.push({ sessionId, userKey, record, enteredAt: intOrNull(record.entryTime), leftAt: intOrNull(record.leftTime) });
    }
  }

  for (const userKey of userRows.keys()) {
    const source = object(tree.users?.[userKey]) ? tree.users[userKey] : null;
    if (!source) stats.placeholders++;
    const row = userRows.get(userKey);
    statements.push({
      sql: `INSERT INTO app_users (user_key, username, profile_json, settings_json, notification_json, created_at)
        VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(user_key) DO UPDATE SET
        username=excluded.username, profile_json=excluded.profile_json, settings_json=excluded.settings_json,
        notification_json=excluded.notification_json, created_at=COALESCE(app_users.created_at, excluded.created_at)`,
      params: [row.userKey, row.username, json(row.profile), json(row.settings), json(row.notification), row.createdAt]
    });
    stats.users++;
  }

  for (const [messageId, message] of messages) {
    const timestamp = intOrNull(message.timestamp) ?? intOrNull(Date.parse(message.time || '')) ?? 0;
    statements.push({
      sql: `INSERT INTO chat_messages (message_id, channel, user_id, username, message_timestamp, payload_json)
        VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(message_id) DO UPDATE SET channel=excluded.channel,
        user_id=excluded.user_id, username=excluded.username, message_timestamp=excluded.message_timestamp, payload_json=excluded.payload_json`,
      params: [messageId, String(message.channel || 'general'), message.userId == null ? null : String(message.userId), message.name == null ? null : String(message.name), timestamp, json(message)]
    });
    stats.chatMessages++;
  }

  for (const [messageId, message] of messages) {
    for (const [userKey, receipt] of Object.entries(object(message.seenBy) ? message.seenBy : {})) {
      const seenAt = intOrNull(receipt?.seenAt) ?? intOrNull(message.timestamp) ?? 0;
      statements.push({
        sql: `INSERT INTO message_receipts (message_id, user_key, seen_at, username) VALUES (?, ?, ?, ?)
          ON CONFLICT(message_id, user_key) DO UPDATE SET seen_at=excluded.seen_at, username=excluded.username`,
        params: [messageId, String(userKey), seenAt, receipt?.name == null ? null : String(receipt.name)]
      });
      stats.messageReceipts++;
    }
  }

  for (const [messageId, emojis] of Object.entries(tree.reactions || {})) {
    if (!messages.has(String(messageId))) continue;
    for (const [emoji, reactors] of Object.entries(object(emojis) ? emojis : {})) {
      if (!Array.isArray(reactors)) continue;
      for (const reactionUser of reactors) {
        if (typeof reactionUser !== 'string' || !reactionUser) continue;
        const separator = reactionUser.indexOf(':');
        const reactorName = separator > 0 ? reactionUser.slice(0, separator) : null;
        statements.push({
          sql: `INSERT INTO message_reactions (message_id, emoji, reactor_key, reactor_name) VALUES (?, ?, ?, ?)
            ON CONFLICT(message_id, emoji, reactor_key) DO UPDATE SET reactor_name=excluded.reactor_name`,
          params: [String(messageId), String(emoji), reactionUser, reactorName]
        });
        stats.reactions++;
      }
    }
  }

  for (const [storageKey, collection] of Object.entries(tree.privateChannelMessages || {})) {
    if (!object(collection)) continue;
    for (const [messageId, record] of Object.entries(collection)) {
      if (!object(record) || typeof record.iv !== 'string' || typeof record.ciphertext !== 'string') continue;
      statements.push({
        sql: `INSERT INTO private_channel_messages (storage_key, message_id, created_at, iv, ciphertext) VALUES (?, ?, ?, ?, ?)
          ON CONFLICT(storage_key, message_id) DO UPDATE SET created_at=excluded.created_at, iv=excluded.iv, ciphertext=excluded.ciphertext`,
        params: [String(storageKey), String(messageId), intOrNull(record.createdAt) ?? 0, record.iv, record.ciphertext]
      });
      stats.privateChannelMessages++;
    }
  }

  for (const [userKey, record] of Object.entries(tree.messengerCredentials || {})) {
    const credential = record?.loginCredential;
    if (!object(record) || !object(credential) || !credential.passwordHash || !credential.salt || !record.messengerUid) { stats.skipped.messengerCredentials++; continue; }
    ensureUser(userKey);
    statements.push({
      sql: `INSERT INTO messenger_credentials (user_key, messenger_uid, password_salt, password_hash, hash_version)
        VALUES (?, ?, ?, ?, ?) ON CONFLICT(user_key) DO UPDATE SET messenger_uid=excluded.messenger_uid,
        password_salt=excluded.password_salt, password_hash=excluded.password_hash, hash_version=excluded.hash_version`,
      params: [String(userKey), String(record.messengerUid), String(credential.salt), String(credential.passwordHash), intOrNull(credential.hashVersion || credential.hash_version)]
    });
    stats.messengerCredentials++;
  }

  for (const record of Object.values(tree.calling?.credentials || {})) {
    if (!object(record) || !record.uid || !record.userId || !record.passwordHash || !record.passwordSalt) { stats.skipped.callerCredentials++; continue; }
    statements.push({
      sql: `INSERT INTO calling_credentials (uid, user_id, password_salt, password_hash, created_at, updated_at)
        VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(uid) DO UPDATE SET user_id=excluded.user_id,
        password_salt=excluded.password_salt, password_hash=excluded.password_hash, updated_at=excluded.updated_at`,
      params: [String(record.uid), String(record.userId), String(record.passwordSalt), String(record.passwordHash), intOrNull(record.createdAt) ?? 0, intOrNull(record.updatedAt) ?? intOrNull(record.createdAt) ?? 0]
    });
    stats.callerCredentials++;
  }

  for (const [uid, profile] of Object.entries(tree.calling?.users || {})) {
    if (!object(profile) || !profile.name) { stats.skipped.callerProfiles++; continue; }
    statements.push({
      sql: `INSERT INTO calling_profiles (uid, name, email, photo_url, updated_at) VALUES (?, ?, ?, ?, ?)
        ON CONFLICT(uid) DO UPDATE SET name=excluded.name, email=excluded.email, photo_url=excluded.photo_url, updated_at=excluded.updated_at`,
      params: [String(profile.uid || uid), String(profile.name), profile.email == null ? null : String(profile.email), profile.photoURL == null ? null : String(profile.photoURL), intOrNull(profile.updatedAt) ?? 0]
    });
    stats.callerProfiles++;
    if (object(profile.devices)) for (const [deviceKey, device] of Object.entries(profile.devices)) {
      statements.push({
        sql: `INSERT INTO calling_devices (uid, device_key, device_json) VALUES (?, ?, ?)
          ON CONFLICT(uid, device_key) DO UPDATE SET device_json=excluded.device_json`,
        params: [String(profile.uid || uid), String(deviceKey), json(device)]
      });
      stats.callerDevices++;
    }
  }

  for (const [deviceKey, device] of Object.entries(tree.calling?.desktopDevices || {})) {
    if (!object(device) || !device.uid || !device.deviceId || !device.secretHash) { stats.skipped.desktopDevices++; continue; }
    statements.push({
      sql: `INSERT INTO calling_desktop_devices (device_key, uid, device_id, secret_hash, updated_at)
        VALUES (?, ?, ?, ?, ?) ON CONFLICT(device_key) DO UPDATE SET uid=excluded.uid,
        device_id=excluded.device_id, secret_hash=excluded.secret_hash, updated_at=excluded.updated_at`,
      params: [String(deviceKey), String(device.uid), String(device.deviceId), String(device.secretHash), intOrNull(device.updatedAt) ?? 0]
    });
    stats.desktopDevices++;
  }

  const calls = new Map();
  for (const [key, call] of Object.entries(tree.calling?.calls || {})) {
    if (object(call)) calls.set(String(call.callId || key), call);
  }
  for (const history of Object.values(tree.calling?.historyByUser || {})) {
    if (!object(history)) continue;
    for (const [key, call] of Object.entries(history)) if (object(call) && !calls.has(String(call.callId || key))) calls.set(String(call.callId || key), call);
  }
  for (const [callId, call] of calls) {
    const caller = call.callerUid || call.callerId;
    const recipient = call.recipientUid || call.recipientId;
    const created = intOrNull(call.createdAt || call.timestamp);
    if (!caller || !recipient || !call.status || created === null) { stats.skipped.calls++; continue; }
    statements.push({
      sql: `INSERT INTO calling_calls (call_id, caller_uid, recipient_uid, status, created_at, expires_at, updated_at, call_json)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(call_id) DO UPDATE SET status=excluded.status,
        expires_at=excluded.expires_at, updated_at=excluded.updated_at, call_json=excluded.call_json`,
      params: [callId, String(caller), String(recipient), String(call.status), created, intOrNull(call.expiresAt), intOrNull(call.updatedAt) ?? created, json(call)]
    });
    stats.calls++;
  }

  const seenSessionIds = new Set();
  for (const session of sessions) {
    if (seenSessionIds.has(session.sessionId)) throw new Error('Duplicate activity session IDs prevent a lossless normalized import.');
    seenSessionIds.add(session.sessionId);
    const serialized = json(session.record);
    if (Buffer.byteLength(serialized, 'utf8') > MAX_ROW_BYTES) throw new Error('An activity session exceeds the D1 row limit; source data remains staged.');
    statements.push({
      sql: `INSERT INTO activity_sessions (session_id, user_key, session_json, entered_at, left_at) VALUES (?, ?, ?, ?, ?)
        ON CONFLICT(session_id) DO UPDATE SET user_key=excluded.user_key, session_json=excluded.session_json,
        entered_at=excluded.entered_at, left_at=excluded.left_at`,
      params: [session.sessionId, session.userKey, serialized, session.enteredAt, session.leftAt]
    });
    stats.activitySessions++;
  }

  return { statements, stats };
}

async function request(body, token) {
  let response;
  for (let attempt = 0; attempt < 5; attempt++) {
    try {
      response = await fetch(API_URL, {
        method: 'POST',
        headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' },
        body: JSON.stringify(body)
      });
      if (![429, 500, 502, 503, 504].includes(response.status) || attempt === 4) break;
    } catch (error) {
      if (attempt === 4) throw new Error('D1 import request could not connect after retries.');
    }
    await new Promise(resolve => setTimeout(resolve, 400 * (attempt + 1)));
  }
  const result = await response.json();
  if (!response.ok || !result.success || result.result?.some(item => !item.success)) {
    throw new Error(`D1 normalized migration failed (HTTP ${response.status}).`);
  }
  return result.result || [];
}

async function main() {
  const token = process.env.CLOUDFLARE_API_TOKEN;
  const input = process.argv.slice(2).find(arg => !arg.startsWith('--')) || path.join(__dirname, '..', 'imports', 'firebase-rtdb-export.json');
  const tree = JSON.parse(fs.readFileSync(path.resolve(input), 'utf8'));
  const { statements, stats } = createPlan(tree);
  if (process.argv.includes('--plan-only')) {
    console.log(JSON.stringify({ normalizedRows: stats, statementCount: statements.length }));
    return;
  }
  if (!token) throw new Error('CLOUDFLARE_API_TOKEN is required in the process environment.');
  for (let offset = 0; offset < statements.length; offset += BATCH_SIZE) {
    await request({ batch: statements.slice(offset, offset + BATCH_SIZE) }, token);
    if ((offset + BATCH_SIZE) % 200 === 0 || offset + BATCH_SIZE >= statements.length) {
      console.log(`Applied ${Math.min(offset + BATCH_SIZE, statements.length)}/${statements.length} normalized records.`);
    }
  }
  const checks = [
    ['app_users', stats.users], ['chat_messages', stats.chatMessages], ['message_receipts', stats.messageReceipts],
    ['message_reactions', stats.reactions], ['private_channel_messages', stats.privateChannelMessages], ['messenger_credentials', stats.messengerCredentials],
    ['calling_credentials', stats.callerCredentials], ['calling_profiles', stats.callerProfiles], ['calling_devices', stats.callerDevices],
    ['calling_desktop_devices', stats.desktopDevices], ['calling_calls', stats.calls], ['activity_sessions', stats.activitySessions]
  ];
  for (const [table, expected] of checks) {
    const response = await request({ sql: `SELECT COUNT(*) AS count FROM ${table}` }, token);
    if (Number(response[0]?.results?.[0]?.count) !== expected) throw new Error(`Row-count check failed for ${table}.`);
  }
  console.log(JSON.stringify({ normalizedRows: stats, verifiedTables: checks.length }));
  console.log('Unmapped/ambiguous records remain intact in migration_staging_records for further feature-specific mapping.');
}

main().catch(error => {
  console.error(error.message);
  process.exitCode = 1;
});
