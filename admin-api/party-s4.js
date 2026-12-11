import crypto from "node:crypto";
import { WebSocketServer, WebSocket } from "ws";
import { getDatabase } from "firebase-admin/database";

const ROOM_PREFIX = "11";
const ROOM_TTL_MS = 60 * 60 * 1000;
const RECONNECT_GRACE_MS = 12_000;
const MAX_MEMBERS = 6;
const SIGNAL_TYPES = new Set(["offer", "answer", "ice", "speaking", "mute", "screen-share"]);

const json = (res, status, value) => {
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "access-control-allow-origin": "*"
  });
  res.end(JSON.stringify(value));
  return true;
};

function cleanMember(memberId) {
  const value = String(memberId || "").trim();
  return /^[A-Za-z0-9_-]{1,64}$/.test(value) ? value : "";
}

function publicRoom(roomId, room) {
  const hostMemberId = String(room?.hostMemberId || "");
  const members = Object.entries(room?.members || {}).map(([memberId, member]) => ({
    memberId,
    displayName: String(member.displayName || "Guest"),
    profileId: String(member.profileId || ""),
    joinedAt: Number(member.joinedAt || 0),
    muted: Boolean(member.muted),
    screenSharing: false,
    handRaised: Boolean(member.handRaised),
    speaker: Boolean(member.speaker) || memberId === hostMemberId,
    role: memberId === hostMemberId ? "host" : (member.speaker ? "speaker" : "member")
  })).sort((a, b) => a.joinedAt - b.joinedAt);
  return {
    roomId,
    name: String(room?.name || "Party room"),
    visibility: room?.visibility === "private" ? "private" : "public",
    memberCount: members.length,
    maxMembers: MAX_MEMBERS,
    hostMemberId,
    createdAt: Number(room?.createdAt || 0),
    updatedAt: Number(room?.updatedAt || 0),
    members,
    handQueue: members.filter(member => member.handRaised).map(({ memberId, displayName, joinedAt }) => ({ memberId, displayName, joinedAt })),
    speakers: members.filter(member => member.speaker).map(({ memberId, displayName }) => ({ memberId, displayName }))
  };
}

export function createPartyS4Transport(app, adminControlToken = "") {
  const db = getDatabase(app);
  const rooms = db.ref("partyRooms");
  const wss = new WebSocketServer({ noServer: true, maxPayload: 64 * 1024, perMessageDeflate: false });
  const sockets = new Map();
  const disconnectTimers = new Map();

  const roomRef = roomId => rooms.child(roomId);
  const timerKey = (roomId, memberId) => roomId + ":" + memberId;

  async function loadRoom(roomId) {
    if (!/^11\d{4}$/.test(roomId)) return null;
    const snapshot = await roomRef(roomId).once("value");
    const room = snapshot.val();
    if (!room) return null;
    if (Date.now() - Number(room.createdAt || 0) > ROOM_TTL_MS) {
      await roomRef(roomId).remove();
      return null;
    }
    return room;
  }

  function broadcast(roomId, payload, exceptMemberId = "") {
    for (const [memberId, ws] of sockets.get(roomId) || []) {
      if (memberId !== exceptMemberId && ws.readyState === WebSocket.OPEN) {
        try { ws.send(JSON.stringify(payload)); } catch {}
      }
    }
  }

  async function removeMember(roomId, memberId) {
    const room = await loadRoom(roomId);
    if (!room || !room.members?.[memberId]) return;
    await roomRef(roomId).child("members").child(memberId).remove();
    await roomRef(roomId).child("presence").child(memberId).remove();
    await roomRef(roomId).child("signals").child(memberId).remove();
    const remaining = await roomRef(roomId).child("members").once("value");
    const members = remaining.val() || {};
    const ids = Object.keys(members);
    if (!ids.length) {
      await roomRef(roomId).remove();
      return;
    }
    if (room.hostMemberId === memberId) {
      await roomRef(roomId).update({ hostMemberId: ids[0], updatedAt: Date.now() });
    }
    broadcast(roomId, { type: "peer-left", memberId });
  }

  async function createRoom(input, identity) {
    if (!identity?.id) return { status: 401, body: { error: "A signed-in CastDoo account is required." } };
    if (String(identity.email || "").toLowerCase() !== "mranit66@gmail.com") {
      return { status: 403, body: { error: "Only the authorized CastDoo admin can create Firebase S4 test rooms." } };
    }
    const roomId = String(input.roomId || "");
    const memberId = cleanMember(input.memberId);
    if (!/^11\d{4}$/.test(roomId)) return { status: 400, body: { error: "Room code must use the S4 11-prefix." } };
    if (!memberId) return { status: 400, body: { error: "Member ID is required." } };
    const now = Date.now();
    const voiceToken = crypto.randomBytes(24).toString("base64url");
    const room = {
      name: String(input.name || "Party room").trim().slice(0, 32) || "Party room",
      visibility: input.visibility === "private" ? "private" : "public",
      hostMemberId: memberId,
      createdAt: now,
      updatedAt: now,
      members: {
        [memberId]: {
          displayName: String(input.displayName || "Host").trim().slice(0, 24) || "Host",
          profileId: String(input.profileId || "").slice(0, 80),
          accountId: String(identity.id),
          joinedAt: now, muted: false, screenSharing: false, handRaised: false, speaker: false, voiceToken
        }
      },
      presence: {}, signals: {}
    };
    const result = await roomRef(roomId).transaction(current => current == null ? room : undefined, undefined, false);
    if (!result.committed) return { status: 409, body: { error: "Room code collision. Please retry." } };
    return { status: 201, body: { room: publicRoom(roomId, room), you: { memberId, voiceToken } } };
  }

  async function joinRoom(input, identity) {
    if (!identity?.id) return { status: 401, body: { error: "A signed-in CastDoo account is required." } };
    const roomId = String(input.roomId || "");
    const memberId = cleanMember(input.memberId);
    if (!memberId) return { status: 400, body: { error: "Member ID is required." } };
    const ref = roomRef(roomId);
    let voiceToken = "";
    let failure = null;
    const result = await ref.transaction(current => {
      if (!current || !/^11\d{4}$/.test(roomId)) { failure = { status: 404, error: "Room not found. Check the Room ID." }; return; }
      if (Date.now() - Number(current.createdAt || 0) > ROOM_TTL_MS) { failure = { status: 404, error: "This Party room has expired." }; return; }
      if (current.paused) { failure = { status: 423, error: "This Party room is paused by its administrator." }; return; }
      current.members ||= {};
      const existing = current.members[memberId];
      if (existing && existing.accountId && existing.accountId !== String(identity.id)) {
        failure = { status: 403, error: "This room member ID belongs to another CastDoo account." }; return;
      }
      if (!existing && Object.keys(current.members).length >= MAX_MEMBERS) { failure = { status: 409, error: "This room is full." }; return; }
      const now = Date.now();
      if (existing) {
        voiceToken = existing.voiceToken;
        existing.displayName = String(input.displayName || "Guest").trim().slice(0, 24) || "Guest";
        if (input.profileId) existing.profileId = String(input.profileId).slice(0, 80);
      } else {
        voiceToken = crypto.randomBytes(24).toString("base64url");
        current.members[memberId] = {
          displayName: String(input.displayName || "Guest").trim().slice(0, 24) || "Guest",
          profileId: String(input.profileId || "").slice(0, 80),
          accountId: String(identity.id),
          joinedAt: now, muted: false, screenSharing: false, voiceToken
        };
      }
      current.updatedAt = now;
      return current;
    }, undefined, false);
    if (failure) return { status: failure.status, body: { error: failure.error } };
    if (!result.committed) return { status: 409, body: { error: "Could not join this Party room. Please retry." } };
    const room = result.snapshot.val();
    broadcast(roomId, {
      type: "peer-joined", memberId,
      displayName: room.members[memberId].displayName,
      muted: Boolean(room.members[memberId].muted),
      screenSharing: Boolean(room.members[memberId].screenSharing)
    }, memberId);
    return { status: 200, body: { room: publicRoom(roomId, room), you: { memberId, voiceToken } } };
  }

  async function handle(req, res, url, readBody, identity = null) {
    const path = url.pathname;
    if (req.method === "GET" && (path === "/api/voice/rooms" || path === "/api/voice/monitor/rooms")) {
      const snapshot = await rooms.once("value");
      const all = snapshot.val() || {};
      const rows = [];
      for (const [roomId, room] of Object.entries(all)) {
        if (Date.now() - Number(room.createdAt || 0) > ROOM_TTL_MS) {
          await roomRef(roomId).remove();
          continue;
        }
        const item = publicRoom(roomId, room);
        if (item.visibility === "public") rows.push(item);
      }
      return json(res, 200, { rooms: rows, serverId: "firebase-party-s4" });
    }
    if (req.method === "GET" && /^\/api\/voice\/rooms\/11\d{4}$/.test(path)) {
      const roomId = path.split("/").pop();
      const room = await loadRoom(roomId);
      return room ? json(res, 200, { room: publicRoom(roomId, room) }) : json(res, 404, { error: "Room not found." });
    }
    if (req.method === "POST" && path === "/api/voice/rooms") {
      const result = await createRoom(await readBody(req), identity);
      return json(res, result.status, result.body);
    }
    if (req.method === "POST" && path === "/api/voice/rooms/join") {
      const result = await joinRoom(await readBody(req), identity);
      return json(res, result.status, result.body);
    }
    if (req.method === "POST" && path === "/api/voice/rooms/leave") {
      const input = await readBody(req);
      const roomId = String(input.roomId || "");
      const memberId = cleanMember(input.memberId);
      const room = await loadRoom(roomId);
      const member = room?.members?.[memberId];
      const suppliedVoiceToken = String(input.voiceToken || "");
      const tokenMatches = Boolean(member && suppliedVoiceToken && member.voiceToken === suppliedVoiceToken);
      const accountMatches = Boolean(identity?.id && member && member.accountId === String(identity.id));
      if (!member || (!tokenMatches && !accountMatches)) {
        return json(res, 403, { error: "You cannot leave this Party room as that member." });
      }
      await removeMember(roomId, memberId);
      return json(res, 200, { ok: true });
    }
    if (req.method === "POST" && path === "/api/voice/rooms/hand") {
      const input = await readBody(req);
      const roomId = String(input.roomId || "");
      const memberId = cleanMember(input.memberId);
      const room = await loadRoom(roomId);
      const member = room?.members?.[memberId];
      if (!member || member.voiceToken !== String(input.voiceToken || "")) {
        return json(res, 403, { error: "Join this room before changing your hand status." });
      }
      const raised = Boolean(input.raised);
      await roomRef(roomId).child("members").child(memberId).update({ handRaised: raised });
      const updated = await loadRoom(roomId);
      const publicUpdated = publicRoom(roomId, updated);
      broadcast(roomId, { type: "speaker-queue", handQueue: publicUpdated.handQueue, speakers: publicUpdated.speakers });
      return json(res, 200, { ok: true, room: publicUpdated });
    }
    if (req.method === "POST" && path === "/api/voice/rooms/control") {
      const input = await readBody(req);
      const roomId = String(input.roomId || "");
      const memberId = cleanMember(input.memberId);
      const room = await loadRoom(roomId);
      const actor = room?.members?.[memberId];
      if (!room || !actor || actor.voiceToken !== String(input.voiceToken || "") || room.hostMemberId !== memberId) {
        return json(res, 403, { error: "Only the room host can manage this Party room." });
      }
      const targetId = cleanMember(input.targetMemberId);
      const target = room.members?.[targetId];
      const action = String(input.action || "");
      if (!target || targetId === memberId) return json(res, 404, { error: "Party member not found." });
      if (action === "kick") await removeMember(roomId, targetId);
      else if (action === "mute" || action === "unmute") {
        const muted = action === "mute";
        await roomRef(roomId).child("members").child(targetId).update({ muted, updatedAt: Date.now() });
        broadcast(roomId, { type: "mute", memberId: targetId, active: muted });
      } else if (action === "promote" || action === "reject-hand" || action === "remove-speaker") {
        if (action === "promote") await roomRef(roomId).child("members").child(targetId).update({ speaker: true, handRaised: false });
        if (action === "reject-hand") await roomRef(roomId).child("members").child(targetId).update({ handRaised: false });
        if (action === "remove-speaker") await roomRef(roomId).child("members").child(targetId).update({ speaker: false });
        const updated = await loadRoom(roomId);
        const publicUpdated = publicRoom(roomId, updated);
        broadcast(roomId, { type: "speaker-queue", handQueue: publicUpdated.handQueue, speakers: publicUpdated.speakers });
      } else return json(res, 400, { error: "Unknown host action." });
      const updated = await loadRoom(roomId);
      return json(res, 200, { ok: true, room: updated ? publicRoom(roomId, updated) : null });
    }
    if (req.method === "GET" && path === "/api/voice/ice-servers") {
      const iceServers = [{ urls: ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] }];
      return json(res, 200, { iceServers, relayConfigured: false });
    }
    if (req.method === "GET" && path === "/api/voice/admin/rooms") {
      const supplied = String(req.headers.authorization || "").replace(/^Bearer\s+/i, "");
      if (!adminControlToken || supplied !== adminControlToken) return json(res, 401, { error: "Admin control token is invalid." });
      const snapshot = await rooms.once("value");
      const all = snapshot.val() || {};
      return json(res, 200, { rooms: Object.entries(all).map(([id, room]) => publicRoom(id, room)) });
    }
    const adminMatch = path.match(/^\/api\/voice\/admin\/rooms\/(11\d{4})\/(stop|delete)$/);
    if (req.method === "POST" && adminMatch) {
      const supplied = String(req.headers.authorization || "").replace(/^Bearer\s+/i, "");
      if (!adminControlToken || supplied !== adminControlToken) return json(res, 401, { error: "Admin control token is invalid." });
      const [, roomId, action] = adminMatch;
      const room = await loadRoom(roomId);
      if (!room) return json(res, 404, { error: "Room not found." });
      if (action === "stop") {
        for (const ws of sockets.get(roomId)?.values() || []) { try { ws.close(1000, "Party stopped by administrator"); } catch {} }
        await roomRef(roomId).update({ paused: true, updatedAt: Date.now() });
        return json(res, 200, { ok: true, stopped: true, roomId });
      }
      for (const ws of sockets.get(roomId)?.values() || []) { try { ws.close(1000, "Party deleted by administrator"); } catch {} }
      await roomRef(roomId).remove();
      return json(res, 200, { ok: true, deleted: true, roomId });
    }
    return false;
  }

  async function upgrade(server, req, socket, head) {
    const url = new URL(req.url || "/", "http://localhost");
    if (url.pathname !== "/api/voice/signaling") return false;
    const roomId = String(url.searchParams.get("roomId") || "");
    const memberId = cleanMember(url.searchParams.get("memberId"));
    const token = String(req.headers.authorization || "").replace(/^Bearer\s+/i, "");
    const room = await loadRoom(roomId).catch(() => null);
    const member = room?.members?.[memberId];
    if (!room || !member || !token || token !== member.voiceToken || room.paused) {
      socket.write("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\n\r\n");
      socket.destroy();
      return true;
    }
    wss.handleUpgrade(req, socket, head, ws => wss.emit("connection", ws, { roomId, memberId }));
    return true;
  }

  wss.on("connection", async (ws, identity) => {
    const { roomId, memberId } = identity;
    const room = await loadRoom(roomId).catch(() => null);
    const member = room?.members?.[memberId];
    if (!room || !member) { ws.close(1008, "Room membership expired"); return; }
    let peers = sockets.get(roomId);
    if (!peers) { peers = new Map(); sockets.set(roomId, peers); }
    const previous = peers.get(memberId);
    if (previous && previous !== ws) { try { previous.close(4001, "Replaced by newer connection"); } catch {} }
    peers.set(memberId, ws);
    ws.roomId = roomId;
    ws.memberId = memberId;
    const key = timerKey(roomId, memberId);
    const pending = disconnectTimers.get(key);
    if (pending) clearTimeout(pending);
    disconnectTimers.delete(key);
    await roomRef(roomId).child("presence").child(memberId).set({ connectedAt: Date.now() });
    const peerList = Object.entries(room.members || {}).filter(([id]) => id !== memberId).map(([id, item]) => ({
      memberId: id, displayName: String(item.displayName || "Guest"),
      muted: Boolean(item.muted), screenSharing: Boolean(item.screenSharing)
    }));
    ws.send(JSON.stringify({ type: "ready", selfId: memberId, peers: peerList }));
    broadcast(roomId, {
      type: "peer-joined", memberId, displayName: member.displayName || "Guest",
      muted: Boolean(member.muted), screenSharing: Boolean(member.screenSharing)
    }, memberId);

    const signalRef = roomRef(roomId).child("signals").child(memberId);
    const signalListener = snapshot => {
      if (ws.readyState !== WebSocket.OPEN) return;
      const payload = snapshot.val();
      if (payload) {
        try { ws.send(JSON.stringify(payload)); } catch {}
        snapshot.ref.remove().catch(() => {});
      }
    };
    signalRef.on("child_added", signalListener);

    ws.on("message", async raw => {
      let message;
      try { message = JSON.parse(String(raw)); } catch { return; }
      const type = String(message.type || "");
      if (!SIGNAL_TYPES.has(type)) return;
      const currentRoom = await loadRoom(roomId).catch(() => null);
      if (!currentRoom?.members?.[memberId]) { ws.close(1008, "Room membership expired"); return; }
      if (["offer", "answer", "ice"].includes(type)) {
        const target = cleanMember(message.to);
        if (!target || !currentRoom.members[target]) return;
        const forwarded = { ...message, memberId };
        await roomRef(roomId).child("signals").child(target).push(forwarded);
        return;
      }
      if (type === "mute") {
        await roomRef(roomId).child("members").child(memberId).update({ muted: Boolean(message.active) });
      } else if (type === "screen-share") {
        await roomRef(roomId).child("members").child(memberId).update({ screenSharing: Boolean(message.active) });
      }
      broadcast(roomId, { ...message, memberId }, memberId);
    });

    ws.on("close", async () => {
      signalRef.off("child_added", signalListener);
      if (sockets.get(roomId)?.get(memberId) === ws) sockets.get(roomId).delete(memberId);
      if (sockets.get(roomId)?.size === 0) sockets.delete(roomId);
      await roomRef(roomId).child("presence").child(memberId).remove().catch(() => {});
      broadcast(roomId, { type: "peer-left", memberId });
      const disconnectTimer = setTimeout(() => {
        removeMember(roomId, memberId).catch(() => {});
        disconnectTimers.delete(key);
      }, RECONNECT_GRACE_MS);
      disconnectTimers.set(key, disconnectTimer);
    });
  });

  const cleanupTimer = setInterval(async () => {
    try {
      const snapshot = await rooms.once("value");
      const all = snapshot.val() || {};
      const cutoff = Date.now() - ROOM_TTL_MS;
      await Promise.all(Object.entries(all).filter(([, room]) => Number(room.createdAt || 0) < cutoff)
        .map(([roomId]) => roomRef(roomId).remove()));
    } catch (error) {
      console.error("party_s4_room_cleanup_failed", error.message);
    }
  }, 5 * 60 * 1000);
  cleanupTimer.unref?.();

  return {
    handle,
    attach(server) {
      server.on("upgrade", (req, socket, head) => {
        upgrade(server, req, socket, head).then(handled => {
          if (!handled) socket.destroy();
        }).catch(() => socket.destroy());
      });
    }
  };
}
