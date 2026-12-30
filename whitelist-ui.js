/* Persistent Cloudflare-backed channel whitelist controls. */
(() => {
  'use strict';
  let getChannel = () => 'general';
  let getToken = async () => '';
  let apiBase = '';
  let current = null;
  const el = (tag, value, cls) => {
    const node = document.createElement(tag);
    if (value != null) node.textContent = value;
    if (cls) node.className = cls;
    return node;
  };
  const button = (value, handler) => {
    const node = el('button', value, 'wl-button');
    node.type = 'button';
    node.addEventListener('click', handler);
    return node;
  };
  const request = async (channel, action, username) => {
    const token = await getToken();
    if (!token) throw new Error('Your Messenger session has expired. Sign in again.');
    const response = await fetch(apiBase + '/messenger/channel-whitelist', {
      method: action ? 'POST' : 'GET',
      headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
      cache: 'no-store',
      body: action ? JSON.stringify({ channel, action, username }) : undefined
    });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(data.error || 'Whitelist request failed.');
    return data;
  };
  async function refreshToggle() {
    const toggle = document.getElementById('menuWhitelistToggle');
    if (!toggle) return;
    try {
      const data = await request(getChannel());
      toggle.checked = data.enabled;
      toggle.disabled = !data.canManage;
      toggle.title = data.canManage
        ? (data.enabled ? 'Whitelist is enabled. Members can manage it.' : 'Anyone in this channel can enable whitelist mode.')
        : 'Only members of this whitelist can manage it.';
      const manage = document.getElementById('menuWhitelistManage');
      if (manage) {
        manage.disabled = !data.canManage;
        manage.title = data.canManage ? 'Manage channel whitelist' : 'Only whitelist members can manage this list';
      }
      toggle.dataset.ready = 'true';
    } catch (error) {
      toggle.checked = false;
      toggle.disabled = true;
      toggle.title = error.message;
      toggle.dataset.ready = 'false';
    }
  }
  async function open(channelOverride) {
    let channel = String(channelOverride || getChannel() || '').trim().toLowerCase();
    if (channel === 'admin') {
      channel = (window.prompt('Enter the channel to manage (general, 001, 002, or p-001):', 'general') || '').trim().toLowerCase();
      if (!channel) return;
    }
    const overlay = el('div', null, 'wl-overlay');
    const panel = el('section', null, 'wl-panel');
    panel.setAttribute('role', 'dialog');
    panel.setAttribute('aria-modal', 'true');
    panel.setAttribute('aria-label', 'Channel whitelist');
    const head = el('div', null, 'wl-head');
    const close = button('Close', () => overlay.remove());
    head.append(el('strong', 'Channel whitelist'), close);
    const info = el('p', 'Channel: ' + channel);
    const note = el('p', 'Only whitelisted members can see the main chat. Other users share a separate open chat.', 'wl-note');
    const status = el('p', '', 'wl-note');
    status.setAttribute('aria-live', 'polite');
    const mode = el('input'); mode.type = 'checkbox';
    const modeLabel = el('label', ' Whitelist mode'); modeLabel.prepend(mode);
    const search = el('input'); search.type = 'search'; search.placeholder = 'Search registered users';
    const custom = el('input'); custom.placeholder = 'Add username (registered or unregistered)';
    const membersBox = el('div', null, 'wl-list');
    const usersBox = el('div', null, 'wl-list');
    const addCustom = button('Add username', async () => {
      const username = custom.value.trim();
      if (!username) return;
      try { await request(channel, 'add', username); custom.value = ''; await load(); }
      catch (error) { status.textContent = error.message; }
    });
    const addParticipants = button('Whitelist everyone who has messaged here', async () => {
      try { await request(channel, 'addParticipants'); await load(); }
      catch (error) { status.textContent = error.message; }
    });
    const saveMode = async () => {
      try {
        const data = await request(channel, mode.checked ? 'enable' : 'disable');
        current = data; mode.checked = data.enabled; status.textContent = 'Whitelist setting saved.';
        await refreshToggle();
      } catch (error) {
        mode.checked = !!current?.enabled;
        status.textContent = error.message;
      }
    };
    mode.addEventListener('change', saveMode);
    const load = async () => {
      status.textContent = 'Loading…';
      try {
        current = await request(channel);
        mode.checked = current.enabled;
        mode.disabled = current.members.length === 0;
        membersBox.replaceChildren();
        usersBox.replaceChildren();
        if (!current.members.length) membersBox.append(el('p', 'No members added yet.'));
        current.members.forEach(member => {
          const row = el('div', null, 'wl-row');
          row.append(el('span', member.username + (member.registered ? ' · registered' : ' · unregistered')));
          row.append(button('Remove', async () => {
            try { await request(channel, 'remove', member.username); await load(); }
            catch (error) { status.textContent = error.message; }
          }));
          membersBox.append(row);
        });
        const query = search.value.trim().toLowerCase();
        const users = (current.users || []).filter(user => String(user.username || '').toLowerCase().includes(query));
        if (!users.length) usersBox.append(el('p', 'No matching registered users.'));
        users.forEach(user => {
          const exists = current.members.some(member => member.username.toLowerCase() === user.username.toLowerCase());
          const row = el('div', null, 'wl-row');
          row.append(el('span', user.username));
          const add = button(exists ? 'Added' : 'Add', async () => {
            try { await request(channel, 'add', user.username); await load(); }
            catch (error) { status.textContent = error.message; }
          });
          add.disabled = exists;
          row.append(add); usersBox.append(row);
        });
        status.textContent = current.enabled ? 'Whitelist is enabled.' : 'Whitelist is disabled.';
        if (channel === String(getChannel())) await refreshToggle();
      } catch (error) { status.textContent = error.message; }
    };
    search.addEventListener('input', () => {
      usersBox.replaceChildren();
      const query = search.value.trim().toLowerCase();
      (current?.users || []).filter(user => String(user.username || '').toLowerCase().includes(query)).forEach(user => {
        const exists = (current?.members || []).some(member => member.username.toLowerCase() === user.username.toLowerCase());
        const row = el('div', null, 'wl-row'); row.append(el('span', user.username));
        const add = button(exists ? 'Added' : 'Add', async () => { try { await request(channel, 'add', user.username); await load(); } catch (error) { status.textContent = error.message; } });
        add.disabled = exists; row.append(add); usersBox.append(row);
      });
    });
    panel.append(head, info, note, modeLabel, el('h3', 'Current whitelist'), membersBox,
      el('h3', 'Find registered users'), search, usersBox, custom, addCustom, addParticipants, status);
    overlay.append(panel);
    overlay.addEventListener('click', event => { if (event.target === overlay) overlay.remove(); });
    document.body.append(overlay);
    await load();
  }
  window.WhitelistUI = {
    async bind(channelGetter, tokenGetter, base) {
      getChannel = channelGetter;
      getToken = tokenGetter;
      apiBase = String(base || '').replace(/\/+$/, '');
      const menu = document.getElementById('menuWhitelist');
      const toggle = document.getElementById('menuWhitelistToggle');
      const manage = document.getElementById('menuWhitelistManage');
      const admin = document.getElementById('adminWhitelistManage');
      if (!menu || !toggle || !manage) return;
      const sessionToken = await getToken();
      menu.style.display = sessionToken ? 'flex' : 'none';
      if (!sessionToken) return;
      manage.addEventListener('click', event => { event.stopPropagation(); open(); });
      admin?.addEventListener('click', () => open('admin'));
      toggle.addEventListener('change', async () => {
        toggle.disabled = true;
        try {
          const data = await request(getChannel(), toggle.checked ? 'enable' : 'disable');
          toggle.checked = data.enabled;
        } catch (error) {
          toggle.checked = !toggle.checked;
          window.alert(error.message);
        } finally { await refreshToggle(); }
      });
      await refreshToggle();
    }
  };
})();