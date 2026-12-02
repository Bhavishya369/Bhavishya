Secret Messenger — Push Sender (Render)

This small Node.js service listens to your Firebase Realtime Database `chat` node and sends FCM push notifications to saved device tokens. Deploy on Render or any Node host so notifications continue when your PC is off.

Files:
- `index.js` — main server
- `package.json` — dependencies

Required environment variables (set these in Render -> Environment):
- `FIREBASE_SERVICE_ACCOUNT_BASE64` — base64-encoded contents of your Firebase service account JSON file.
- `FIREBASE_DATABASE_URL` — e.g. `https://your-project-default-rtdb.firebaseio.com`
- `ADMIN_API_KEY` — (optional) secret to protect `/send-test` endpoint.
- `NOTIFICATION_ICON_URL` — (optional) URL to notification icon image.
- `CHAT_DB_PATH` — (optional) DB path to chat messages (default `/chat`).
- `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, and `CLOUDINARY_API_SECRET` — enable permanent Cloudinary asset cleanup when its chat message is deleted.
- `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` — used for permanent `chat-files` cleanup and encrypted private-channel key recovery.
- `PRIVATE_CHANNEL_TOKEN_SECRET` — random server-only secret (at least 32 characters) used to sign private-room access tokens and protect OTP hashes.
- `HATCHABLE_OTP_URL` — deployed Hatchable OTP service URL (for example, `https://messenger-otp.hatchable.site`).
- `HATCHABLE_OTP_API_SECRET` — the same random secret entered in the Hatchable project's Setup page.

The chat client uses resumable Supabase uploads for raw files larger than 6 MB and chunked Cloudinary uploads for files larger than 20 MB. Actual maximum file size depends on the configured Supabase bucket/project limits, the Cloudinary plan and upload preset, and available browser memory/network. Set the Supabase bucket's file-size limit and Cloudinary upload preset to the sizes your account supports.

Private channels (`p-000` through `p-999`) use a separate backend API and are not written to the public Firebase `chat` node. Their encrypted messages are written to Firebase Realtime Database by Firebase Admin, under an opaque HMAC-derived room key; message text and channel IDs are not stored in those records. Hatchable stores private-room credentials and OTP state, and sends verification emails. Supabase stores the private-channel room key only as AES-256-GCM ciphertext; the Render push server derives the wrapping key from `PRIVATE_CHANNEL_TOKEN_SECRET` and releases the room key only after an email OTP is verified. This enables password reset without losing message history, but grants the server-managed recovery path access to the room key.

Before setting up channels, run `supabase-private-channel-key-escrow.sql` in the Supabase SQL Editor. Keep `SUPABASE_SERVICE_ROLE_KEY` private and server-side, and do not rotate `PRIVATE_CHANNEL_TOKEN_SECRET` after recovery keys have been saved. Existing private channels are migrated to Supabase the next time they are successfully opened with their current password. A channel whose password is already forgotten and whose key has not yet been migrated cannot recover its old history without the former recovery key.

The existing Firebase rules allow public database reads and writes. Private message text remains encrypted, and the room key is not exposed to Firebase, but a direct database reader can see opaque room records, message counts, timestamps, and ciphertext. Do not treat the current public rules as access control; changing the root rules would affect the existing app's other data paths.

To enable Hatchable OTP verification:

1. Deploy the Hatchable project `messenger-otp` and make it public in the project's Settings so the server can reach its API route.
2. In Hatchable Setup, set `MESSENGER_OTP_API_SECRET` to a cryptographically random value of at least 32 characters.
3. Set `HATCHABLE_OTP_URL` and the matching `HATCHABLE_OTP_API_SECRET` in the push server's environment. Keep the secret out of the frontend.
4. Set `ALLOWED_ORIGINS` to the deployed website origin(s), then deploy the updated push server. `/health` reports whether private channels are configured.
5. Hatchable's free plan only sends email to approved addresses. To send OTPs to any messenger user, the Hatchable project needs Pro and a verified sending domain.

Users enter `p-XXX` in the existing Robo ID field or channel switcher. First-time setup requires email OTP verification and matching room-password entries. Password reset requires email OTP verification and then re-wraps the existing room key under the new password. The room password is never sent to the server. Existing username/password login behavior is unchanged.

The private-room page currently supports encrypted text messages only. Media uploads, reactions, and the existing numeric-channel admin tools are intentionally not enabled there because their current storage/listener paths are not private.

Run the private-channel backend tests from this directory with `npm test`.

Storage cleanup listens for deleted Firebase chat records. The push server must be online when a record is deleted, and the matching provider credentials above must be configured. Without them, the chat record can be removed while the stored asset remains.

For local development, you can also use `FIREBASE_SERVICE_ACCOUNT_PATH` instead of `FIREBASE_SERVICE_ACCOUNT_BASE64` to point at a local JSON file.

How to create `FIREBASE_SERVICE_ACCOUNT_BASE64` on Windows PowerShell:

```powershell
$bytes = [System.IO.File]::ReadAllBytes('C:\path\to\service-account.json')
[Convert]::ToBase64String($bytes) | Out-File -Encoding ASCII base64.txt
# open base64.txt and copy the contents into Render env var value
```

Render deploy (recommended for closed-site notifications)

1. Create a GitHub repo containing the `push-server` folder.
2. In Render, choose New -> Web Service and connect that repo.
3. Build command: `cd push-server && npm install`
4. Start command: `cd push-server && npm start`
5. Add the environment variables listed above.
6. Visit `/health` after deploy to confirm the server is up.

On macOS / Linux:

```bash
base64 -w0 /path/to/service-account.json > base64.txt
# copy base64.txt contents
```

Local testing

1. Install dependencies:

```bash
cd push-server
npm install
```

2. Create a `.env` file from `.env.example` and set your values, or set environment variables directly.

Example using a local service account path on macOS/Linux:

```bash
export FIREBASE_SERVICE_ACCOUNT_PATH="/path/to/service-account.json"
export FIREBASE_DATABASE_URL="https://your-project-default-rtdb.firebaseio.com"
export NOTIFICATION_ICON_URL="https://your-site/bhavishya.jpg"
node index.js
```

Example using base64 values on macOS/Linux:

```bash
export FIREBASE_SERVICE_ACCOUNT_BASE64=$(base64 -w0 /path/to/service-account.json)
export FIREBASE_DATABASE_URL="https://your-project-default-rtdb.firebaseio.com"
export NOTIFICATION_ICON_URL="https://your-site/bhavishya.jpg"
node index.js
```

On Windows PowerShell using a local service account path:

```powershell
$env:FIREBASE_SERVICE_ACCOUNT_PATH = 'C:\path\to\service-account.json'
$env:FIREBASE_DATABASE_URL = 'https://your-project-default-rtdb.firebaseio.com'
node index.js
```

Set every existing user's saved theme to light

The migration updates only `users/{userKey}/settings/theme` and that settings
record's `lastUpdated` timestamp, preserving other settings. It includes users
without a settings record. Run it from `push-server` with the Firebase Admin
credentials and database URL configured as above:

```powershell
npm run set-all-user-themes-light
npm run set-all-user-themes-light -- --apply
```

The first command is read-only and reports how many records would change. Review
that result before running the second command to apply the updates. The script
processes existing users in batches; it does not change users created afterward.

On Windows PowerShell using base64:

```powershell
$env:FIREBASE_SERVICE_ACCOUNT_BASE64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes('C:\path\to\service-account.json'))
$env:FIREBASE_DATABASE_URL = 'https://your-project-default-rtdb.firebaseio.com'
node index.js
```

Test sending to a token (protected by `ADMIN_API_KEY` if set):

```bash
curl -X POST http://localhost:3000/send-test \
  -H "Content-Type: application/json" \
  -H "x-api-key: YOUR_ADMIN_API_KEY" \
  -d '{"token":"DEVICE_FCM_TOKEN","title":"Hi","body":"Hello from server"}'
```

Deploy to Render

1. Push this `push-server` folder to a Git repo (public or private).
2. In Render, create a new Web Service and connect the repo.
   - Build Command: `cd push-server && npm install`
   - Start Command: `cd push-server && npm start`
3. Add environment variables in Render as listed above.
4. Deploy and check logs.
5. Add the Cloudinary and Supabase storage cleanup environment variables if you want deleted chat attachments to release provider storage.

Notes

- Do NOT commit your service account JSON to the repo. Use Render env vars.
- The service uses `admin.messaging().send()` and will attempt to remove invalid tokens from the `users/*/fcmToken` location.
- For production, consider filtering tokens by channel and respecting user notification preferences.
