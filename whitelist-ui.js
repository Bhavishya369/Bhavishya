/* Whitelist UI draft. No access-control or persistence is implemented here.
 * Host integration: window.WhitelistUI.open({channel, users, participants, members, enabled, onSave})
 * users/participants/members: arrays of usernames. onSave receives {channel,members,enabled}.
 * Without onSave, changes are only a local preview and are not applied.
 */
(() => {
  'use strict';
  const drafts = new Map();
  const el = (tag, text, cls) => {
    const n = document.createElement(tag);
    if (text != null) n.textContent = text;
    if (cls) n.className = cls;
    return n;
  };
  const button = (text, fn) => {
    const b = el('button', text, 'wl-button');
    b.type = 'button'; b.addEventListener('click', fn); return b;
  };
  const normalize = s => String(s || '').trim();
  const unique = a => [...new Set((a || []).map(normalize).filter(Boolean))];
  function open(opts) {
    if (!opts || !opts.channel) return;
    const channel = String(opts.channel);
    const initial = drafts.get(channel) || {members: unique(opts.members), enabled: !!opts.enabled};
    let members = initial.members.slice(), enabled = initial.enabled;
    const overlay = el('div', null, 'wl-overlay');
    const panel = el('section', null, 'wl-panel');
    panel.setAttribute('role','dialog'); panel.setAttribute('aria-modal','true');
    panel.setAttribute('aria-label','Channel whitelist');
    const head = el('div', null, 'wl-head');
    head.append(el('strong','Channel whitelist'), button('Close', close));
    const info = el('p', 'Channel: ' + channel);
    const note = el('p', 'Frontend preview only. Changes are not enforced until the backend is connected.', 'wl-note');
    const toggle = el('input'); toggle.type = 'checkbox'; toggle.id = 'wl-enabled';
    const label = el('label', ' Whitelist mode '); label.prepend(toggle);
    const search = el('input'); search.type = 'search'; search.placeholder = 'Search registered users';
    const name = el('input'); name.placeholder = 'Enter username (including unregistered)';
    const results = el('div', null, 'wl-list');
    const selected = el('div', null, 'wl-list');
    const status = el('p', '', 'wl-note'); status.setAttribute('aria-live','polite');
    const add = s => { s = normalize(s); if (s && !members.includes(s)) members.push(s); name.value=''; render(); };
    const addAll = button('Add all previous participants', () => {
      members = unique(members.concat(opts.participants || [])); render();
    });
    addAll.disabled = !(opts.participants || []).length;
    const addName = button('Add username', () => add(name.value));
    const save = button(opts.onSave ? 'Save changes' : 'Save preview', async () => {
      if (enabled && !members.length) return;
      const data = {channel, members: members.slice(), enabled};
      if (opts.onSave) {
        save.disabled = true;
        try { await opts.onSave(data); drafts.delete(channel); close(); }
        catch (e) { status.textContent = 'Could not save changes.'; save.disabled = false; }
      } else { drafts.set(channel, data); document.dispatchEvent(new CustomEvent('whitelist-preview-change')); status.textContent = 'Preview saved for this session only; not enforced.'; }
    });
    function render() {
      toggle.checked = enabled; toggle.disabled = !members.length;
      if (!members.length) { enabled = false; toggle.checked = false; }
      selected.replaceChildren(); results.replaceChildren();
      if (!members.length) selected.append(el('p','No members added.'));
      members.forEach(s => {
        const row = el('div', null, 'wl-row'); row.append(el('span',s),button('Remove',()=>{members=members.filter(x=>x!==s); render();})); selected.append(row);
      });
      const q = search.value.trim().toLowerCase();
      const users = unique(opts.users).filter(s=>s.toLowerCase().includes(q));
      if (!users.length) results.append(el('p', opts.users ? 'No matching users.' : 'User directory not connected.'));
      users.forEach(s=>{const row=el('div',null,'wl-row'); const b=button(members.includes(s)?'Added':'Add',()=>add(s)); b.disabled=members.includes(s); row.append(el('span',s),b); results.append(row);});
    }
    function close() { overlay.remove(); document.removeEventListener('keydown', escape); }
    function escape(e) { if(e.key==='Escape') close(); }
    toggle.addEventListener('change',()=>{enabled=toggle.checked; render();});
    search.addEventListener('input',render);
    overlay.addEventListener('click',e=>{if(e.target===overlay) close();});
    document.addEventListener('keydown',escape);
    panel.append(head,info,note,label,el('h3','Current whitelist'),selected,el('h3','Find users'),search,results,name,addName,addAll,status,save);
    overlay.append(panel); document.body.append(overlay); render(); search.focus();
  }
  window.WhitelistUI = {
    open,
    getDraft(channel) { return drafts.get(String(channel)) || {members: [], enabled: false}; },
    bind(getChannel) {
      const menu = document.getElementById('menuWhitelist');
      const toggle = document.getElementById('menuWhitelistToggle');
      const manage = document.getElementById('menuWhitelistManage');
      const admin = document.getElementById('adminWhitelistManage');
      if (!menu || !toggle || !manage || !admin) return;
      const refresh = () => {
        const d = this.getDraft(getChannel());
        toggle.checked = d.enabled; toggle.disabled = !d.members.length;
        toggle.title = d.members.length ? 'Preview only' : 'Add a member first';
      };
      const show = () => {
        const channel = getChannel(), d = this.getDraft(channel);
        open({channel, members:d.members, enabled:d.enabled});
      };
      menu.style.display = 'flex';
      manage.addEventListener('click', e => { e.stopPropagation(); show(); });
      admin.addEventListener('click', show);
      toggle.addEventListener('change', () => {
        const channel = String(getChannel()), d = this.getDraft(channel);
        if (d.members.length) drafts.set(channel, {...d, enabled:toggle.checked});
        refresh();
      });
      document.addEventListener('click', refresh, true);
      document.addEventListener('whitelist-preview-change', refresh);
      refresh();
    }
  };
})();
