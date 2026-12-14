# Cloudflare migration workspace

This directory contains the Cloudflare backend for Firebase-backed app data and API behavior.

**Production status (2026-12-13):** Cutover is complete. GitHub Pages defaults Messenger, Calling, and private-channel traffic to the enabled Worker; production D1 was reconciled to a fresh Firebase snapshot (3,261 source paths, 0 mismatches). Health, CORS, Google config, and unauthenticated 401 denial were verified, and main-branch CI passed. The Windows Calling plugin builds for `win-x64` and is available as a dated [public pre-release](https://github.com/Bhavishya369/Bhavishya/releases/tag/windows-calling-plugin-cloudflare-2026-12-13). This build has not yet been runtime-tested in a Windows desktop session. Firebase rules/data and Render remain intact for rollback; they have not been deleted. Historical notes below may describe pre-cutover defaults and gates.

## Resources and implementation

- `wrangler.jsonc`: Worker/D1/Durable Object binding. The `bhavishya-messenger` D1 database has been created in the owner's Cloudflare account and its ID is configured here.
- `wrangler.staging.jsonc`: isolated staging Worker and D1 configuration; staging remains separate from production data.
- `migrations/0001_initial_schema.sql`: initial normalized schema plus a staging table that preserves exported RTDB records before transformation.
- `src/index.js` and `src/rtdb-api.js`: health route plus a Firebase-ID-token/Worker-session-protected compatibility API. The production API gate is enabled; authorization remains enforced.
- `db-client.js`: browser-side compatibility adapter for Messenger value and child listeners. `login.html` uses it by default and supports authenticated Durable Object invalidations and server-side `onDisconnect` operations. Online-user views also refresh every 15 seconds to recover missed invalidations and re-evaluate presence heartbeats; other fallback reads run every 60 seconds only while the WebSocket is disconnected. Failed socket reconnects use exponential backoff up to 60 seconds.
- `scripts/export-rtdb-to-staging-sql.js`: legacy offline SQL generator. Large records can exceed D1's SQL literal limits; use the parameterized importer below instead.
- `scripts/import-rtdb-staging.js`: imports the local Firebase export into D1 using bound parameters and checks every staged source checksum. It requires `CLOUDFLARE_API_TOKEN` in the process environment.
- `scripts/import-rtdb-normalized.js`: maps validated user, chat, read receipt, matching reaction, encrypted private-channel, activity, and caller data into normalized D1 tables; `--plan-only` prints counts without connecting to Cloudflare.
- `scripts/stage-firebase-login-secrets.js`: copies the current Firebase shared/admin login secrets directly into an undeployed Worker version without printing or writing their values.

## Import the local Firebase export

The current full RTDB snapshot is `cloudflare/imports/firebase-rtdb-export.json`; `firebase-export-manifest.json` records the snapshot counts and SHA-256 checksums. Auth users, complete Auth/provider configuration, deployed RTDB rules, app configuration, project services, and domain inventory are also in that ignored directory. The Auth configuration files include private OAuth/hash settings: never commit or paste any file from `cloudflare/imports/`.

To rerun the idempotent staging import, authenticate Wrangler in your terminal, then set the token only in the current PowerShell process and remove it when finished. Do not paste tokens into chat or save them in files.

```powershell
$auth = (& npx wrangler@latest auth token --json | ConvertFrom-Json)
$env:CLOUDFLARE_API_TOKEN = $auth.token
node cloudflare/scripts/import-rtdb-staging.js
Remove-Item Env:CLOUDFLARE_API_TOKEN
$auth = $null
```

This staging step skips the legacy `secretCode`, `secretCode2`, `messengerSecrets`, and `loginAttempts` roots, plus temporary caller pairing-code roots. It preserves other records, including hashed Messenger credentials, without making them application-ready. The full source snapshot remains private locally and includes the excluded roots for secure handling.

### Faster bulk staging import

The existing export is JSON, not SQLite, so it must first be converted to SQL. The bulk exporter safely quotes values, checks each SQL statement against a conservative 90 KB target (D1's SQL statement limit is 100 KB), and splits oversized JSON objects into child paths that reconstruct to the same tree. It excludes the same sensitive and short-lived roots as the parameterized importer. The generated SQL contains private user data and stays inside the ignored `cloudflare/imports/` directory.

From the repository root:

```powershell
$bulkImport = "cloudflare/imports/firebase-rtdb-bulk-import-$((Get-Date).ToUniversalTime().ToString('yyyyMMddTHHmmssZ')).sql"
node cloudflare/scripts/export-rtdb-to-staging-sql.js cloudflare/imports/firebase-rtdb-export.json --out $bulkImport
npx wrangler d1 execute bhavishya-messenger --local --file $bulkImport --yes --config cloudflare/wrangler.jsonc
```

The initial remote staging refresh has been completed and checksum-verified. For a future refresh, check the current D1 daily write usage and target database first, then use a unique ignored output filename so the exporter does not overwrite an existing private SQL dump:

```powershell
$bulkImport = "cloudflare/imports/firebase-rtdb-bulk-import-$((Get-Date).ToUniversalTime().ToString('yyyyMMddTHHmmssZ')).sql"
node cloudflare/scripts/export-rtdb-to-staging-sql.js cloudflare/imports/firebase-rtdb-export.json --out $bulkImport
npx wrangler d1 execute bhavishya-messenger --remote --file $bulkImport --yes --config cloudflare/wrangler.jsonc
```

This uses Wrangler's D1 bulk-import upload path (SQL files up to 5 GiB) instead of thousands of REST query round trips. It improves import throughput, **but does not bypass D1's daily rows-written allowance**. A successful import only refreshes `migration_staging_records`; normalized app tables still need to be populated and verified separately. Firebase remains authoritative while this is done.

### Firebase Google identity mapping

The RTDB export does not include Firebase Authentication identities. A separate local Auth export found seven users, four with Google provider links. Migration `0008_firebase_identity_mapping.sql` is applied remotely; after OAuth verification is implemented, prepare the minimal mapping SQL:

```powershell
node cloudflare/scripts/export-firebase-auth-mapping.js --out cloudflare/imports/firebase-auth-mapping.sql
npx wrangler d1 execute bhavishya-messenger --remote --file cloudflare/imports/firebase-auth-mapping.sql --yes --config cloudflare/wrangler.jsonc
```

The generated file contains only Firebase UIDs and Google provider subjects; it omits emails and credential fields. The three users without linked Google provider data cannot be silently assigned a Google identity; they require an explicit account recovery/linking path before their users can sign in. Do not execute this import until the matching Worker OIDC/session behavior and account-linking tests are ready.

## Populate normalized tables

The normalized tables are applied and row-count verified. This includes 19,075 read receipts, 60 reactions whose message keys match, and one encrypted private-channel message. One unmatched reaction group and one incomplete login credential remain staged. To inspect mapping counts locally without contacting Cloudflare:

```powershell
node cloudflare/scripts/import-rtdb-normalized.js --plan-only
```

To repeat the idempotent normalized import, set `CLOUDFLARE_API_TOKEN` in the current PowerShell process as shown above and run:

```powershell
node cloudflare/scripts/import-rtdb-normalized.js
```

Records with incomplete or ambiguous relationships remain in the staging table. This does not deploy application routes or switch the GitHub Pages site.

## Cloudflare resources

From the repository root, the owner can authorize Wrangler using its browser/device OAuth flow:

```powershell
npx wrangler@latest whoami
```

The owner has authorized Wrangler. D1 database `bhavishya-messenger` is in APAC; remote migrations `0001` through `0010` are applied. On 2026-12-13, the staging table was refreshed to 3,259 paths, all matching the ignored Firebase snapshot's SHA-256 checksums; the bulk operation reported 3,937 rows written. Normalized table counts remain verified. Four verified Google-subject-to-Firebase-UID mappings are imported; three Auth accounts lack linked providers. The owner accepts fresh Calling identities for those accounts after migration, leaving their old Calling records in D1 but unlinked; no old records will be deleted. Worker Google OIDC and Calling session code is locally tested, but the client stays on Firebase by default and the Worker API gate remains closed. The live app must not point to this Worker until login/session, chat, caller, private-channel, realtime, and notification acceptance checks pass.

## Latest backend state

- Messenger session/auth and compatibility RTDB routes are implemented.
- Calling account/profile/device/call/signaling route handlers are implemented.
- Private-channel setup, challenge/access, encrypted message CRUD, and room key escrow route handlers are implemented against D1.
- OneSignal device/save/summon route handlers are implemented.
- MessengerRoom Durable Objects support authenticated channel WebSocket membership and typed realtime broadcasts.
- Private-channel Worker routes now preserve the existing Hatchable OTP and Supabase escrow contracts while storing encrypted messages in D1; focused local setup/access/recovery/message tests pass.
- Local and remote D1 migrations `0001` through `0010` are applied. Worker syntax, Messenger auth, Google OIDC, Calling password compatibility, native pairing, private-channel flows, and realtime-adapter behavior pass locally.
- The deployed Worker remains on version `7b1869c5-882a-4cff-932c-fdfc8421a9a2`; this workspace's latest auth/API code has not been deployed and application routes still fail closed. No paid plan or Firebase cutover was performed.
- `/health` remains available on the deployed Worker, but `MIGRATION_API_ENABLED=false` fail-closes all application routes until auth configuration and acceptance tests are complete.
- The Cloudflare Calling client path is opt-in (`window.BHAVISHYA_CALLING_AUTH_PROVIDER = 'cloudflare'`). The public Google OAuth client ID and GitHub Pages authorized origin are confirmed/configured, but the deployed Worker and end-to-end sign-in still require verification.
- `GOOGLE_IDENTITY_MIGRATION_READY=false`; `firebase_auth_identities` contains four imported provider mappings. The owner authorizes fresh Calling identities for the three unmapped Google accounts after cutover; their old Calling records remain unlinked in D1, and no identity is inferred by email.
- Messenger auth and database integration are wired behind `window.BHAVISHYA_MESSENGER_DATA_PROVIDER = 'cloudflare'`, but remain off by default. The adapter now uses authenticated Durable Object WebSockets for targeted invalidations and validated server-side `onDisconnect` set/update/remove/cancel actions; listeners still retain polling fallback. Full realtime/presence and listener parity need production acceptance before enabling the flag.
- The private-channel UI has an opt-in `window.BHAVISHYA_PRIVATE_CHANNEL_API_PROVIDER = 'cloudflare'` flag and remains on Render by default.
- The deployed Worker secret-name listing confirms `MESSENGER_ADMIN_PASSWORD`, `MESSENGER_SHARED_PASSWORD`, `HATCHABLE_OTP_API_SECRET`, `PRIVATE_CHANNEL_TOKEN_SECRET`, `SUPABASE_SERVICE_ROLE_KEY`, `ONESIGNAL_APP_ID`, and `ONESIGNAL_REST_API_KEY`. The owner confirms the required values are set/checked; values were not inspected or logged here. Live provider integration is still unverified. Preserve the existing `PRIVATE_CHANNEL_TOKEN_SECRET` value exactly; never paste secret values in chat.
- The Worker config contains the public Google OAuth client ID, Hatchable OTP URL, Supabase URL, and OneSignal app ID. The staging Worker has all required secret bindings. Production code remains undeployed and gated; live Google sign-in, real OTP/Supabase escrow, and OneSignal delivery acceptance remain outstanding.

Wrangler remains signed in for later migrations and deployments. Local code/schema work does not require further user setup.

## Cloudflare Monitor

The website's admin menu includes a Cloudflare Monitor. It checks the public Worker health endpoint and requests today's Worker and D1 analytics from Cloudflare's GraphQL API. The monitor endpoint requires a valid admin Messenger session; the Cloudflare API token is only used server-side and must never be placed in website code.

To enable live analytics, create a Cloudflare API token with **Account Analytics Read** permission and add it as a Worker secret in each environment:

```powershell
npx wrangler secret put CLOUDFLARE_ANALYTICS_TOKEN --config cloudflare/wrangler.jsonc
npx wrangler secret put CLOUDFLARE_ANALYTICS_TOKEN --config cloudflare/wrangler.staging.jsonc
```

The Worker account, D1 database, and script identifiers are configured as public Wrangler variables. The monitor reports D1 rows/queries read and written, Worker requests/errors/subrequests, Worker CPU p99, D1 query time, and response bytes for the current UTC day. Cloudflare GraphQL analytics are aggregated operational metrics, can lag, and are not the billing source of truth. The circular meters compare against published Workers Free daily allowances (100,000 Worker requests, 5 million D1 rows read, and 100,000 D1 rows written); the account's actual plan may have different limits. Additional published platform limits are linked from the monitor.

## Cloudflare configuration checklist

Do not copy the Firebase Web config (`apiKey`, `authDomain`, `databaseURL`, or `projectId`) or Firebase service-account credentials into Worker variables. The web config is only for the existing Firebase client path; service-account credentials are privileged migration tooling credentials and must remain private/off-Worker. Firebase rules, Auth settings, and FCM tokens are not Worker environment variables.

| Worker setting | Type | State / purpose |
| --- | --- | --- |
| `ALLOWED_ORIGINS` | Variable | Set to the GitHub Pages origin and exact local development origins. |
| `MIGRATION_API_ENABLED` | Variable | `false` until parity and acceptance gates pass. |
| `GOOGLE_IDENTITY_MIGRATION_READY` | Variable | `false` until owner account recovery/linking and sign-in acceptance pass. |
| `GOOGLE_NEW_CALLING_ACCOUNTS_ENABLED` | Variable | `true` per owner approval; takes effect only after `GOOGLE_IDENTITY_MIGRATION_READY=true` and the API gate is enabled. Unmapped users receive fresh Calling UIDs; legacy records remain in D1 but are not attached or deleted. |
| `GOOGLE_OAUTH_CLIENT_ID` | Public variable | Configured; it is not a client secret. |
| `HATCHABLE_OTP_URL`, `SUPABASE_URL` | Variables | Configured service endpoints. |
| `ONE_SIGNAL_APP_ID` | Public variable | Configured; this identifier is not a credential. The Worker can also read `ONESIGNAL_APP_ID`. |
| `DB`, `ROOMS` | Cloudflare bindings | D1 and Durable Object bindings, not copied Firebase values. |
| `MESSENGER_SHARED_PASSWORD`, `MESSENGER_ADMIN_PASSWORD` | Secrets | Existing app-level Messenger credentials staged from the Firebase data; do not confuse these with Firebase Admin/service-account credentials. |
| `HATCHABLE_OTP_API_SECRET`, `SUPABASE_SERVICE_ROLE_KEY`, `PRIVATE_CHANNEL_TOKEN_SECRET`, `ONESIGNAL_REST_API_KEY` | Secrets | Secret names are present in Worker settings. Secret values were not inspected; verify they match the existing provider values before relying on these integrations. Keep the private-channel signing secret unchanged. |
| `TURN_SERVER_URL`, `TURN_SHARED_SECRET` | Variable + secret | TURN URLs from the provider are configured in Wrangler; the shared secret belongs in Cloudflare's secret store and must not go in `vars`. The Calling handler also accepts the legacy `TURN_SERVER_URLS` variable name. Without both, Calling falls back to public STUN servers. |

`NOTIFICATION_ICON_URL`, Cloudinary credentials, and Firebase Admin settings are used by the legacy Render push server or migration scripts, not by the current Worker routes; do not add them to Cloudflare merely because they appear in the old server environment. The Firebase-based `/send-test` route is intentionally not ported as a Worker admin endpoint. Browser/device notification delivery must be re-registered and accepted through OneSignal rather than copying FCM registration tokens.

## Isolated staging acceptance

- Staging Worker: `https://bhavishya-messenger-api-staging.bhavishya-frontend.workers.dev`.
- Staging D1: `bhavishya-messenger-staging` (APAC), with migrations `0001` through `0010` applied. It contains no production Firebase data.
- The staging API gate is enabled for acceptance; the production Worker gate remains `false`. Never point the production site or caller plugin at staging as a cutover.
- A live staging test verified authenticated D1 reads, Durable Object WebSocket invalidations, queued disconnect authorization, persisted `onDisconnect` updates, and logout. Its synthetic session/record were removed afterward.
- Staging secrets are separate and do not inherit production secrets. All seven required secret bindings have been configured there; values were not inspected or logged. Preserve the production `PRIVATE_CHANNEL_TOKEN_SECRET` value if rotating/re-entering its staging counterpart.

```powershell
npx wrangler secret put MESSENGER_SHARED_PASSWORD --config cloudflare/wrangler.staging.jsonc
npx wrangler secret put MESSENGER_ADMIN_PASSWORD --config cloudflare/wrangler.staging.jsonc
npx wrangler secret put PRIVATE_CHANNEL_TOKEN_SECRET --config cloudflare/wrangler.staging.jsonc
npx wrangler secret put HATCHABLE_OTP_API_SECRET --config cloudflare/wrangler.staging.jsonc
npx wrangler secret put SUPABASE_SERVICE_ROLE_KEY --config cloudflare/wrangler.staging.jsonc
npx wrangler secret put ONESIGNAL_REST_API_KEY --config cloudflare/wrangler.staging.jsonc
npx wrangler secret put TURN_SHARED_SECRET --config cloudflare/wrangler.staging.jsonc
```

The optional live test script `npm run verify:staging-realtime` requires a temporary, synthetic session and RTDB presence record in staging plus `STAGING_API_BASE`, `STAGING_SESSION_TOKEN`, and `STAGING_TEST_USER_KEY`. Its fixture must be removed after the test. Live Google sign-in, OTP delivery/verification and escrow, and OneSignal push acceptance still need an owner-controlled interactive test flow and destination.

## Firebase feature inventory and Cloudflare equivalents

This inventory is confirmed from the repository and a read-only Firebase API audit on 2026-12-12. Full RTDB data, deployed RTDB rules, Auth users/settings/providers/domains, project/app registrations, Hosting metadata/domains, Remote Config, and enabled Google Cloud APIs are saved under the git-ignored `cloudflare/imports/` directory. The Auth configuration snapshots contain sensitive provider/hash settings and must never be committed or pasted into chat.

| Firebase feature in use | Cloudflare-side plan/status |
| --- | --- |
| Realtime Database: chat, profiles/settings, activity, status/typing, games, calling records, reactions/receipts, private ciphertext | D1 normalized tables plus `rtdb_records` compatibility layer; existing source export and normalized records are staged/imported. Use the bulk SQL flow above for efficient staging refresh. |
| Realtime Database rules | Rules cannot be copied as Cloudflare rules. Enforce equivalent path/channel/user/admin authorization in Worker routes. Keep the Firebase rules deployed and unchanged until Cloudflare parity is verified. |
| Firebase Authentication: Google sign-in in Calling and Firebase custom tokens for Messenger/Calling sessions | Auth export inventory: 7 Firebase Auth users, 4 Google provider links, 3 users without linked provider data, and no Firebase password hashes. Cloudflare has no Firebase Auth-compatible consumer identity service. Implement Google OAuth/OIDC verification and Worker sessions; keep app-specific password auth server-side. Google OAuth clients, consent, origins, and redirect URIs are configured in Google Cloud, not Cloudflare. Firebase UIDs need an explicit provider-subject/account mapping; Google passwords are never migrated. |
| Firebase Cloud Messaging / web push | Replace or retain with OneSignal/standards-based Web Push after actual browser and caller-plugin delivery tests. Do not remove FCM before parity. |
| Firebase Hosting / Functions | One Firebase Hosting site exists, with no custom domains. GitHub Pages hosts the production static app and Render hosts the current API. Cloud Functions is not enabled for this project. |
| Firebase Storage | The read-only project inventory found no Cloud Storage buckets. Application uploads use Cloudinary/Supabase; the client SDK's storage-bucket string does not correspond to a provisioned bucket. |
| Other Firebase services | Firestore and App Check are not enabled. The Remote Config API is enabled but has no template/configuration. Enabled API inventory and empty service snapshots are saved locally. |
| Firebase service-account access | Used by Render/Admin scripts for RTDB operations. Move only the integrations still required into Worker secrets or replace them; never put service-account keys in client code or the SQL dump. |
| Production domains / allowed origins | Firebase Auth has five authorized domains; the configured Google provider is enabled. Hosting has its default site and no custom domains. Exact Auth/Hosting domain settings are in the ignored exports. A custom API domain requires a Cloudflare-managed DNS zone; OAuth origins/redirect URIs remain a Google Cloud setting. |

The deployed RTDB rules were fetched independently from Firebase. They differ from repository `database.rules.json` only in the `privateChannelMessages/$storageKey/.indexOn` rule: the repository has `createdAt`, but the live rules do not. Neither copy was changed during this audit; use the live snapshot as the authority for parity work.

Important identity/data boundary: the RTDB JSON export is not a Firebase Authentication export. A separate Firebase Auth export is kept locally in the ignored imports directory for inventory/mapping; do not commit or share it. Google provider credentials cannot be bulk-imported as passwords. Importing RTDB data first is fine for staging, but public access must remain disabled and the Worker must authorize every request before any client cutover.
