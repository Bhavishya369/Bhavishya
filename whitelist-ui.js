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
  const request = async (channel, action, username, sourceChannel) => {
    const token = await getToken();
    if (!token) throw new Error('Your Messenger session has expired. Sign in again.');
    const response = await fetch(apiBase + '/messenger/channel-whitelist', {
      method: action ? 'POST' : 'GET',
      headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
      cache: 'no-store',
      body: action ? JSON.stringify({ channel, action, username, sourceChannel }) : undefined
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
    const selected = new Set();
    let busy = false;
    const toolbar = el('div', null, 'wl-toolbar');
    const matchingUsers = () => (current?.users || []).filter(u => String(u.username || '').toLowerCase().includes(search.value.trim().toLowerCase()));
    const isMember = name => (current?.members || []).some(m => m.username.toLowerCase() === name.toLowerCase());
    const selectAll = el('label', null, 'wl-user');
    const selectAllCheck = el('input'); selectAllCheck.type = 'checkbox';
    selectAll.append(selectAllCheck, el('span', 'Select all'));
    selectAllCheck.addEventListener('change', () => {
      if (busy || !current) return;
      const available = matchingUsers().filter(u => !isMember(u.username));
      available.forEach(u => selectAllCheck.checked ? selected.add(u.username.toLowerCase()) : selected.delete(u.username.toLowerCase()));
      renderUsers();
    });
    const addSelected = button('Add', async () => {
      if (busy || !current || !selected.size) return;
      busy = true; renderUsers();
      let failures = 0;
      for (const name of [...selected]) {
        const user = (current.users || []).find(u => u.username.toLowerCase() === name);
        if (!user || isMember(name)) { selected.delete(name); continue; }
        try { await request(channel, 'add', user.username); selected.delete(name); }
        catch (error) { failures++; }
      }
      busy = false;
      await load();
      if (failures) status.textContent = failures + ' user(s) could not be added. Retry the remaining selection.';
    });
    function renderUsers() {
      usersBox.replaceChildren();
      const users = matchingUsers();
      const available = users.filter(u => !isMember(u.username));
      const all = available.length > 0 && available.every(u => selected.has(u.username.toLowerCase()));
      selectAllCheck.checked = all;
      selectAllCheck.indeterminate = !all && available.some(u => selected.has(u.username.toLowerCase()));
      selectAllCheck.disabled = busy || !available.length;
      addSelected.textContent = 'Add (' + selected.size + ')';
      addSelected.disabled = busy || !selected.size;
      if (!users.length) usersBox.append(el('p', 'No matching registered users.', 'wl-note'));
      users.forEach(user => {
        const name = user.username.toLowerCase(), exists = isMember(name);
        const row = el('div', null, 'wl-row');
        const label = el('label', null, 'wl-user');
        const check = el('input'); check.type = 'checkbox';
        check.checked = exists || selected.has(name); check.disabled = exists || busy;
        check.addEventListener('change', () => {
          if (check.checked) selected.add(name); else selected.delete(name);
          renderUsers();
        });
        label.append(check, el('span', user.username));
        row.append(label, el('span', exists ? 'Added' : '', 'wl-note'));
        usersBox.append(row);
      });
    }
    toolbar.append(selectAll, addSelected);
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
    const sourceLabel = el('label', 'Source channel');
    const source = el('input');
    source.placeholder = 'e.g. general, 001, 002, p-001';
    source.setAttribute('aria-label', 'Source channel');
    sourceLabel.append(source);
    const importParticipants = button('Add members from channel', async () => {
      const sourceChannel = source.value.trim().toLowerCase();
      if (!sourceChannel || sourceChannel === channel) {
        status.textContent = 'Enter a different source channel.';
        return;
      }
      if (busy || !window.confirm('Add everyone who has messaged in ' + sourceChannel + ' to ' + channel + '?')) return;
      busy = true; importParticipants.disabled = true; renderUsers();
      try {
        await request(channel, 'addChannelParticipants', undefined, sourceChannel);
        await load();
        status.textContent = 'Members from ' + sourceChannel + ' added to this whitelist.';
      } catch (error) { status.textContent = error.message; }
      finally { busy = false; importParticipants.disabled = false; renderUsers(); }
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
        for (const name of selected) if (isMember(name)) selected.delete(name);
        renderUsers();
        status.textContent = current.enabled ? 'Whitelist is enabled.' : 'Whitelist is disabled.';
        if (channel === String(getChannel())) await refreshToggle();
      } catch (error) { status.textContent = error.message; }
    };
    search.addEventListener('input', renderUsers);
    panel.append(head, info, note, modeLabel, el('h3', 'Current whitelist'), membersBox,
      el('h3', 'Registered users'), search, toolbar, usersBox, el('h3', 'Add by username'), custom, addCustom, addParticipants, el('h3', 'Import from another channel'), sourceLabel, importParticipants, status);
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