const ROOM_PREFIX_DEFAULT = "9";
const roomPrefixFor = env => String(env.ROOM_PREFIX || ROOM_PREFIX_DEFAULT);
const roomSuffixLengthFor = env => Math.max(1, 6 - roomPrefixFor(env).length);
const escapeRegExp = value => value.replace(/[.*+?^${}()|[\\]\\\\]/g, "\\\\const ROOM_PREFIX_DEFAULT = "9";
const validRoomCode = (env, value) => new RegExp("^" + String(env.ROOM_PREFIX || ROOM_PREFIX_DEFAULT) + "\\d{5}$").test(String(value || ""));");
const validRoomCode = (env, value) => new RegExp("^" + escapeRegExp(roomPrefixFor(env)) + "\\\\d{" + roomSuffixLengthFor(env) + "}$").test(String(value || ""));
const ROOM_TTL_MS = 3 * 60 * 60 * 1000;
const RECONNECT_GRACE_MS = 12_000;
const MAX_MEMBERS = 6;
const SIGNAL_TYPES = new Set(["offer", "answer", "ice", "speaking", "mute", "screen-share"]);

const PARTY_CONTROL_URL = "https://streamforge-admin-api-y6ie.onrender.com/api/public/party/control";

async function readPartyControl(env) {
  const endpoint = String(env.PARTY_CONTROL_URL || PARTY_CONTROL_URL);
  const response = await fetch(endpoint, {
    headers: { accept: "application/json" },
    signal: AbortSignal.timeout(10000)
  });
  if (!response.ok) throw new Error("Party routing control unavailable");
  const control = await response.json();
  if (!control?.ok || !control.config || !Array.isArray(control.servers)) {
    throw new Error("Party routing control is invalid");
  }
  return control;
}

async function canCreateRoom(env) {
  const control = await readPartyControl(env);
  if (control.config.creation_paused) return { allowed: false, status: 423, reason: "Party room creation is paused by the administrator." };
  const serverId = String(env.SERVER_ID || "");
  const server = control.servers.find(item => item.id === serverId);
  if (!server || !server.enabled || server.paused || server.drain || Number(server.weight) <= 0) {
    return { allowed: false, status: 503, reason: "This Party server is not accepting new rooms." };
  }
  return { allowed: true, server, control };
}

const json = (status, value) => new Response(JSON.stringify(value), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
});

function roomDirectory(env, roomId) {
  return env.DIRECTORY.get(env.DIRECTORY.idFromName(String(roomId || "").startsWith("9") ? "rooms-9" : "rooms-global"));
}
function adminControlAuthorized(request, env) {
  const expected=String(env.CASTDOO_ADMIN_CONTROL_TOKEN||"");
  const supplied=String(request.headers.get("authorization")||"").replace(/^Bearer\s+/i,"");
  if(!expected||expected.length!==supplied.length)return false;
  let mismatch=0;
  for(let i=0;i<expected.length;i++)mismatch|=expected.charCodeAt(i)^supplied.charCodeAt(i);
  return mismatch===0;
}
function reportAdminEvent(env,type,roomId="",ctx=null) {
  const token=String(env.CASTDOO_ADMIN_CONTROL_TOKEN||"");
  if(!token)return;
  const serverId=String(env.SERVER_ID||(String(env.ROOM_PREFIX||"").startsWith("9")?"cf-party-2":"cf-party-1"));
  const api=String(env.CASTDOO_ADMIN_API_URL||"https://streamforge-admin-api-y6ie.onrender.com").replace(/\/+$/,"");
  const task=fetch(api+"/api/infra/events",{method:"POST",headers:{authorization:"Bearer "+token,"content-type":"application/json"},
    body:JSON.stringify({type,roomId,serverId,provider:"cloudflare"})}).catch(()=>{});
  if(ctx?.waitUntil)ctx.waitUntil(task);
}

export class PartyRoom {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
    this.sql = ctx.storage.sql;
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS room (
        room_id TEXT PRIMARY KEY, name TEXT NOT NULL, visibility TEXT NOT NULL,
        created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
        host_member_id TEXT NOT NULL, locked INTEGER NOT NULL DEFAULT 0,
        screen_owner TEXT
      );
      CREATE TABLE IF NOT EXISTS members (
        member_id TEXT PRIMARY KEY, display_name TEXT NOT NULL, joined_at INTEGER NOT NULL,
        muted INTEGER NOT NULL DEFAULT 0, screen_sharing INTEGER NOT NULL DEFAULT 0,
        voice_token TEXT NOT NULL, disconnected_at INTEGER
      );
      CREATE TABLE IF NOT EXISTS chat (
        id INTEGER PRIMARY KEY AUTOINCREMENT, member_id TEXT NOT NULL,
        display_name TEXT NOT NULL, body TEXT NOT NULL, created_at INTEGER NOT NULL
      );
    `);
  }

  room() { return this.sql.exec("SELECT * FROM room LIMIT 1").toArray()[0] || null; }
  members() { return this.sql.exec("SELECT * FROM members ORDER BY joined_at").toArray(); }
  publicRoom() {
    const room = this.room();
    if (!room) return null;
    const members = this.members();
    return {
      roomId: room.room_id, name: room.name, visibility: room.visibility,
      memberCount: members.length, maxMembers: MAX_MEMBERS,
      hostMemberId: room.host_member_id, locked: Boolean(room.locked),
      screenOwner: room.screen_owner || null,
      members: members.map(m => ({
        memberId: m.member_id, displayName: m.display_name, joinedAt: m.joined_at,
        muted: Boolean(m.muted), screenSharing: Boolean(m.screen_sharing),
        role: m.member_id === room.host_member_id ? "host" : "member"
      }))
    };
  }
  async syncDirectory() {
    const room = this.publicRoom();
    const directory = roomDirectory(this.env, room?.roomId || this.room()?.room_id);
    await directory.fetch("https://directory.internal/" + (room ? "put" : "delete"), {
      method: "POST", headers: { "content-type": "application/json" },
      body: JSON.stringify(room || { roomId: this.room()?.room_id || "" })
    });
  }
  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/signaling" && request.headers.get("Upgrade") === "websocket") return this.connect(request);
    if (request.method === "POST" && url.pathname === "/admin/delete") {
      const room=this.room();
      if(!room)return json(404,{error:"Room not found."});
      const roomId=String(room.room_id);
      const adminAction=url.searchParams.get("action")==="delete"?"delete":"stop";
      reportAdminEvent(this.env,adminAction==="delete"?"party.room_deleted":"party.room_stopped",roomId,this.ctx);
      for(const socket of this.ctx.getWebSockets()){
        try{socket.close(1000,adminAction==="stop"?"Call stopped by CastDoo administrator":"Room deleted by CastDoo administrator");}catch{}
      }
      if(adminAction==="stop"){
        this.sql.exec("UPDATE members SET disconnected_at=?",Date.now());
        this.sql.exec("UPDATE room SET updated_at=? WHERE room_id=?",Date.now(),roomId);
        await this.syncDirectory();
        return json(200,{ok:true,roomId,action:adminAction,stopped:true,roomPreserved:true});
      }
      this.sql.exec("DELETE FROM chat");
      this.sql.exec("DELETE FROM members");
      this.sql.exec("DELETE FROM room");
      await this.ctx.storage.deleteAlarm();
      const directory=roomDirectory(this.env,roomId);
      await directory.fetch("https://directory.internal/delete",{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({roomId})});
      return json(200,{ok:true,roomId,action:adminAction,deleted:true});
    }
    if (request.method === "GET" && url.pathname === "/info") {
      const room = this.publicRoom();
      return room ? json(200, { room }) : json(404, { error: "Room not found." });
    }
    if (request.method === "POST" && url.pathname === "/create") {
      if (this.room()) return json(409, { error: "Room already exists." });
      const body = await request.json();
      const roomId = String(body.roomId || "");
      const memberId = String(body.memberId || "").slice(0, 64);
      if (!validRoomCode(this.env, roomId) || !memberId) return json(400, { error: "A valid room code for this server and member ID are required." });
      const now = Date.now();
      const token = crypto.randomUUID() + crypto.randomUUID();
      this.sql.exec(
        "INSERT INTO room (room_id,name,visibility,created_at,updated_at,host_member_id,locked) VALUES (?,?,?,?,?,?,0)",
        roomId, String(body.name || "Party room").trim().slice(0, 32) || "Party room",
        body.visibility === "private" ? "private" : "public", now, now, memberId
      );
      this.sql.exec(
        "INSERT INTO members (member_id,display_name,joined_at,voice_token) VALUES (?,?,?,?)",
        memberId, String(body.displayName || "Host").trim().slice(0, 24) || "Host", now, token
      );
      await this.ctx.storage.setAlarm(now + ROOM_TTL_MS);
      await this.syncDirectory();
      reportAdminEvent(this.env,"party.room_created",roomId,this.ctx);
      reportAdminEvent(this.env,"party.member_joined",roomId,this.ctx);
      return json(201, { room: this.publicRoom(), you: { memberId, voiceToken: token } });
    }
    if (request.method === "POST" && url.pathname === "/join") {
      const body = await request.json();
      const room = this.room();
      if (!room) return json(404, { error: "Room not found. Check the Room ID." });
      const memberId = String(body.memberId || "").slice(0, 64);
      if (!memberId) return json(400, { error: "Member ID is required." });
      let member = this.members().find(m => m.member_id === memberId);
      const isNewMember=!member;
      if (!member && room.locked) return json(423, { error: "This Party room is locked by its host." });
      if (!member && this.members().length >= MAX_MEMBERS) return json(409, { error: "This room is full." });
      if (!member) {
        const token = crypto.randomUUID() + crypto.randomUUID();
        this.sql.exec("INSERT INTO members (member_id,display_name,joined_at,voice_token) VALUES (?,?,?,?)",
          memberId, String(body.displayName || "Guest").trim().slice(0, 24) || "Guest", Date.now(), token);
      } else {
        this.sql.exec("UPDATE members SET disconnected_at=NULL,display_name=? WHERE member_id=?",
          String(body.displayName || member.display_name).trim().slice(0, 24), memberId);
      }
      this.sql.exec("UPDATE room SET updated_at=? WHERE room_id=?", Date.now(), room.room_id);
      await this.syncDirectory();
      if(isNewMember)reportAdminEvent(this.env,"party.member_joined",room.room_id,this.ctx);
      member = this.members().find(m => m.member_id === memberId);
      return json(200, { room: this.publicRoom(), you: { memberId, voiceToken: member.voice_token } });
    }
    if (request.method === "POST" && url.pathname === "/leave") {
      const body = await request.json();
      await this.removeMember(String(body.memberId || ""));
      return json(200, { ok: true, roomClosed: !this.room() });
    }
    if (request.method === "POST" && url.pathname === "/control") return this.control(request);
    if ((request.method === "GET" || request.method === "POST") && url.pathname === "/chat") return this.chat(request);
    return json(404, { error: "Not found." });
  }

  async control(request) {
    const body = await request.json();
    const room = this.room();
    const actor = this.members().find(m => m.member_id === String(body.memberId || ""));
    if (!room || !actor || actor.voice_token !== String(body.voiceToken || "") || actor.member_id !== room.host_member_id) {
      return json(403, { error: "Only the room host can manage this Party room." });
    }
    const action = String(body.action || "");
    if (action === "lock" || action === "unlock") {
      this.sql.exec("UPDATE room SET locked=?,updated_at=? WHERE room_id=?", action === "lock" ? 1 : 0, Date.now(), room.room_id);
    } else if (action === "kick") {
      const target = String(body.targetMemberId || "");
      if (target && target !== room.host_member_id) await this.removeMember(target);
    } else if (action === "mute" || action === "unmute") {
      const target = String(body.targetMemberId || "");
      if (target) {
        this.sql.exec("UPDATE members SET muted=? WHERE member_id=?", action === "mute" ? 1 : 0, target);
        this.broadcast({ type: "mute", memberId: target, active: action === "mute" });
      }
    } else {
      return json(400, { error: "Unknown host action." });
    }
    await this.syncDirectory();
    return json(200, { ok: true, room: this.publicRoom() });
  }

  async chat(request) {
    if (request.method === "POST") {
      const body = await request.json();
      const member = this.members().find(m => m.member_id === String(body.memberId || ""));
      if (!member || member.voice_token !== String(body.voiceToken || "")) return json(403, { error: "Join this room before sending chat." });
      const message = String(body.message || "").trim().slice(0, 500);
      if (!message) return json(400, { error: "Message cannot be empty." });
      const createdAt = Date.now();
      this.sql.exec("INSERT INTO chat (member_id,display_name,body,created_at) VALUES (?,?,?,?)",
        member.member_id, member.display_name, message, createdAt);
      this.sql.exec("DELETE FROM chat WHERE id NOT IN (SELECT id FROM chat ORDER BY id DESC LIMIT 60)");
      const item = { memberId: member.member_id, displayName: member.display_name, message, createdAt };
      this.broadcast({ type: "chat-message", ...item });
      return json(201, { message: item });
    }
    const rows = this.sql.exec("SELECT member_id,display_name,body,created_at FROM chat ORDER BY id DESC LIMIT 60").toArray().reverse();
    return json(200, { messages: rows.map(r => ({ memberId: r.member_id, displayName: r.display_name, message: r.body, createdAt: r.created_at })) });
  }

  connect(request) {
    const url = new URL(request.url);
    const room = this.room();
    const memberId = url.searchParams.get("memberId") || "";
    const auth = request.headers.get("authorization") || "";
    const token = auth.startsWith("Bearer ") ? auth.slice(7) : "";
    const member = this.members().find(m => m.member_id === memberId);
    if (!room || !member || !token || token !== member.voice_token) return new Response("Unauthorized", { status: 401 });
    const pair = new WebSocketPair();
    const client = pair[0], server = pair[1];
    this.ctx.acceptWebSocket(server, [memberId]);
    for (const old of this.ctx.getWebSockets()) {
      if (old === server) continue;
      if (old.deserializeAttachment()?.memberId === memberId) {
        try { old.close(4001, "Replaced by newer connection"); } catch {}
      }
    }
    server.serializeAttachment({ memberId, displayName: member.display_name });
    this.sql.exec("UPDATE members SET disconnected_at=NULL WHERE member_id=?", memberId);
    const peers = this.ctx.getWebSockets().filter(ws => ws !== server)
      .map(ws => ws.deserializeAttachment()).filter(a => a?.memberId && a.memberId !== memberId);
    const memberMap = new Map(this.members().map(m => [m.member_id, m]));
    server.send(JSON.stringify({ type: "ready", selfId: memberId, peers: peers.map(p => {
      const m = memberMap.get(p.memberId);
      return { memberId: p.memberId, displayName: p.displayName, muted: Boolean(m?.muted), screenSharing: Boolean(m?.screen_sharing) };
    }) }));
    this.broadcast({ type: "peer-joined", memberId, displayName: member.display_name, muted: Boolean(member.muted), screenSharing: Boolean(member.screen_sharing) }, memberId);
    reportAdminEvent(this.env,"call.started",room.room_id,this.ctx);
    return new Response(null, { status: 101, webSocket: client });
  }

  broadcast(message, exceptId = "") {
    for (const ws of this.ctx.getWebSockets()) {
      if (ws.deserializeAttachment()?.memberId !== exceptId) {
        try { ws.send(JSON.stringify(message)); } catch {}
      }
    }
  }

  webSocketMessage(ws, message) {
    let data;
    try { data = JSON.parse(typeof message === "string" ? message : new TextDecoder().decode(message)); } catch { return; }
    const actor = ws.deserializeAttachment();
    if (!actor?.memberId || !SIGNAL_TYPES.has(data.type)) return;
    if (["speaking", "mute", "screen-share"].includes(data.type)) {
      const active = Boolean(data.active);
      const room = this.room();
      if (data.type === "mute") this.sql.exec("UPDATE members SET muted=? WHERE member_id=?", active ? 1 : 0, actor.memberId);
      if (data.type === "screen-share") {
        const owner = room?.screen_owner || "";
        if (active && owner && owner !== actor.memberId) {
          try { ws.send(JSON.stringify({ type: "screen-share-denied", reason: "Another member is already sharing." })); } catch {}
          return;
        }
        this.sql.exec("UPDATE room SET screen_owner=?,updated_at=? WHERE room_id=?", active ? actor.memberId : (owner === actor.memberId ? null : owner), Date.now(), room.room_id);
        this.sql.exec("UPDATE members SET screen_sharing=? WHERE member_id=?", active ? 1 : 0, actor.memberId);
      }
      this.broadcast({ type: data.type, memberId: actor.memberId, displayName: actor.displayName, active }, actor.memberId);
      return;
    }
    const targetId = String(data.to || "");
    const target = this.ctx.getWebSockets().find(peer => peer.deserializeAttachment()?.memberId === targetId);
    if (!target || targetId === actor.memberId) return;
    if(data.type==="offer"||data.type==="answer")reportAdminEvent(this.env,"call.signal",this.room()?.room_id||"",this.ctx);
    const payload = data.type === "ice" ? { candidate: data.candidate } : { description: data.description };
    try { target.send(JSON.stringify({ type: data.type, from: actor.memberId, ...payload })); } catch {}
  }

  webSocketClose(ws) {
    const actor = ws.deserializeAttachment();
    if (!actor?.memberId) return;
    const replacement = this.ctx.getWebSockets().some(peer => peer !== ws && peer.deserializeAttachment()?.memberId === actor.memberId);
    if (replacement) return;
    this.sql.exec("UPDATE members SET disconnected_at=? WHERE member_id=?", Date.now(), actor.memberId);
    reportAdminEvent(this.env,"call.ended",this.room()?.room_id||"",this.ctx);
    this.broadcast({ type: "peer-left", memberId: actor.memberId }, actor.memberId);
    this.ctx.storage.setAlarm(Date.now() + RECONNECT_GRACE_MS);
  }
  webSocketError(ws) { try { ws.close(1011, "Socket error"); } catch {} }

  async removeMember(memberId) {
    if (!memberId) return;
    const room = this.room();
    reportAdminEvent(this.env,"party.member_left",room?.room_id||"",this.ctx);
    this.sql.exec("DELETE FROM members WHERE member_id=?", memberId);
    for (const ws of this.ctx.getWebSockets()) {
      if (ws.deserializeAttachment()?.memberId === memberId) { try { ws.close(1000, "Member left"); } catch {} }
    }
    if (room?.screen_owner === memberId) this.sql.exec("UPDATE room SET screen_owner=NULL WHERE room_id=?", room.room_id);
    const remaining = this.members();
    if (remaining.length === 0) {
      this.sql.exec("DELETE FROM chat");
      this.sql.exec("DELETE FROM room");
      if (room) {
        const directory = roomDirectory(this.env, room.room_id);
        await directory.fetch("https://directory.internal/delete", {
          method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ roomId: room.room_id })
        });
      }
      return;
    }
    if (room?.host_member_id === memberId) {
      this.sql.exec("UPDATE room SET host_member_id=?,updated_at=? WHERE room_id=?", remaining[0].member_id, Date.now(), room.room_id);
    } else {
      this.sql.exec("UPDATE room SET updated_at=? WHERE room_id=?", Date.now(), room.room_id);
    }
    await this.syncDirectory();
  }

  async alarm() {
    const now = Date.now();
    for (const member of this.members()) {
      if (member.disconnected_at && now - member.disconnected_at >= RECONNECT_GRACE_MS) await this.removeMember(member.member_id);
    }
    const room = this.room();
    if (room && now - room.updated_at > ROOM_TTL_MS) {
      for (const ws of this.ctx.getWebSockets()) { try { ws.close(1000, "Room expired"); } catch {} }
      this.sql.exec("DELETE FROM members");
      this.sql.exec("DELETE FROM chat");
      this.sql.exec("DELETE FROM room");
      const directory = roomDirectory(this.env, room.room_id);
      await directory.fetch("https://directory.internal/delete", {
        method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ roomId: room.room_id })
      });
    } else if (room) {
      const expiry = room.updated_at + ROOM_TTL_MS;
      const disconnected = this.members().map(m => m.disconnected_at).filter(Boolean).map(Number);
      const grace = disconnected.length ? Math.min(...disconnected) + RECONNECT_GRACE_MS : Number.MAX_SAFE_INTEGER;
      await this.ctx.storage.setAlarm(Math.min(expiry, grace));
    }
  }
}

export class PartyDirectory {
  constructor(ctx) {
    this.ctx = ctx;
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS rooms (
      room_id TEXT PRIMARY KEY, name TEXT NOT NULL, visibility TEXT NOT NULL,
      member_count INTEGER NOT NULL, host_member_id TEXT, locked INTEGER NOT NULL DEFAULT 0,
      updated_at INTEGER NOT NULL
    )`);
  }
  async fetch(request) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/admin-list") {
      const rows=this.sql.exec("SELECT room_id,name,visibility,member_count,host_member_id,locked,updated_at FROM rooms WHERE updated_at>? ORDER BY updated_at DESC LIMIT 200",Date.now()-ROOM_TTL_MS).toArray();
      return Response.json({rooms:rows.map(r=>({roomId:r.room_id,name:r.name,visibility:r.visibility,memberCount:r.member_count,maxMembers:MAX_MEMBERS,hostMemberId:r.host_member_id,locked:Boolean(r.locked),updatedAt:r.updated_at,members:[]}))});
    }
    if (request.method === "GET" && url.pathname === "/list") {
      const rows = this.sql.exec("SELECT room_id,name,visibility,member_count,host_member_id,locked,updated_at FROM rooms WHERE visibility='public' AND updated_at>? ORDER BY updated_at DESC LIMIT 100", Date.now() - ROOM_TTL_MS).toArray();
      return Response.json({ rooms: rows.map(r => ({ roomId: r.room_id, name: r.name, visibility: r.visibility, memberCount: r.member_count, maxMembers: MAX_MEMBERS, hostMemberId: r.host_member_id, locked: Boolean(r.locked), members: [] })) });
    }
    if (request.method === "GET" && url.pathname === "/stats") {
      const row = this.sql.exec("SELECT COUNT(*) AS room_count, COALESCE(SUM(member_count),0) AS connected_members, COALESCE(SUM(CASE WHEN visibility='public' THEN 1 ELSE 0 END),0) AS public_rooms, COALESCE(SUM(CASE WHEN visibility<>'public' THEN 1 ELSE 0 END),0) AS private_rooms FROM rooms WHERE updated_at>?", Date.now() - ROOM_TTL_MS).toArray()[0] || {};
      return Response.json({
        activeRooms:Number(row.room_count)||0,
        roomCount:Number(row.room_count)||0,
        connectedMembers:Number(row.connected_members)||0,
        publicRooms:Number(row.public_rooms)||0,
        privateRooms:Number(row.private_rooms)||0
      });
    }
    if (request.method === "POST" && url.pathname === "/put") {
      const r = await request.json();
      this.sql.exec("INSERT OR REPLACE INTO rooms (room_id,name,visibility,member_count,host_member_id,locked,updated_at) VALUES (?,?,?,?,?,?,?)",
        String(r.roomId), String(r.name || "Party room"), String(r.visibility || "public"), Number(r.memberCount) || 0,
        String(r.hostMemberId || ""), r.locked ? 1 : 0, Date.now());
      return Response.json({ ok: true });
    }
    if (request.method === "POST" && url.pathname === "/delete") {
      const r = await request.json();
      this.sql.exec("DELETE FROM rooms WHERE room_id=?", String(r.roomId || ""));
      return Response.json({ ok: true });
    }
    return new Response("Not found", { status: 404 });
  }
}

/** Atomic UTC-day request cap, isolated per Cloudflare Party Worker. */
export class CloudflareDailyRequestLimit {
  constructor(ctx) {
    this.ctx = ctx;
    this.ctx.blockConcurrencyWhile(async () => {
      this.ctx.storage.sql.exec("CREATE TABLE IF NOT EXISTS daily_usage (day TEXT PRIMARY KEY, requests INTEGER NOT NULL)");
    });
  }
  async fetch(request) {
    if (request.method !== "POST") return json(405, { error: "Method not allowed" });
    const day = new Date().toISOString().slice(0, 10);
    const limit = 100000;
    const result = await this.ctx.storage.transaction(async txn => {
      const row = await txn.get(day);
      const current = Number(row || 0);
      if (current >= limit) return { allowed: false, used: current, limit, remaining: 0, day };
      const used = current + 1;
      await txn.put(day, used);
      return { allowed: true, used, limit, remaining: limit - used, day };
    });
    return json(result.allowed ? 200 : 429, result);
  }
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const prefix = roomPrefixFor(env);
    const suffixLength = roomSuffixLengthFor(env);
    const escapedPrefix = escapeRegExp(prefix);
    const cors = {
      "access-control-allow-origin": "*",
      "access-control-allow-methods": "GET,POST,DELETE,OPTIONS",
      "access-control-allow-headers": "Content-Type,Authorization",
      "cache-control": "no-store"
    };
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
    const send = (status, data) => new Response(JSON.stringify(data), { status, headers: { ...cors, "content-type": "application/json; charset=utf-8" } });
    // Count all real requests (polls, joins, chat, monitoring and WebSocket handshakes).
    // OPTIONS preflight is excluded. Fail closed if quota protection is unavailable.
    try {
      const limiter = env.USAGE_LIMIT.get(env.USAGE_LIMIT.idFromName("cloudflare-party-daily"));
      const usageResponse = await limiter.fetch("https://usage.internal/consume", { method: "POST" });
      const usage = await usageResponse.json();
      if (!usageResponse.ok || !usage.allowed) return send(429, { error: "This Cloudflare Party server has reached its 100,000-request daily limit.", code: "SERVER_DAILY_LIMIT_REACHED", usage });
    } catch {
      return send(503, { error: "Request quota protection is temporarily unavailable. Please retry.", code: "QUOTA_GUARD_UNAVAILABLE" });
    }
    const directory = roomDirectory(env, String(env.ROOM_PREFIX || ROOM_PREFIX_DEFAULT));
    if (url.pathname === "/api/voice/admin/rooms" && request.method === "GET") {
      if(!adminControlAuthorized(request,env))return send(401,{error:"Admin control authorization required."});
      const response=await directory.fetch("https://directory.internal/admin-list");
      const data=await response.json().catch(()=>({rooms:[]}));
      return send(response.status,data);
    }
    const adminRoomMatch=url.pathname.match(/^\/api\/voice\/admin\/rooms\/([0-9]{5,6})\/(stop|delete)$/);
    if(adminRoomMatch&&request.method==="POST"){
      if(!adminControlAuthorized(request,env))return send(401,{error:"Admin control authorization required."});
      const roomId=adminRoomMatch[1],action=adminRoomMatch[2];
      const stub=env.ROOMS.get(env.ROOMS.idFromName(roomId));
      const response=await stub.fetch("https://room.internal/admin/delete?action="+action,{method:"POST"});
      const data=await response.json().catch(()=>({}));
      return send(response.status,{...data,action});
    }
    if (url.pathname === "/api/voice/health") return send(200, { ok: true, service: "castdoo-party-v2", provider: "cloudflare", serverId: String(env.SERVER_ID || "cloudflare-party"), roomCodePrefix: String(env.ROOM_PREFIX || ROOM_PREFIX_DEFAULT), maxMembers: MAX_MEMBERS });
    if (url.pathname === "/api/voice/servers") return send(200, { ok: true, servers: [{ id: String(env.SERVER_ID || "cloudflare-party"), provider: "cloudflare", endpoint: url.origin, enabled: true, weight: 1 }] });
    if (url.pathname === "/api/voice/ice-servers") {
      try {
        const configured = env.ICE_SERVERS_JSON ? JSON.parse(env.ICE_SERVERS_JSON) : null;
        if (configured && Array.isArray(configured.iceServers) && configured.iceServers.length) {
          return send(200, { ...configured, relayConfigured: true });
        }
      } catch {}
      return send(200, { iceServers: [{ urls: ["stun:stun.l.google.com:19302"] }], relayConfigured: false });
    }
    if (request.method === "GET" && (url.pathname === "/api/voice/rooms" || url.pathname === "/api/voice/monitor/rooms")) {
      return directory.fetch("https://directory.internal/list");
    }
    if (request.method === "GET" && url.pathname === "/api/voice/monitor/stats") {
      return directory.fetch("https://directory.internal/stats");
    }
    if (url.pathname === "/api/voice/rooms" && request.method === "POST") {
      const body = await request.json();
      let admission;
      try {
        admission = await canCreateRoom(env);
      } catch {
        return send(503, { error: "Party room creation is temporarily unavailable while routing policy is checked." });
      }
      if (!admission.allowed) return send(admission.status, { error: admission.reason });
      const suffix = String(Math.floor(Math.random() * Math.pow(10, suffixLength))).padStart(suffixLength, "0");
      const roomId = String(body.roomId || (prefix + suffix));
      if (!validRoomCode(env, roomId)) return send(400, { error: "This Party server only creates room codes with its configured prefix." });
      const stub = env.ROOMS.get(env.ROOMS.idFromName(roomId));
      const response = await stub.fetch("https://room.internal/create", {
        method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ ...body, roomId })
      });
      return new Response(await response.text(), { status: response.status, headers: { ...cors, "content-type": "application/json" } });
    }
    if (url.pathname === "/api/voice/rooms/join" && request.method === "POST") {
      const body = await request.json();
      const roomId = String(body.roomId || "");
      if (!validRoomCode(env, roomId)) return send(404, { error: "Room not found on this Party server." });
      const stub = env.ROOMS.get(env.ROOMS.idFromName(roomId));
      return stub.fetch("https://room.internal/join", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
    }
    if (url.pathname === "/api/voice/rooms/leave" && request.method === "POST") {
      const body = await request.json();
      const roomId = String(body.roomId || "");
      if (!validRoomCode(env, roomId)) return send(400, { error: "Invalid Party room code." });
      const stub = env.ROOMS.get(env.ROOMS.idFromName(roomId));
      return stub.fetch("https://room.internal/leave", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
    }
    if (url.pathname === "/api/voice/rooms/control" && request.method === "POST") {
      const body = await request.json();
      const roomId = String(body.roomId || "");
      if (!validRoomCode(env, roomId)) return send(400, { error: "Invalid Party room code." });
      return env.ROOMS.get(env.ROOMS.idFromName(roomId)).fetch("https://room.internal/control", {
        method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body)
      });
    }
    const roomPath = url.pathname.match(new RegExp("^/api/voice/rooms/(" + escapedPrefix + "\\d{" + suffixLength + "})(?:/chat)?$"));
    if (roomPath && request.method === "GET" && !url.pathname.endsWith("/chat")) {
      return env.ROOMS.get(env.ROOMS.idFromName(roomPath[1])).fetch("https://room.internal/info");
    }
    const chatPath = url.pathname.match(new RegExp("^/api/voice/rooms/(" + escapedPrefix + "\\d{" + suffixLength + "})/chat$"));
    if (chatPath && (request.method === "GET" || request.method === "POST")) {
      return env.ROOMS.get(env.ROOMS.idFromName(chatPath[1])).fetch(new Request("https://room.internal/chat", request));
    }
    if (url.pathname === "/api/voice/signaling" && request.headers.get("Upgrade") === "websocket") {
      const roomId = url.searchParams.get("roomId") || "";
      if (!validRoomCode(env, roomId)) return new Response("Invalid Party room code.", { status: 400 });
      const target = new URL("https://room.internal/signaling");
      target.search = url.search;
      return env.ROOMS.get(env.ROOMS.idFromName(roomId)).fetch(new Request(target, request));
    }
    return send(404, { error: "Not found." });
  }
};
