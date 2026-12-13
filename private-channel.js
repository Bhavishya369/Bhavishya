(() => {
  const channelId = new URLSearchParams(window.location.search).get('channel') ||
    localStorage.getItem('user_channel') ||
    '';
  const username = localStorage.getItem('chat_username') || 'Guest';
  const apiBase = String(window.PUSH_SERVER_URL || '').replace(/\/+$/, '');
  const encoder = new TextEncoder();
  const decoder = new TextDecoder();
  const sessionPrefix = `private_channel_${channelId}_`;
  const seenMessageIds = new Set();
  const panels = [
    'enterPanel',
    'setupPanel',
    'setupOtpPanel',
    'forgotPanel',
    'recoveryOtpPanel',
    'resetPanel'
  ];

  let pendingSetup = null;
  let recoveryResetToken = '';
  let recoveryMetadata = null;
  let roomToken = '';
  let roomKey = null;
  let latestCreatedAt = '';
  let latestMessageId = '';
  let pollTimer = null;
  let pollInProgress = false;

  const byId = id => document.getElementById(id);
  const statusElement = byId('statusMessage');

  function renderLinkedMessageText(element, value) {
    const messageText = typeof value === 'string' ? value : '';
    const urlPattern = /https?:\/\/[^\s<>"']+|www\.[^\s<>"']+/gi;
    const fragment = document.createDocumentFragment();
    let cursor = 0;

    for (const match of messageText.matchAll(urlPattern)) {
      const matchedUrl = match[0];
      const trailingPunctuation = matchedUrl.match(/[.,!?;:]+$/)?.[0] || '';
      const linkText = matchedUrl.slice(0, matchedUrl.length - trailingPunctuation.length);
      const start = match.index;
      fragment.appendChild(document.createTextNode(messageText.slice(cursor, start)));

      const href = /^www\./i.test(linkText) ? `https://${linkText}` : linkText;
      let parsedUrl;
      try {
        parsedUrl = new URL(href);
      } catch (error) {
        parsedUrl = null;
      }

      if (parsedUrl && (parsedUrl.protocol === 'http:' || parsedUrl.protocol === 'https:')) {
        const link = document.createElement('a');
        link.href = parsedUrl.href;
        link.target = '_blank';
        link.rel = 'noopener noreferrer';
        link.textContent = linkText;
        fragment.appendChild(link);
      } else {
        fragment.appendChild(document.createTextNode(linkText));
      }
      if (trailingPunctuation) fragment.appendChild(document.createTextNode(trailingPunctuation));
      cursor = start + matchedUrl.length;
    }

    fragment.appendChild(document.createTextNode(messageText.slice(cursor)));
    element.replaceChildren(fragment);
  }

  function showStatus(message, kind = '') {
    statusElement.textContent = message;
    statusElement.dataset.kind = kind;
  }

  function showPanel(panelId) {
    panels.forEach(id => { byId(id).hidden = id !== panelId; });
    byId('gate').hidden = panelId === 'chatPanel';
    byId('chatPanel').hidden = panelId !== 'chatPanel';
    showStatus('');
  }

  function bindOtpBoxes(groupId, valueId) {
    const group = byId(groupId);
    const digits = [...group.querySelectorAll('[data-otp-digit]')];
    const valueInput = byId(valueId);
    const syncValue = () => {
      valueInput.value = digits.map(input => input.value).join('').replace(/\D/g, '').slice(0, 6);
    };
    const fillFrom = (startIndex, value) => {
      const numbers = value.replace(/\D/g, '').slice(0, 6 - startIndex);
      digits.slice(startIndex).forEach(input => { input.value = ''; });
      [...numbers].forEach((digit, offset) => {
        digits[startIndex + offset].value = digit;
      });
      syncValue();
      const nextIndex = Math.min(startIndex + numbers.length, digits.length - 1);
      digits[nextIndex].focus();
      digits[nextIndex].select();
    };

    digits.forEach((input, index) => {
      input.addEventListener('input', () => {
        const entered = input.value.replace(/\D/g, '');
        if (entered.length > 1) {
          fillFrom(index, entered);
          return;
        }
        input.value = entered.slice(-1);
        syncValue();
        if (input.value && index < digits.length - 1) digits[index + 1].focus();
      });
      input.addEventListener('paste', event => {
        const pasted = event.clipboardData?.getData('text') || '';
        if (!pasted) return;
        event.preventDefault();
        fillFrom(index, pasted);
      });
      input.addEventListener('keydown', event => {
        if (event.key === 'Backspace' && !input.value && index > 0) {
          event.preventDefault();
          digits[index - 1].value = '';
          syncValue();
          digits[index - 1].focus();
        } else if (event.key === 'ArrowLeft' && index > 0) {
          event.preventDefault();
          digits[index - 1].focus();
        } else if (event.key === 'ArrowRight' && index < digits.length - 1) {
          event.preventDefault();
          digits[index + 1].focus();
        }
      });
    });

    return {
      clear() {
        digits.forEach(input => { input.value = ''; });
        valueInput.value = '';
      },
      sync: syncValue
    };
  }

  const setupOtpBoxes = bindOtpBoxes('setupOtpBoxes', 'setupOtp');
  const recoveryOtpBoxes = bindOtpBoxes('recoveryOtpBoxes', 'recoveryOtp');
  const resendTimers = new WeakMap();

  function startResendCountdown(button, purpose, seconds = 120) {
    const label = button.querySelector('[data-resend-label]');
    const storageKey = `${sessionPrefix}${purpose}_otp_resend_until`;
    const requestedDeadline = Date.now() + Math.max(0, Number(seconds) || 0) * 1000;
    let deadline = requestedDeadline;
    try {
      deadline = Math.max(deadline, Number(localStorage.getItem(storageKey)) || 0);
      localStorage.setItem(storageKey, String(deadline));
    } catch (error) {}

    const previousTimer = resendTimers.get(button);
    if (previousTimer) clearInterval(previousTimer);

    let timer = null;
    const update = () => {
      const remaining = Math.max(0, Math.ceil((deadline - Date.now()) / 1000));
      button.disabled = remaining > 0;
      if (label) {
        const minutes = Math.floor(remaining / 60);
        const secondsLeft = String(remaining % 60).padStart(2, '0');
        label.textContent = remaining ? `Resend code in ${minutes}:${secondsLeft}` : 'Resend code';
      }
      button.setAttribute('aria-label', remaining
        ? `Resend code available in ${remaining} seconds`
        : 'Resend verification code');
      if (!remaining) {
        if (timer) clearInterval(timer);
        resendTimers.delete(button);
        delete button.dataset.resendCooldown;
        try { localStorage.removeItem(storageKey); } catch (error) {}
      } else {
        button.dataset.resendCooldown = 'true';
      }
    };

    update();
    if (button.disabled) {
      timer = setInterval(update, 1000);
      resendTimers.set(button, timer);
    }
  }

  function bytesToBase64Url(bytes) {
    let binary = '';
    bytes.forEach(byte => { binary += String.fromCharCode(byte); });
    return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
  }

  function base64UrlToBytes(value) {
    const base64 = value.replace(/-/g, '+').replace(/_/g, '/');
    const binary = atob(base64 + '='.repeat((4 - base64.length % 4) % 4));
    return Uint8Array.from(binary, character => character.charCodeAt(0));
  }

  async function derivePasswordParts(password, salt) {
    const material = await crypto.subtle.importKey(
      'raw',
      encoder.encode(password),
      'PBKDF2',
      false,
      ['deriveBits']
    );
    const bits = new Uint8Array(await crypto.subtle.deriveBits({
      name: 'PBKDF2',
      salt,
      iterations: 310000,
      hash: 'SHA-256'
    }, material, 512));
    const encryptionKey = await crypto.subtle.importKey(
      'raw',
      bits.slice(0, 32),
      { name: 'AES-GCM' },
      false,
      ['encrypt', 'decrypt']
    );
    return { encryptionKey, verifier: bytesToBase64Url(bits.slice(32)) };
  }

  async function wrapKey(rawKey, wrappingKey) {
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const ciphertext = await crypto.subtle.encrypt(
      { name: 'AES-GCM', iv },
      wrappingKey,
      rawKey
    );
    return {
      iv: bytesToBase64Url(iv),
      ciphertext: bytesToBase64Url(new Uint8Array(ciphertext))
    };
  }

  async function unwrapKey(wrappedKey, wrappingKey) {
    return new Uint8Array(await crypto.subtle.decrypt(
      { name: 'AES-GCM', iv: base64UrlToBytes(wrappedKey.iv) },
      wrappingKey,
      base64UrlToBytes(wrappedKey.ciphertext)
    ));
  }

  async function api(path, { method = 'GET', body, token } = {}) {
    if (!apiBase) throw new Error('Private channel service URL is missing.');
    const headers = {};
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (token) headers.Authorization = `Bearer ${token}`;

    let response;
    try {
      response = await fetch(`${apiBase}${path}`, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body)
      });
    } catch (error) {
      throw new Error('Private channel service is unreachable. Please try again later.');
    }

    let result = {};
    try {
      result = await response.json();
    } catch (error) {
      if (response.ok) throw new Error('Private channel service returned an invalid response.');
    }
    if (!response.ok) {
      const error = new Error(result.error || `Request failed (${response.status}).`);
      error.retryAfterSeconds = Number(result.retryAfterSeconds) || 0;
      throw error;
    }
    return result;
  }

  function saveRoomSession(token, key) {
    roomToken = token;
    roomKey = key;
    sessionStorage.setItem(`${sessionPrefix}token`, token);
    sessionStorage.setItem(`${sessionPrefix}key`, bytesToBase64Url(key));
  }

  function restoreRoomSession() {
    const token = sessionStorage.getItem(`${sessionPrefix}token`);
    const key = sessionStorage.getItem(`${sessionPrefix}key`);
    if (!token || !key) return false;
    roomToken = token;
    roomKey = base64UrlToBytes(key);
    return true;
  }

  function returnToMessenger() {
    // Prevent the setup page's pagehide handler from clearing a valid unlock.
    showPanel('enterPanel');
    window.location.replace('login.html?private-channel=1');
  }

  async function openRoom(token, wrappedRoomKey, passwordKey) {
    const unlockedKey = await unwrapKey(wrappedRoomKey, passwordKey);
    saveRoomSession(token, unlockedKey);
    let escrowWarning = '';
    try {
      await api('/private-channels/key-escrow', {
        method: 'POST',
        token,
        body: { channelId, roomKey: bytesToBase64Url(unlockedKey) }
      });
    } catch (error) {
      console.error('Unable to save private channel recovery key:', error.message);
      escrowWarning = 'This channel opened, but email password recovery could not be enabled.';
    }
    if (escrowWarning) sessionStorage.setItem('private_channel_escrow_warning', escrowWarning);
    returnToMessenger();
  }

  function renderMessage(message) {
    if (!message || typeof message.id !== 'string' || seenMessageIds.has(message.id)) return;
    seenMessageIds.add(message.id);
    const emptyState = byId('messageList').querySelector('.empty-state');
    if (emptyState) emptyState.remove();

    const item = document.createElement('article');
    item.className = `message${message.name === username ? ' own' : ''}`;
    const sender = document.createElement('div');
    sender.className = 'message-name';
    sender.textContent = message.name || 'Member';
    const text = document.createElement('div');
    text.className = 'message-text';
    renderLinkedMessageText(text, message.text || '');
    const time = document.createElement('div');
    time.className = 'message-time';
    time.textContent = new Date(Number(message.timestamp) || Date.now()).toLocaleString([], {
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit'
    });
    item.append(sender, text, time);
    byId('messageList').appendChild(item);
    byId('messageList').scrollTop = byId('messageList').scrollHeight;
  }

  async function decryptMessage(record) {
    const plaintext = await crypto.subtle.decrypt(
      { name: 'AES-GCM', iv: base64UrlToBytes(record.iv) },
      await crypto.subtle.importKey('raw', roomKey, { name: 'AES-GCM' }, false, ['decrypt']),
      base64UrlToBytes(record.ciphertext)
    );
    return JSON.parse(decoder.decode(plaintext));
  }

  async function syncMessages() {
    if (pollInProgress || !roomToken || !roomKey) return;
    pollInProgress = true;
    try {
      const result = await api(
        `/private-channels/messages?channelId=${encodeURIComponent(channelId)}&after=${encodeURIComponent(latestCreatedAt)}&afterId=${encodeURIComponent(latestMessageId)}`,
        { token: roomToken }
      );
      for (const record of result.messages || []) {
        try {
          const message = await decryptMessage(record);
          renderMessage(message);
          if (record.created_at && (!latestCreatedAt || record.created_at > latestCreatedAt ||
            (record.created_at === latestCreatedAt && record.message_id > latestMessageId))) {
            latestCreatedAt = record.created_at;
            latestMessageId = record.message_id;
          }
        } catch (error) {
          console.error('Unable to decrypt private channel message:', error);
          showStatus('A message could not be decrypted. Check that you entered the correct channel password.', 'error');
        }
      }
      if (!seenMessageIds.size) {
        const emptyState = document.createElement('p');
        emptyState.className = 'empty-state';
        emptyState.textContent = 'No messages yet. Send the first one.';
        byId('messageList').appendChild(emptyState);
      }
    } catch (error) {
      if (/authorization expired/i.test(error.message)) {
        stopPolling();
        roomToken = '';
        roomKey = null;
        sessionStorage.removeItem(`${sessionPrefix}token`);
        sessionStorage.removeItem(`${sessionPrefix}key`);
        showPanel('enterPanel');
      }
      showStatus(error.message, 'error');
    } finally {
      pollInProgress = false;
    }
  }

  function stopPolling() {
    if (pollTimer) clearInterval(pollTimer);
    pollTimer = null;
  }

  async function startChat() {
    stopPolling();
    latestCreatedAt = '';
    latestMessageId = '';
    seenMessageIds.clear();
    byId('messageList').replaceChildren();
    byId('currentUsername').textContent = username;
    byId('chatTitle').textContent = `Private channel ${channelId.toUpperCase()}`;
    showPanel('chatPanel');
    await syncMessages();
    if (roomToken) pollTimer = setInterval(syncMessages, 3000);
  }

  async function unlockRoom(password) {
    const challenge = await api('/private-channels/challenge', {
      method: 'POST',
      body: { channelId }
    });
    const salt = base64UrlToBytes(challenge.salt);
    const passwordParts = await derivePasswordParts(password, salt);
    const access = await api('/private-channels/access', {
      method: 'POST',
      body: { channelId, passwordVerifier: passwordParts.verifier }
    });
    await openRoom(access.token, access.channel.passwordWrappedKey, passwordParts.encryptionKey);
    return true;
  }

  byId('enterForm').addEventListener('submit', async event => {
    event.preventDefault();
    const password = byId('roomPassword').value;
    const button = byId('enterForm').querySelector('button');
    button.disabled = true;
    showStatus('Checking password…');
    try {
      await unlockRoom(password);
      byId('roomPassword').value = '';
    } catch (error) {
      showStatus(error.message === 'Incorrect private channel password.'
        ? 'Password is incorrect or this channel has not been set up yet.'
        : error.message, 'error');
    } finally {
      button.disabled = false;
    }
  });

  byId('showSetupButton').addEventListener('click', () => showPanel('setupPanel'));

  document.querySelectorAll('[data-toggle-password]').forEach(button => {
    button.addEventListener('click', () => {
      const input = byId(button.dataset.togglePassword);
      const showing = input.type === 'password';
      input.type = showing ? 'text' : 'password';
      const passwordLabel = input.id === 'roomPassword' || input.id === 'setupPassword'
        ? 'channel password'
        : input.id === 'newRoomPassword'
          ? 'new channel password'
          : input.id === 'newRoomPasswordConfirm'
            ? 'new password confirmation'
            : 'password confirmation';
      button.setAttribute('aria-label', `${showing ? 'Hide' : 'Show'} ${passwordLabel}`);
      button.title = `${showing ? 'Hide' : 'Show'} password`;
      button.innerHTML = showing
        ? '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12Z"/><circle cx="12" cy="12" r="3"/></svg>'
        : '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m3 3 18 18M10.6 10.6a2 2 0 0 0 2.8 2.8"/><path d="M9.9 5.2A10.8 10.8 0 0 1 12 5c6.4 0 10 7 10 7a15.7 15.7 0 0 1-3.1 3.8M6.2 6.2C3.5 8 2 12 2 12s3.6 7 10 7a10 10 0 0 0 4-.8"/></svg>';
    });
  });

  byId('setupForm').addEventListener('submit', async event => {
    event.preventDefault();
    const email = byId('setupEmail').value.trim().toLowerCase();
    const password = byId('setupPassword').value;
    if (password !== byId('setupPasswordConfirm').value) {
      showStatus('The passwords do not match.', 'error');
      return;
    }
    if (password.length < 8) {
      showStatus('Choose a channel password with at least 8 characters.', 'error');
      return;
    }

    const button = byId('setupForm').querySelector('button[type="submit"]');
    button.disabled = true;
    showStatus('Sending verification code…');
    try {
      await api('/private-channels/setup/request-otp', {
        method: 'POST',
        body: { channelId, email }
      });
      pendingSetup = { email, password };
      setupOtpBoxes.clear();
      showPanel('setupOtpPanel');
      startResendCountdown(byId('resendSetupCodeButton'), 'setup');
      showStatus('Verification code sent. Check your email.', 'success');
    } catch (error) {
      showStatus(error.message, 'error');
    } finally {
      button.disabled = false;
    }
  });

  byId('setupOtpForm').addEventListener('submit', async event => {
    event.preventDefault();
    if (!pendingSetup) return;
    setupOtpBoxes.sync();
    let channelCreated = false;
    const button = byId('setupOtpForm').querySelector('button');
    button.disabled = true;
    showStatus('Verifying email…');
    try {
      const verification = await api('/private-channels/recovery/verify', {
        method: 'POST',
        body: {
          channelId,
          code: byId('setupOtp').value.trim(),
          purpose: 'setup',
          email: pendingSetup.email
        }
      });
      const passwordSalt = crypto.getRandomValues(new Uint8Array(16));
      const roomKeyBytes = crypto.getRandomValues(new Uint8Array(32));
      const passwordParts = await derivePasswordParts(pendingSetup.password, passwordSalt);
      const setupPassword = pendingSetup.password;
      const setupEmail = pendingSetup.email;
      const result = await api('/private-channels/setup', {
        method: 'POST',
        body: {
          channelId,
          setupToken: verification.resetToken,
          email: setupEmail,
          passwordSalt: bytesToBase64Url(passwordSalt),
          passwordVerifier: passwordParts.verifier,
          passwordWrappedKey: await wrapKey(roomKeyBytes, passwordParts.encryptionKey),
          roomKey: bytesToBase64Url(roomKeyBytes)
        }
      });
      pendingSetup = null;
      if (!result.created) {
        showPanel('enterPanel');
        showStatus('This channel is already set up. Enter its existing password.', 'error');
        return;
      }
      channelCreated = true;
      await unlockRoom(setupPassword);
    } catch (error) {
      if (channelCreated) {
        showPanel('enterPanel');
        showStatus('Channel created. Enter the password you just chose to open it.', 'error');
      } else {
        showStatus(error.message, 'error');
      }
    } finally {
      button.disabled = false;
    }
  });

  byId('resendSetupCodeButton').addEventListener('click', async event => {
    const button = event.currentTarget;
    if (!pendingSetup) return;
    button.disabled = true;
    showStatus('Sending a new verification code…');
    try {
      await api('/private-channels/setup/request-otp', {
        method: 'POST',
        body: { channelId, email: pendingSetup.email }
      });
      setupOtpBoxes.clear();
      startResendCountdown(button, 'setup', 120);
      showStatus('A new code was sent. Use the latest email; older codes no longer work.', 'success');
    } catch (error) {
      if (error.retryAfterSeconds > 0) startResendCountdown(button, 'setup', error.retryAfterSeconds);
      showStatus(error.message, 'error');
    } finally {
      if (button.dataset.resendCooldown !== 'true') button.disabled = false;
    }
  });

  async function startAfterSetup(token, key) {
    saveRoomSession(token, key);
    returnToMessenger();
  }

  byId('forgotPasswordButton').addEventListener('click', () => showPanel('forgotPanel'));

  byId('sendRecoveryCodeButton').addEventListener('click', async event => {
    const button = event.currentTarget;
    button.disabled = true;
    showStatus('Sending verification code…');
    try {
      await api('/private-channels/recovery/request', {
        method: 'POST',
        body: { channelId }
      });
      recoveryOtpBoxes.clear();
      showPanel('recoveryOtpPanel');
      startResendCountdown(byId('resendRecoveryCodeButton'), 'recovery');
      showStatus('If the channel is set up, a verification code has been sent to its recovery email.', 'success');
    } catch (error) {
      showStatus(error.message, 'error');
    } finally {
      button.disabled = false;
    }
  });

  byId('recoveryOtpForm').addEventListener('submit', async event => {
    event.preventDefault();
    recoveryOtpBoxes.sync();
    const button = byId('recoveryOtpForm').querySelector('button');
    button.disabled = true;
    showStatus('Verifying email…');
    try {
      const verification = await api('/private-channels/recovery/verify', {
        method: 'POST',
        body: { channelId, code: byId('recoveryOtp').value.trim(), purpose: 'recovery' }
      });
      recoveryResetToken = verification.resetToken;
      recoveryMetadata = await api(
        `/private-channels/recovery/metadata?channelId=${encodeURIComponent(channelId)}`,
        { token: recoveryResetToken }
      );
      showPanel('resetPanel');
    } catch (error) {
      showStatus(error.message, 'error');
    } finally {
      button.disabled = false;
    }
  });

  byId('resendRecoveryCodeButton').addEventListener('click', async event => {
    const button = event.currentTarget;
    button.disabled = true;
    showStatus('Sending a new verification code…');
    try {
      await api('/private-channels/recovery/request', {
        method: 'POST',
        body: { channelId }
      });
      recoveryOtpBoxes.clear();
      startResendCountdown(button, 'recovery', 120);
      showStatus('A new code was sent. Use the latest email; older codes no longer work.', 'success');
    } catch (error) {
      if (error.retryAfterSeconds > 0) startResendCountdown(button, 'recovery', error.retryAfterSeconds);
      showStatus(error.message, 'error');
    } finally {
      if (button.dataset.resendCooldown !== 'true') button.disabled = false;
    }
  });

  byId('resetForm').addEventListener('submit', async event => {
    event.preventDefault();
    const password = byId('newRoomPassword').value;
    if (password !== byId('newRoomPasswordConfirm').value) {
      showStatus('The passwords do not match.', 'error');
      return;
    }
    if (password.length < 8) {
      showStatus('Choose a channel password with at least 8 characters.', 'error');
      return;
    }

    const button = byId('resetForm').querySelector('button');
    button.disabled = true;
    showStatus('Resetting channel password…');
    try {
      const roomKeyBytes = base64UrlToBytes(recoveryMetadata.roomKey);
      if (roomKeyBytes.length !== 32) throw new Error('Unable to recover this private channel.');
      const passwordSalt = crypto.getRandomValues(new Uint8Array(16));
      const passwordParts = await derivePasswordParts(password, passwordSalt);
      const passwordWrappedKey = await wrapKey(roomKeyBytes, passwordParts.encryptionKey);
      const result = await api('/private-channels/recovery/reset', {
        method: 'POST',
        body: {
          channelId,
          resetToken: recoveryResetToken,
          passwordSalt: bytesToBase64Url(passwordSalt),
          passwordVerifier: passwordParts.verifier,
          passwordWrappedKey
        }
      });
      recoveryResetToken = '';
      recoveryMetadata = null;
      byId('resetForm').reset();
      await startAfterSetup(result.token, roomKeyBytes);
    } catch (error) {
      showStatus(error.message, 'error');
    } finally {
      button.disabled = false;
    }
  });

  byId('messageForm').addEventListener('submit', async event => {
    event.preventDefault();
    const text = byId('messageInput').value.trim();
    if (!text || !roomKey || !roomToken) return;
    const button = byId('messageForm').querySelector('button');
    button.disabled = true;
    showStatus('');
    try {
      const message = {
        id: crypto.randomUUID().replace(/[^A-Za-z0-9_-]/g, '_'),
        name: username,
        text,
        timestamp: Date.now()
      };
      const iv = crypto.getRandomValues(new Uint8Array(12));
      const key = await crypto.subtle.importKey('raw', roomKey, { name: 'AES-GCM' }, false, ['encrypt']);
      const ciphertext = await crypto.subtle.encrypt(
        { name: 'AES-GCM', iv },
        key,
        encoder.encode(JSON.stringify(message))
      );
      await api('/private-channels/messages', {
        method: 'POST',
        token: roomToken,
        body: {
          channelId,
          messageId: message.id,
          iv: bytesToBase64Url(iv),
          ciphertext: bytesToBase64Url(new Uint8Array(ciphertext))
        }
      });
      byId('messageInput').value = '';
      await syncMessages();
    } catch (error) {
      showStatus(error.message, 'error');
    } finally {
      button.disabled = false;
    }
  });

  document.querySelectorAll('[data-show]').forEach(button => {
    button.addEventListener('click', () => showPanel(button.dataset.show));
  });

  function isSetupFlowVisible() {
    return ['setupPanel', 'setupOtpPanel']
      .some(id => !byId(id).hidden);
  }

  window.addEventListener('pagehide', () => {
    if (!isSetupFlowVisible()) return;
    sessionStorage.removeItem('session_valid');
    sessionStorage.removeItem(`${sessionPrefix}token`);
    sessionStorage.removeItem(`${sessionPrefix}key`);
  });

  window.addEventListener('pageshow', event => {
    if (event.persisted && sessionStorage.getItem('session_valid') !== 'true') {
      window.location.replace('login.html');
    }
  });

  byId('leaveRoomButton').addEventListener('click', () => {
    stopPolling();
    sessionStorage.removeItem(`${sessionPrefix}token`);
    sessionStorage.removeItem(`${sessionPrefix}key`);
    // login.html restores the chat whenever this tab's session is still valid.
    // Clear that marker so this action actually opens the login form.
    sessionStorage.removeItem('session_valid');
    const previousChannel = localStorage.getItem('previous_user_channel');
    const returnChannel = previousChannel && !/^p-\d{3}$/.test(previousChannel)
      ? previousChannel
      : 'general';
    localStorage.setItem('user_channel', returnChannel);
    window.location.href = 'login.html';
  });

  async function initialize() {
    if (!/^p-\d{3}$/.test(channelId)) {
      showStatus('Invalid private channel code.', 'error');
      byId('leaveRoomButton').textContent = 'Return to login';
      localStorage.removeItem('user_channel');
      return;
    }
    if (!username || sessionStorage.getItem('session_valid') !== 'true' ||
      localStorage.getItem('user_channel') !== channelId) {
      window.location.replace('login.html');
      return;
    }

    localStorage.removeItem('page_reload_in_progress');
    byId('roomTitle').textContent = channelId.toUpperCase();
    byId('chatTitle').textContent = `Private channel ${channelId.toUpperCase()}`;
    byId('currentUsername').textContent = username;

    try {
      const challenge = await api('/private-channels/challenge', {
        method: 'POST',
        body: { channelId }
      });
      if (!challenge.configured) {
        sessionStorage.removeItem(`${sessionPrefix}token`);
        sessionStorage.removeItem(`${sessionPrefix}key`);
        showPanel('setupPanel');
        return;
      }
      if (restoreRoomSession()) {
        returnToMessenger();
      } else {
        showPanel('enterPanel');
      }
    } catch (error) {
      // If the server cannot confirm a saved password salt, avoid presenting
      // password entry as though this channel were already configured.
      showPanel('setupPanel');
      showStatus(error.message || 'This browser does not support secure private channels.', 'error');
    }
  }

  initialize();
})();
