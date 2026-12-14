'use strict';

const fs = require('node:fs');
const http = require('node:http');
const path = require('node:path');
const { chromium } = require('playwright-core');

const root = __dirname;
const users = {
  alice: { uid: 'smokeAlice00000000000000000001', name: 'Alice', token: 'smoke-alice' },
  bob: { uid: 'smokeBob0000000000000000000001', name: 'Bob', token: 'smoke-bob' }
};
const profiles = new Map();
const calls = new Map();
const signals = new Map();
const busyUsers = new Set();
let nextCall = 1;
let nextSignal = 1;

function findChrome() {
  const candidates = [
    process.env.CHROME_PATH,
    process.env['ProgramFiles(x86)'] && path.join(process.env['ProgramFiles(x86)'], 'Google', 'Chrome', 'Application', 'chrome.exe'),
    process.env.ProgramFiles && path.join(process.env.ProgramFiles, 'Google', 'Chrome', 'Application', 'chrome.exe'),
    process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, 'Google', 'Chrome', 'Application', 'chrome.exe'),
    '/usr/bin/google-chrome',
    '/usr/bin/chromium',
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
  ].filter(Boolean);
  return candidates.find(candidate => fs.existsSync(candidate));
}

function json(res, status, value) {
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(value));
}

async function readJson(req) {
  let raw = '';
  for await (const chunk of req) raw += chunk;
  return raw ? JSON.parse(raw) : {};
}

function fixtureHtml(role, origin) {
  const user = users[role];
  if (!user) return null;
  const bootstrap = `
    (() => {
      const currentUser = {
        uid: ${JSON.stringify(user.uid)},
        displayName: ${JSON.stringify(user.name)},
        photoURL: '',
        getIdToken: async () => ${JSON.stringify(user.token)},
        getIdTokenResult: async () => ({ claims: { callingUsername: 'smoke-test' } })
      };
      const auth = {
        currentUser,
        onAuthStateChanged(callback) { queueMicrotask(() => callback(currentUser)); },
        signOut: async () => {}
      };
      window.PUSH_SERVER_URL = ${JSON.stringify(origin)};
      const defaultApp = { name: '[DEFAULT]', options: {}, auth: () => auth };
      window.firebase = {
        apps: [defaultApp],
        app(name) {
          const app = name ? this.apps.find(item => item.name === name) : defaultApp;
          if (!app) throw new Error(`Firebase app not initialized: ${name}`);
          return app;
        },
        initializeApp(options, name) {
          const existing = this.apps.find(item => item.name === name);
          if (existing) return existing;
          const app = { name, options, auth: () => auth };
          this.apps.push(app);
          return app;
        },
        auth: () => auth
      };
    })();`;
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Calling browser smoke test</title>
  <link rel="stylesheet" href="/calling.css">
</head>
<body>
  <button id="menuCalling" type="button">Calling</button>
  <span id="menuCallingLabel"></span>
  <button id="callVoiceBtn" type="button">Start voice call</button>
  <button id="callVideoBtn" type="button">Start video call</button>
  <script>${bootstrap}</script>
  <script src="/calling.js"></script>
</body>
</html>`;
}

function makeServer() {
  return http.createServer(async (req, res) => {
    try {
      const url = new URL(req.url, 'http://127.0.0.1');
      if (url.pathname === '/fixture') {
        const html = fixtureHtml(url.searchParams.get('user'), `http://${req.headers.host}`);
        if (!html) return res.writeHead(400).end('Unknown test user');
        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store' });
        return res.end(html);
      }
      if (url.pathname === '/calling.js' || url.pathname === '/calling.css') {
        const file = path.join(root, url.pathname.slice(1));
        res.writeHead(200, {
          'Content-Type': url.pathname.endsWith('.js') ? 'text/javascript; charset=utf-8' : 'text/css; charset=utf-8',
          'Cache-Control': 'no-store'
        });
        return res.end(fs.readFileSync(file));
      }
      if (url.pathname === '/favicon.ico') return res.writeHead(204).end();
      if (url.pathname === '/__test/status' && req.method === 'GET') {
        return json(res, 200, {
          profiles: profiles.size,
          calls: [...calls.values()].map(call => ({ callId: call.callId, status: call.status }))
        });
      }

      const user = Object.values(users).find(item => req.headers.authorization === `Bearer ${item.token}`);
      if (!user) {
        console.error('Mock API auth missing or unknown:', req.method, url.pathname, req.headers.authorization ? 'header-present' : 'header-missing');
        return json(res, 401, { error: 'Test auth required' });
      }
      const parts = url.pathname.split('/').filter(Boolean);
      const callId = parts[2] ? decodeURIComponent(parts[2]) : '';

      if (url.pathname === '/calling/profile' && req.method === 'POST') {
        const body = await readJson(req);
        const profile = { uid: user.uid, name: user.name, photoURL: '', devices: body.deviceId ? [body.deviceId] : [] };
        profiles.set(user.uid, profile);
        return json(res, 200, { profile });
      }
      if (url.pathname === '/calling/users' && req.method === 'GET') {
        return json(res, 200, { users: [...profiles.values()].filter(item => item.uid !== user.uid) });
      }
      if (url.pathname === '/calling/history' && req.method === 'GET') return json(res, 200, { calls: [] });
      if (url.pathname === '/calling/incoming' && req.method === 'GET') {
        const incoming = [...calls.values()].filter(call => call.recipientUid === user.uid && call.status === 'ringing');
        return json(res, 200, { calls: incoming });
      }
      if (parts[0] === 'calling' && parts[1] === 'calls' && parts.length === 4 && parts[3] === 'ringing' && req.method === 'POST') {
        const call = calls.get(callId);
        if (!call || call.recipientUid !== user.uid || call.status !== 'ringing') return json(res, 409, { error: 'Call unavailable' });
        call.recipientRingingAt ||= Date.now();
        call.updatedAt = Date.now();
        return json(res, 200, { call });
      }
      if (url.pathname === '/calling/ice' && req.method === 'GET') return json(res, 200, { iceServers: [] });
      if (url.pathname === '/calling/calls' && req.method === 'POST') {
        const body = await readJson(req);
        const recipient = profiles.get(body.recipientUid);
        if (!profiles.has(user.uid) || !recipient) return json(res, 404, { error: 'Both test profiles must be ready' });
        if (busyUsers.has(body.recipientUid)) return json(res, 409, { error: 'Recipient is already on another call' });
        if (!['audio', 'video'].includes(body.type)) return json(res, 400, { error: 'Invalid call type' });
        const call = {
          callId: `smoke-call-${nextCall++}`,
          callerUid: user.uid,
          callerName: user.name,
          callerPhoto: '',
          recipientUid: recipient.uid,
          recipientName: recipient.name,
          recipientPhoto: '',
          type: body.type,
          status: 'ringing',
          createdAt: Date.now(),
          updatedAt: Date.now(),
          expiresAt: Date.now() + 45000
        };
        calls.set(call.callId, call);
        signals.set(call.callId, []);
        return json(res, 201, { call });
      }
      if (parts[0] === 'calling' && parts[1] === 'calls' && parts.length === 4 && parts[3] === 'respond' && req.method === 'POST') {
        const call = calls.get(callId);
        const body = await readJson(req);
        if (!call || call.recipientUid !== user.uid || call.status !== 'ringing') return json(res, 409, { error: 'Call unavailable' });
        if (!['accept', 'reject'].includes(body.action)) return json(res, 400, { error: 'Invalid call response' });
        call.status = body.action === 'accept' ? 'accepted' : 'rejected';
        call.updatedAt = Date.now();
        return json(res, 200, { call });
      }
      if (parts[0] === 'calling' && parts[1] === 'calls' && parts.length === 4 && parts[3] === 'end' && req.method === 'POST') {
        const call = calls.get(callId);
        if (!call || ![call.callerUid, call.recipientUid].includes(user.uid)) return json(res, 404, { error: 'Call unavailable' });
        call.status = call.status === 'ringing' && call.callerUid === user.uid ? 'cancelled' : 'ended';
        call.updatedAt = Date.now();
        return json(res, 200, { call });
      }
      if (parts[0] === 'calling' && parts[1] === 'calls' && parts.length === 4 && parts[3] === 'signals') {
        const call = calls.get(callId);
        if (!call || ![call.callerUid, call.recipientUid].includes(user.uid)) return json(res, 404, { error: 'Call unavailable' });
        if (req.method === 'POST') {
          const body = await readJson(req);
          if (call.status !== 'accepted') return json(res, 409, { error: 'Call is not active' });
          if (!['offer', 'answer', 'candidate'].includes(body.kind) || !body.payload) return json(res, 400, { error: 'Invalid signal' });
          if (body.kind === 'offer' && user.uid !== call.callerUid || body.kind === 'answer' && user.uid !== call.recipientUid) {
            return json(res, 403, { error: 'Invalid signaling participant' });
          }
          const signal = { id: `smoke-signal-${nextSignal++}`, fromUid: user.uid, kind: body.kind, payload: body.payload, createdAt: Date.now() };
          signals.get(callId).push(signal);
          return json(res, 201, { id: signal.id });
        }
        if (req.method === 'GET') {
          const after = Number(url.searchParams.get('after')) || 0;
          const received = signals.get(callId).filter(signal => signal.fromUid !== user.uid && signal.createdAt > after);
          return json(res, 200, { signals: received });
        }
      }
      if (parts[0] === 'calling' && parts[1] === 'calls' && parts.length === 3 && req.method === 'GET') {
        const call = calls.get(callId);
        if (!call || ![call.callerUid, call.recipientUid].includes(user.uid)) return json(res, 404, { error: 'Call unavailable' });
        return json(res, 200, { call });
      }
      return json(res, 404, { error: `No mock route for ${req.method} ${url.pathname}` });
    } catch (error) {
      console.error('Mock API request failed:', error.message);
      return json(res, 500, { error: error.message || 'Mock calling server failed' });
    }
  });
}

async function assertNoMobileOverlap(page, label) {
  const boxes = await page.evaluate(() => {
    const copy = document.querySelector('.calling-call-screen .call-copy');
    const controls = document.querySelector('.calling-call-screen .call-controls');
    if (!copy || !controls) return null;
    const a = copy.getBoundingClientRect();
    const b = controls.getBoundingClientRect();
    return {
      copy: { left: a.left, right: a.right, top: a.top, bottom: a.bottom },
      controls: { left: b.left, right: b.right, top: b.top, bottom: b.bottom }
    };
  });
  if (!boxes) throw new Error(`${label}: call layout elements are missing`);
  const overlap = boxes.copy.left < boxes.controls.right &&
    boxes.copy.right > boxes.controls.left &&
    boxes.copy.top < boxes.controls.bottom &&
    boxes.copy.bottom > boxes.controls.top;
  if (overlap) throw new Error(`${label}: call details overlap controls: ${JSON.stringify(boxes)}`);
}

async function assertIncomingCallControls(page, label) {
  const controls = await page.evaluate(() => {
    const buttons = [...document.querySelectorAll('.calling-call-screen .call-controls button')];
    const visible = buttons.filter(button => !button.hidden && getComputedStyle(button).display !== 'none');
    const positions = ['callAccept', 'callDecline'].map(id => {
      const button = document.getElementById(id);
      const icon = button.querySelector('i');
      const buttonBox = button.getBoundingClientRect();
      const iconBox = icon.getBoundingClientRect();
      return {
        id,
        width: buttonBox.width,
        height: buttonBox.height,
        centerOffsetX: Math.abs((buttonBox.left + buttonBox.right) / 2 - (iconBox.left + iconBox.right) / 2),
        centerOffsetY: Math.abs((buttonBox.top + buttonBox.bottom) / 2 - (iconBox.top + iconBox.bottom) / 2),
        label: button.textContent.trim()
      };
    });
    return { visible: visible.map(button => button.id), positions };
  });
  if (controls.visible.join(',') !== 'callAccept,callDecline') {
    throw new Error(`${label}: expected only accept and decline actions, got ${controls.visible.join(',')}`);
  }
  for (const button of controls.positions) {
    if (Math.abs(button.width - button.height) > 1 || button.centerOffsetX > 2 || button.centerOffsetY > 2 || button.label) {
      throw new Error(`${label}: incoming ${button.id} is not a centered icon-only circle: ${JSON.stringify(button)}`);
    }
  }
}

async function assertEnableMediaButtonBox(page, label) {
  const style = await page.locator('#callEnableMedia').evaluate(button => {
    const computed = getComputedStyle(button);
    const box = button.getBoundingClientRect();
    return {
      width: box.width,
      height: box.height,
      borderStyle: computed.borderStyle,
      borderWidth: parseFloat(computed.borderWidth),
      borderColor: computed.borderColor,
      backgroundImage: computed.backgroundImage,
      boxShadow: computed.boxShadow
    };
  });
  if (style.width === 0 || style.height === 0 || style.borderStyle !== 'solid' || style.borderWidth < 2
    || style.borderColor === 'rgba(0, 0, 0, 0)' || style.backgroundImage === 'none' || style.boxShadow === 'none') {
    throw new Error(`${label}: microphone enable button is missing its visible box: ${JSON.stringify(style)}`);
  }
}

async function assertDesktopVideoLayout(page, label) {
  const layout = await page.evaluate(() => {
    const video = document.querySelector('#callRemoteVideo');
    const controls = document.querySelector('#callingScreen .call-controls');
    const box = controls.getBoundingClientRect();
    return {
      objectFit: getComputedStyle(video).objectFit,
      controlsPosition: getComputedStyle(controls).position,
      controlsBottom: innerHeight - box.bottom,
      controlsCenter: (box.left + box.right) / 2
    };
  });
  if (layout.objectFit !== 'contain' || layout.controlsPosition !== 'absolute'
    || Math.abs(layout.controlsBottom - 32) > 1 || Math.abs(layout.controlsCenter - 640) > 1) {
    throw new Error(`${label}: desktop video layout should preserve the full frame and anchor controls at bottom center: ${JSON.stringify(layout)}`);
  }
}

async function assertEndCallButtonIsRed(page, label) {
  const background = await page.locator('#callEnd').evaluate(button => getComputedStyle(button).backgroundColor);
  if (background !== 'rgb(229, 72, 91)') {
    throw new Error(`${label}: end-call button should have a red background, got ${background}`);
  }
}

async function assertAudioOutputSelector(page, label) {
  const outputButton = page.locator('#callOutput');
  if (!await outputButton.isVisible()) throw new Error(`${label}: audio output control is missing from the connected call`);
  await outputButton.click();
  await page.locator('#callAudioOutputMenu').waitFor({ state: 'visible' });

  const support = await page.evaluate(() => ({
    sink: typeof document.getElementById('callRemoteAudio').setSinkId === 'function',
    audioSession: !document.getElementById('callAudioRouteEarpiece').hidden || !document.getElementById('callAudioRouteSpeaker').hidden,
    picker: !document.getElementById('callChooseAudioOutput').hidden,
    defaultVisible: !document.getElementById('callAudioOutputDefault').hidden,
    outputs: [...(document.getElementById('callAudioOutputDevices')?.children || [])].length,
    status: document.getElementById('callAudioOutputStatus')?.textContent || ''
  }));
  const hasSelection = support.sink || support.audioSession;
  if (support.sink && !support.outputs && !support.picker && !support.defaultVisible) {
    throw new Error(`${label}: the browser reported audio output support but listed no output choices`);
  }
  if (!hasSelection && !support.status.includes('does not support')) {
    throw new Error(`${label}: unsupported audio output selection was not explained to the user`);
  }
  if (!support.audioSession && !support.status.toLowerCase().includes('phone earpiece')) {
    throw new Error(`${label}: the unavailable phone earpiece route was not explained to the user (status=${JSON.stringify(support.status)}, support=${JSON.stringify(support)})`);
  }

  const listedOutput = page.locator('#callAudioOutputDevices button').first();
  if (await listedOutput.count()) {
    const expectedSink = await listedOutput.getAttribute('data-sink-id');
    await listedOutput.click();
    await page.waitForFunction(() => document.getElementById('callAudioOutputStatus')?.textContent.startsWith('Call audio output set to'));
    const selectedSink = await page.locator('#callRemoteAudio').evaluate(audio => audio.sinkId);
    if (selectedSink !== expectedSink) throw new Error(`${label}: selecting an available output did not route the remote audio`);
  }

  const earpieceVisible = await page.locator('#callAudioRouteEarpiece').isVisible();
  if (earpieceVisible) {
    await page.locator('#callAudioRouteEarpiece').click();
    const earpieceResult = await page.evaluate(() => ({
      mode: navigator.audioSession?.type,
      status: document.getElementById('callAudioOutputStatus')?.textContent
    }));
    if (earpieceResult.mode !== 'play-and-record') {
      throw new Error(`${label}: phone earpiece route was not selected (mode=${earpieceResult.mode}; status=${earpieceResult.status})`);
    }
    if (await page.locator('#callAudioRouteSpeaker').isVisible()) {
      await page.locator('#callAudioRouteSpeaker').click();
      const speakerMode = await page.evaluate(() => navigator.audioSession?.type);
      if (speakerMode !== 'playback') throw new Error(`${label}: speaker route was not selected`);
    }
  }
  if (await page.locator('#callAudioOutputDefault').isVisible()) {
    await page.locator('#callAudioOutputDefault').click();
    await page.waitForFunction(() => document.getElementById('callAudioOutputStatus')?.textContent.includes('system default'));
  }
  await page.locator('#callAudioOutputClose').click();
  await page.locator('#callAudioOutputMenu').waitFor({ state: 'hidden' });
}

async function waitForConnection(page, label) {
  await page.waitForFunction(() => {
    const status = document.getElementById('callStatusText')?.textContent || '';
    const remoteAudio = document.getElementById('callRemoteAudio')?.srcObject;
    return status.startsWith('Connected') && remoteAudio?.getAudioTracks().some(track => track.readyState === 'live');
  }, null, { timeout: 30000 }).catch(async error => {
    const status = await page.locator('#callStatusText').textContent().catch(() => '(missing)');
    const remoteTracks = await page.locator('#callRemoteAudio').evaluate(element => element.srcObject?.getTracks().map(track => `${track.kind}:${track.readyState}`) || []).catch(() => []);
    throw new Error(`${label}: WebRTC did not connect (status=${status}, remoteTracks=${remoteTracks.join(',') || 'none'}). ${error.message}`);
  });
}

async function waitForProfiles(origin) {
  const deadline = Date.now() + 10000;
  while (Date.now() < deadline) {
    const response = await fetch(`${origin}/__test/status`);
    if ((await response.json()).profiles === 2) return;
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  throw new Error('Both mock Calling profiles did not initialize');
}

async function runBusyRecipientTest(alice) {
  busyUsers.add(users.bob.uid);
  try {
    await alice.locator('#callVoiceBtn').click();
    await alice.locator('#callingBackdrop:not([hidden])').waitFor({ state: 'visible' });
    await alice.getByRole('button', { name: 'Voice call Bob' }).click();
    await alice.waitForFunction(
      () => document.getElementById('callingStatus')?.textContent === 'Bob is on another call',
      null,
      { timeout: 5000 }
    );
    const createdCalls = await (await fetch('http://127.0.0.1:' + new URL(alice.url()).port + '/__test/status')).json();
    if (createdCalls.calls.length) throw new Error('A call was created even though Bob was busy');
    console.log('PASS busy recipient: caller sees “Bob is on another call” and no call is created');
  } finally {
    busyUsers.delete(users.bob.uid);
    await alice.locator('#callingClose').click().catch(() => {});
  }
}

async function startRingingCall(alice, bob) {
  await alice.locator('#callVoiceBtn').click();
  await alice.locator('#callingBackdrop:not([hidden])').waitFor({ state: 'visible' });
  await alice.getByRole('button', { name: 'Voice call Bob' }).click();
  await alice.locator('#callStatusText').waitFor({ state: 'visible' });
  await bob.locator('#callingScreen.incoming').waitFor({ state: 'visible', timeout: 15000 });
}

async function runDeclineSyncTest(alice, bob) {
  await startRingingCall(alice, bob);
  await bob.locator('#callDecline').click();
  await bob.locator('#callingScreen').waitFor({ state: 'hidden' });
  await alice.waitForFunction(
    () => document.getElementById('callStatusText')?.textContent === 'Call declined',
    null,
    { timeout: 7000 }
  );
  await alice.locator('#callingScreen').waitFor({ state: 'hidden', timeout: 4000 });
  console.log('PASS decline sync: recipient declines and caller receives Call declined; both call screens close');
}

async function runCancelSyncTest(alice, bob) {
  await startRingingCall(alice, bob);
  for (const [label, page] of [['Alice', alice], ['Bob', bob]]) {
    const endButton = page.locator('#callEnd');
    if (await endButton.isDisabled()) throw new Error(`${label}: End Call stayed disabled while the call was ringing`);
  }
  await alice.locator('#callEnd').click();
  await alice.locator('#callingScreen').waitFor({ state: 'hidden' });
  await bob.waitForFunction(
    () => document.getElementById('callStatusText')?.textContent === 'Call cancelled',
    null,
    { timeout: 7000 }
  );
  await bob.locator('#callingScreen').waitFor({ state: 'hidden', timeout: 4000 });
  console.log('PASS cancel sync: caller cancels while ringing and recipient receives Call cancelled; both call screens close');
}

async function runCall(alice, bob, type) {
  const buttonId = type === 'audio' ? '#callVoiceBtn' : '#callVideoBtn';
  const name = type === 'audio' ? 'Voice call Bob' : 'Video call Bob';
  await alice.locator(buttonId).click();
  await alice.locator('#callingBackdrop:not([hidden])').waitFor({ state: 'visible' });
  await alice.getByRole('button', { name }).click();
  await alice.locator('#callStatusText').waitFor({ state: 'visible' });
  await alice.waitForFunction(() => document.getElementById('callStatusText')?.textContent === 'Calling…', null, { timeout: 5000 });
  await bob.locator('#callingScreen.incoming').waitFor({ state: 'visible', timeout: 15000 });
  await alice.waitForFunction(() => document.getElementById('callStatusText')?.textContent === 'Ringing…', null, { timeout: 5000 });
  await alice.waitForFunction(() => document.getElementById('callingScreen')?.dataset.ringbackActive === 'true', null, { timeout: 5000 });
  await bob.setViewportSize({ width: 320, height: 480 });
  await assertNoMobileOverlap(bob, `${type} incoming 320x480`);
  await assertIncomingCallControls(bob, `${type} incoming 320x480`);
  await bob.locator('#callAccept').click();
  await Promise.all([
    waitForConnection(alice, `${type} Alice`),
    waitForConnection(bob, `${type} Bob`)
  ]);
  const ringbackStopped = await alice.locator('#callingScreen').evaluate(screen => screen.dataset.ringbackActive === 'false');
  if (!ringbackStopped) throw new Error(`${type}: outgoing ringback continued after the recipient accepted`);
  if (await alice.locator('#callEnableMedia').isVisible() || await bob.locator('#callEnableMedia').isVisible()) {
    throw new Error(`${type}: microphone permission was already granted but the enable-media button is still visible`);
  }
  await Promise.all([
    assertEndCallButtonIsRed(alice, `${type} caller`),
    assertEndCallButtonIsRed(bob, `${type} callee`)
  ]);

  for (const [label, page] of [['Alice', alice], ['Bob', bob]]) {
    await page.setViewportSize({ width: 390, height: 844 });
    await assertNoMobileOverlap(page, `${type} ${label} 390x844`);
    await page.setViewportSize({ width: 320, height: 480 });
    await assertNoMobileOverlap(page, `${type} ${label} 320x480`);
  }

  for (const [label, page] of [['Alice', alice], ['Bob', bob]]) {
    await page.locator('#callSpeaker').click();
    const muted = await page.locator('#callRemoteAudio').evaluate(audio => audio.muted);
    const muteLabel = await page.locator('#callSpeaker').getAttribute('aria-label');
    if (!muted || muteLabel !== 'Unmute speaker') throw new Error(`${type} ${label}: speaker mute did not mute remote call audio`);
    await page.locator('#callSpeaker').click();
    const unmuted = await page.locator('#callRemoteAudio').evaluate(audio => !audio.muted);
    if (!unmuted) throw new Error(`${type} ${label}: speaker unmute did not restore remote call audio`);
  }
  await assertAudioOutputSelector(alice, `${type} Alice`);
  if (type === 'video') {
    await Promise.all([alice, bob].map(page => page.waitForFunction(() => {
      const stream = document.getElementById('callRemoteVideo')?.srcObject;
      return stream?.getVideoTracks().some(track => track.readyState === 'live');
    }, null, { timeout: 10000 })));
    for (const [label, page] of [['Alice', alice], ['Bob', bob]]) {
      await page.setViewportSize({ width: 1280, height: 800 });
      await assertDesktopVideoLayout(page, `video ${label} desktop`);
    }
  }

  for (const [label, page] of [['Alice', alice], ['Bob', bob]]) {
    if (await page.locator('#callEnd').isDisabled()) {
      throw new Error(`${type} ${label}: End Call remained disabled after media connected`);
    }
  }
  await alice.locator('#callEnd').click();
  await Promise.all([
    alice.locator('#callingScreen').waitFor({ state: 'hidden' }),
    bob.locator('#callingScreen').waitFor({ state: 'hidden', timeout: 7000 })
  ]);
  console.log(`PASS ${type} call: two browsers connected; remote ${type === 'video' ? 'audio/video' : 'audio'} tracks live; no mobile overlap at 390x844 or 320x480`);
}

async function runPermissionDeniedCall(alice, bob, origin) {
  await bob.evaluate(() => {
    Object.defineProperty(navigator.mediaDevices, 'getUserMedia', {
      configurable: true,
      value: () => Promise.reject(new DOMException('Permission denied', 'NotAllowedError'))
    });
  });
  await alice.locator('#callVoiceBtn').click();
  await alice.locator('#callingBackdrop:not([hidden])').waitFor({ state: 'visible' });
  await alice.getByRole('button', { name: 'Voice call Bob' }).click();
  await bob.locator('#callingScreen.incoming').waitFor({ state: 'visible', timeout: 15000 });
  await bob.locator('#callAccept').click();
  await bob.locator('#callEnableMedia:not([hidden])').waitFor({ state: 'visible', timeout: 10000 });
  if (await alice.locator('#callEnableMedia').isVisible()) {
    throw new Error('The caller with granted media permissions should not need the enable-media button');
  }
  await assertEnableMediaButtonBox(bob, 'permission-denied callee');
  await bob.locator('#callEnableMedia').click();
  await bob.waitForFunction(() => document.getElementById('callStatusText')?.textContent.includes('access is blocked'), null, { timeout: 5000 });
  await new Promise(resolve => setTimeout(resolve, 1800));

  const state = await (await fetch(`${origin}/__test/status`)).json();
  const call = state.calls[state.calls.length - 1];
  if (call?.status !== 'accepted') throw new Error(`Permission denial unexpectedly changed call status to ${call?.status || 'missing'}`);
  if (!await bob.locator('#callingScreen').isVisible() || !await bob.locator('#callEnd').isVisible()) {
    throw new Error('Permission denial unexpectedly closed the accepted call');
  }
  if (!await bob.locator('#callStatusText').textContent().then(text => text.includes('access is blocked'))) {
    throw new Error('Permission-denied guidance did not persist during call polling');
  }
  console.log('PASS permission-denied call: remains accepted with retry/end controls; no automatic decline');

  await bob.locator('#callEnd').click();
  await Promise.all([
    alice.locator('#callingScreen').waitFor({ state: 'hidden' }),
    bob.locator('#callingScreen').waitFor({ state: 'hidden', timeout: 7000 })
  ]);
}

async function main() {
  const chromePath = findChrome();
  if (!chromePath) throw new Error('Chrome was not found. Set CHROME_PATH to a Chrome executable.');

  const server = makeServer();
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolve);
  });
  const origin = `http://127.0.0.1:${server.address().port}`;
  const browsers = [];
  const pages = [];
  const pageErrors = [];
  const browserDiagnostics = [];
  const headed = process.argv.includes('--headed');

  try {
    for (const role of ['alice', 'bob']) {
      const browser = await chromium.launch({
        executablePath: chromePath,
        headless: !headed,
        args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream', '--autoplay-policy=no-user-gesture-required']
      });
      browsers.push(browser);
      const context = await browser.newContext({ viewport: { width: 390, height: 844 } });
      await context.grantPermissions(['microphone', 'camera'], { origin });
      const page = await context.newPage();
      page.on('pageerror', error => pageErrors.push(`${role}: ${error.message}`));
      page.on('console', message => {
        if (message.type() === 'error' || message.type() === 'warning') browserDiagnostics.push(`${role} ${message.type()}: ${message.text()}`);
      });
      page.on('response', response => {
        if (response.status() >= 400) browserDiagnostics.push(`${role} response ${response.status()}: ${response.url()}`);
      });
      page.on('requestfailed', request => browserDiagnostics.push(`${role} request failed: ${request.url()} (${request.failure()?.errorText || 'unknown'})`));
      pages.push(page);
      await page.goto(`${origin}/fixture?user=${role}`, { waitUntil: 'domcontentloaded' });
    }

    console.log(`Running isolated browser call test using ${chromePath}${headed ? ' (headed)' : ' (headless)'}`);
    await Promise.all(pages.map((page, index) => page.waitForFunction(() => Boolean(document.getElementById('menuCallingLabel')?.textContent), null, { timeout: 10000 }).catch(() => {
      throw new Error(`${index === 0 ? 'Alice' : 'Bob'} Calling profile did not initialize`);
    })));
    await waitForProfiles(origin).catch(error => {
      throw new Error(`${error.message}${browserDiagnostics.length ? `\n${browserDiagnostics.join('\n')}` : ''}`);
    });
    await runBusyRecipientTest(pages[0]);
    await runDeclineSyncTest(pages[0], pages[1]);
    await runCancelSyncTest(pages[0], pages[1]);
    await runCall(pages[0], pages[1], 'audio');
    await runCall(pages[0], pages[1], 'video');
    await runPermissionDeniedCall(pages[0], pages[1], origin);
    if (pageErrors.length) throw new Error(`Browser JavaScript errors:\n${pageErrors.join('\n')}`);
    console.log('Calling smoke test passed. The test used a local mock API and fake media devices; no production accounts or services were used.');
  } finally {
    await Promise.all(browsers.map(browser => browser.close().catch(() => {})));
    await new Promise(resolve => server.close(resolve));
  }
}

main().catch(error => {
  console.error(error.stack || error.message || String(error));
  process.exitCode = 1;
});
