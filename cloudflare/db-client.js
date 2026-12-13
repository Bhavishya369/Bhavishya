(function attachCloudflareRealtimeCompat(global) {
  'use strict';

  const API_BASE = String(global.BHAVISHYA_CLOUDFLARE_API_URL || 'https://bhavishya-messenger-api.bhavishya-frontend.workers.dev').replace(/\/+$/, '');
  const PUSH_CHARS = '-0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ_abcdefghijklmnopqrstuvwxyz';

  function clone(value) {
    if (value === undefined || value === null) return value;
    return JSON.parse(JSON.stringify(value));
  }

  function pushKey() {
    let now = Date.now();
    let time = new Array(8);
    for (let i = 7; i >= 0; i--) { time[i] = PUSH_CHARS.charAt(now % 64); now = Math.floor(now / 64); }
    let random = new Array(12);
    for (let i = 0; i < random.length; i++) random[i] = PUSH_CHARS.charAt(Math.floor(Math.random() * 64));
    return time.join('') + random.join('');
  }

  class Snapshot {
    constructor(value, key, revision = 0, query = {}) {
      this._value = value == null ? null : value;
      this.key = key == null ? null : key;
      this.revision = Number(revision) || 0;
      this._query = query;
    }
    val() { return clone(this._value); }
    exists() { return this._value !== null && this._value !== undefined; }
    numChildren() { return this._value && typeof this._value === 'object' ? Object.keys(this._value).length : 0; }
    child(path) {
      const parts = String(path || '').split('/').filter(Boolean);
      let value = this._value;
      for (const part of parts) value = value && typeof value === 'object' ? value[part] : undefined;
      return new Snapshot(value, parts.at(-1) || this.key, this.revision);
    }
    forEach(callback) {
      if (!this._value || typeof this._value !== 'object') return false;
      let entries = Object.entries(this._value);
      const orderBy = this._query.orderByChild;
      if (orderBy) entries.sort((a, b) => {
        const av = orderBy === 'key' ? a[0] : a[1]?.[orderBy];
        const bv = orderBy === 'key' ? b[0] : b[1]?.[orderBy];
        if (av === bv) return a[0].localeCompare(b[0]);
        if (av == null) return -1;
        if (bv == null) return 1;
        return av < bv ? -1 : 1;
      });
      for (const [key, value] of entries) if (callback(new Snapshot(value, key, this.revision)) === true) return true;
      return false;
    }
  }

  class Reference {
    constructor(database, path, query = {}) {
      this.database = database;
      this.path = path.split('/').filter(Boolean);
      this.query = query;
      this.key = this.path.at(-1) || null;
      this._listeners = new Map();
    }
    child(path) { return new Reference(this.database, [...this.path, ...String(path || '').split('/').filter(Boolean)].join('/'), this.query); }
    push(value) {
      const ref = this.child(pushKey());
      if (value !== undefined) ref.set(value);
      return ref;
    }
    orderByChild(field) { return this._query({ orderByChild: String(field) }); }
    orderByKey() { return this._query({ orderByChild: 'key' }); }
    equalTo(value) { return this._query({ equalTo: value }); }
    startAt(value, key) { return this._query({ startAt: value, startAtKey: key }); }
    endAt(value, key) { return this._query({ endAt: value, endAtKey: key }); }
    limitToLast(value) { return this._query({ limitToLast: Math.max(1, Math.min(Number(value) || 1, 1000)) }); }
    _query(update) { return new Reference(this.database, this.path.join('/'), { ...this.query, ...update }); }
    async once(event, callback, cancelCallback) {
      if (event !== 'value') throw new Error(`Cloudflare compatibility supports value snapshots only (received ${event}).`);
      try {
        const snapshot = await this.database._read(this.path, this.query);
        if (typeof callback === 'function') callback(snapshot);
        return snapshot;
      } catch (error) {
        if (typeof cancelCallback === 'function') cancelCallback(error);
        throw error;
      }
    }
    on(event, callback, cancelCallback) {
      const childEvent = ['child_added', 'child_changed', 'child_removed'].includes(event);
      if (event !== 'value' && !childEvent) throw new Error(`Cloudflare compatibility does not support ${event} listeners.`);
      if (typeof callback !== 'function') throw new Error('A database listener callback is required.');
      const key = callback;
      let previous = '';
      let previousChildren = new Map();
      let initialized = false;
      let active = true;
      let inFlight = false;
      let pollRequested = false;
      const poll = async () => {
        if (!active) return;
        if (inFlight) {
          pollRequested = true;
          return;
        }
        inFlight = true;
        try {
          const snapshot = await this.database._read(this.path, this.query);
          if (!active) return;
          if (event === 'value') {
            const serialized = JSON.stringify(snapshot.val());
            if (serialized !== previous) { previous = serialized; callback(snapshot); }
          } else {
            const children = new Map();
            snapshot.forEach(child => { children.set(child.key, child); });
            if (event === 'child_added') {
              let previousKey = null;
              for (const [childKey, child] of children) {
                if (!initialized || !previousChildren.has(childKey)) callback(child, previousKey);
                previousKey = childKey;
              }
            } else if (initialized && event === 'child_changed') {
              let previousKey = null;
              for (const [childKey, child] of children) {
                const oldChild = previousChildren.get(childKey);
                if (oldChild && JSON.stringify(oldChild.val()) !== JSON.stringify(child.val())) {
                  callback(child, previousKey);
                }
                previousKey = childKey;
              }
            } else if (initialized && event === 'child_removed') {
              let previousKey = null;
              for (const [childKey, child] of previousChildren) {
                if (!children.has(childKey)) callback(child, previousKey);
                else previousKey = childKey;
              }
            }
            previousChildren = children;
            initialized = true;
          }
        } catch (error) {
          if (active && typeof cancelCallback === 'function') cancelCallback(error);
        } finally {
          inFlight = false;
          if (pollRequested && active) {
            pollRequested = false;
            poll();
          }
        }
      };
      poll();
      const timer = setInterval(() => {
        if (!this.database._socket || this.database._socket.readyState !== 1) return poll();
      }, 60000);
      const listeners = this._listeners.get(event) || new Map();
      const existing = listeners.get(key);
      if (existing) {
        clearInterval(existing);
        this.database._removeListeners(this.path, event, key);
      }
      listeners.set(key, timer);
      this._listeners.set(event, listeners);
      this.database._registerListener(this, event, key, timer, poll, () => { active = false; });
      this.database._connectRealtime().catch(error => {
        if (typeof cancelCallback === 'function') cancelCallback(error);
        else console.error('Realtime connection failed; polling remains active:', error);
      });
      return callback;
    }
    off(event, callback) {
      this.database._removeListeners(this.path, event, callback);
    }
    async set(value) { await this.database._write(this.path, 'set', value); }
    async update(value) { await this.database._write(this.path, 'update', value); }
    async remove() { await this.database._write(this.path, 'remove', null); }
    async transaction(updateFunction) {
      for (let attempt = 0; attempt < 5; attempt++) {
        const current = await this.database._read(this.path, this.query);
        const next = updateFunction(current.val());
        if (next === undefined) return { committed: false, snapshot: current };
        try {
          const result = await this.database._write(this.path, 'set', next, current.revision);
          return { committed: true, snapshot: new Snapshot(result.value, this.key, result.revision, this.query) };
        } catch (error) {
          if (error.status !== 409) throw error;
        }
      }
      throw new Error('Concurrent update could not be committed.');
    }
    onDisconnect() {
      return {
        set: value => this.database._registerDisconnectAction({ path: this.path.join('/'), op: 'set', value }),
        update: value => this.database._registerDisconnectAction({ path: this.path.join('/'), op: 'update', value }),
        remove: () => this.database._registerDisconnectAction({ path: this.path.join('/'), op: 'remove' }),
        cancel: () => this.database._cancelDisconnectActions(this.path.join('/'))
      };
    }
  }

  class CloudflareRealtimeDatabase {
    constructor(tokenProvider, apiBase = API_BASE) {
      this.tokenProvider = tokenProvider;
      this.apiBase = apiBase.replace(/\/+$/, '');
      this._listeners = new Set();
      this._socket = null;
      this._socketToken = '';
      this._socketUserKey = '';
      this._socketPromise = null;
      this._pendingDisconnect = new Map();
      this._disconnectActions = new Map();
      this._reconnectTimer = null;
      this._reconnectDelay = 1000;
    }
    ref(path = '') { return new Reference(this, String(path || '')); }
    async _request(method, path, query, body) {
      const token = await this.tokenProvider();
      if (!token) throw new Error('Sign in before accessing Messenger data.');
      const url = new URL(`${this.apiBase}/rtdb`);
      if (method === 'GET') {
        url.searchParams.set('path', path.join('/'));
        for (const [key, value] of Object.entries(query || {})) if (value !== undefined) url.searchParams.set(key, String(value));
      }
      const response = await fetch(url, {
        method,
        headers: { Authorization: `Bearer ${token}`, ...(method === 'POST' ? { 'Content-Type': 'application/json' } : {}) },
        body: method === 'POST' ? JSON.stringify({ path: path.join('/'), ...body }) : undefined,
        cache: 'no-store'
      });
      const result = await response.json().catch(() => ({}));
      if (!response.ok) {
        const error = new Error(result.error || `Cloudflare request failed (${response.status}).`);
        error.status = response.status;
        throw error;
      }
      if (method === 'POST') this._signalChange(path.join('/'));
      return result;
    }
    async _read(path, query) {
      if (path[0] === '.info') {
        const infoPath = path.join('/');
        const connected = typeof WebSocket === 'function' && this._socket?.readyState === WebSocket.OPEN;
        const value = infoPath === '.info/connected' ? connected
          : infoPath === '.info/serverTimeOffset' ? 0
            : infoPath === '.info' ? { connected, serverTimeOffset: 0 }
              : null;
        return new Snapshot(value, path.at(-1) || null, 0, query);
      }
      const result = await this._request('GET', path, query);
      return new Snapshot(result.value, path.at(-1) || null, result.revision, query);
    }
    async readReactions(messageKeys) {
      const keys = [...new Set((messageKeys || []).map(key => String(key)))];
      if (!keys.length) return {};
      if (keys.length > 50 || keys.some(key => !/^[A-Za-z0-9_-]{1,128}$/.test(key))) {
        throw new Error('Invalid reaction message keys.');
      }
      const token = await this.tokenProvider();
      if (!token) throw new Error('Sign in before reading Messenger reactions.');
      const url = new URL(`${this.apiBase}/messenger/reactions`);
      url.searchParams.set('messageKeys', keys.join(','));
      const response = await fetch(url, {
        headers: { Authorization: `Bearer ${token}` },
        cache: 'no-store'
      });
      const result = await response.json().catch(() => ({}));
      if (!response.ok) {
        const error = new Error(result.error || `Cloudflare request failed (${response.status}).`);
        error.status = response.status;
        throw error;
      }
      return result.reactions || {};
    }
    async _write(path, op, value, expectedRevision) {
      const result = await this._request('POST', path, null, { op, value, expectedRevision });
      return result;
    }
    _registerListener(ref, event, callback, timer, poll, stop) {
      this._listeners.add({ path: ref.path.join('/'), event, callback, timer, poll, stop });
    }
    _removeListeners(path, event, callback) {
      for (const listener of this._listeners) {
        if ((path.length === 0 || listener.path === path.join('/')) && (!event || listener.event === event) && (!callback || listener.callback === callback)) {
          clearInterval(listener.timer);
          listener.stop();
          this._listeners.delete(listener);
        }
      }
    }
    async _connectRealtime() {
      if (typeof WebSocket !== 'function') throw new Error('This browser does not support realtime WebSocket connections.');
      const token = await this.tokenProvider();
      if (!token) throw new Error('Sign in before connecting to realtime updates.');
      if (this._socket?.readyState === WebSocket.OPEN && token === this._socketToken) return this._socket;
      if (this._socketPromise) return this._socketPromise;
      this._socketPromise = (async () => {
        if (this._socket && this._socket.readyState === WebSocket.OPEN) this._socket.close(1000, 'Messenger session changed.');
        const sessionResponse = await fetch(`${this.apiBase}/messenger/session`, {
          headers: { Authorization: `Bearer ${token}` },
          cache: 'no-store'
        });
        const session = await sessionResponse.json().catch(() => ({}));
        if (!sessionResponse.ok || !session.claims?.messenger) {
          throw new Error(session.error || 'The Messenger session is not valid for realtime updates.');
        }
        const userKey = String(session.claims.userKey || '');
        if (this._socketUserKey && this._socketUserKey !== userKey) this._disconnectActions.clear();
        const room = `channel-${String(session.claims.channel || 'general')}`;
        const socketUrl = new URL(`${this.apiBase}/rooms/${encodeURIComponent(room)}`);
        socketUrl.protocol = socketUrl.protocol === 'https:' ? 'wss:' : 'ws:';
        const socket = new WebSocket(socketUrl.toString(), ['bearer', token]);
        this._socket = socket;
        this._socketToken = token;
        socket.addEventListener('message', event => this._handleSocketMessage(event.data));
        socket.addEventListener('close', () => this._handleSocketClose(socket));
        socket.addEventListener('error', () => {
          if (socket.readyState !== WebSocket.OPEN) this._handleSocketClose(socket);
        });
        await new Promise((resolve, reject) => {
          const timeout = setTimeout(() => {
            try { socket.close(); } catch (_) {}
            reject(new Error('Realtime connection timed out.'));
          }, 10_000);
          socket.addEventListener('open', () => { clearTimeout(timeout); resolve(); }, { once: true });
          socket.addEventListener('error', () => { clearTimeout(timeout); reject(new Error('Realtime connection failed.')); }, { once: true });
        });
        if (this._reconnectTimer) clearTimeout(this._reconnectTimer);
        this._reconnectTimer = null;
        this._reconnectDelay = 1000;
        this._socketUserKey = userKey;
        this._notifyConnectionInfo();
        for (const action of this._disconnectActions.values()) await this._sendDisconnectAction(action, false);
        return socket;
      })();
      try { return await this._socketPromise; }
      catch (error) {
        const failedSocket = this._socket;
        if (failedSocket && failedSocket.readyState !== WebSocket.OPEN) {
          this._socket = null;
          this._socketToken = '';
          this._notifyConnectionInfo();
          try { failedSocket.close(); } catch (_) {}
        }
        this._scheduleReconnect();
        throw error;
      }
      finally { this._socketPromise = null; }
    }
    _handleSocketMessage(data) {
      let message;
      try { message = JSON.parse(String(data)); }
      catch (error) { console.warn('Ignoring malformed realtime message:', error.message); return; }
      if (message.type === 'disconnect-ack' && typeof message.requestId === 'string') {
        const pending = this._pendingDisconnect.get(message.requestId);
        if (!pending) return;
        clearTimeout(pending.timeout);
        this._pendingDisconnect.delete(message.requestId);
        if (message.ok) pending.resolve();
        else pending.reject(new Error(message.error || 'The server rejected the disconnect action.'));
        return;
      }
      if (message.type === 'invalidate') {
        const changedPath = typeof message.path === 'string' ? message.path : '';
        for (const listener of this._listeners) {
          const listenerPath = listener.path;
          if (!changedPath || changedPath === listenerPath || changedPath.startsWith(`${listenerPath}/`) ||
              listenerPath.startsWith(`${changedPath}/`)) listener.poll();
        }
      }
    }
    _notifyConnectionInfo() {
      for (const listener of this._listeners) {
        if (listener.path === '.info' || listener.path.startsWith('.info/')) listener.poll();
      }
    }
    _handleSocketClose(socket) {
      if (this._socket !== socket) return;
      this._socket = null;
      this._socketToken = '';
      this._notifyConnectionInfo();
      for (const [requestId, pending] of this._pendingDisconnect) {
        clearTimeout(pending.timeout);
        pending.reject(new Error('Realtime connection closed before the disconnect action was confirmed.'));
        this._pendingDisconnect.delete(requestId);
      }
      this._scheduleReconnect();
    }
    _scheduleReconnect() {
      if ((!this._listeners.size && !this._disconnectActions.size) || this._reconnectTimer) return;
      const delay = this._reconnectDelay;
      this._reconnectDelay = Math.min(delay * 2, 60000);
      this._reconnectTimer = setTimeout(() => {
        this._reconnectTimer = null;
        this._connectRealtime().catch(error => console.error('Realtime reconnect failed:', error));
      }, delay);
    }
    async refreshRealtime() {
      if (!this._listeners.size && !this._disconnectActions.size) return;
      const previous = this._socket;
      this._socket = null;
      this._socketToken = '';
      this._notifyConnectionInfo();
      if (previous) previous.close(1000, 'Messenger session changed.');
      await this._connectRealtime();
    }
    async _sendDisconnectAction(action, connect = true) {
      if (connect) await this._connectRealtime();
      const socket = this._socket;
      if (!socket || socket.readyState !== WebSocket.OPEN) throw new Error('Realtime connection is not open.');
      const requestId = pushKey();
      return new Promise((resolve, reject) => {
        const timeout = setTimeout(() => {
          this._pendingDisconnect.delete(requestId);
          reject(new Error('The server did not confirm the disconnect action.'));
        }, 10_000);
        this._pendingDisconnect.set(requestId, { resolve, reject, timeout });
        try {
          socket.send(JSON.stringify({
            type: action.op === 'cancel' ? 'disconnect-cancel' : 'disconnect-register',
            requestId,
            action
          }));
        } catch (error) {
          clearTimeout(timeout);
          this._pendingDisconnect.delete(requestId);
          reject(error);
        }
      });
    }
    async _registerDisconnectAction(action) {
      if (!action.path) throw new Error('A database path is required for onDisconnect.');
      await this._sendDisconnectAction(action);
      this._disconnectActions.set(action.path, action);
    }
    async _cancelDisconnectActions(path) {
      if (!path) throw new Error('A database path is required for onDisconnect.cancel.');
      await this._sendDisconnectAction({ path, op: 'cancel' });
      for (const registeredPath of this._disconnectActions.keys()) {
        if (registeredPath === path || registeredPath.startsWith(`${path}/`)) this._disconnectActions.delete(registeredPath);
      }
    }
    _signalChange(path) {
      if (this._socket?.readyState !== WebSocket.OPEN) return;
      try { this._socket.send(JSON.stringify({ type: 'invalidate', path })); }
      catch (error) { console.warn('Could not send realtime invalidation:', error.message); }
    }
    close() {
      if (this._reconnectTimer) clearTimeout(this._reconnectTimer);
      this._reconnectTimer = null;
      const socket = this._socket;
      this._socket = null;
      this._socketToken = '';
      this._socketUserKey = '';
      this._notifyConnectionInfo();
      for (const listener of this._listeners) {
        clearInterval(listener.timer);
        listener.stop();
      }
      this._listeners.clear();
      this._disconnectActions.clear();
      for (const [requestId, pending] of this._pendingDisconnect) {
        clearTimeout(pending.timeout);
        pending.reject(new Error('Messenger session ended before the disconnect action completed.'));
        this._pendingDisconnect.delete(requestId);
      }
      if (socket) socket.close(1000, 'Messenger session ended.');
    }
  }

  global.CloudflareRealtimeDatabase = CloudflareRealtimeDatabase;
  global.CloudflareRealtimeSnapshot = Snapshot;
})(window);
