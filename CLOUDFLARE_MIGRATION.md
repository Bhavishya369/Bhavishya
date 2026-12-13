# Firebase to Cloudflare migration

## Production status — 2026-12-13

The production cutover is complete. Pull request #16 was merged as `07c38d97ac38f0be6ff1e35b06a81f889afc02d0`; GitHub Pages and the Windows Calling plugin source now target Cloudflare. The production Worker reports `cutover=enabled`; live Pages defaults, Worker health, site-origin CORS, Google config, and unauthenticated 401 denials were verified. Main-branch Calling smoke, push-server tests, and Pages deployment succeeded.

The final Firebase snapshot had 3,261 source paths and matched the production D1 import. Normalized counts were verified across 12 tables: 882 users, 1,674 messages, 19,079 receipts, 60 reactions, 1 encrypted private-channel message, 2 Calling credentials, 6 profiles, 9 devices, 45 calls, and 835 activity sessions. The owner reported successful staging Google sign-in, OTP/private-channel escrow, and OneSignal delivery, and accepted the preserved incomplete credential, orphan reaction group, and unusable timestamp.

Firebase rules/data and Render remain intact for rollback; full Firebase removal is not part of this cutover. The Windows Calling plugin was published for `win-x64` with .NET SDK 10.0.405 as a dated [public pre-release](https://github.com/Bhavishya369/Bhavishya/releases/tag/windows-calling-plugin-cloudflare-2026-12-13). Its package contains the executable and required icon and was checked for the production Worker endpoint (SHA-256: `53568bbc446b6a5c1c6bb7d82f2fdbf42294f19659ecddb825db1fbf8edef3c0`). It has not yet been runtime-tested in a Windows desktop session. The detailed progress notes below describe work over time; earlier fail-closed and Firebase-default statements are historical and superseded by this status.

## Goal and constraints

Move the Firebase-backed Messenger and caller-plugin backend to Cloudflare Workers, D1, and Durable Objects while preserving the existing user-facing login methods and features. GitHub Pages remains the static-site host. Keep Firebase available until the Cloudflare version has passed the acceptance checks below; do not cut over or delete the old project during preparation.

This migration is not a direct Realtime Database export/import. Firebase Realtime Database is a live JSON tree with client listeners. D1 is SQL accessed through Worker bindings, so the data model, access layer, authentication sessions, and live-update delivery all need changes.

## Current Firebase-backed scope found in the repository

| Current capability | Existing data / code | Cloudflare target |
| --- | --- | --- |
| Public and channel chat, edits/deletes, reactions, read receipts | RTDB `chat`, `reactions`; `login.js`, `push-server/messenger-auth.js` | D1 `messages` and `reactions` tables, accessed only through authenticated Worker routes |
| Online state, typing, channel/user status | RTDB `status`, `typing`, `crazyMode`; `login.js` | Durable Objects for ephemeral presence/typing and room broadcasts; D1 only for durable state that must survive disconnects |
| User settings, profile, device and notification preferences | RTDB `users`; `login.js`, `push-server/index.js` | D1 user/settings/device tables |
| Messenger login, channel switching, admin user switching, password updates | `push-server/messenger-auth.js`; server mints Firebase custom tokens and checks Firebase ID tokens | Worker auth routes and Worker-signed session tokens; keep the same login screens and decisions, replace only the session/backend implementation |
| Caller-plugin username/password accounts, profiles, devices, call history | RTDB `calling/*`; `push-server/index.js` | D1 account/profile/call tables; authenticated Worker API |
| Call signaling and incoming-call state | RTDB `calling/calls`, `calling/signals`, `calling/incoming`, `calling/active` | Durable Objects for short-lived signaling/presence; D1 for call history and durable records |
| Private channels | RTDB `privateChannelMessages` (encrypted message records under opaque room keys); Worker routes in `push-server/private-channels.js` | D1 table storing the existing ciphertext/IV/opaque room key; Worker continues to authorize and store ciphertext without putting plaintext or room passwords in D1 |
| FCM web push | `firebase-messaging-sw.js`, `login.js`, FCM code in `push-server/index.js` | Decide whether OneSignal already covers every needed notification. For full Firebase removal, move to OneSignal or standards-based Web Push/VAPID and retire FCM code only after parity is confirmed |

Other services such as Cloudinary, Supabase key escrow/uploads, Hatchable OTP, OneSignal, and GitHub Pages are outside the Firebase data migration and should remain in place unless a separate change is requested. Render currently hosts the push/API server; the target is a Worker, so deploy and verify all its routes before removing the Render service.

## Target layout

- Static pages and assets: GitHub Pages.
- HTTP API and authorization: Cloudflare Worker. The browser and caller plugin call this API; they never connect directly to D1.
- Durable data: D1 with indexed SQL tables and versioned SQL migrations.
- Realtime chat/presence/typing/signaling: Durable Objects with the WebSocket Hibernation API where appropriate. D1 remains the durable history source.
- Secrets: Worker secrets/bindings for signing keys, OTP integrations, and third-party server credentials. Never put secrets in GitHub Pages code or `wrangler.toml` vars.
- Existing file/media providers: remain unchanged during this migration.

## Process and gates

### 1. Prepare Cloudflare access

1. Sign in to the Cloudflare account in the browser or run `npx wrangler login` locally and complete Cloudflare's authorization page yourself.
2. Create a Worker and a D1 database in the account. Bind D1 to the Worker using a binding such as `DB`.
3. Confirm whether the account must remain on the Free plan. Do not enable a paid plan without the account owner explicitly choosing it.
4. Set Worker secrets in Cloudflare after the Worker code identifies the required names. Do not send passwords, API tokens, signing secrets, or service-account files in chat.

### 2. Build and map the backend

1. Inventory every API route used by `login.js`, `private-channel.js`, and the caller plugin. Port the existing route contracts before changing the frontend.
2. Design normalized D1 tables, primary keys, foreign keys, and indexes from actual RTDB records. Preserve existing Firebase message IDs and user IDs where possible.
3. Port auth and authorization first. Replace Firebase custom-token issuance/verification with a secure Worker session design, including expiry, revocation, origin checks, and rate limiting. Verify that every current login path still produces the same user/channel/admin access.
4. Port data APIs, then realtime delivery through Durable Objects. Keep private-channel payloads encrypted end-to-end as they are now.
5. Handle notification parity separately; do not remove FCM until the chosen replacement has been tested with the caller plugin and web service worker.

### 3. Export and import

1. Make a read-only RTDB JSON export and preserve a separate secure backup. Do not commit exports or credentials.
2. Use the parameterized staging importer. It reports progress without printing record contents and verifies every imported source checksum.
3. Transform staged paths into the normalized D1 tables only after mapping and validating each feature's record shape.
4. Verify that sensitive credentials remain hashed/encrypted as before. Do not put passwords, OTP values, Firebase service-account keys, or plaintext private-room keys in generated SQL, logs, or reports.

### Login behavior to preserve

- Messenger sign-in continues to accept the same username, password, Robo ID, and optional device ID. Preserve current username normalization and renamed-account resolution, admin/shared-password fallback, channel selection, per-user credential precedence, and rate limits.
- Existing Messenger passwords use legacy SHA-256 or versioned scrypt hashes. A successful legacy-hash upgrade must keep the user's password unchanged. One incomplete credential record remains staged and must be understood before retiring Firebase.
- Caller account creation/sign-in retains the same User ID rules, minimum password lengths, timing-safe hash verification, and device-linking behavior. The Android app has been removed; migrate the caller-plugin flows still in use. Per the owner's approval, unmapped Google users may receive fresh Calling identities after the rollout gates are opened; their legacy records remain preserved but unlinked.
- Firebase custom-token/ID-token transport is part of today's session implementation. The new `worker_sessions` schema is only groundwork; do not claim auth parity or switch clients until a compatibility path preserves the current forms and account/channel behavior.
- Shared/admin credentials are staged in Cloudflare secrets on an undeployed version. They do not change or disable Firebase sign-in.

### 4. Parity and cost checks

Before cutover, verify these flows with test accounts: sign in/out, session refresh/expiry, channel/Robo ID switching, admin actions, send/edit/delete/react/read messages, load older history, online/typing state, private-channel unlock/recovery and encrypted messages, caller-plugin sign-in, call ringing/answer/end/signaling, and push notifications.

Add usage logging for Worker requests, D1 rows read/written, Durable Object requests/messages, and failures. Put indexes on all frequent filters and page chat history. Cloudflare Free has daily quotas; exhausting them can interrupt access until reset. No data-transfer charge does not mean unlimited free database or Worker usage.

### 5. Cutover and rollback

1. Keep Firebase authoritative while building and validating Cloudflare.
2. At cutover, briefly stop writes, export a final delta, apply it to D1, verify counts, then switch the frontend and caller-plugin API base URL.
3. Keep Firebase data and the old Render deployment intact through a monitoring period. Roll back by restoring the old API/base URL if a critical flow fails; do not accept writes to both systems unless a deliberate dual-write/consistency design has been implemented.
4. Remove Firebase SDKs, FCM, Render, and old credentials only after the new system is stable and the owner approves retirement.

## Acceptance criteria

- All existing login methods and access rules behave the same from the user's perspective.
- No browser code can query or mutate D1 without Worker authorization.
- Chat history, private ciphertext, settings, caller accounts, call history, and device records reconcile to the export counts.
- New messages arrive in realtime; edits/deletions, presence, typing, and call signaling work.
- Push notification delivery is verified on the actual caller plugin and supported browsers.
- Worker/D1/DO usage dashboards show the project remains within the chosen plan's limits.
- A rollback to the current Firebase/Render deployment remains available until acceptance is signed off.

## Current progress

- Wrangler is authenticated to the owner's Cloudflare account.
- D1 database `bhavishya-messenger` was created in the APAC region.
- Migrations `0001` through `0010` are now applied remotely. The username index is non-unique because the source contains multiple distinct records with the same username; Worker authentication must resolve identity using the original user key and credential mapping. `worker_sessions` stores token hashes, while `auth_login_limits` stores hashed rate-limit keys. `rtdb_records` is seeded as a compatibility data layer.
- A complete Firebase RTDB JSON export is stored locally under the ignored `cloudflare/imports/` directory. It is not committed.
- On 2026-12-13, the remote staging table was refreshed from the ignored Firebase snapshot using Wrangler's bulk SQL import. All 3,259 paths matched the snapshot's SHA-256 checksums (no missing, unexpected, or mismatched rows); the import reported 3,937 D1 rows written. Sensitive and short-lived roots remain excluded as listed below.
- The normalized import now contains 881 user rows (including 276 identity placeholders for historical references), 1,674 chat messages, 19,075 read receipts, 60 reactions, 1 encrypted private-channel message, 833 activity sessions, 1 complete messenger credential, 2 caller credentials, 6 caller profiles, 9 caller devices, 1 desktop device, and 45 caller calls. The importer verified expected counts in all 12 populated tables. One reaction group references a message absent from the export and remains staged instead of being attached to the wrong message.
- The Firebase Messenger shared/admin passwords were copied directly into Cloudflare secret storage on an undeployed Worker version. The live Worker deployment was checked and remains unchanged; secret values were not printed or written to files.
- A Cloudflare Realtime Database compatibility endpoint and browser adapter are wired behind a disabled provider flag. The adapter now supports authenticated Durable Object WebSockets, targeted invalidations, and validated server-side `onDisconnect` operations. Polling remains as a fallback; complete realtime/presence behavior still requires live acceptance. A local Worker smoke check confirmed `/health` is ready and unauthenticated `/rtdb` reads return 401. This code has not been deployed or enabled on GitHub Pages.
- One chat record has no usable timestamp and one messenger credential record is incomplete; both remain available in staging. The usable source timestamp was normalized to zero for indexing while its full original payload remains staged.
- The staging importer skips legacy `secretCode`, `secretCode2`, `messengerSecrets`, and `loginAttempts` roots, plus `calling/nativeLinkCodes` and `calling/nativeLinkCodesByUser` because those contain short-lived pairing credentials. The durable Messenger shared/admin secrets are staged separately; other service secrets remain to be inventoried and migrated when their Worker routes are ported.
- Private-channel ciphertext, read receipts, and valid reactions have normalized D1 rows, but their client integration and realtime behavior remain unverified. Legacy chat metadata, game records, ephemeral rate counters, and notification delivery still need feature-specific mapping or replacement. Firebase/Render remain authoritative.
- The compatibility API now has synthetic checks for Firebase ID-token signatures, channel isolation, root denial, and user profile privacy. Those checks do not establish login or feature parity.
- Messenger Worker login/session, Google OIDC/Calling auth, private-channel OTP/recovery/escrow routes, and D1 ciphertext storage are implemented locally and covered by focused tests. Browser adapters are wired behind flags that default to Firebase/Render. Server-side disconnect handling now has local authorization/execution tests; notification delivery, Render API replacement, and full realtime semantics remain unverified.

Next: finish Worker/RTDB authorization and presence semantics, validate private-channel/notification integrations with owner-configured secrets, then run end-to-end acceptance checks while keeping existing forms and account decisions unchanged. Keep GitHub Pages on Firebase until every check passes. Do not share account passwords, device codes, or API tokens in chat.

## Latest continuation status

- Added and syntax-checked Cloudflare Worker modules for Messenger auth, compatibility RTDB reads/writes, calling accounts/calls/signals, private-channel encrypted messages, notifications, and authenticated WebSocket rooms.
- Added migration `0007_private_channel_rooms.sql` for private-room credentials and call signaling.
- Fixed migration `0006_atomic_reaction_toggle.sql` to avoid duplicating the existing `updated_at` column.
- Applied migrations `0001` through `0007` successfully to the local D1 test database.
- The Worker deploy bundle and local `health` route pass dry-run/syntax smoke checks.
- After the 2026-12-13 UTC quota reset, remote migrations `0006` through `0010` and the staging refresh completed successfully. The four Google identity mappings were imported separately; the remote migration list and staging checksums were reverified.
- The Worker was deployed successfully as version `660f7d8f-90a3-4628-b75c-016da9f0058b` with `MIGRATION_API_ENABLED=false`. Remote health returns 200, while application API routes return 503 until migration parity is accepted.
- Remote health, GitHub Pages CORS preflight, and unauthenticated RTDB denial passed before the fail-closed gate; after the gate, route 503 and health 200 were reverified.
- The remote schema now includes `private_channel_rooms`, `calling_signals`, Google OIDC nonce/identity tables, and native pairing-code storage. `firebase_auth_identities` contains the four verified provider mappings; `calling_google_identities` is populated on first successful Cloudflare sign-in. Do not set the readiness flag or enable application routes until OAuth is configured and end-to-end account-linking tests pass.
- Do not deploy or switch the site yet. Firebase and Render remain authoritative until all acceptance checks pass. Do not share account passwords, device codes, or API tokens in chat.

## Latest continuation: notification authorization and runtime inventory

- Fixed Cloudflare `/summon-user` parity to enforce same-channel authorization for regular users, retain the admin override, rate-limit requests, and preserve legacy OneSignal device IDs alongside newly registered D1 devices. Malformed player IDs are ignored/rejected.
- The Worker accepts both `ONESIGNAL_*` and `ONE_SIGNAL_*` environment binding spellings and uses the existing OneSignal v1 notification request/Basic authorization contract. Focused mocked tests cover channel denial, admin override, device registration, and payload compatibility; no live OneSignal delivery has been performed.
- Current Wrangler secret-name listing confirms `MESSENGER_ADMIN_PASSWORD`, `MESSENGER_SHARED_PASSWORD`, `HATCHABLE_OTP_API_SECRET`, `PRIVATE_CHANNEL_TOKEN_SECRET`, `SUPABASE_SERVICE_ROLE_KEY`, `ONESIGNAL_APP_ID`, and `ONESIGNAL_REST_API_KEY`. Values were not inspected and must not be changed unless their parity with existing service values is established. In particular, preserve the current private-channel signing secret.
- The active Worker version checked during this continuation was `7b1869c5-882a-4cff-932c-fdfc8421a9a2`; the local application code remains undeployed, and `MIGRATION_API_ENABLED=false` and `GOOGLE_IDENTITY_MIGRATION_READY=false` remain in force. Firebase and Render remain authoritative.
- `/summon-user` now resolves the legacy Firebase-safe user key rather than querying a potentially duplicated display username, matching the existing Render lookup. Regression coverage includes duplicate display names across channels.
- Firebase Web config and Firebase Admin/service-account credentials do not belong in Cloudflare Worker settings. The Cloudflare environment checklist in `cloudflare/README.md` distinguishes the already configured variables/bindings, provider secrets, optional TURN settings, and legacy Render-only variables. FCM tokens must be re-registered with the chosen push provider rather than copied.
- Added the owner-provided Turnix endpoints to Wrangler as the public `TURN_SERVER_URL` variable. Calling accepts that name and the earlier `TURN_SERVER_URLS` spelling; `TURN_SHARED_SECRET` remains a Cloudflare secret and is not stored in Wrangler config. A focused test verifies TURN URL use and temporary HMAC credentials without exposing the secret.
- The owner confirmed the three Firebase Auth accounts without Google links have not started recovery/linking, and now explicitly accepts fresh Calling identities for them after migration. Their old Calling records must remain in D1, unlinked and undeleted. Keep `GOOGLE_IDENTITY_MIGRATION_READY=false` until the service is accepted; no email-based identity mapping is allowed.
- The owner confirmed the Cloudflare provider secrets/config values are set and checked. No secret values were read or recorded. The staging Worker now has all seven required secret names; the Hatchable read-only challenge and real TURN relay connectivity passed. Supabase escrow, real OTP delivery/verification, OneSignal delivery, and Google sign-in with a real test identity remain unverified.
- Added authenticated Durable Object WebSocket support for Messenger realtime invalidations and server-side `onDisconnect` registration, cancellation, and execution for activity, typing, and presence paths. Focused Worker/client tests pass. Polling fallback remains, and live reconnect/idle-disconnect semantics still need production acceptance before cutover.
- Added `GOOGLE_NEW_CALLING_ACCOUNTS_ENABLED=true` per owner approval. It only takes effect when the other rollout gates are deliberately opened; unmapped Google subjects then get fresh Calling UIDs while legacy data remains preserved but unlinked. Focused OIDC tests cover the disabled and enabled behaviors.
- Created isolated staging D1 `bhavishya-messenger-staging` in APAC and deployed `bhavishya-messenger-api-staging` with the staging API gate enabled. Migrations `0001` through `0010` are applied; staging contains no production records. All seven required secret names are configured in staging; values were not inspected.
- Live staging checks passed for Worker/D1 health, CORS, Google client configuration, unauthenticated RTDB denial, Messenger credential login, authorized chat create/read/delete, logout/session revocation, Durable Object WebSocket invalidation and `onDisconnect` persistence, a read-only Hatchable challenge, TURN credential issuance, and a real TURN relay candidate from headless Chrome. Synthetic D1 records/sessions were removed after tests. The production Worker remains at its existing version with its migration gate closed.
- The owner authorized Google, OTP/escrow, and OneSignal staging tests but requested no browser page. Real Google sign-in, OTP delivery/verification and escrow, and OneSignal push delivery still need a user-controlled test flow/target; those cannot be verified from CLI alone without a Google credential, OTP destination/code, or OneSignal subscription ID. No production user was contacted.

## Bulk import and provider inventory

- Cloudflare's D1 bulk SQL import endpoint is the right way to avoid thousands of network round trips. The Firebase export is JSON and needs conversion; the local SQL generator now creates a 5.5 MB staging file with 3,259 path records, splits six oversized objects into losslessly reconstructable child paths, and skips secret/pairing-code roots.
- The generated bulk file imported successfully into local D1: 3,259 unique staging paths and no malformed checksum fields. It is gitignored with the source export.
- A complete local SHA-256 comparison confirmed all 3,259 imported staged paths match their source JSON values.
- The bulk path is not a quota bypass: D1's official pricing counts rows written by remote operations and the import result tracks rows written. The free 100,000 rows-written/day cap still applies. Before the import, current-day analytics showed zero rows written; this staging import reported 3,937 rows written.
- The prior remote staging table held 2,593 paths. It now contains 3,259 paths matching the current snapshot exactly. Existing normalized tables already matched the expected import counts, so this run did not rewrite them.
- A separate Firebase Auth export (kept in the ignored imports directory) identified 7 Auth users: 4 Google provider links and 3 accounts with no linked provider data. No Firebase password hashes were present. The export is not committed or printed. The four UID-to-Google-subject mappings are imported to D1. The owner accepts fresh Calling identities for the other three after migration; existing D1 records remain unlinked and must not be deleted or guessed by email.
- Worker Google OIDC verification, nonce replay protection, mapped Calling sessions, Calling User ID sessions, and native plugin pairing routes are implemented and covered by focused local tests. The owner confirmed the Google Web OAuth client ID and GitHub Pages authorized origin; the public client ID is configured in `cloudflare/wrangler.jsonc`. The production Calling client remains on Firebase by default; its Cloudflare auth path is opt-in and not enabled.
- Private-channel setup/recovery now proxies the existing Hatchable OTP API, keeps the established Supabase AES-GCM key escrow contract, and stores encrypted messages in D1. The dedicated UI flag defaults to Render. The Cloudflare environment still needs the existing private-channel signing/OTP/Supabase secrets staged before end-to-end testing.
- Migrations `0009` and `0010` add OIDC nonce/Calling identity and native pairing-code storage. `GOOGLE_IDENTITY_MIGRATION_READY=false` and `MIGRATION_API_ENABLED=false` keep all application endpoints fail-closed. The OAuth client/origin are configured, but the deployed Worker and end-to-end sign-in still require verification.
- A fresh read-only Firebase audit was completed on 2026-12-12. Git-ignored `cloudflare/imports/` now contains the complete RTDB export, current deployed RTDB rules, Auth users/settings/default IdP config/authorized domains, app registrations/configs, Hosting site/domain metadata, Remote Config response, enabled Google Cloud API inventory, and project/RTDB instance metadata. The seven-user Auth export reports four Google-linked accounts; Google sign-in is enabled and there are five authorized domains. Sensitive Auth provider/hash settings are stored only in ignored files, not printed or committed.
- The live RTDB rules differ from checked-in `database.rules.json` at one path: the repository contains `.indexOn: ["createdAt"]` under `privateChannelMessages/$storageKey`, while the deployed rules do not. This audit did not change Firebase rules or repository rule content; preserve the separately exported live rules when building parity.
- The API inventory found no Cloud Storage buckets, Firestore database, Cloud Functions API, or App Check API enabled; Firebase Hosting has one site and no custom domains, and Remote Config has no template. RTDB is the only Firebase database found. This narrows the data export scope to the RTDB snapshot and Auth user/config exports.
- Added `cloudflare/.wrangler/` to `.gitignore` so local D1/Worker state cannot accidentally be committed. Firebase features and planned replacements remain inventoried in `cloudflare/README.md`. No Firebase rules, auth settings, or live data were changed.

## Reliable migration approach and ownership

The target is behavioral parity, not a one-click Firebase-to-Cloudflare import. Keep Firebase authoritative and all Cloudflare application routes fail-closed until data checks, auth flows, feature acceptance, and rollback are complete.

### Work I can implement and verify

- Keep the full source snapshot private, refresh bulk SQL from that snapshot, and compare every imported source checksum. Import raw records before transforming them; retain original IDs, payloads, timestamps, channel values, reactions, and read receipts. Do not silently discard orphaned or malformed records.
- Remote schema migrations `0001` through `0010`, the four verified Google identity mappings, and the checksum-verified 3,259-path staging refresh are complete. Keep incomplete credentials, orphan reactions, and the three unresolved Auth accounts from being mapped until they have an explicit recovery/linking resolution.
- Port Firebase authorization into Worker checks and reproduce RTDB listener, presence, typing, and call-signaling behavior using Worker APIs and Durable Objects. Firebase rules themselves are not executable in Cloudflare.
- Preserve the current Messenger username/password path using its RTDB password hashes where complete; keep password verification server-side and continue rejecting incomplete credential records rather than guessing.
- Google OIDC verification, nonce replay protection, mapped Calling sessions, and legacy Calling password-hash compatibility are implemented and locally tested. Retain the four existing Firebase UIDs. The OAuth client/origin are confirmed; production enablement still requires deployed end-to-end validation.
- Reuse OneSignal for notification delivery and validate device re-registration/delivery; the app ID and REST API secret name are configured, but the secret value and live delivery have not been verified.
- Run source-to-D1 reconciliation and end-to-end tests for login, history, ordering/timestamps, edits/deletes, reactions, read receipts, channels, private ciphertext, presence, calls, and notifications. Keep rollback available.

### Actions only the project owner/users can complete

- **Firebase Auth passwords:** Firebase does not reveal plaintext passwords. The current Auth export contains no password hashes or password-provider links. If any account needs a new password, its owner must complete a password reset/re-enrollment flow; never send passwords to me.
- **Three Auth accounts without Google links:** the owner accepts fresh Calling identities after migration instead of blocking cutover on recovery. Their old Calling records remain preserved but unlinked in D1. If owners later recover those accounts, a separate verified relinking/merge flow will be needed; never attach identities by matching email alone.
- **Google Cloud OAuth:** the owner confirmed the public web client ID and authorized GitHub Pages origin. Any consent-screen/domain verification needed by Google remains owner-managed.
- **New notification-provider credentials and permissions:** choose/confirm the provider and create its credentials in that provider's console. I can wire secrets into Cloudflare after the owner has approved the exact target and the route is tested.
- **Billing/quota:** decide whether to remain on the Free plan and wait for quota reset, or explicitly approve a paid-plan change if required. Bulk import improves throughput but does not bypass D1 write quotas.
- **Any additional Firebase products:** the audit found no Firestore database, Storage bucket, Cloud Functions, or App Check configuration. If Analytics/BigQuery or other Firebase-managed telemetry is required, the owner must identify it as in-scope and authorize a product-specific export; it is not part of the RTDB/Auth snapshot.

### Cutover gate

Do not switch GitHub Pages or the caller plugin while any source-to-target mismatch, unresolved credential ambiguity, missing external OAuth/notification configuration, or failed acceptance test remains. The approved fresh-Calling-identity path is not a legacy-account mapping; retain those old records unlinked. User-facing sign-in must continue through the existing Firebase/Render path until the replacement passes those checks. Plaintext Firebase Auth passwords and provider-specific FCM tokens are not transferable; use account recovery and client re-registration instead.
