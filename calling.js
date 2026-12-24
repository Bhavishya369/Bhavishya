(() => {
  'use strict';
  const API = String(window.CALLING_API_URL || window.PUSH_SERVER_URL || '').replace(/\/+$/, '');
  const CLOUDFLARE_API = String(window.BHAVISHYA_CLOUDFLARE_API_URL || 'https://bhavishya-messenger-api.bhavishya-frontend.workers.dev').replace(/\/+$/, '');
  const USE_CLOUDFLARE_AUTH = window.BHAVISHYA_CALLING_AUTH_PROVIDER === 'cloudflare';
  const PREF_KEY = 'bhavishya_calling_preferences_v1';
  const DEVICE_KEY = 'bhavishya_calling_device_id';
  const WORKER_SESSION_KEY = 'bhavishya_calling_worker_session_v1';
  const RINGTONE_DB = 'bhavishya_calling_ringtones_v1';
  const CUSTOM_RINGTONE_KEY = 'custom';
  const MAX_RINGTONE_SIZE = 5 * 1024 * 1024;
  const defaults = { notifications: true, ringtone: true, vibration: true, tone: 'classic', callProfileMode: 'account', customCallName: '', customCallPhoto: '' };
  const initialCallParams = new URLSearchParams(location.search);
  let requestedCallAction = initialCallParams.has('incomingCall') && initialCallParams.get('acceptCall') === '1' ? 'accept'
    : initialCallParams.has('incomingCall') && initialCallParams.get('rejectCall') === '1' ? 'reject'
      : null;
  let prefs = readPrefs();
  let auth = null;
  let workerSessionToken = '';
  let profile = null;
  let activeCall = null;
  let selectedCallType = 'audio';
  let pollTimer = 0;
  let callPollInFlight = false;
  let signalTimer = 0;
  let ringtoneTimer = 0;
  let ringbackContext = null;
  let ringbackTimer = 0;
  let ringbackOscillators = [];
  let ringbackActive = false;
  let vibrationTimer = 0;
  let userHasInteracted = navigator.userActivation?.hasBeenActive === true;
  let callStartedAt = 0;
  let mediaAccessMessage = '';
  let peer = null;
  let peerInitializationPromise = null;
  let mediaAutoStartCallId = '';
  let mediaAutoStartPending = false;
  let endingCallId = '';
  let localStream = null;
  // Track facing direction ourselves because Android Chrome may omit facingMode from getSettings().
  let currentCameraFacing = 'user';
  let remoteStream = null;
  let audioSessionRouteModes = new Set();
  let peerRestarted = false;
  let lastSignalIds = new Set();
  let pendingCandidates = [];
  let signalAfter = 0;
  let signalPollInFlight = false;
  let ringtoneContext = null;
  let ringtoneOscillators = [];
  let customRingtoneAudio = null;
  let customRingtoneUrl = '';
  let ringtoneActive = false;
  let ringtoneGeneration = 0;
  let incomingIds = new Set();
  let pageVisible = !document.hidden;

  function readPrefs() {
    try { return { ...defaults, ...JSON.parse(localStorage.getItem(PREF_KEY) || '{}') }; }
    catch (_) { return { ...defaults }; }
  }
  function deviceId() {
    let value = localStorage.getItem(DEVICE_KEY);
    if (!value) { value = crypto.randomUUID(); localStorage.setItem(DEVICE_KEY, value); }
    return value;
  }
  function currentPlayerId() {
    return window.OneSignal?.User?.PushSubscription?.id || '';
  }
  function notify(message, error = false) {
    const el = document.getElementById('callingStatus');
    if (!el) { window.showNotification?.(message, error); return; }
    el.textContent = message;
    el.classList.toggle('calling-error', error);
  }
  function escapeHtml(value) {
    return String(value || '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  }
  function ensureUi() {
    if (document.getElementById('callingBackdrop')) return;
    const backdrop = document.createElement('div');
    backdrop.id = 'callingBackdrop';
    backdrop.className = 'calling-backdrop';
    backdrop.hidden = true;
    backdrop.innerHTML = `
      <section class="calling-panel" role="dialog" aria-modal="true" aria-labelledby="callingTitle">
        <div class="calling-head"><div><h2 id="callingTitle">Calling</h2><p id="callingSubtitle" class="calling-muted">Sign in to find people you can call.</p></div><button class="calling-close" id="callingClose" aria-label="Close">×</button></div>
        <div id="callingStatus" class="calling-status" role="status" aria-live="polite"></div>
        <div id="callingAuth" class="calling-section">
          <div id="callingMethodChoice" class="calling-login">
            <p class="calling-choice-note">Choose one way to set up Calling. You only need one option.</p>
            <div class="calling-choice-card">
              <div><strong>Google sign-in</strong><p class="calling-muted">Use your Google account to create your calling identity.</p></div>
              <button class="calling-google" id="callingGoogle"><span aria-hidden="true">G</span> Continue with Google</button>
            </div>
            <div class="calling-divider"><span>OR</span></div>
            <div class="calling-choice-card">
              <div><strong>Without email</strong><p class="calling-muted">Create a unique User ID and secure password. No email address is needed.</p></div>
              <button class="calling-primary" id="callingChooseUsername" type="button">Continue with User ID</button>
            </div>
          </div>
          <div id="callingUsernameOptions" class="calling-login" hidden>
            <h3>User ID calling account</h3>
            <p class="calling-muted">Choose whether you already have a User ID or need to create one.</p>
            <button class="calling-primary" id="callingUsernameSignIn" type="button">I already have a User ID</button>
            <button class="calling-secondary" id="callingUsernameCreate" type="button">Create a User ID</button>
            <button class="calling-reset" id="callingUsernameOptionsBack" type="button">Back to setup options</button>
          </div>
          <form id="callingUsernameForm" class="calling-login" hidden>
            <div class="calling-field"><label for="callingUserId">User ID</label><input id="callingUserId" type="text" maxlength="24" minlength="3" autocomplete="username" placeholder="3–24 letters, numbers, _ or -" aria-label="Calling User ID" required></div>
            <div class="calling-field"><label for="callingPassword">Password</label><input id="callingPassword" type="password" minlength="12" maxlength="128" autocomplete="current-password" placeholder="12 or more characters" aria-label="Calling password" required></div>
            <p id="callingPasswordHint" class="calling-muted">Use a long, unique password. Don’t reuse your messenger password.</p>
            <button class="calling-primary" id="callingUsernameSubmit" type="submit">Sign in</button>
            <button class="calling-reset" id="callingAuthBack" type="button">Back to User ID options</button>
          </form>
        </div>
        <div id="callingMain" class="calling-section" hidden>
          <div class="calling-identity"><img id="callingProfileImage" alt=""><div><strong id="callingProfileName"></strong><div class="calling-muted">Calling account connected</div></div><button id="callingSignOut" class="calling-reset">Sign out</button></div>
          <div class="calling-tabs"><button class="calling-secondary" data-call-tab="people">People</button><button class="calling-secondary" data-call-tab="history">History</button><button class="calling-secondary" data-call-tab="settings">This device</button></div>
          <section id="callingPeople" class="calling-section"><h3>People on Bhavishya Calling</h3><div id="callingUsers" class="calling-users"><div class="calling-empty">Loading calling accounts…</div></div></section>
          <section id="callingHistory" class="calling-section" hidden><h3>Recent calls</h3><div id="callingHistoryList" class="calling-history"></div></section>
          <section id="callingSettings" class="calling-section" hidden><h3>Calling profile & notifications</h3><div class="calling-settings">\n            <div class="calling-profile-preferences"><h4>Profile shown to people you call</h4><div class="calling-setting"><label for="callProfileMode">Calling profile</label><select id="callProfileMode"><option value="account">Use current user profile</option><option value="custom">Use custom profile</option></select></div><div id="callCustomProfileFields" hidden><div class="calling-setting"><label for="callCustomProfileName">Display name</label><input id="callCustomProfileName" type="text" maxlength="100" placeholder="Name shown during calls"></div><div class="calling-setting"><label for="callCustomProfilePhoto">Profile photo URL (HTTPS)</label><input id="callCustomProfilePhoto" type="url" maxlength="1000" inputmode="url" placeholder="https://…"></div><p class="calling-muted">Your custom profile is shown on outgoing calls and incoming-call notifications. Leave the photo URL empty to use no photo.</p><button class="calling-secondary" id="callProfileSave" type="button">Save calling profile</button></div></div>
            <div class="calling-setting"><label for="callNotifyToggle">Incoming call notifications on this device</label><input type="checkbox" id="callNotifyToggle"></div>
            <div class="calling-setting"><label for="callRingtoneToggle">Play ringtone in browser</label><input type="checkbox" id="callRingtoneToggle"></div>
            <div class="calling-setting"><label for="callVibrationToggle">Vibrate where supported</label><input type="checkbox" id="callVibrationToggle"></div>
            <div class="calling-setting"><label for="callToneSelect">Ringtone</label><select id="callToneSelect"><option value="classic">Orbit (original)</option><option value="soft">Soft pulse</option><option value="chime">Three note chime</option><option value="custom">Custom ringtone</option></select></div>
            <div class="calling-setting"><label for="callCustomRingtoneFile">Upload custom ringtone (audio, up to 5 MB)</label><input id="callCustomRingtoneFile" type="file" accept="audio/*"></div>
            <p id="callCustomRingtoneName" class="calling-muted">No custom ringtone uploaded.</p>
            <button class="calling-secondary" id="callCustomRingtoneRemove" type="button">Remove custom ringtone</button>
            <div class="calling-email-row"><button class="calling-secondary" id="callTonePreview">Preview ringtone</button><button class="calling-secondary" id="callSettingsReset">Restore defaults</button></div>
            <div class="calling-native-pair">
              <button class="calling-secondary" id="callNativePair">Link calling plugin</button>
              <p class="calling-muted">In the Bhavishya Calling Plugin, enter this one-time code to receive call notifications outside the browser.</p>
              <code id="callNativePairCode" hidden></code>
            </div>
            <p class="calling-muted">These ringtone settings apply to calls in this browser only. The Android plugin uses your phone's default ringtone, and the Windows plugin uses the Windows system alert sound. Custom ringtones play only while this page is open.</p>
          </div></section>
        </div>
      </section>`;
    const screen = document.createElement('div');
    screen.id = 'callingScreen'; screen.className = 'calling-call-screen'; screen.hidden = true;
    screen.innerHTML = `<video class="remote" id="callRemoteVideo" autoplay playsinline></video><video class="local" id="callLocalVideo" autoplay playsinline muted></video><audio id="callRemoteAudio" autoplay></audio><div class="call-copy"><img class="call-avatar" id="callAvatar" alt=""><h2 id="callName"></h2><p id="callStatusText">Connecting…</p><button id="callEnableMedia" hidden>Enable microphone</button><button id="callEnableAudio" hidden>Enable call audio</button></div><div class="call-controls"><button id="callMic" title="Mute microphone" aria-label="Mute microphone" hidden><i class="fas fa-microphone"></i></button><button id="callSpeaker" title="Mute speaker" aria-label="Mute speaker" aria-pressed="false" hidden><i class="fas fa-volume-up"></i></button><button id="callCamera" title="Turn camera off" aria-label="Turn camera off" hidden><i class="fas fa-video"></i></button><button id="callSwitchCamera" title="Switch camera" aria-label="Switch camera" hidden><i class="fas fa-camera-rotate"></i></button><button class="accept" id="callAccept" title="Accept call" aria-label="Accept call" hidden><i class="fas fa-phone"></i></button><button class="decline" id="callDecline" title="Decline call" aria-label="Decline call" hidden><i class="fas fa-phone-slash"></i></button><button class="end" id="callEnd" title="End call" aria-label="End call" hidden><i class="fas fa-phone-slash"></i></button></div>`;
    const outputButton = document.createElement('button');
    outputButton.id = 'callOutput';
    outputButton.title = 'Choose audio output';
    outputButton.setAttribute('aria-label', 'Choose audio output');
    outputButton.hidden = true;
    outputButton.innerHTML = '<i class="fas fa-headphones"></i>';
    screen.querySelector('.call-controls').insertBefore(outputButton, screen.querySelector('#callCamera'));

    const outputMenu = document.createElement('div');
    outputMenu.id = 'callAudioOutputMenu';
    outputMenu.className = 'call-audio-output-menu';
    outputMenu.hidden = true;
    outputMenu.innerHTML = `<section class="call-audio-output-panel" role="dialog" aria-modal="true" aria-labelledby="callAudioOutputTitle"><div class="call-audio-output-header"><h3 id="callAudioOutputTitle">Audio output</h3><button type="button" id="callAudioOutputClose" aria-label="Close audio output menu">×</button></div><p id="callAudioOutputStatus" class="call-audio-output-status" aria-live="polite"></p><div class="call-audio-output-routes"><button type="button" id="callAudioRouteEarpiece" hidden>Phone earpiece</button><button type="button" id="callAudioRouteSpeaker" hidden>Speaker</button></div><div id="callAudioOutputDevices" class="call-audio-output-devices"></div><button type="button" id="callChooseAudioOutput" hidden>Choose another device…</button><button type="button" id="callAudioOutputDefault">Use system default</button></section>`;
    screen.append(outputMenu);
    document.body.append(backdrop, screen);
    bindUi(backdrop);
  }

  function bindUi(backdrop) {
    const $ = id => document.getElementById(id);
    $('callingClose').onclick = closeHub;
    backdrop.addEventListener('click', event => { if (event.target === backdrop) closeHub(); });
    $('callingGoogle').onclick = async () => {
      if (USE_CLOUDFLARE_AUTH) {
        try { await signInWithGoogleOnCloudflare(); }
        catch (error) { notify(error.message || 'Google sign-in failed. Please try again.', true); }
        return;
      }
      const provider = new firebase.auth.GoogleAuthProvider();
      try {
        await auth.signInWithPopup(provider);
      } catch (error) {
        if (error.code === 'auth/popup-blocked' || error.code === 'auth/operation-not-supported-in-this-environment') {
          try { await auth.signInWithRedirect(provider); return; } catch (redirectError) { notify(authError(redirectError), true); return; }
        }
        notify(authError(error), true);
      }
    };
    $('callingChooseUsername').onclick = showUsernameOptions;
    $('callingUsernameSignIn').onclick = () => showUsernameForm(false);
    $('callingUsernameCreate').onclick = () => showUsernameForm(true);
    $('callingUsernameOptionsBack').onclick = showMethodChoice;
    $('callingAuthBack').onclick = showUsernameOptions;
    $('callingUsernameForm').onsubmit = async event => {
      event.preventDefault();
      const userId = $('callingUserId').value.trim();
      const password = $('callingPassword').value;
      if (!/^[a-zA-Z0-9][a-zA-Z0-9_-]{2,23}$/.test(userId)) return notify('User ID must be 3–24 characters and use letters, numbers, underscore, or hyphen.', true);
      const mode = $('callingUsernameForm').dataset.mode;
      if (mode === 'create' && password.length < 12) return notify('Choose a password with at least 12 characters.', true);
      try {
        const authApi = USE_CLOUDFLARE_AUTH ? CLOUDFLARE_API : API;
        const result = await fetch(`${authApi}/calling/auth/username/${mode}`, {
          method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ userId, password })
        });
        const data = await result.json().catch(() => ({}));
        if (!result.ok) {
          if (result.status === 404 && !USE_CLOUDFLARE_AUTH) throw new Error('The Render calling service needs the latest update. Deploy the current push-server code, then try again.');
          if (result.status === 503 && !USE_CLOUDFLARE_AUTH) throw new Error(data.error || 'The Render calling service is not configured yet. Check its Firebase Admin settings.');
          throw new Error(data.error || `Calling sign-in failed (HTTP ${result.status}).`);
        }
        if (USE_CLOUDFLARE_AUTH) await auth.signInWithWorkerSession(data.token);
        else await auth.signInWithCustomToken(data.token);
      } catch (error) {
        const message = error instanceof TypeError
          ? (USE_CLOUDFLARE_AUTH ? 'Cannot reach the Cloudflare Calling service.' : 'Cannot reach the Render calling service. Check that secret-messenger-push is deployed and running.')
          : authError(error);
        notify(message, true);
      }
    };
    $('callingSignOut').onclick = async () => {
      if (activeCall) await endCall();
      await api('/calling/profile/device', { method: 'DELETE', body: { deviceId: deviceId() } }).catch(error => console.warn('Calling device unregister failed:', error.message));
      try { await auth.signOut(); }
      catch (error) { notify(error.message || 'Calling sign-out could not be completed.', true); }
    };
    document.querySelectorAll('[data-call-tab]').forEach(button => button.onclick = () => showTab(button.dataset.callTab));
    $('callProfileMode').onchange = event => {
      prefs.callProfileMode = event.target.value === 'custom' ? 'custom' : 'account';
      $('callCustomProfileFields').hidden = prefs.callProfileMode !== 'custom';
      persistPrefs();
      syncProfile();
    };
    $('callProfileSave').onclick = async () => {
      prefs.customCallName = $('callCustomProfileName').value.trim().slice(0, 100);
      prefs.customCallPhoto = $('callCustomProfilePhoto').value.trim().slice(0, 1000);
      if (!prefs.customCallName) return notify('Enter a display name for your custom calling profile.', true);
      if (prefs.customCallPhoto && !/^https:\/\//i.test(prefs.customCallPhoto)) return notify('Profile photo URL must start with https://.', true);
      persistPrefs();
      try { await syncProfile(); notify('Calling profile saved.'); }
      catch (error) { notify(error.message || 'Could not save calling profile.', true); }
    };
    $('callNotifyToggle').onchange = async event => {
      if (event.target.checked && 'Notification' in window && Notification.permission === 'default') {
        const permission = await Notification.requestPermission();
        if (permission !== 'granted') {
          event.target.checked = false;
          notify(permission === 'denied' ? 'Notifications are blocked in browser settings. Allow them there, then enable this option.' : 'Notification permission was not granted.', true);
          return;
        }
      } else if (event.target.checked && 'Notification' in window && Notification.permission === 'denied') {
        event.target.checked = false;
        notify('Notifications are blocked in browser settings. Allow them there, then enable this option.', true);
        return;
      }
      if (event.target.checked) {
        try {
          const oneSignal = await window.setupOneSignal?.();
          if (oneSignal?.Notifications?.requestPermission && oneSignal?.User?.PushSubscription?.optedIn === false) {
            await oneSignal.Notifications.requestPermission();
          }
        } catch (error) { console.warn('OneSignal permission request unavailable:', error.message); }
      }
      prefs.notifications = event.target.checked; persistPrefs(); syncProfile();
    };
    $('callRingtoneToggle').onchange = event => { prefs.ringtone = event.target.checked; persistPrefs(); syncProfile(); if (!prefs.ringtone) stopRingtone(); };
    $('callVibrationToggle').onchange = event => { prefs.vibration = event.target.checked; persistPrefs(); syncProfile(); if (!prefs.vibration) stopVibration(); };
    $('callToneSelect').onchange = event => { prefs.tone = event.target.value; persistPrefs(); syncProfile(); };
    $('callCustomRingtoneFile').onchange = async event => {
      const file = event.target.files?.[0];
      if (!file) return;
      if (!file.type.startsWith('audio/') && !/\.(aac|flac|m4a|mp3|oga|ogg|opus|wav|webm)$/i.test(file.name)) {
        event.target.value = '';
        return notify('Choose a supported audio file for your ringtone.', true);
      }
      if (file.size > MAX_RINGTONE_SIZE) {
        event.target.value = '';
        return notify('Custom ringtones must be 5 MB or smaller.', true);
      }
      try {
        await storeCustomRingtone({ blob: file, name: file.name });
        prefs.tone = CUSTOM_RINGTONE_KEY;
        prefs.customRingtoneName = file.name;
        persistPrefs(); stopRingtone(); updateSettingsUi(); syncProfile();
        notify('Custom ringtone saved on this device.');
      } catch (error) {
        event.target.value = '';
        notify(`Unable to save custom ringtone: ${error.message}`, true);
      }
    };
    $('callCustomRingtoneRemove').onclick = async () => {
      if (!prefs.customRingtoneName) return;
      try {
        await removeCustomRingtone();
        delete prefs.customRingtoneName;
        if (prefs.tone === CUSTOM_RINGTONE_KEY) prefs.tone = defaults.tone;
        persistPrefs(); stopRingtone(); updateSettingsUi(); syncProfile();
        notify('Custom ringtone removed.');
      } catch (error) { notify(`Unable to remove custom ringtone: ${error.message}`, true); }
    };
    $('callTonePreview').onclick = () => { startRingtone(true); setTimeout(stopRingtone, 3500); };
    $('callNativePair').onclick = async event => {
      const button = event.currentTarget;
      button.disabled = true;
      try {
        const { code, expiresAt, serverNow } = await api('/calling/native-link/code', { method: 'POST', body: {} });
        const codeElement = $('callNativePairCode');
        codeElement.textContent = code;
        codeElement.hidden = false;
        try { await navigator.clipboard?.writeText(code); }
        catch (error) { console.warn('Could not copy native pairing code:', error.message); }
        const remainingMs = Math.max(0, Number(expiresAt) - Number(serverNow));
        const remaining = remainingMs < 60000 ? 'less than a minute' : `${Math.ceil(remainingMs / 60000)} minutes`;
        notify(`Pairing code copied if clipboard access is available. It expires in ${remaining} and can link multiple plugin devices.`);
      } catch (error) { notify(`Unable to create pairing code: ${error.message}`, true); }
      finally { button.disabled = false; }
    };
    $('callSettingsReset').onclick = async () => {
      try {
        if (prefs.customRingtoneName) await removeCustomRingtone();
        prefs = { ...defaults }; persistPrefs(); stopRingtone(); updateSettingsUi(); syncProfile();
        document.getElementById('callCustomRingtoneFile').value = '';
        notify('Calling preferences restored.');
      } catch (error) { notify(`Unable to restore calling preferences: ${error.message}`, true); }
    };
    $('callMic').onclick = toggleMic;
    $('callCamera').onclick = toggleCamera;
    $('callSwitchCamera').onclick = switchCamera;
    $('callSpeaker').onclick = toggleSpeaker;
    $('callOutput').onclick = openCallAudioOutputMenu;
    $('callAudioOutputClose').onclick = () => { $('callAudioOutputMenu').hidden = true; };
    $('callAudioOutputMenu').addEventListener('click', event => {
      if (event.target === $('callAudioOutputMenu')) $('callAudioOutputMenu').hidden = true;
    });
    navigator.mediaDevices?.addEventListener?.('devicechange', () => {
      if (!$('callAudioOutputMenu').hidden) refreshCallAudioOutputMenu();
    });
    $('callAudioRouteEarpiece').onclick = () => setCallAudioSessionRoute('play-and-record', 'Phone earpiece');
    $('callAudioRouteSpeaker').onclick = () => setCallAudioSessionRoute('playback', 'Speaker');
    $('callAudioOutputDefault').onclick = setCallAudioOutputDefault;
    $('callChooseAudioOutput').onclick = chooseCallAudioOutput;
    $('callAccept').onclick = () => respondIncoming('accept');
    $('callDecline').onclick = () => respondIncoming('reject');
    $('callEnd').onclick = endCall;
    $('callEnableMedia').onclick = enableCallMedia;
    $('callEnableAudio').onclick = async () => {
      try {
        await document.getElementById('callRemoteAudio').play();
        $('callEnableAudio').hidden = true;
      } catch (error) { notify(`Unable to enable call audio: ${error.message}`, true); }
    };
    $('callVoiceBtn').onclick = () => openHub('audio');
    $('callVideoBtn').onclick = () => openHub('video');
    $('menuCalling').onclick = () => openHub();
    $('menuCalling').onkeydown = event => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); openHub(); } };
    updateSettingsUi();
  }

  function authError(error) {
    const messages = {
      'auth/popup-blocked': 'The sign-in popup was blocked. Allow popups for this site and try again.',
      'auth/popup-closed-by-user': 'Google sign-in was closed before it finished.',
      'auth/operation-not-allowed': 'This sign-in method is not enabled for the existing Firebase project yet.',
      'auth/weak-password': 'Choose a stronger password with at least 12 characters.',
      'auth/email-already-in-use': 'An account already uses this email. Sign in instead.',
      'auth/wrong-password': 'That email and password do not match.',
      'auth/invalid-credential': 'That email and password do not match.'
    };
    return messages[error.code] || error.message || 'Sign-in failed. Try again.';
  }
  function showUsernameForm(create) {
    document.getElementById('callingMethodChoice').hidden = true;
    document.getElementById('callingUsernameOptions').hidden = true;
    const form = document.getElementById('callingUsernameForm');
    form.hidden = false; form.dataset.mode = create ? 'create' : 'signin';
    document.getElementById('callingPassword').setAttribute('autocomplete', create ? 'new-password' : 'current-password');
    document.getElementById('callingPassword').minLength = create ? 12 : 6;
    document.getElementById('callingPassword').placeholder = create ? '12 or more characters' : 'Your password';
    document.getElementById('callingPasswordHint').textContent = create
      ? 'Use at least 12 characters and keep it somewhere safe. There is no email password reset.'
      : 'Enter the password for this User ID.';
    document.getElementById('callingUsernameSubmit').textContent = create ? 'Create User ID' : 'Sign in';
  }
  function showMethodChoice() {
    document.getElementById('callingMethodChoice').hidden = false;
    document.getElementById('callingUsernameOptions').hidden = true;
    document.getElementById('callingUsernameForm').hidden = true;
    document.getElementById('callingTitle').textContent = 'Set up Calling';
    document.getElementById('callingSubtitle').textContent = 'Choose either setup option to continue.';
  }
  function showUsernameOptions() {
    document.getElementById('callingMethodChoice').hidden = true;
    document.getElementById('callingUsernameOptions').hidden = false;
    document.getElementById('callingUsernameForm').hidden = true;
    document.getElementById('callingTitle').textContent = 'Set up without email';
    document.getElementById('callingSubtitle').textContent = 'Sign in or create a User ID and password.';
  }
  function persistPrefs() { localStorage.setItem(PREF_KEY, JSON.stringify(prefs)); }
  function updateSettingsUi() {
    const notifyToggle = document.getElementById('callNotifyToggle');
    if (!notifyToggle) return;
    notifyToggle.checked = !!prefs.notifications;
    document.getElementById('callRingtoneToggle').checked = !!prefs.ringtone;
    document.getElementById('callVibrationToggle').checked = !!prefs.vibration;
    if (prefs.tone === CUSTOM_RINGTONE_KEY && !prefs.customRingtoneName) {
      prefs.tone = defaults.tone;
      persistPrefs();
    }
    document.querySelector('#callToneSelect option[value="custom"]').disabled = !prefs.customRingtoneName;
    document.getElementById('callToneSelect').value = prefs.tone;
    document.getElementById('callCustomRingtoneName').textContent = prefs.customRingtoneName
      ? `Uploaded: ${prefs.customRingtoneName}`
      : 'No custom ringtone uploaded.';
    document.getElementById('callCustomRingtoneRemove').disabled = !prefs.customRingtoneName;\n    const profileMode = document.getElementById('callProfileMode');\n    if (profileMode) { profileMode.value = prefs.callProfileMode === 'custom' ? 'custom' : 'account'; document.getElementById('callCustomProfileFields').hidden = profileMode.value !== 'custom'; document.getElementById('callCustomProfileName').value = prefs.customCallName || ''; document.getElementById('callCustomProfilePhoto').value = prefs.customCallPhoto || ''; }
  }

  function openRingtoneDb() {
    return new Promise((resolve, reject) => {
      if (!window.indexedDB) return reject(new Error('This browser does not support local audio storage.'));
      const request = indexedDB.open(RINGTONE_DB, 1);
      request.onupgradeneeded = () => request.result.createObjectStore('ringtones');
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error || new Error('Could not open local audio storage.'));
    });
  }
  async function withRingtoneStore(mode, operation) {
    const db = await openRingtoneDb();
    return new Promise((resolve, reject) => {
      let result;
      const transaction = db.transaction('ringtones', mode);
      const request = operation(transaction.objectStore('ringtones'));
      request.onsuccess = () => { result = request.result; };
      request.onerror = () => { db.close(); reject(request.error || new Error('Local audio storage failed.')); };
      transaction.oncomplete = () => { db.close(); resolve(result); };
      transaction.onerror = () => { db.close(); reject(transaction.error || new Error('Local audio storage failed.')); };
      transaction.onabort = () => { db.close(); reject(transaction.error || new Error('Local audio storage was interrupted.')); };
    });
  }
  function storeCustomRingtone(value) {
    return withRingtoneStore('readwrite', store => store.put(value, CUSTOM_RINGTONE_KEY));
  }
  function loadCustomRingtone() {
    return withRingtoneStore('readonly', store => store.get(CUSTOM_RINGTONE_KEY));
  }
  function removeCustomRingtone() {
    return withRingtoneStore('readwrite', store => store.delete(CUSTOM_RINGTONE_KEY));
  }

  async function api(path, options = {}) {
    const apiBase = USE_CLOUDFLARE_AUTH ? CLOUDFLARE_API : API;
    if (!apiBase) throw new Error('Calling backend URL is not configured.');
    const user = auth?.currentUser;
    if (!user) throw new Error('Sign in to your calling account first.');
    const token = USE_CLOUDFLARE_AUTH ? workerSessionToken : await user.getIdToken();
    const response = await fetch(`${apiBase}${path}`, {
      method: options.method || 'GET',
      headers: { Authorization: `Bearer ${token}`, ...(options.body ? { 'Content-Type': 'application/json' } : {}) },
      body: options.body ? JSON.stringify(options.body) : undefined
    });
    const result = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(result.error || `Calling request failed (${response.status})`);
    return result;
  }
  async function cloudflareRequest(path, options = {}) {
    const response = await fetch(`${CLOUDFLARE_API}${path}`, {
      method: options.method || 'GET',
      headers: { ...(options.body ? { 'Content-Type': 'application/json' } : {}), ...(options.token ? { Authorization: `Bearer ${options.token}` } : {}) },
      body: options.body ? JSON.stringify(options.body) : undefined,
      cache: 'no-store'
    });
    const result = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(result.error || `Cloudflare request failed (${response.status}).`);
    return result;
  }
  let googleIdentityScriptPromise = null;
  function loadGoogleIdentityServices() {
    if (window.google?.accounts?.id) return Promise.resolve();
    if (googleIdentityScriptPromise) return googleIdentityScriptPromise;
    googleIdentityScriptPromise = new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.src = 'https://accounts.google.com/gsi/client';
      script.async = true;
      script.onload = () => window.google?.accounts?.id ? resolve() : reject(new Error('Google sign-in could not be loaded.'));
      script.onerror = () => reject(new Error('Google sign-in could not be loaded.'));
      document.head.appendChild(script);
    });
    return googleIdentityScriptPromise;
  }
  async function signInWithGoogleOnCloudflare() {
    const { clientId } = await cloudflareRequest('/calling/auth/google/config');
    const { nonce } = await cloudflareRequest('/calling/auth/google/nonce', { method: 'POST', body: {} });
    await loadGoogleIdentityServices();
    const credential = await new Promise((resolve, reject) => {
      let completed = false;
      const finish = (callback, value) => {
        if (completed) return;
        completed = true;
        clearTimeout(timeout);
        callback(value);
      };
      const timeout = setTimeout(() => finish(reject, new Error('Google sign-in timed out. Please try again.')), 120000);
      window.google.accounts.id.initialize({
        client_id: clientId,
        nonce,
        callback: response => response.credential
          ? finish(resolve, response.credential)
          : finish(reject, new Error('Google did not return a sign-in credential.'))
      });
      window.google.accounts.id.prompt(notification => {
        if (notification.isNotDisplayed?.() || notification.isSkippedMoment?.() || notification.isDismissedMoment?.()) {
          finish(reject, new Error('Google sign-in was not completed. Check your browser’s Google sign-in settings and try again.'));
        }
      });
    });
    const result = await cloudflareRequest('/calling/auth/google/signin', {
      method: 'POST',
      body: { credential, nonce }
    });
    await auth.signInWithWorkerSession(result.token);
  }
  function createCloudflareAuth() {
    const listeners = new Set();
    const adapter = {
      currentUser: null,
      onAuthStateChanged(callback) {
        listeners.add(callback);
        queueMicrotask(() => callback(adapter.currentUser));
        return () => listeners.delete(callback);
      },
      async signInWithWorkerSession(token) {
        if (typeof token !== 'string' || token.length < 40 || token.length > 256) throw new Error('Cloudflare returned an invalid Calling session.');
        const result = await cloudflareRequest('/calling/session', { token });
        workerSessionToken = token;
        localStorage.setItem(WORKER_SESSION_KEY, token);
        const user = result.user || {};
        adapter.currentUser = {
          uid: String(user.uid || ''),
          displayName: String(user.name || ''),
          email: String(user.email || ''),
          photoURL: String(user.picture || ''),
          callingUsername: String(user.userId || '')
        };
        listeners.forEach(callback => callback(adapter.currentUser));
      },
      async restore() {
        const savedToken = localStorage.getItem(WORKER_SESSION_KEY) || '';
        if (!savedToken) return;
        try { await adapter.signInWithWorkerSession(savedToken); }
        catch (error) {
          workerSessionToken = '';
          localStorage.removeItem(WORKER_SESSION_KEY);
          console.warn('Saved Cloudflare Calling session could not be restored:', error.message);
        }
      },
      async signOut() {
        const token = workerSessionToken;
        try { if (token) await cloudflareRequest('/calling/logout', { method: 'POST', token, body: {} }); }
        finally {
          workerSessionToken = '';
          localStorage.removeItem(WORKER_SESSION_KEY);
          adapter.currentUser = null;
          listeners.forEach(callback => callback(null));
        }
      }
    };
    return adapter;
  }
  async function syncProfile() {
    if (!auth?.currentUser) return;
    try {
      const result = await api('/calling/profile', { method: 'POST', body: { deviceId: deviceId(), playerId: currentPlayerId(), preferences: prefs } });
      profile = result.profile;
      renderIdentity();
    } catch (error) { console.warn('Calling profile sync failed:', error.message); }
  }
  function renderIdentity() {
    const user = auth?.currentUser;
    const label = document.getElementById('menuCallingLabel');
    if (label) label.textContent = user ? `Calling · ${user.displayName || profile?.name || user.email || user.callingUsername || 'Account'}` : 'Calling · Set up';
    const name = document.getElementById('callingProfileName');
    const image = document.getElementById('callingProfileImage');
    if (name && user) name.textContent = user.displayName || profile?.name || user.email || user.callingUsername || 'Calling account';
    if (image && user) { image.src = user.photoURL || ''; image.hidden = !user.photoURL; }
  }
  function showAuthSetup() {
    document.getElementById('callingAuth').hidden = false;
    document.getElementById('callingMain').hidden = true;
    showMethodChoice();
  }
  function showCallingMain() {
    document.getElementById('callingAuth').hidden = true;
    document.getElementById('callingMain').hidden = false;
    document.getElementById('callingTitle').textContent = 'Bhavishya Calling';
    document.getElementById('callingSubtitle').textContent = 'Private voice and video calls';
    showTab('people');
    renderIdentity(); updateSettingsUi();
    loadPeople(); loadHistory();
  }
  function closeHub() { document.getElementById('callingBackdrop').hidden = true; }
  async function openHub(type) {
    ensureUi();
    if (type) selectedCallType = type;
    document.getElementById('callingBackdrop').hidden = false;
    if (!auth?.currentUser) showAuthSetup();
    else {
      showCallingMain();
      if (profile) renderIdentity();
    }
  }
  function showTab(tab) {
    ['people', 'history', 'settings'].forEach(name => {
      document.getElementById(`calling${name[0].toUpperCase()}${name.slice(1)}`).hidden = name !== tab;
    });
  }
  async function loadPeople() {
    const holder = document.getElementById('callingUsers');
    if (!holder || !auth?.currentUser) return;
    holder.innerHTML = '<div class="calling-empty">Loading calling accounts…</div>';
    try {
      const { users = [] } = await api('/calling/users');
      holder.replaceChildren();
      if (!users.length) { holder.innerHTML = '<div class="calling-empty">No other calling accounts are registered yet.</div>'; return; }
      users.forEach(user => {
        const row = document.createElement('div'); row.className = 'calling-user';
        const avatar = user.photoURL ? `<img src="${escapeHtml(user.photoURL)}" alt="">` : `<span class="calling-avatar">${escapeHtml((user.name || '?').slice(0, 1).toUpperCase())}</span>`;
        row.innerHTML = `${avatar}<strong class="calling-user-name">${escapeHtml(user.name)}</strong><div class="calling-user-actions"><button data-type="audio" title="Voice call" aria-label="Voice call ${escapeHtml(user.name)}"><i class="fas fa-phone"></i></button><button data-type="video" title="Video call" aria-label="Video call ${escapeHtml(user.name)}"><i class="fas fa-video"></i></button></div>`;
        row.querySelectorAll('button').forEach(button => button.onclick = () => startCall(user, button.dataset.type));
        holder.appendChild(row);
      });
    } catch (error) { holder.innerHTML = `<div class="calling-empty calling-error">${escapeHtml(error.message)}</div>`; }
  }
  async function loadHistory() {
    const holder = document.getElementById('callingHistoryList');
    if (!holder || !auth?.currentUser) return;
    try {
      const { calls = [] } = await api('/calling/history');
      holder.replaceChildren();
      if (!calls.length) { holder.innerHTML = '<div class="calling-empty">Your call history will appear here.</div>'; return; }
      calls.forEach(call => {
        const other = call.callerUid === auth.currentUser.uid ? call.recipientName : call.callerName;
        const item = document.createElement('div'); item.className = 'calling-history-item';
        const status = call.status === 'rejected' ? 'Declined' : call.status === 'missed' ? 'Missed' : call.status === 'cancelled' ? 'Unanswered' : call.status === 'ended' ? 'Completed' : call.status;
        item.innerHTML = `<i class="fas ${call.type === 'video' ? 'fa-video' : 'fa-phone'}"></i><div><strong>${escapeHtml(other)}</strong><div class="calling-muted">${escapeHtml(status)} · ${new Date(call.createdAt).toLocaleString()}</div></div>`;
        holder.appendChild(item);
      });
    } catch (error) { holder.innerHTML = `<div class="calling-empty">${escapeHtml(error.message)}</div>`; }
  }

  async function startCall(user, type) {
    try {
      selectedCallType = type;
      mediaAccessMessage = '';
      startRingback();
      await syncProfile();
      const { call } = await api('/calling/calls', { method: 'POST', body: { recipientUid: user.uid, type } });
      activeCall = call;
      closeHub(); renderCallScreen(call, false); startCallPolling();
    } catch (error) {
      stopRingback();
      const message = error.message === 'Recipient is already on another call'
        ? `${user.name || 'This person'} is on another call`
        : error.message;
      notify(message, true);
    }
  }
  function renderCallScreen(call, incoming) {
    const screen = document.getElementById('callingScreen');
    const otherIsCaller = call.callerUid !== auth.currentUser.uid;
    const name = otherIsCaller ? call.callerName : call.recipientName;
    const photo = otherIsCaller ? call.callerPhoto : call.recipientPhoto;
    screen.hidden = false; screen.classList.toggle('video-mode', call.type === 'video'); screen.classList.toggle('audio-mode', call.type !== 'video');
    screen.classList.toggle('incoming', incoming);
    if (endingCallId && endingCallId !== call.callId) endingCallId = '';
    document.getElementById('callName').textContent = name || 'Bhavishya user';
    document.getElementById('callAvatar').src = photo || '';
    document.getElementById('callStatusText').textContent = incoming ? `Incoming ${call.type} call` : call.status === 'accepted' ? 'Connecting…' : 'Calling…';
    document.getElementById('callAccept').hidden = !incoming;
    document.getElementById('callDecline').hidden = !incoming;
    document.getElementById('callEnd').hidden = incoming;
    // Reset state left by a previous call's pending end request.
    document.getElementById('callEnd').disabled = false;
    document.getElementById('callEnd').disabled = false;
    document.getElementById('callMic').hidden = incoming;
    document.getElementById('callSpeaker').hidden = incoming;
    document.getElementById('callOutput').hidden = true;
    document.getElementById('callCamera').hidden = incoming || call.type !== 'video';
    document.getElementById('callSwitchCamera').hidden = incoming || call.type !== 'video';
    document.getElementById('callAudioOutputMenu').hidden = true;
    document.getElementById('callEnableMedia').hidden = true;
    document.getElementById('callEnableAudio').hidden = true;
    if (incoming) { startRingtone(); startVibration(); }
  }
  function startCallPolling() {
    clearInterval(pollTimer); clearInterval(signalTimer);
    pollTimer = setInterval(pollCall, 800);
    pollCall();
  }
  async function pollCall() {
    if (!activeCall || !auth?.currentUser || callPollInFlight) return;
    const pollingCallId = activeCall.callId;
    callPollInFlight = true;
    try {
      const { call } = await api(`/calling/calls/${encodeURIComponent(pollingCallId)}`);
      if (!activeCall || activeCall.callId !== pollingCallId) return;
      activeCall = call;
      if (call.status === 'ringing' && call.callerUid === auth.currentUser.uid) {
        document.getElementById('callStatusText').textContent = call.recipientRingingAt ? 'Ringing…' : 'Calling…';
      }
      if (call.status === 'accepted') {
        stopRingback();
        const screen = document.getElementById('callingScreen');
        screen.classList.remove('incoming');
        document.getElementById('callAccept').hidden = true;
        document.getElementById('callDecline').hidden = true;
        document.getElementById('callEnd').hidden = false;
        stopRingtone(); stopVibration();
        const enableMediaButton = document.getElementById('callEnableMedia');
        enableMediaButton.textContent = call.type === 'video' ? 'Enable microphone and camera' : 'Enable microphone';
        if (!peer && !localStream && mediaAutoStartCallId !== call.callId) {
          mediaAutoStartCallId = call.callId;
          mediaAutoStartPending = true;
          enableMediaButton.hidden = true;
          void (async () => {
            try {
              if (activeCall?.callId === call.callId && activeCall.status === 'accepted') {
                await enableCallMedia();
              }
            } finally {
              if (activeCall?.callId === call.callId && activeCall.status === 'accepted') {
                mediaAutoStartPending = false;
                if (!peer) enableMediaButton.hidden = false;
              }
            }
          })();
        }
        if (!peer && localStream) {
          try { await ensurePeer(call, call.callerUid === auth.currentUser.uid); }
          catch (error) {
            enableMediaButton.hidden = false;
            enableMediaButton.disabled = false;
            document.getElementById('callStatusText').textContent = error.message || 'Could not prepare this call. Tap the button to try again.';
          }
        }
        enableMediaButton.hidden = !!peer || mediaAutoStartPending;
        document.getElementById('callMic').hidden = !peer;
        document.getElementById('callSpeaker').hidden = !peer;
        document.getElementById('callOutput').hidden = !peer;
        document.getElementById('callCamera').hidden = call.type !== 'video' || !peer;
        document.getElementById('callSwitchCamera').hidden = call.type !== 'video' || !peer;
        if (!callStartedAt) callStartedAt = Date.now();
        const seconds = Math.floor((Date.now() - callStartedAt) / 1000);
        if (peer) {
          document.getElementById('callingScreen').classList.add('connected');
          document.getElementById('callStatusText').textContent = `${connectionLabel()} · ${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
        } else {
          document.getElementById('callStatusText').textContent = mediaAutoStartPending
            ? 'Checking microphone permission…'
            : enableMediaButton.disabled
            ? 'Waiting for microphone permission…'
            : mediaAccessMessage || `Call accepted. Enable your ${call.type === 'video' ? 'microphone and camera' : 'microphone'} to join.`;
        }
        document.getElementById('callAccept').hidden = true;
      } else if (['rejected', 'ended', 'missed', 'cancelled'].includes(call.status)) {
        stopRingback();
        const message = call.status === 'rejected' ? 'Call declined' : call.status === 'missed' ? 'Call unanswered' : call.status === 'cancelled' ? 'Call cancelled' : 'Call ended';
        document.getElementById('callStatusText').textContent = message;
        setTimeout(() => closeCall(message), 1100);
        clearInterval(pollTimer);
      }
      if (call.status === 'accepted') void pollSignals();
    } catch (error) {
      if (activeCall?.callId === pollingCallId) {
        document.getElementById('callStatusText').textContent = error.message || 'Connection interrupted';
      }
    } finally {
      callPollInFlight = false;
    }
  }
  function connectionLabel() {
    const state = peer?.connectionState || 'connecting';
    return state === 'connected' ? 'Connected' : state === 'disconnected' ? 'Reconnecting…' : state === 'failed' ? 'Network connection failed' : 'Connecting…';
  }
  function videoCallConstraints() {
    // Request 720p/30fps on both desktop and mobile. "ideal" values let the
    // browser adapt to the camera, device load, and available network capacity.
    return {
      width: { ideal: 1280 },
      height: { ideal: 720 },
      aspectRatio: { ideal: 16 / 9 },
      frameRate: { ideal: 30 }
    };
  }
  async function acquireCallMedia(call) {
    if (localStream) return localStream;
    if (!window.isSecureContext) throw new Error('Microphone access requires the secure HTTPS Bhavishya site.');
    if (!navigator.mediaDevices?.getUserMedia) throw new Error('This browser does not support microphone or camera access.');
    prepareCallAudioSession();
    const audio = { echoCancellation: true, noiseSuppression: true, autoGainControl: true, latency: { ideal: 0.02 } };
    const video = call.type === 'video'
      ? { ...videoCallConstraints(), facingMode: { ideal: 'user' } }
      : false;
    localStream = await navigator.mediaDevices.getUserMedia({ audio, video });
    if (call.type === 'video') {
      const facing = localStream.getVideoTracks()[0]?.getSettings?.().facingMode;
      currentCameraFacing = facing === 'environment' ? 'environment' : 'user';
    }
    return localStream;
  }
  function prepareCallAudioSession() {
    audioSessionRouteModes = new Set();
    const session = navigator.audioSession;
    if (!session || typeof session.type !== 'string') return;
    const initialType = session.type;
    for (const type of ['play-and-record', 'playback']) {
      try {
        session.type = type;
        if (session.type === type) audioSessionRouteModes.add(type);
      } catch (error) {
        console.info(`Call audio route ${type} is not available:`, error.message);
      }
    }
    try { session.type = audioSessionRouteModes.has('play-and-record') ? 'play-and-record' : initialType; }
    catch (error) { console.info('Could not set the call audio session type:', error.message); }
  }
  function ensurePeer(call, caller) {
    if (peer) return Promise.resolve();
    if (!peerInitializationPromise) {
      peerInitializationPromise = initializePeer(call, caller).finally(() => { peerInitializationPromise = null; });
    }
    return peerInitializationPromise;
  }
  async function initializePeer(call, caller) {
    const [{ iceServers }] = await Promise.all([api('/calling/ice')]);
    peer = new RTCPeerConnection({ iceServers, iceCandidatePoolSize: 8, bundlePolicy: 'max-bundle' });
    try { await acquireCallMedia(call); }
    catch (error) { peer.close(); peer = null; throw error; }
    remoteStream = new MediaStream();
    localStream.getTracks().forEach(track => peer.addTrack(track, localStream));
    peer.ontrack = event => {
      event.streams[0]?.getTracks().forEach(track => { if (!remoteStream.getTracks().some(existing => existing.id === track.id)) remoteStream.addTrack(track); });
      document.getElementById('callRemoteVideo').srcObject = remoteStream;
      document.getElementById('callRemoteVideo').muted = true;
      document.getElementById('callRemoteAudio').srcObject = remoteStream;
      document.getElementById('callRemoteVideo').play().catch(() => {});
      document.getElementById('callRemoteAudio').play().catch(() => {
        document.getElementById('callEnableAudio').hidden = false;
      });
    };
    peer.onicecandidate = event => {
      if (event.candidate) api(`/calling/calls/${call.callId}/signals`, { method: 'POST', body: { kind: 'candidate', payload: event.candidate.toJSON() } }).catch(error => console.warn('ICE candidate send failed', error));
    };
    peer.onconnectionstatechange = async () => {
      const status = document.getElementById('callStatusText');
      if (status && activeCall?.status === 'accepted') status.textContent = connectionLabel();
      if (peer?.connectionState === 'failed' && !peerRestarted && call.callerUid === auth.currentUser.uid) {
        peerRestarted = true;
        try {
          peer.restartIce();
          const offer = await peer.createOffer({ iceRestart: true });
          await peer.setLocalDescription(offer);
          await api(`/calling/calls/${call.callId}/signals`, { method: 'POST', body: { kind: 'offer', payload: peer.localDescription.toJSON() } });
          status.textContent = 'Trying to reconnect…';
        } catch (_) { status.textContent = 'Network connection failed'; }
      }
    };
    document.getElementById('callLocalVideo').srcObject = localStream;
    if (caller) {
      const offer = await peer.createOffer(); await peer.setLocalDescription(offer);
      await api(`/calling/calls/${call.callId}/signals`, { method: 'POST', body: { kind: 'offer', payload: peer.localDescription.toJSON() } });
    }
    clearInterval(signalTimer); signalTimer = setInterval(pollSignals, 400); pollSignals();
  }
  async function pollSignals() {
    if (!peer || !activeCall || signalPollInFlight) return;
    signalPollInFlight = true;
    const signalPeer = peer;
    const callId = activeCall.callId;
    try {
      const { signals = [] } = await api(`/calling/calls/${callId}/signals?after=${Math.max(0, signalAfter - 1)}`);
      if (peer !== signalPeer || activeCall?.callId !== callId) return;
      for (const signal of signals) {
        if (peer !== signalPeer || activeCall?.callId !== callId) return;
        signalAfter = Math.max(signalAfter, Number(signal.createdAt) || 0);
        if (lastSignalIds.has(signal.id)) continue;
        lastSignalIds.add(signal.id);
        if (signal.kind === 'offer' && (!peer.remoteDescription || peer.signalingState === 'stable')) {
          await peer.setRemoteDescription(new RTCSessionDescription(signal.payload));
          for (const candidate of pendingCandidates.splice(0)) await peer.addIceCandidate(new RTCIceCandidate(candidate)).catch(() => {});
          const answer = await peer.createAnswer(); await peer.setLocalDescription(answer);
          await api(`/calling/calls/${activeCall.callId}/signals`, { method: 'POST', body: { kind: 'answer', payload: peer.localDescription.toJSON() } });
        } else if (signal.kind === 'answer' && !peer.remoteDescription) {
          await peer.setRemoteDescription(new RTCSessionDescription(signal.payload));
          for (const candidate of pendingCandidates.splice(0)) await peer.addIceCandidate(new RTCIceCandidate(candidate)).catch(() => {});
        } else if (signal.kind === 'candidate' && peer.remoteDescription) {
          await peer.addIceCandidate(new RTCIceCandidate(signal.payload)).catch(() => {});
        } else if (signal.kind === 'candidate') {
          pendingCandidates.push(signal.payload);
        }
      }
    } catch (error) { console.warn('Signaling poll failed:', error.message); }
    finally { signalPollInFlight = false; }
  }
  async function pollIncoming() {
    if (!auth?.currentUser || activeCall || !pageVisible) return;
    try {
      const { calls = [] } = await api('/calling/incoming');
      const requestedCallId = new URLSearchParams(location.search).get('incomingCall');
      const call = calls.find(item => item.status === 'ringing' && !incomingIds.has(item.callId)
        && (!requestedCallId || item.callId === requestedCallId));
      if (!call) return;
      const { call: acknowledgedCall } = await api(`/calling/calls/${encodeURIComponent(call.callId)}/ringing`, { method: 'POST', body: {} });
      incomingIds.add(call.callId); activeCall = acknowledgedCall || call; mediaAccessMessage = '';
      renderCallScreen(activeCall, true);
      if (requestedCallId) history.replaceState(null, '', `${location.pathname}${location.hash}`);
      if (prefs.notifications && 'Notification' in window && Notification.permission === 'granted' && document.hidden) {
        try { new Notification(`${call.callerName} is calling`, { body: `Incoming ${call.type} call`, icon: call.callerPhoto || undefined, tag: call.callId }); } catch (_) {}
      }
      startCallPolling();
      if (requestedCallAction) {
        const action = requestedCallAction;
        requestedCallAction = null;
        await respondIncoming(action);
      }
    } catch (error) { console.warn('Incoming call check failed:', error.message); }
  }
  async function respondIncoming(action) {
    if (!activeCall) return;
    const acceptButton = document.getElementById('callAccept');
    const declineButton = document.getElementById('callDecline');
    const endButton = document.getElementById('callEnd');

    stopRingtone(); stopVibration();
    acceptButton.hidden = true;
    declineButton.hidden = true;
    document.getElementById('callingScreen').classList.remove('incoming');
    try {
      const { call } = await api(`/calling/calls/${activeCall.callId}/respond`, { method: 'POST', body: { action } });
      activeCall = call;
      if (action === 'accept') {
        endButton.hidden = false;
        mediaAccessMessage = '';
        const enableMediaButton = document.getElementById('callEnableMedia');
        enableMediaButton.textContent = call.type === 'video' ? 'Enable microphone and camera' : 'Enable microphone';
        enableMediaButton.hidden = false;
        document.getElementById('callStatusText').textContent = `Call accepted. Enable your ${call.type === 'video' ? 'microphone and camera' : 'microphone'} to join.`;
        pollCall();
      } else closeCall('Call declined');
    } catch (error) {
      await api(`/calling/calls/${activeCall.callId}/end`, { method: 'POST', body: {} }).catch(() => {});
      notify(error.message, true); closeCall('Call unavailable');
    }
  }
  async function enableCallMedia() {
    if (!activeCall || activeCall.status !== 'accepted') return;
    const button = document.getElementById('callEnableMedia');
    mediaAccessMessage = '';
    button.disabled = true;
    button.textContent = activeCall.type === 'video' ? 'Requesting microphone and camera…' : 'Requesting microphone…';
    try {
      await acquireCallMedia(activeCall);
      await ensurePeer(activeCall, activeCall.callerUid === auth.currentUser.uid);
      button.hidden = true;
      document.getElementById('callingScreen').classList.add('connected');
    } catch (error) {
      const denied = ['NotAllowedError', 'PermissionDeniedError', 'SecurityError'].includes(error.name)
        || /permission denied|notallowederror/i.test(error.message || '');
      button.disabled = false;
      button.hidden = false;
      button.textContent = activeCall.type === 'video' ? 'Enable microphone and camera' : 'Enable microphone';
      mediaAccessMessage = denied
        ? `${activeCall.type === 'video' ? 'Microphone and camera' : 'Microphone'} access is blocked. Allow it for this site in your browser's Site settings. If there is no prompt, allow it for your browser in Android Settings > Apps > your browser > Permissions, then tap Enable again.`
        : error.message || 'Could not prepare this call. Tap the button to try again.';
      document.getElementById('callStatusText').textContent = mediaAccessMessage;
    }
  }
  async function endCall() {
    if (!activeCall) return closeCall('Call ended');
    const callId = activeCall.callId;
    if (endingCallId === callId) return;
    endingCallId = callId;
    const endButton = document.getElementById('callEnd');
    if (endButton) endButton.disabled = true;
    try {
      await api(`/calling/calls/${encodeURIComponent(callId)}/end`, { method: 'POST', body: {} });
      if (activeCall?.callId === callId) closeCall('Call ended');
    } catch (error) {
      if (activeCall?.callId === callId) {
        notify(error.message || 'Could not end the call. Check your connection and try again.', true);
      }
    } finally {
      // Polling may close this call while its end request is still pending.
      // Never let an old request leave the shared control disabled for a later call.
      if (endingCallId === callId) {
        endingCallId = '';
        if (endButton && activeCall?.callId !== callId) endButton.disabled = false;
      }
    }
  }
  function closeCall(message = 'Call ended') {
    stopRingback(); stopRingtone(); stopVibration(); clearInterval(pollTimer); clearInterval(signalTimer);
    if (peer) { peer.ontrack = null; peer.onicecandidate = null; peer.close(); peer = null; }
    localStream?.getTracks().forEach(track => track.stop()); localStream = null;
    remoteStream?.getTracks().forEach(track => track.stop()); remoteStream = null;
    ['callLocalVideo', 'callRemoteVideo', 'callRemoteAudio'].forEach(id => { const el = document.getElementById(id); if (el) el.srcObject = null; });
    const speakerButton = document.getElementById('callSpeaker');
    if (speakerButton) {
      const audio = document.getElementById('callRemoteAudio');
      audio.muted = false;
      speakerButton.title = 'Mute speaker';
      speakerButton.setAttribute('aria-label', 'Mute speaker');
      speakerButton.setAttribute('aria-pressed', 'false');
      speakerButton.innerHTML = '<i class="fas fa-volume-up"></i>';
    }
    const screen = document.getElementById('callingScreen'); if (screen) { screen.hidden = true; screen.classList.remove('connected', 'incoming'); }
    const outputMenu = document.getElementById('callAudioOutputMenu'); if (outputMenu) outputMenu.hidden = true;
    const enableMedia = document.getElementById('callEnableMedia'); if (enableMedia) { enableMedia.hidden = true; enableMedia.disabled = false; }
    const endButton = document.getElementById('callEnd'); if (endButton) endButton.disabled = false;
    if (endingCallId === activeCall?.callId) endingCallId = '';
    const enableAudio = document.getElementById('callEnableAudio'); if (enableAudio) enableAudio.hidden = true;
    activeCall = null; callStartedAt = 0; mediaAccessMessage = ''; mediaAutoStartCallId = ''; mediaAutoStartPending = false; lastSignalIds.clear(); pendingCandidates = []; signalAfter = 0; peerRestarted = false;
    if (profile) loadHistory();
  }
  function toggleMic() {
    const track = localStream?.getAudioTracks()[0]; if (!track) return;
    track.enabled = !track.enabled;
    document.getElementById('callMic').innerHTML = `<i class="fas fa-microphone${track.enabled ? '' : '-slash'}"></i>`;
  }
  function toggleCamera() {
    const track = localStream?.getVideoTracks()[0]; if (!track) return;
    track.enabled = !track.enabled;
    document.getElementById('callCamera').innerHTML = `<i class="fas fa-video${track.enabled ? '' : '-slash'}"></i>`;
  }
  async function switchCamera() {
    if (!localStream || !peer) return;
    const current = localStream.getVideoTracks()[0];
    if (!current) return notify('The active video camera is unavailable.', true);
    const sender = peer.getSenders().find(item => item.track?.kind === 'video');
    if (!sender) return notify('The video connection is not ready to switch cameras.', true);

    // Do not depend on getSettings().facingMode: Android Chrome/WebView can omit it.
    const reportedFacing = current.getSettings?.().facingMode;
    if (reportedFacing === 'user' || reportedFacing === 'environment') {
      currentCameraFacing = reportedFacing;
    }
    const nextFacing = currentCameraFacing === 'environment' ? 'user' : 'environment';
    const baseConstraints = videoCallConstraints();
    let stream = null;
    let lastError = null;

    // Android Chrome normally honors facingMode. Retry with progressively simpler
    // constraints because some camera HALs reject resolution/aspect-ratio hints.
    const attempts = [
      { ...baseConstraints, facingMode: { exact: nextFacing } },
      { facingMode: { exact: nextFacing } },
      { ...baseConstraints, facingMode: { ideal: nextFacing } },
      { facingMode: { ideal: nextFacing } }
    ];
    for (const videoConstraints of attempts) {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: videoConstraints, audio: false });
        break;
      } catch (error) {
        lastError = error;
      }
    }

    // Last resort for browsers that do not implement facingMode reliably.
    if (!stream) {
      try {
        const devices = await navigator.mediaDevices.enumerateDevices();
        const cameras = devices.filter(device => device.kind === 'videoinput' && device.deviceId);
        const currentId = current.getSettings?.().deviceId || '';
        const currentIndex = cameras.findIndex(device => device.deviceId === currentId);
        let next = cameras.length > 1
          ? cameras[(currentIndex < 0 ? 0 : currentIndex + 1) % cameras.length]
          : cameras.find(device => /back|rear|environment/i.test(device.label || '') === (nextFacing === 'environment'));
        if (next) {
          stream = await navigator.mediaDevices.getUserMedia({
            video: { ...baseConstraints, deviceId: { exact: next.deviceId } },
            audio: false
          });
        }
      } catch (error) {
        lastError = error;
      }
    }

    try {
      if (!stream) throw lastError || new Error('Android did not provide another camera. Check camera permissions and try again.');
      const track = stream.getVideoTracks()[0];
      if (!track) throw new Error('The selected camera did not provide a video track.');

      // Swap the sender before stopping the old camera so the call remains live.
      track.enabled = current.enabled;
      await sender.replaceTrack(track);
      localStream.removeTrack(current);
      localStream.addTrack(track);
      current.stop();
      currentCameraFacing = nextFacing;
      document.getElementById('callLocalVideo').srcObject = localStream;
      const cameraButton = document.getElementById('callCamera');
      if (cameraButton) cameraButton.innerHTML = `<i class="fas fa-video${track.enabled ? '' : '-slash'}"></i>`;
      notify(nextFacing === 'environment' ? 'Switched to back camera.' : 'Switched to front camera.');
    } catch (error) {
      stream?.getTracks().forEach(track => track.stop());
      notify(error.message || 'Unable to switch camera. Check that camera permission is allowed.', true);
    }
  }
  function toggleSpeaker() {
    const audio = document.getElementById('callRemoteAudio');
    const button = document.getElementById('callSpeaker');
    audio.muted = !audio.muted;
    const label = audio.muted ? 'Unmute speaker' : 'Mute speaker';
    button.title = label;
    button.setAttribute('aria-label', label);
    button.setAttribute('aria-pressed', String(audio.muted));
    button.innerHTML = `<i class="fas ${audio.muted ? 'fa-volume-mute' : 'fa-volume-up'}"></i>`;
  }
  async function openCallAudioOutputMenu() {
    const menu = document.getElementById('callAudioOutputMenu');
    menu.hidden = false;
    await refreshCallAudioOutputMenu();
    document.getElementById('callAudioOutputClose').focus();
  }
  async function refreshCallAudioOutputMenu() {
    const audio = document.getElementById('callRemoteAudio');
    const status = document.getElementById('callAudioOutputStatus');
    const devicesContainer = document.getElementById('callAudioOutputDevices');
    const session = navigator.audioSession;
    const hasAudioSession = !!session && typeof session.type === 'string';
    const canSetSink = typeof audio.setSinkId === 'function';
    const earpieceButton = document.getElementById('callAudioRouteEarpiece');
    const speakerButton = document.getElementById('callAudioRouteSpeaker');
    const chooseButton = document.getElementById('callChooseAudioOutput');
    const defaultButton = document.getElementById('callAudioOutputDefault');
    devicesContainer.replaceChildren();
    status.textContent = 'Phone earpiece availability could not be determined. Calls use the system-selected output.';

    earpieceButton.hidden = !audioSessionRouteModes.has('play-and-record');
    speakerButton.hidden = !audioSessionRouteModes.has('playback');
    if (hasAudioSession) {
      earpieceButton.setAttribute('aria-pressed', String(session.type === 'play-and-record'));
      speakerButton.setAttribute('aria-pressed', String(session.type === 'playback'));
    }

    let outputs = [];
    let outputListError = '';
    try {
      outputs = (await navigator.mediaDevices?.enumerateDevices?.() || []).filter(device => device.kind === 'audiooutput');
    } catch (error) {
      outputListError = `Could not list audio outputs: ${error.message || 'device enumeration failed'}.`;
    }
    if (canSetSink) {
      outputs.forEach((device, index) => {
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'call-audio-output-option';
        button.textContent = device.label || `Audio output ${index + 1}`;
        button.dataset.sinkId = device.deviceId;
        button.setAttribute('aria-pressed', String(audio.sinkId === device.deviceId || (!audio.sinkId && device.deviceId === 'default')));
        button.onclick = () => setCallAudioOutputDevice(device.deviceId, button.textContent);
        devicesContainer.append(button);
      });
    }
    chooseButton.hidden = !canSetSink || typeof navigator.mediaDevices?.selectAudioOutput !== 'function';
    defaultButton.hidden = !canSetSink && !hasAudioSession;

    if (!status.textContent || !status.textContent.startsWith('Could not list')) {
      if (audioSessionRouteModes.size) status.textContent = 'Choose the phone earpiece, speaker, or one of the available audio devices.';
      else if (canSetSink) status.textContent = 'This browser does not expose the phone earpiece as a separate route. Choose a listed output device or use the system default.';
      else status.textContent = 'This browser does not support switching call audio to the phone earpiece. Calls use the system-selected output.';
      if (!outputs.length && !chooseButton.hidden && !audioSessionRouteModes.size) {
        status.textContent = 'No other output devices are listed, and this browser does not expose the phone earpiece. Use the system default or open the browser device picker.';
      }
    }
    if (outputListError) status.textContent = `${outputListError} ${status.textContent}`;
  }
  async function setCallAudioSessionRoute(type, label) {
    const status = document.getElementById('callAudioOutputStatus');
    try {
      const session = navigator.audioSession;
      if (!session || typeof session.type !== 'string') throw new Error('Your browser does not support phone audio routing.');
      if (!audioSessionRouteModes.has(type)) throw new Error('Your browser does not support this phone audio route.');
      session.type = type;
      if (session.type !== type) throw new Error('The browser did not accept this audio route.');
      await refreshCallAudioOutputMenu();
      status.textContent = `Call audio set to ${label}.`;
    } catch (error) {
      status.textContent = error.message || `Could not switch to ${label.toLowerCase()}.`;
    }
  }
  async function setCallAudioOutputDevice(deviceId, label) {
    const status = document.getElementById('callAudioOutputStatus');
    try {
      const audio = document.getElementById('callRemoteAudio');
      if (typeof audio.setSinkId !== 'function') throw new Error('This browser cannot route audio to a selected device.');
      await audio.setSinkId(deviceId);
      await refreshCallAudioOutputMenu();
      status.textContent = `Call audio output set to ${label}.`;
    } catch (error) {
      status.textContent = error.message || `Could not select ${label}.`;
    }
  }
  async function setCallAudioOutputDefault() {
    const audio = document.getElementById('callRemoteAudio');
    try {
      if (typeof audio.setSinkId === 'function') {
        await audio.setSinkId('');
        if (audioSessionRouteModes.has('play-and-record')) navigator.audioSession.type = 'play-and-record';
      } else if (navigator.audioSession && typeof navigator.audioSession.type === 'string') {
        navigator.audioSession.type = audioSessionRouteModes.has('play-and-record') ? 'play-and-record' : 'auto';
        if (navigator.audioSession.type !== (audioSessionRouteModes.has('play-and-record') ? 'play-and-record' : 'auto')) {
          throw new Error('The browser did not accept the system default route.');
        }
      }
      else throw new Error('This browser cannot change the call audio output.');
      await refreshCallAudioOutputMenu();
      document.getElementById('callAudioOutputStatus').textContent = 'Call audio set to the system default.';
    } catch (error) {
      document.getElementById('callAudioOutputStatus').textContent = error.message || 'Could not use the system default audio output.';
    }
  }
  async function chooseCallAudioOutput() {
    try {
      const mediaDevices = navigator.mediaDevices;
      const audio = document.getElementById('callRemoteAudio');
      if (typeof mediaDevices?.selectAudioOutput !== 'function' || typeof audio.setSinkId !== 'function') {
        throw new Error('Your browser does not support the audio device picker.');
      }
      const device = await mediaDevices.selectAudioOutput();
      await audio.setSinkId(device.deviceId);
      await refreshCallAudioOutputMenu();
      document.getElementById('callAudioOutputStatus').textContent = `Call audio output set to ${device.label || 'the selected device'}.`;
    } catch (error) {
      document.getElementById('callAudioOutputStatus').textContent = error.message || 'Could not select an audio output.';
    }
  }

  function startRingback() {
    if (ringbackActive) return;
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (!AudioContextClass) return;
    try {
      ringbackContext ||= new AudioContextClass();
      ringbackActive = true;
      const screen = document.getElementById('callingScreen');
      if (screen) screen.dataset.ringbackActive = 'false';
      ringbackContext.resume().then(() => {
        if (!ringbackActive) return;
        const playPattern = () => {
          if (!ringbackActive) return stopRingback();
          const playBurst = (delay) => {
            [440, 480].forEach(frequency => {
              const oscillator = ringbackContext.createOscillator();
              const gain = ringbackContext.createGain();
              oscillator.type = 'sine';
              oscillator.frequency.value = frequency;
              gain.gain.setValueAtTime(0.0001, ringbackContext.currentTime + delay);
              gain.gain.exponentialRampToValueAtTime(0.055, ringbackContext.currentTime + delay + 0.035);
              gain.gain.setValueAtTime(0.055, ringbackContext.currentTime + delay + 0.28);
              gain.gain.exponentialRampToValueAtTime(0.0001, ringbackContext.currentTime + delay + 0.36);
              oscillator.connect(gain);
              gain.connect(ringbackContext.destination);
              oscillator.start(ringbackContext.currentTime + delay);
              oscillator.stop(ringbackContext.currentTime + delay + 0.38);
              ringbackOscillators.push(oscillator);
              oscillator.onended = () => { ringbackOscillators = ringbackOscillators.filter(item => item !== oscillator); };
            });
          };
          playBurst(0);
          playBurst(0.58);
          if (screen) screen.dataset.ringbackActive = 'true';
        };
        playPattern();
        ringbackTimer = setInterval(playPattern, 4000);
      }).catch(() => stopRingback());
    } catch (error) {
      stopRingback();
      console.info('Outgoing call ringback is unavailable:', error.message);
    }
  }
  function stopRingback() {
    ringbackActive = false;
    clearInterval(ringbackTimer);
    ringbackTimer = 0;
    ringbackOscillators.forEach(oscillator => { try { oscillator.stop(); } catch (_) {} });
    ringbackOscillators = [];
    const screen = document.getElementById('callingScreen');
    if (screen) screen.dataset.ringbackActive = 'false';
  }

  function startRingtone(preview = false) {
    if (!prefs.ringtone || ringtoneActive) return;
    ringtoneActive = true;
    if (prefs.tone === CUSTOM_RINGTONE_KEY) {
      playCustomRingtone(preview);
      return;
    }
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (!AudioContextClass) {
      ringtoneActive = false;
      if (preview) notify('Ringtone playback is not supported by this browser.', true);
      return;
    }
    try {
      ringtoneContext ||= new AudioContextClass();
      ringtoneContext.resume();
      const patterns = { classic: [660, 880, 660, 990], soft: [440, 554, 440, 554], chime: [523, 659, 784, 659] };
      let step = 0;
      const play = () => {
        if (!prefs.ringtone || (!activeCall && !preview)) return stopRingtone();
        const oscillator = ringtoneContext.createOscillator(); const gain = ringtoneContext.createGain();
        oscillator.frequency.value = patterns[prefs.tone]?.[step % 4] || 660;
        oscillator.type = 'sine'; gain.gain.value = 0.0001;
        oscillator.connect(gain); gain.connect(ringtoneContext.destination);
        const now = ringtoneContext.currentTime; gain.gain.exponentialRampToValueAtTime(0.12, now + 0.04); gain.gain.exponentialRampToValueAtTime(0.0001, now + 0.42);
        oscillator.start(now); oscillator.stop(now + 0.45); ringtoneOscillators.push(oscillator); step++;
        setTimeout(() => { ringtoneOscillators = ringtoneOscillators.filter(item => item !== oscillator); }, 500);
      };
      play(); ringtoneTimer = setInterval(play, 520);
    } catch (error) {
      ringtoneActive = false;
      if (preview) notify(`Unable to preview ringtone: ${error.message}`, true);
    }
  }
  async function playCustomRingtone(preview) {
    const generation = ++ringtoneGeneration;
    try {
      const saved = await loadCustomRingtone();
      if (!saved?.blob) throw new Error('Upload a custom ringtone first.');
      if (generation !== ringtoneGeneration || !prefs.ringtone || (!activeCall && !preview)) return;
      customRingtoneUrl = URL.createObjectURL(saved.blob);
      customRingtoneAudio = new Audio(customRingtoneUrl);
      customRingtoneAudio.loop = true;
      customRingtoneAudio.volume = 0.75;
      await customRingtoneAudio.play();
    } catch (error) {
      if (generation !== ringtoneGeneration) return;
      stopRingtone();
      notify(`Unable to play custom ringtone: ${error.message}`, true);
    }
  }
  function stopRingtone() {
    ringtoneGeneration++;
    ringtoneActive = false;
    clearInterval(ringtoneTimer); ringtoneTimer = 0;
    if (customRingtoneAudio) { customRingtoneAudio.pause(); customRingtoneAudio.src = ''; customRingtoneAudio = null; }
    if (customRingtoneUrl) { URL.revokeObjectURL(customRingtoneUrl); customRingtoneUrl = ''; }
    ringtoneOscillators.forEach(oscillator => { try { oscillator.stop(); } catch (_) {} }); ringtoneOscillators = [];
  }
  function startVibration() {
    if (!prefs.vibration || !navigator.vibrate || !userHasInteracted) return;
    if (navigator.vibrate([250, 350, 250]) === false) return;
    clearInterval(vibrationTimer);
    vibrationTimer = setInterval(() => navigator.vibrate([250, 350, 250]), 1800);
  }
  function stopVibration() {
    if (!vibrationTimer) return;
    clearInterval(vibrationTimer);
    vibrationTimer = 0;
    navigator.vibrate?.(0);
  }

  document.addEventListener('visibilitychange', () => { pageVisible = !document.hidden; if (pageVisible) pollIncoming(); });
  document.addEventListener('pointerdown', () => {
    userHasInteracted = true;
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (AudioContextClass) {
      try { ringtoneContext ||= new AudioContextClass(); ringtoneContext.resume(); } catch (_) {}
    }
  }, { once: true });
  document.addEventListener('keydown', () => { userHasInteracted = true; }, { once: true });
  function initializeCallingUi() {
    ensureUi();
    if (initialCallParams.has('incomingCall')) {
      const screen = document.getElementById('callingScreen');
      screen.hidden = false;
      screen.classList.add('audio-mode');
      document.getElementById('callName').textContent = 'Opening call…';
      document.getElementById('callStatusText').textContent = 'Connecting to your Calling account…';
    }
    if (USE_CLOUDFLARE_AUTH) {
      auth = createCloudflareAuth();
      auth.onAuthStateChanged(handleCallingAuthState);
      auth.restore().then(() => setInterval(pollIncoming, 1200));
      return;
    }
    if (!window.firebase?.apps?.length || typeof firebase.auth !== 'function') {
      document.getElementById('menuCalling').hidden = true;
      document.getElementById('callVoiceBtn').hidden = true; document.getElementById('callVideoBtn').hidden = true;
      if (initialCallParams.has('incomingCall')) {
        document.getElementById('callStatusText').textContent = 'Calling is unavailable on this page. Open the Bhavishya site and try again.';
      }
      console.error('Firebase Auth SDK is unavailable; calling UI disabled.'); return;
    }
    // Keep Calling's Firebase Auth session isolated from the site's default and Messenger auth sessions.
    const callingFirebaseApp = firebase.apps.find(app => app.name === 'calling-auth')
      || firebase.initializeApp(firebase.app().options, 'calling-auth');
    auth = callingFirebaseApp.auth();
    auth.onAuthStateChanged(handleCallingAuthState);
    setInterval(pollIncoming, 1200);
  }
  // The script is normally deferred, but it may also be loaded after DOMContentLoaded
  // by a cached page or an embedding flow. In either case, initialize the UI exactly once.
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', initializeCallingUi, { once: true });
  } else {
    initializeCallingUi();
  }
  async function handleCallingAuthState(user) {
    renderIdentity();
    if (user && !USE_CLOUDFLARE_AUTH) {
      const tokenClaims = (await user.getIdTokenResult().catch(() => null))?.claims || {};
      const usernameAccount = typeof tokenClaims.callingUsername === 'string';
      if (!user.emailVerified && !usernameAccount) {
        await auth.signOut();
        if (!document.getElementById('callingBackdrop').hidden) showAuthSetup();
        notify('The Google calling account must have a verified email.', true);
        return;
      }
    }
    if (user) { await syncProfile(); showCallingMainIfOpen(); if (!window.__callingProfileRefresh) window.__callingProfileRefresh = setInterval(syncProfile, 60000); }
    else {
      profile = null;
      if (initialCallParams.has('incomingCall')) {
        closeCall();
        openHub();
        document.getElementById('callingSubtitle').textContent = 'Sign in to Calling in this browser to answer.';
      } else {
        if (!document.getElementById('callingBackdrop').hidden) showAuthSetup();
        closeCall();
      }
    }
  }
  function showCallingMainIfOpen() { if (!document.getElementById('callingBackdrop').hidden) showCallingMain(); }
})();
