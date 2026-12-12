# Calling feature setup

Calling uses the existing Firebase project (`secret-notes-6c2ca`), the existing Render push server, and the existing OneSignal app and worker. Supabase, Cloudinary, and EmailJS are unchanged.

## Firebase

1. In Firebase Console for `secret-notes-6c2ca`, open **Authentication → Sign-in method** and enable **Google**. The no-email User ID/password path uses Render to verify a scrypt password hash and issue a Firebase custom token; Firebase Email/Password sign-in is not used.
2. Add the production GitHub Pages domain and any custom domain to **Authentication → Settings → Authorized domains**. Add localhost only for local development.
3. Deploy the checked-in Realtime Database rules before publishing the calling UI:

   ```sh
   firebase deploy --only database --project secret-notes-6c2ca
   ```

   The rules grant the same access to the existing chat roots that the current application uses, while denying browser reads and writes under `/calling`. Calling records and WebRTC signaling are accessed only through authenticated Render endpoints. Check the Firebase Console rules after deployment.

## Render and TURN

The existing Render service needs its current Firebase Admin credentials and OneSignal App ID/REST key. The calling endpoints use those existing secrets. Set these additional environment variables:

- `CALLING_APP_URL=https://bhavishya369.github.io/Bhavishya/login.html` (use the actual deployed site URL if it differs)
- `TURN_SERVER_URL=turn:turn.example.net:3478?transport=udp,turn:turn.example.net:3478?transport=tcp,turns:turn.example.net:5349`
- `TURN_SHARED_SECRET=<same secret configured on your TURN server>`

Run a TURN service that supports coturn's time-limited shared-secret credentials (`use-auth-secret` and `static-auth-secret`). The Render API issues one-hour credentials and returns them only to a signed-in calling account. Permit the TURN service's UDP/TCP listening ports and relay port range through its firewall. Use a TLS TURN endpoint for networks that block UDP. Render's existing HTTP service is not itself a TURN relay.

Calls can still connect with STUN when TURN is unavailable, but restrictive NATs and firewalls may prevent those connections. Configure TURN for reliable production use.

Video calls request 720p (1280×720) at 30 fps on desktop and mobile, with ideal constraints so browsers can adapt to the camera, device load, and network conditions. Actual resolution and frame rate depend on device and connection capability; the browser may negotiate a lower quality to keep the call stable. Audio requests low-latency capture with echo cancellation and noise suppression. Signaling checks run frequently during calls to reduce setup delay; real call latency still depends on the network path and TURN availability.

## Release

1. Enable the Firebase providers and authorized domains above.
2. Deploy database rules before enabling the calling UI.
3. Add the Render environment variables, deploy the existing Render service, and verify `/health` reports `calling.available`, `calling.pushConfigured`, and `calling.turnConfigured` as `true`.
4. Publish `login.html`, `login.js` dependencies, `calling.js`, and `calling.css` together. Keep the existing OneSignal workers at their current paths; no second OneSignal app or worker is used.
5. Confirm the site is served over HTTPS. Microphone and camera access require a secure context. Each recipient must sign into Calling, grant browser notification permission, and have an active OneSignal web subscription for push delivery.
6. Build the dedicated companion with `.\android-app\gradlew.bat -p android-app :calling-alerts:assembleDebug` and publish `android-app/calling-alerts/build/outputs/apk/debug/calling-alerts-debug.apk` as `Bhavishya-Call-Alerts.apk` at the site root. The companion app requires notification permission; Android 14+ may also require the user to allow full-screen notifications. After opening the plugin, it runs a foreground listener with an ongoing notification and restarts it after boot or app updates; its OneSignal/FCM push receiver remains enabled as a fallback if Android stops the listener. Android force-stop and some manufacturer battery controls can still prevent automatic startup or push delivery. It rings using the Android system ringtone. To link it, sign in to Calling in the site, open **This device → Link call alert app**, then enter the one-time code in the companion app. An accepted call opens the site and continues in its web calling UI.
7. Build the Windows companion with the .NET 10 SDK using `dotnet publish .\windows-app\BhavishyaCallingPlugin\BhavishyaCallingPlugin.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -o .\windows-app\BhavishyaCallingPlugin\publish`. Run `BhavishyaCallingPlugin.exe` from that folder (keep its `Assets` folder alongside it) and link it with the one-time code from **This device → Link call alert app** in Calling settings. The app registers to start in the system tray at Windows sign-in and stays running when its window is closed. The **Enable call notifications** checkbox is on by default and can pause or resume PC alerts. Incoming calls appear in a native Windows alert; Accept and Decline open the site to continue the call action in the browser. The browser must already be signed in to Calling for a direct handoff. Copy `BhavishyaCallingPlugin-win-x64.zip` from the publish folder to the website root beside `login.html`; the desktop menu download fetches the root copy.

## Calling buttons

The Calling panel gives its buttons visible bordered boxes. Its controls are:

- **Sign-in/setup:** Close, Continue with Google, Continue with User ID, I already have a User ID, Create a User ID, Back to setup options, Sign in, and Back to User ID options.
- **Calling account:** Sign out; People, History, and This device tabs; Voice call and Video call buttons for each listed account.
- **This device:** Choose a built-in ringtone or upload a custom audio ringtone (up to 5 MB), Preview ringtone, remove the custom ringtone, link the native call alert app with a one-time code, and Restore defaults. Custom audio is stored only in this browser/device.
- **Active call:** If the recipient is already in another call, the caller sees **[recipient name] is on another call** and no new call is created. Outgoing calls show **Calling…** on the caller's screen until the recipient's Calling app/browser displays the incoming-call screen. At that point the recipient acknowledges the alert to the server and the caller's status changes to **Ringing…**. The caller also hears a locally generated two-tone ringback sound while the recipient is being alerted. It stops as soon as the call is accepted, declined, cancelled, missed, or ended. Incoming calls continue to use the recipient's configured ringtone. Incoming calls show centered green **Accept** and red **Decline** actions. After accepting, the browser attempts microphone access automatically; if that fails, use **Enable microphone** (and camera for video) to retry. Once connected, controls include Mute microphone, Mute/unmute remote audio, Choose audio output, video controls, and End call. The output menu can use browser-listed devices and the browser's device picker where supported. Phone earpiece/speaker shortcuts require the browser's Audio Session API; if it is unavailable, the menu explains the limitation rather than pretending to switch routes.
- **Chat header shortcuts:** Start a voice call and Start a video call.

After signing in or creating a Calling account once, Firebase keeps the account signed in. Opening Calling later defaults to **People** and refreshes the list of other accounts that have Calling registered on a device. If no other accounts have registered yet, the empty-state message is expected.

## Settings button inventory

- **Settings:** Configure (Manage Devices), Upload (Profile Picture), Change (Secure Password), Trigger All Online Users and Stop All (admin-only), Trigger or Stop for each online user (admin-only), and Close.
- **Device settings opened from Configure:** Close. Per-device notification choices are toggles, not buttons.
- **Better UI Settings:** Use Settings (import another user's settings), Restore defaults, and Close.
- **Better UI menu shortcut:** The gear button opens Better UI Settings.

Notification and loading-screen switches, Better UI sliders/toggles/radio options, and chat-background choices are controls rather than buttons.

Google sign-in uses the account's Firebase Auth UID. The no-email path uses a unique User ID and a password of at least 12 characters; the Render backend stores only a salted scrypt hash in the rules-protected calling database. There is no email-based password reset for these accounts, so users must keep their password safe. Calling preferences are stored per browser/device in local storage and synced to that device's calling subscription record.

Incoming OneSignal notifications open the site to the incoming-call screen. Delivery after a browser is closed depends on browser and operating system push support, the user's notification permission, and the device's push subscription. A push notification may arrive while the site is closed, but the website cannot play a custom ringtone or vibrate while fully closed. The Android and Windows Calling Plugin companions can alert outside the browser after they are paired; accepting opens the website to continue the call. The Windows companion must remain running in the system tray. Closed-browser push delivery is not guaranteed on every platform.

On phones, the companion only hands the call to the browser; it does not capture call audio. If the browser already has microphone (and, for video, camera) permission, the call starts media automatically after acceptance. Otherwise, tap **Enable microphone** (or **Enable microphone and camera** for video) on the call screen to trigger the browser permission prompt. The site requests a `play-and-record` audio session for calls when supported, which can route call audio to the earpiece; the output menu offers the speaker route and connected devices only when the browser exposes those capabilities. Some mobile browsers do not expose earpiece/speaker switching or output-device selection, in which case use the phone's system audio controls. If microphone access remains blocked or no prompt appears, allow the microphone for the site in browser Site settings and for the browser app in Android Settings > Apps > your browser > Permissions > Microphone.

## Local browser call smoke test

Run `npm run test:calling` to open two isolated Chrome instances and exercise audio and video calls with fake media devices against a local mock signaling API. It also verifies audio-output controls, a denied microphone request does not automatically decline an accepted call, and checks mobile call-screen overlap at 390×844 and 320×480. Use `npm run test:calling -- --headed` to see both browser windows. This does not contact Firebase, Render, OneSignal, or production accounts; set `CHROME_PATH` if Chrome is installed in a nonstandard location.
