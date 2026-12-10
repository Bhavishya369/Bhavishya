(() => {
  'use strict';
  const API = String(window.PUSH_SERVER_URL || '').replace(/\/+$/, '');
  const PREF_KEY = 'bhavishya_calling_preferences_v1';
  const DEVICE_KEY = 'bhavishya_calling_device_id';
  const defaults = { notifications: true, ringtone: true, vibration: true, tone: 'classic' };
  let prefs = readPrefs();
  let auth = null;
  let profile = null;
  let awaitingEmailVerification = false;
  let activeCall = null;
  let selectedCallType = 'audio';
  let pollTimer = 0;
  let signalTimer = 0;
  let ringtoneTimer = 0;
  let vibrationTimer = 0;
  let callStartedAt = 0;
  let peer = null;
  let localStream = null;
  let remoteStream = null;
  let peerRestarted = false;
  let lastSignalIds = new Set();
  let pendingCandidates = [];
  let signalAfter = 0;
  let ringtoneContext = null;
  let ringtoneOscillators = [];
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
              <div><strong>Without typing an email</strong><p class="calling-muted">Continue with Google. Google still uses the email on that account.</p></div>
              <button class="calling-google" id="callingGoogle"><span aria-hidden="true">G</span> Continue with Google</button>
            </div>
            <div class="calling-divider"><span>OR</span></div>
            <div class="calling-choice-card">
              <div><strong>With email and password</strong><p class="calling-muted">Use a verified email and a secure password.</p></div>
              <button class="calling-primary" id="callingChooseEmail" type="button">Continue with email</button>
            </div>
          </div>
          <div id="callingEmailOptions" class="calling-login" hidden>
            <h3>Email calling account</h3>
            <p class="calling-muted">Choose whether you already have a calling account or need to create one.</p>
            <button class="calling-primary" id="callingEmailSignIn" type="button">I already have an account</button>
            <button class="calling-secondary" id="callingEmailCreate" type="button">Create a new account</button>
            <button class="calling-reset" id="callingEmailOptionsBack" type="button">Back to setup options</button>
          </div>
          <form id="callingEmailForm" class="calling-login" hidden>
            <div class="calling-field" id="callingNameField" hidden><label for="callingDisplayName">Display name</label><input id="callingDisplayName" type="text" maxlength="80" autocomplete="name" placeholder="Your name" aria-label="Your name"></div>
            <div class="calling-field"><label for="callingEmail">Email address</label><input id="callingEmail" type="email" maxlength="254" autocomplete="email" placeholder="you@example.com" aria-label="Email address" required></div>
            <div class="calling-field"><label for="callingPassword">Password</label><input id="callingPassword" type="password" minlength="12" autocomplete="current-password" placeholder="12 or more characters" aria-label="Password, at least 12 characters" required></div>
            <p id="callingPasswordHint" class="calling-muted">Use a long, unique password. Don’t reuse your messenger password.</p>
            <button class="calling-primary" id="callingEmailSubmit" type="submit">Sign in</button>
            <button class="calling-reset" id="callingForgot" type="button">Forgot password?</button>
            <button class="calling-reset" id="callingAuthBack" type="button">Back to email options</button>
          </form>
        </div>
        <div id="callingMain" class="calling-section" hidden>
          <div class="calling-identity"><img id="callingProfileImage" alt=""><div><strong id="callingProfileName"></strong><div class="calling-muted">Calling account connected</div></div><button id="callingSignOut" class="calling-reset">Sign out</button></div>
          <div class="calling-tabs"><button class="calling-secondary" data-call-tab="people">People</button><button class="calling-secondary" data-call-tab="history">History</button><button class="calling-secondary" data-call-tab="settings">This device</button></div>
          <section id="callingPeople" class="calling-section"><h3>People on Bhavishya Calling</h3><div id="callingUsers" class="calling-users"><div class="calling-empty">Loading calling accounts…</div></div></section>
          <section id="callingHistory" class="calling-section" hidden><h3>Recent calls</h3><div id="callingHistoryList" class="calling-history"></div></section>
          <section id="callingSettings" class="calling-section" hidden><h3>Calling notifications & ringtone</h3><div class="calling-settings">
            <div class="calling-setting"><label for="callNotifyToggle">Incoming call notifications on this device</label><input type="checkbox" id="callNotifyToggle"></div>
            <div class="calling-setting"><label for="callRingtoneToggle">Play ringtone on this device</label><input type="checkbox" id="callRingtoneToggle"></div>
            <div class="calling-setting"><label for="callVibrationToggle">Vibrate where supported</label><input type="checkbox" id="callVibrationToggle"></div>
            <div class="calling-setting"><label for="callToneSelect">Ringtone</label><select id="callToneSelect"><option value="classic">Orbit (original)</option><option value="soft">Soft pulse</option><option value="chime">Three note chime</option></select></div>
            <div class="calling-email-row"><button class="calling-secondary" id="callTonePreview">Preview ringtone</button><button class="calling-secondary" id="callSettingsReset">Restore defaults</button></div>
            <p class="calling-muted">Browser notifications require permission and may not arrive when a browser or device is fully closed. Push support varies by platform.</p>
          </div></section>
        </div>
      </section>`;
    const screen = document.createElement('div');
    screen.id = 'callingScreen'; screen.className = 'calling-call-screen'; screen.hidden = true;
    screen.innerHTML = `<video class="remote" id="callRemoteVideo" autoplay playsinline></video><video class="local" id="callLocalVideo" autoplay playsinline muted></video><audio id="callRemoteAudio" autoplay></audio><div class="call-copy"><img class="call-avatar" id="callAvatar" alt=""><h2 id="callName"></h2><p id="callStatusText">Connecting…</p></div><div class="call-controls"><button id="callMic" title="Mute microphone" aria-label="Mute microphone"><i class="fas fa-microphone"></i></button><button id="callSpeaker" title="Speaker output" aria-label="Speaker output"><i class="fas fa-volume-up"></i></button><button id="callCamera" title="Turn camera off" aria-label="Turn camera off"><i class="fas fa-video"></i></button><button id="callSwitchCamera" title="Switch camera" aria-label="Switch camera"><i class="fas fa-camera-rotate"></i></button><button class="accept" id="callAccept" title="Accept call" aria-label="Accept call"><i class="fas fa-phone"></i></button><button class="end" id="callEnd" title="End call" aria-label="End call"><i class="fas fa-phone-slash"></i></button></div>`;
    document.body.append(backdrop, screen);
    bindUi(backdrop);
  }

  function bindUi(backdrop) {
    const $ = id => document.getElementById(id);
    $('callingClose').onclick = closeHub;
    backdrop.addEventListener('click', event => { if (event.target === backdrop) closeHub(); });
    $('callingGoogle').onclick = async () => {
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
    $('callingChooseEmail').onclick = showEmailOptions;
    $('callingEmailSignIn').onclick = () => showEmailForm(false);
    $('callingEmailCreate').onclick = () => showEmailForm(true);
    $('callingEmailOptionsBack').onclick = showMethodChoice;
    $('callingAuthBack').onclick = showEmailOptions;
    $('callingForgot').onclick = async () => {
      const email = $('callingEmail').value.trim();
      if (!email) return notify('Enter your email first.', true);
      try { await auth.sendPasswordResetEmail(email); notify('Password reset email sent.'); }
      catch (error) { notify(authError(error), true); }
    };
    $('callingEmailForm').onsubmit = async event => {
      event.preventDefault();
      const email = $('callingEmail').value.trim();
      const password = $('callingPassword').value;
      const name = $('callingDisplayName').value.trim();
      try {
        if ($('callingEmailForm').dataset.mode === 'create') {
          if (password.length < 12) throw new Error('Use a password with at least 12 characters.');
          const result = await auth.createUserWithEmailAndPassword(email, password);
          if (name) await result.user.updateProfile({ displayName: name });
          await result.user.sendEmailVerification();
          awaitingEmailVerification = true;
          await auth.signOut();
          showEmailForm(false);
          notify('Check your email to verify the calling account, then sign in here.');
          document.getElementById('callingPasswordHint').textContent = 'After verifying your email, sign in here to start calling.';
          document.getElementById('callingEmailSubmit').textContent = 'Sign in';
        } else {
          const result = await auth.signInWithEmailAndPassword(email, password);
          await result.user.reload();
          if (!result.user.emailVerified) {
            await auth.signOut();
            throw new Error('Verify your email first. Open the verification link, then sign in again.');
          }
          awaitingEmailVerification = false;
        }
      } catch (error) { notify(authError(error), true); }
    };
    $('callingSignOut').onclick = async () => {
      if (activeCall) await endCall();
      await api('/calling/profile/device', { method: 'DELETE', body: { deviceId: deviceId() } }).catch(error => console.warn('Calling device unregister failed:', error.message));
      await auth.signOut();
    };
    document.querySelectorAll('[data-call-tab]').forEach(button => button.onclick = () => showTab(button.dataset.callTab));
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
    $('callTonePreview').onclick = () => { startRingtone(true); setTimeout(stopRingtone, 3500); };
    $('callSettingsReset').onclick = () => { prefs = { ...defaults }; persistPrefs(); updateSettingsUi(); syncProfile(); notify('Calling preferences restored.'); };
    $('callMic').onclick = toggleMic;
    $('callCamera').onclick = toggleCamera;
    $('callSwitchCamera').onclick = switchCamera;
    $('callSpeaker').onclick = toggleSpeaker;
    $('callAccept').onclick = () => respondIncoming('accept');
    $('callEnd').onclick = endCall;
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
  function showEmailForm(create) {
    document.getElementById('callingMethodChoice').hidden = true;
    document.getElementById('callingEmailOptions').hidden = true;
    const form = document.getElementById('callingEmailForm');
    form.hidden = false; form.dataset.mode = create ? 'create' : 'signin';
    document.getElementById('callingNameField').hidden = !create;
    document.getElementById('callingPassword').setAttribute('autocomplete', create ? 'new-password' : 'current-password');
    document.getElementById('callingPassword').minLength = create ? 12 : 6;
    document.getElementById('callingPassword').placeholder = create ? '12 or more characters' : 'Your calling account password';
    document.getElementById('callingPasswordHint').textContent = create
      ? 'Use at least 12 characters and a password you do not use elsewhere.'
      : 'Use the password for your calling account.';
    document.getElementById('callingEmailSubmit').textContent = create ? 'Create calling account' : 'Sign in';
  }
  function showMethodChoice() {
    document.getElementById('callingMethodChoice').hidden = false;
    document.getElementById('callingEmailOptions').hidden = true;
    document.getElementById('callingEmailForm').hidden = true;
    document.getElementById('callingTitle').textContent = 'Set up Calling';
    document.getElementById('callingSubtitle').textContent = 'Choose either setup option to continue.';
  }
  function showEmailOptions() {
    document.getElementById('callingMethodChoice').hidden = true;
    document.getElementById('callingEmailOptions').hidden = false;
    document.getElementById('callingEmailForm').hidden = true;
    document.getElementById('callingTitle').textContent = 'Set up with email';
    document.getElementById('callingSubtitle').textContent = 'Sign in or create an email calling account.';
  }
  function persistPrefs() { localStorage.setItem(PREF_KEY, JSON.stringify(prefs)); }
  function updateSettingsUi() {
    const notifyToggle = document.getElementById('callNotifyToggle');
    if (!notifyToggle) return;
    notifyToggle.checked = !!prefs.notifications;
    document.getElementById('callRingtoneToggle').checked = !!prefs.ringtone;
    document.getElementById('callVibrationToggle').checked = !!prefs.vibration;
    document.getElementById('callToneSelect').value = prefs.tone;
  }

  async function api(path, options = {}) {
    if (!API) throw new Error('Calling backend URL is not configured.');
    const user = auth?.currentUser;
    if (!user) throw new Error('Sign in to your calling account first.');
    const token = await user.getIdToken();
    const response = await fetch(`${API}${path}`, {
      method: options.method || 'GET',
      headers: { Authorization: `Bearer ${token}`, ...(options.body ? { 'Content-Type': 'application/json' } : {}) },
      body: options.body ? JSON.stringify(options.body) : undefined
    });
    const result = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(result.error || `Calling request failed (${response.status})`);
    return result;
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
    if (label) label.textContent = user ? `Calling · ${user.displayName || user.email || 'Account'}` : 'Calling · Sign in with Google';
    const name = document.getElementById('callingProfileName');
    const image = document.getElementById('callingProfileImage');
    if (name && user) name.textContent = user.displayName || user.email || 'Calling account';
    if (image && user) { image.src = user.photoURL || ''; image.hidden = !user.photoURL; }
  }
  function showEmailAuth() {
    document.getElementById('callingAuth').hidden = false;
    document.getElementById('callingMain').hidden = true;
    if (awaitingEmailVerification) {
      showEmailForm(false);
      document.getElementById('callingPasswordHint').textContent = 'Verify your email from the link we sent, then sign in here.';
      document.getElementById('callingTitle').textContent = 'Verify your email';
      document.getElementById('callingSubtitle').textContent = 'Email calling account setup';
    } else showMethodChoice();
  }
  function showCallingMain() {
    document.getElementById('callingAuth').hidden = true;
    document.getElementById('callingMain').hidden = false;
    document.getElementById('callingTitle').textContent = 'Bhavishya Calling';
    document.getElementById('callingSubtitle').textContent = 'Private voice and video calls';
    renderIdentity(); updateSettingsUi();
    loadPeople(); loadHistory();
  }
  function closeHub() { document.getElementById('callingBackdrop').hidden = true; }
  async function openHub(type) {
    ensureUi();
    if (type) selectedCallType = type;
    document.getElementById('callingBackdrop').hidden = false;
    if (!auth?.currentUser) showEmailAuth();
    else {
      showCallingMain();
      if (type) showTab('people');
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
      await syncProfile();
      const { call } = await api('/calling/calls', { method: 'POST', body: { recipientUid: user.uid, type } });
      activeCall = call;
      closeHub(); renderCallScreen(call, false); startCallPolling();
    } catch (error) { notify(error.message, true); }
  }
  function renderCallScreen(call, incoming) {
    const screen = document.getElementById('callingScreen');
    const otherIsCaller = call.callerUid !== auth.currentUser.uid;
    const name = otherIsCaller ? call.callerName : call.recipientName;
    const photo = otherIsCaller ? call.callerPhoto : call.recipientPhoto;
    screen.hidden = false; screen.classList.toggle('video-mode', call.type === 'video'); screen.classList.toggle('audio-mode', call.type !== 'video');
    document.getElementById('callName').textContent = name || 'Bhavishya user';
    document.getElementById('callAvatar').src = photo || '';
    document.getElementById('callStatusText').textContent = incoming ? `Incoming ${call.type} call` : call.status === 'accepted' ? 'Connecting…' : 'Calling…';
    document.getElementById('callAccept').hidden = !incoming;
    document.getElementById('callCamera').hidden = call.type !== 'video';
    document.getElementById('callSwitchCamera').hidden = call.type !== 'video';
    if (incoming) { startRingtone(); startVibration(); }
  }
  function startCallPolling() {
    clearInterval(pollTimer); clearInterval(signalTimer);
    pollTimer = setInterval(pollCall, 1300);
    pollCall();
  }
  async function pollCall() {
    if (!activeCall || !auth?.currentUser) return;
    try {
      const { call } = await api(`/calling/calls/${encodeURIComponent(activeCall.callId)}`);
      activeCall = call;
      if (call.status === 'accepted') {
        stopRingtone(); stopVibration();
        if (!peer) {
          try { await initializePeer(call, call.callerUid === auth.currentUser.uid); }
          catch (error) {
            document.getElementById('callStatusText').textContent = error.message || 'Could not access microphone or camera';
            await api(`/calling/calls/${call.callId}/end`, { method: 'POST', body: {} }).catch(() => {});
            setTimeout(() => closeCall(), 1200);
            return;
          }
        }
        document.getElementById('callingScreen').classList.add('connected');
        if (!callStartedAt) callStartedAt = Date.now();
        const seconds = Math.floor((Date.now() - callStartedAt) / 1000);
        document.getElementById('callStatusText').textContent = `${connectionLabel()} · ${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
        document.getElementById('callAccept').hidden = true;
      } else if (['rejected', 'ended', 'missed', 'cancelled'].includes(call.status)) {
        const message = call.status === 'rejected' ? 'Call declined' : call.status === 'missed' ? 'Call unanswered' : call.status === 'cancelled' ? 'Call cancelled' : 'Call ended';
        document.getElementById('callStatusText').textContent = message;
        setTimeout(() => closeCall(message), 1100);
        clearInterval(pollTimer);
      }
      if (call.status === 'accepted') await pollSignals();
    } catch (error) {
      document.getElementById('callStatusText').textContent = error.message || 'Connection interrupted';
    }
  }
  function connectionLabel() {
    const state = peer?.connectionState || 'connecting';
    return state === 'connected' ? 'Connected' : state === 'disconnected' ? 'Reconnecting…' : state === 'failed' ? 'Network connection failed' : 'Connecting…';
  }
  async function initializePeer(call, caller) {
    const [{ iceServers }] = await Promise.all([api('/calling/ice')]);
    peer = new RTCPeerConnection({ iceServers, iceCandidatePoolSize: 4 });
    try { localStream = await navigator.mediaDevices.getUserMedia({ audio: true, video: call.type === 'video' }); }
    catch (error) { peer.close(); peer = null; throw error; }
    remoteStream = new MediaStream();
    localStream.getTracks().forEach(track => peer.addTrack(track, localStream));
    peer.ontrack = event => {
      event.streams[0]?.getTracks().forEach(track => { if (!remoteStream.getTracks().some(existing => existing.id === track.id)) remoteStream.addTrack(track); });
      document.getElementById('callRemoteVideo').srcObject = remoteStream;
      document.getElementById('callRemoteVideo').muted = true;
      document.getElementById('callRemoteAudio').srcObject = remoteStream;
      document.getElementById('callRemoteVideo').play().catch(() => {});
      document.getElementById('callRemoteAudio').play().catch(() => {});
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
    clearInterval(signalTimer); signalTimer = setInterval(pollSignals, 800); pollSignals();
  }
  async function pollSignals() {
    if (!peer || !activeCall) return;
    try {
      const { signals = [] } = await api(`/calling/calls/${activeCall.callId}/signals`);
      for (const signal of signals) {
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
  }
  async function pollIncoming() {
    if (!auth?.currentUser || activeCall || !pageVisible) return;
    try {
      const { calls = [] } = await api('/calling/incoming');
      const call = calls.find(item => item.status === 'ringing' && !incomingIds.has(item.callId));
      if (!call) return;
      incomingIds.add(call.callId); activeCall = call;
      renderCallScreen(call, true);
      if (window.location.search.includes('incomingCall=')) history.replaceState(null, '', `${location.pathname}${location.hash}`);
      if (prefs.notifications && 'Notification' in window && Notification.permission === 'granted' && document.hidden) {
        try { new Notification(`${call.callerName} is calling`, { body: `Incoming ${call.type} call`, icon: call.callerPhoto || undefined, tag: call.callId }); } catch (_) {}
      }
      startCallPolling();
    } catch (error) { console.warn('Incoming call check failed:', error.message); }
  }
  async function respondIncoming(action) {
    if (!activeCall) return;
    stopRingtone(); stopVibration();
    try {
      const { call } = await api(`/calling/calls/${activeCall.callId}/respond`, { method: 'POST', body: { action } });
      activeCall = call;
      if (action === 'accept') {
        document.getElementById('callAccept').hidden = true;
        await initializePeer(call, false);
        pollCall();
      } else closeCall('Call declined');
    } catch (error) {
      await api(`/calling/calls/${activeCall.callId}/end`, { method: 'POST', body: {} }).catch(() => {});
      notify(error.message, true); closeCall('Call unavailable');
    }
  }
  async function endCall() {
    if (!activeCall) return closeCall('Call ended');
    try { await api(`/calling/calls/${activeCall.callId}/end`, { method: 'POST', body: {} }); } catch (_) {}
    closeCall('Call ended');
  }
  function closeCall(message = 'Call ended') {
    stopRingtone(); stopVibration(); clearInterval(pollTimer); clearInterval(signalTimer);
    if (peer) { peer.ontrack = null; peer.onicecandidate = null; peer.close(); peer = null; }
    localStream?.getTracks().forEach(track => track.stop()); localStream = null;
    remoteStream?.getTracks().forEach(track => track.stop()); remoteStream = null;
    ['callLocalVideo', 'callRemoteVideo', 'callRemoteAudio'].forEach(id => { const el = document.getElementById(id); if (el) el.srcObject = null; });
    const screen = document.getElementById('callingScreen'); if (screen) { screen.hidden = true; screen.classList.remove('connected'); }
    activeCall = null; callStartedAt = 0; lastSignalIds.clear(); pendingCandidates = []; peerRestarted = false;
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
    try {
      const devices = await navigator.mediaDevices.enumerateDevices();
      const cameras = devices.filter(device => device.kind === 'videoinput');
      if (cameras.length < 2 || !localStream || !peer) return;
      const current = localStream.getVideoTracks()[0];
      const index = cameras.findIndex(device => device.deviceId === current.getSettings().deviceId);
      const next = cameras[(index + 1) % cameras.length];
      const stream = await navigator.mediaDevices.getUserMedia({ video: { deviceId: { exact: next.deviceId } }, audio: false });
      const track = stream.getVideoTracks()[0];
      const sender = peer.getSenders().find(item => item.track?.kind === 'video');
      await sender?.replaceTrack(track); localStream.removeTrack(current); current.stop(); localStream.addTrack(track);
      document.getElementById('callLocalVideo').srcObject = localStream;
    } catch (error) { notify(error.message || 'Unable to switch camera.', true); }
  }
  async function toggleSpeaker() {
    const audio = document.getElementById('callRemoteAudio');
    if (typeof audio.setSinkId !== 'function') return notify('Speaker output selection is not supported by this browser.');
    try {
      const devices = await navigator.mediaDevices.enumerateDevices();
      const outputs = devices.filter(device => device.kind === 'audiooutput');
      if (outputs.length < 2) return notify('No alternate audio output is available.');
      await audio.setSinkId(outputs.find(device => device.deviceId !== audio.sinkId)?.deviceId || 'default');
    } catch (error) { notify(error.message, true); }
  }

  function startRingtone(preview = false) {
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (!prefs.ringtone || ringtoneTimer || !AudioContextClass) return;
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
    } catch (_) {}
  }
  function stopRingtone() { clearInterval(ringtoneTimer); ringtoneTimer = 0; ringtoneOscillators.forEach(oscillator => { try { oscillator.stop(); } catch (_) {} }); ringtoneOscillators = []; }
  function startVibration() { if (prefs.vibration && navigator.vibrate) { navigator.vibrate([250, 350, 250]); vibrationTimer = setInterval(() => navigator.vibrate([250, 350, 250]), 1800); } }
  function stopVibration() { clearInterval(vibrationTimer); vibrationTimer = 0; navigator.vibrate?.(0); }

  document.addEventListener('visibilitychange', () => { pageVisible = !document.hidden; if (pageVisible) pollIncoming(); });
  document.addEventListener('pointerdown', () => {
    const AudioContextClass = window.AudioContext || window.webkitAudioContext;
    if (AudioContextClass) {
      try { ringtoneContext ||= new AudioContextClass(); ringtoneContext.resume(); } catch (_) {}
    }
  }, { once: true });
  document.addEventListener('DOMContentLoaded', () => {
    ensureUi();
    if (!window.firebase?.apps?.length || typeof firebase.auth !== 'function') {
      document.getElementById('menuCalling').hidden = true;
      document.getElementById('callVoiceBtn').hidden = true; document.getElementById('callVideoBtn').hidden = true;
      console.error('Firebase Auth SDK is unavailable; calling UI disabled.'); return;
    }
    auth = firebase.auth();
    auth.onAuthStateChanged(async user => {
      renderIdentity();
      if (user && !user.emailVerified) {
        await auth.signOut();
        if (!document.getElementById('callingBackdrop').hidden) showEmailAuth();
        notify('Verify your calling account email, then sign in again.', true);
        return;
      }
      if (user) { awaitingEmailVerification = false; await syncProfile(); showCallingMainIfOpen(); if (!window.__callingProfileRefresh) window.__callingProfileRefresh = setInterval(syncProfile, 60000); }
      else { profile = null; if (!document.getElementById('callingBackdrop').hidden) showEmailAuth(); closeCall(); }
    });
    setInterval(pollIncoming, 1600);
    if (new URLSearchParams(location.search).has('incomingCall')) {
      openHub();
      document.getElementById('callingSubtitle').textContent = 'Sign in to receive this call.';
    }
  });
  function showCallingMainIfOpen() { if (!document.getElementById('callingBackdrop').hidden) showCallingMain(); }
})();
