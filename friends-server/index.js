// Volex Friends — tiny relay server.
//
// Relays presence and 1:1 DMs between players' launchers. Everything is keyed
// by Minecraft UUID; the launcher connects over WebSocket and sends a "hello".
//
// Run locally:   npm install && npm start
// Deploy:        any Node host (Railway / Render / Fly.io / Glitch / a VPS).
//                It listens on process.env.PORT (falls back to 8787).
// Then paste the server's ws:// or wss:// URL into Volex → Settings → Friends.

const { WebSocketServer } = require('ws');
const fs = require('fs');
const path = require('path');

const PORT = process.env.PORT || 8787;
const DATA_FILE = path.join(__dirname, 'data.json');

// ── Persistence ─────────────────────────────────────────────────────────────
// friends: uuid -> [uuid]   names: uuid -> name   queue: uuid -> [dm]
let store = { friends: {}, names: {}, queue: {} };
try {
  if (fs.existsSync(DATA_FILE)) store = JSON.parse(fs.readFileSync(DATA_FILE, 'utf8'));
} catch (e) { console.error('Could not read data.json:', e.message); }

let saveTimer = null;
function save() {
  clearTimeout(saveTimer);
  saveTimer = setTimeout(() => {
    fs.writeFile(DATA_FILE, JSON.stringify(store), err => {
      if (err) console.error('Save failed:', err.message);
    });
  }, 500);
}

// ── Live connections ──────────────────────────────────────────────────────────
const online = new Map();   // uuid -> ws
const presence = new Map(); // uuid -> { state, detail }

if (!store.requests) store.requests = {}; // toUuid -> [fromUuid] pending requests
function friendsOf(uuid) { return store.friends[uuid] || (store.friends[uuid] = []); }
function requestsOf(uuid) { return store.requests[uuid] || (store.requests[uuid] = []); }
function nameOf(uuid) { return store.names[uuid] || uuid.slice(0, 8); }

function requestsPayload(uuid) {
  return { t: 'requests', requests: requestsOf(uuid).map(fu => ({ uuid: fu, name: nameOf(fu) })) };
}

// Create a mutual friendship (accept path), clear any pending request, notify both.
function befriend(meUuid, otherUuid) {
  if (!friendsOf(meUuid).includes(otherUuid)) friendsOf(meUuid).push(otherUuid);
  if (!friendsOf(otherUuid).includes(meUuid)) friendsOf(otherUuid).push(meUuid);
  store.requests[meUuid] = requestsOf(meUuid).filter(u => u !== otherUuid);
  store.requests[otherUuid] = requestsOf(otherUuid).filter(u => u !== meUuid);
  save();
  const meWs = online.get(meUuid);
  if (meWs) { send(meWs, friendListPayload(meUuid)); send(meWs, requestsPayload(meUuid)); }
  const otherWs = online.get(otherUuid);
  if (otherWs) {
    send(otherWs, friendListPayload(otherUuid));
    send(otherWs, { t: 'info', message: nameOf(meUuid) + ' accepted your friend request.' });
  }
}

function send(ws, obj) {
  try { ws.send(JSON.stringify(obj)); } catch (e) { /* socket closing */ }
}

// Everyone who lists `uuid` as a friend (to notify of their presence).
function watchersOf(uuid) {
  const out = [];
  for (const [u, list] of Object.entries(store.friends))
    if (list.includes(uuid)) out.push(u);
  return out;
}

function friendListPayload(uuid) {
  const friends = friendsOf(uuid).map(fu => {
    const p = presence.get(fu) || {};
    return {
      uuid: fu,
      name: nameOf(fu),
      online: online.has(fu),
      state: p.state || 'idle',
      detail: p.detail || '',
    };
  });
  return { t: 'friends', friends };
}

function broadcastPresence(uuid) {
  const p = presence.get(uuid) || { state: 'offline', detail: '' };
  const msg = {
    t: 'presence',
    uuid,
    name: nameOf(uuid),
    online: online.has(uuid),
    state: online.has(uuid) ? p.state : 'offline',
    detail: p.detail || '',
  };
  for (const w of watchersOf(uuid)) {
    const ws = online.get(w);
    if (ws) send(ws, msg);
  }
}

// Resolve a Minecraft username -> { uuid, name } via Mojang (Node 18+ fetch).
async function resolveUser(name) {
  const res = await fetch('https://api.mojang.com/users/profiles/minecraft/'
    + encodeURIComponent(name));
  if (res.status !== 200) return null;
  const j = await res.json();
  return { uuid: j.id, name: j.name };
}

// Anti-impersonation. When VERIFY=1, confirm the client actually owns the
// Minecraft account it claims, using the same handshake multiplayer servers use:
// the client already told Mojang it's "joining" with a serverId; we ask Mojang's
// sessionserver whether that (username, serverId) really joined. The access token
// never touches this server. Off by default so the relay works out of the box;
// flip it on once you've tested with a real account.
const VERIFY = process.env.VERIFY === '1' || process.env.VERIFY === 'true';
async function verifyIdentity(name, uuid, serverId) {
  if (!VERIFY) return true;              // trust mode (beta / LAN)
  if (!serverId || !name) return false;  // offline accounts have no serverId
  try {
    const res = await fetch('https://sessionserver.mojang.com/session/minecraft/hasJoined'
      + '?username=' + encodeURIComponent(name) + '&serverId=' + encodeURIComponent(serverId));
    if (res.status !== 200) return false;
    const j = await res.json();
    return j && j.id && j.id.replace(/-/g, '').toLowerCase()
      === String(uuid).replace(/-/g, '').toLowerCase();
  } catch { return false; }
}

// ── Server ────────────────────────────────────────────────────────────────────
const wss = new WebSocketServer({ port: PORT });
console.log('Volex Friends server listening on port ' + PORT);

wss.on('connection', ws => {
  ws.uuid = null;

  ws.on('message', async raw => {
    let m;
    try { m = JSON.parse(raw.toString()); } catch { return; }

    // Must say hello (identify) before anything else.
    if (m.t === 'hello') {
      if (!m.uuid || !/^[0-9a-fA-F-]{16,36}$/.test(m.uuid)) return;
      // Verify account ownership (no-op unless VERIFY=1).
      const ok = await verifyIdentity(m.name, m.uuid, m.serverId);
      if (!ok) {
        send(ws, { t: 'error', message: 'Account verification failed — sign in with Microsoft.' });
        try { ws.close(); } catch {}
        return;
      }
      ws.uuid = m.uuid;
      online.set(m.uuid, ws);
      if (m.name) store.names[m.uuid] = m.name;
      presence.set(m.uuid, { state: m.state || 'idle', detail: m.detail || '' });
      friendsOf(m.uuid); // ensure entry
      save();

      send(ws, { t: 'hello_ok', uuid: m.uuid, name: nameOf(m.uuid) });
      send(ws, friendListPayload(m.uuid));
      send(ws, requestsPayload(m.uuid));

      // Flush any DMs that arrived while offline.
      const q = store.queue[m.uuid] || [];
      for (const dm of q) send(ws, dm);
      store.queue[m.uuid] = [];
      save();

      broadcastPresence(m.uuid);
      return;
    }

    if (!ws.uuid) return; // ignore anything before hello

    switch (m.t) {
      // Send a friend REQUEST (not an instant add). The target accepts/declines.
      case 'add': {
        if (!m.name) return;
        const target = await resolveUser(m.name).catch(() => null);
        if (!target) { send(ws, { t: 'error', message: 'No player named "' + m.name + '".' }); return; }
        if (target.uuid === ws.uuid) { send(ws, { t: 'error', message: "You can't add yourself." }); return; }
        store.names[target.uuid] = target.name;
        if (friendsOf(ws.uuid).includes(target.uuid)) {
          send(ws, { t: 'error', message: "You're already friends with " + target.name + '.' });
          break;
        }
        // If they already requested us, adding them back just accepts it.
        if (requestsOf(ws.uuid).includes(target.uuid)) {
          befriend(ws.uuid, target.uuid);
          break;
        }
        const pend = requestsOf(target.uuid);
        if (!pend.includes(ws.uuid)) pend.push(ws.uuid);
        save();
        send(ws, { t: 'info', message: 'Friend request sent to ' + target.name + '.' });
        const tws = online.get(target.uuid);
        if (tws) {
          send(tws, requestsPayload(target.uuid));
          send(tws, { t: 'info', message: nameOf(ws.uuid) + ' sent you a friend request.' });
        }
        break;
      }
      case 'accept': {
        if (m.uuid && requestsOf(ws.uuid).includes(m.uuid)) befriend(ws.uuid, m.uuid);
        break;
      }
      case 'decline': {
        store.requests[ws.uuid] = requestsOf(ws.uuid).filter(u => u !== m.uuid);
        save();
        send(ws, requestsPayload(ws.uuid));
        break;
      }
      case 'remove': {
        // Unfriend both directions.
        store.friends[ws.uuid] = friendsOf(ws.uuid).filter(u => u !== m.uuid);
        store.friends[m.uuid] = friendsOf(m.uuid).filter(u => u !== ws.uuid);
        save();
        send(ws, friendListPayload(ws.uuid));
        const other = online.get(m.uuid);
        if (other) send(other, friendListPayload(m.uuid));
        break;
      }
      case 'presence': {
        presence.set(ws.uuid, { state: m.state || 'idle', detail: m.detail || '' });
        broadcastPresence(ws.uuid);
        break;
      }
      case 'dm': {
        if (!m.to || !m.text) return;
        const ts = Date.now();
        const incoming = { t: 'dm', from: ws.uuid, fromName: nameOf(ws.uuid),
                           to: m.to, text: String(m.text).slice(0, 2000), ts, out: false };
        const target = online.get(m.to);
        if (target) send(target, incoming);
        else {
          (store.queue[m.to] || (store.queue[m.to] = [])).push(incoming);
          save();
        }
        // Echo back to sender so their own transcript updates.
        send(ws, { ...incoming, out: true });
        break;
      }
      case 'list':
        send(ws, friendListPayload(ws.uuid));
        break;
    }
  });

  ws.on('close', () => {
    if (ws.uuid && online.get(ws.uuid) === ws) {
      online.delete(ws.uuid);
      broadcastPresence(ws.uuid);
    }
  });
});
