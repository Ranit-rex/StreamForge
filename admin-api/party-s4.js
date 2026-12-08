import crypto from "node:crypto";
import { WebSocketServer, WebSocket } from "ws";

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
};

function cleanMember(memberId) {
  const value = String(memberId || "").trim();
  return /^[A-Za-z0-9_-]{1,64}$/.test(value) ? value : "";
}

function publicRoom(roomId, room) {
  const members = Object.entries(room?.members || {}).map(([memberId, member]) => ({
    memberId,
    displayName: String(member.displayName || "Guest"),
    profileId: String(member.profileId || ""),
    joinedAt: Number(member.joinedAt || 0),
    muted: Boolean(member.muted),
    screenSharing: Boolean(member.screenSharing)
  })).sort((a, b) => a.joinedAt - b.joinedAt);
  return {
    roomId,
    name: String(room?.name || "Party room"),
    visibility: room?.visibility === "private" ? "private" : "public",
    memberCount: members.length,
    maxMembers: MAX_MEMBERS,
    hostMemberId: String(room?.hostMemberId || ""),
    createdAt: Number(room?.createdAt || 0),
    updatedAt: Number(room?.updatedAt || 0),
    members
  };
}

/**
 * Firebase S4 Party transport backed by Cloud Firestore.
 * Firebase Authentication is not used or modified here. The backend verifies
 * the existing CastDoo identity before calling these room operations. WebRTC
 * remains peer-to-peer; Firestore stores room metadata and transient signalling.
 */
export function createPartyS4Transport(db, adminControlToken = "") {
  const rooms = db.collection("partyRooms");
  const signalCollection = roomId => roomRef(roomId).collection("signals");
  const wss = new WebSocketServer({ noServer: true, maxPayload: 64 * 1024, perMessageDeflate: false });
  const sockets = new Map();
  const disconnectTimers = new Map();

  const roomRef = roomId => rooms.doc(roomId);
  const timerKey = (roomId, memberId) => roomId + ":" + memberId;

  async function deleteSignalDocs(roomId, memberId = "") {
    let query = signalCollection(roomId);
    if (memberId) query = query.where("targetMemberId", "==", memberId);
    while (true) {
      const snapshot = await query.limit(400).get();
      if (snapshot.empty) break;
      const batch = db.batch();
      snapshot.docs.forEach(doc => batch.delete(doc.ref));
      await batch.commit();
      if (snapshot.size < 400) break;
    }
  }

  async function deleteRoom(roomId) {
    await deleteSignalDocs(roomId);
    await roomRef(roomId).delete();
  }

  async function loadRoom(roomId) {
    if (!new RegExp("^" + ROOM_PREFIX + "[0-9]{4}$").test(roomId)) return null;
    const snapshot = await roomRef(roomId).get();
    if (!snapshot.exists) return null;
    const room = snapshot.data();
    if (Date.now() - Number(room.createdAt || 0) > ROOM_TTL_MS) {
      await deleteRoom(roomId);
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
    const ref = roomRef(roomId);
    let removed = false;
    let roomAfter = null;
    await db.runTransaction(async transaction => {
      const snapshot = await transaction.get(ref);
      if (!snapshot.exists) return;
      const room = snapshot.data();
      if (!room.members?.[memberId]) return;
      const members = { ...(room.members || {}) };
      const presence = { ...(room.presence || {}) };
      delete members[memberId];
      delete presence[memberId];
      const ids = Object.keys(members);
      removed = true;
      if (!ids.length) {
        transaction.delete(ref);
        roomAfter = null;
        return;
      }
      const hostMemberId = room.hostMemberId === memberId ? ids[0] : room.hostMemberId;
      roomAfter = { ...room, members, presence, hostMemberId, updatedAt: Date.now() };
      transaction.update(ref, { members, presence, hostMemberId, updatedAt: roomAfter.updatedAt });
    });
    await deleteSignalDocs(roomId, memberId).catch(error => console.error("party_s4_signal_cleanup_failed", error.message));
    if (!removed) return;
    if (!roomAfter) {
      await deleteSignalDocs(roomId).catch(() => {});
      broadcast(roomId, { type: "peer-left", memberId });
      return;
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
    if (!new RegExp("^" + ROOM_PREFIX + "[0-9]{4}$").test(roomId)) {
      return { status: 400, body: { error: "Room code must use the S4 11-prefix." } };
    }
    if (!memberId) return { status: 400, body: { error: "Member ID is required." } };
    const now = Date.now();
    const voiceToken = crypto.randomBytes(24).toString("base64url");
    const room = {
      roomId,
      name: String(input.name || "Party room").trim().slice(0, 32) || "Party room",
      visibility: input.visibility === "private" ? "private" : "public",
      hostMemberId: memberId,
      createdAt: now,
      updatedAt: now,
      expiresAt: now + ROOM_TTL_MS,
      members: {
        [memberId]: {
          displayName: String(input.displayName || "Host").trim().slice(0, 24) || "Host",
          profileId: String(input.profileId || "").slice(0, 80),
          accountId: String(identity.id),
          joinedAt: now, muted: false, screenSharing: false, voiceToken
        }
      },
      presence: {},
      paused: false
    };
    const ref = roomRef(roomId);
    try {
      await db.runTransaction(async transaction => {
        const existing = await transaction.get(ref);
        if (existing.exists) {
          const error = new Error("Room code collision. Please retry.");
          error.code = "ROOM_COLLISION";
          throw error;
        }
        transaction.create(ref, room);
      });
    } catch (error) {
      if (error.code === "ROOM_COLLISION") return { status: 409, body: { error: error.message } };
      throw error;
    }
    return { status: 201, body: { room: publicRoom(roomId, room), you: { memberId, voiceToken } } };
  }

  async function joinRoom(input, identity) {
    if (!identity?.id) return { status: 401, body: { error: "A signed-in CastDoo account is required." } };
    const roomId = String(input.roomId || "");
    const memberId = cleanMember(input.memberId);
    if (!memberId) return { status: 400, body: { error: "Member ID is required." } };
    if (!new RegExp("^" + ROOM_PREFIX + "[0-9]{4}$").test(roomId)) {
      return { status: 404, body: { error: "Room not found. Check the Room ID." } };
    }
    const ref = roomRef(roomId);
    let voiceToken = "";
    let failure = null;
    let joinedRoom = null;
    await db.runTransaction(async transaction => {
      const snapshot = await transaction.get(ref);
      if (!snapshot.exists) { failure = { status: 404, error: "Room not found. Check the Room ID." }; return; }
      const current = snapshot.data();
      if (Date.now() - Number(current.createdAt || 0) > ROOM_TTL_MS) {
        failure = { status: 404, error: "This Party room has expired." };
        transaction.delete(ref);
        return;
      }
      if (current.paused) { failure = { status: 423, error: "This Party room is paused by its administrator." }; return; }
      const members = { ...(current.members || {}) };
      const existing = members[memberId];
      if (existing && existing.accountId && existing.accountId !== String(identity.id)) {
        failure = { status: 403, error: "This room member ID belongs to another CastDoo account." };
        return;
      }
      if (!existing && Object.keys(members).length >= MAX_MEMBERS) {
        failure = { status: 409, error: "This room is full." };
        return;
      }
      const now = Date.now();
      if (existing) {
        voiceToken = existing.voiceToken;
        members[memberId] = {
          ...existing,
          displayName: String(input.displayName || "Guest").trim().slice(0, 24) || "Guest",
          ...(input.profileId ? { profileId: String(input.profileId).slice(0, 80) } : {})
        };
      } else {
        voiceToken = crypto.randomBytes(24).toString("base64url");
        members[memberId] = {
          displayName: String(input.displayName || "Guest").trim().slice(0, 24) || "Guest",
          profileId: String(input.profileId || "").slice(0, 80),
          accountId: String(identity.id),
          joinedAt: now, muted: false, screenSharing: false, voiceToken
        };
      }
      joinedRoom = { ...current, members, updatedAt: now };
      transaction.update(ref, { members, updatedAt: now });
    });
    if (failure) {
      if (failure.status === 404) await deleteSignalDocs(roomId).catch(() => {});
      return { status: failure.status, body: { error: failure.error } };
    }
    if (!joinedRoom) return { status: 409, body: { error: "Could not join this Party room. Please retry." } };
    broadcast(roomId, {
      type: "peer-joined", memberId,
      displayName: joinedRoom.members[memberId].displayName,
      muted: Boolean(joinedRoom.members[memberId].muted),
      screenSharing: Boolean(joinedRoom.members[memberId].screenSharing)
    }, memberId);
    return { status: 200, body: { room: publicRoom(roomId, joinedRoom), you: { memberId, voiceToken } } };
  }

  async function handle(req, res, url, readBody, identity = null) {
    const path = url.pathname;
    if (req.method === "GET" && (path === "/api/voice/rooms" || path === "/api/voice/monitor/rooms")) {
      const snapshot = await rooms.get();
      const rows = [];
      for (const doc of snapshot.docs) {
        const room = doc.data();
        if (!/^11\d{4}$/.test(doc.id)) continue;
        if (Date.now() - Number(room.createdAt || 0) > ROOM_TTL_MS) {
          await deleteRoom(doc.id);
          continue;
        }
        const item = publicRoom(doc.id, room);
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
      const voiceToken = String(input.voiceToken || "");
      const ownsByAccount = Boolean(identity?.id && member?.accountId === String(identity.id));
      const ownsByRoomToken = Boolean(member?.voiceToken && voiceToken && member.voiceToken === voiceToken);
      if (!member || (!ownsByAccount && !ownsByRoomToken)) {
        return json(res, 403, { error: "You cannot leave this Party room as that member." });
      }
      const liveSocket = sockets.get(roomId)?.get(memberId);
      if (liveSocket && liveSocket.readyState === WebSocket.OPEN) {
        try { liveSocket.close(4002, "Member left the Party room"); } catch {}
      }
      const pending = disconnectTimers.get(timerKey(roomId, memberId));
      if (pending) clearTimeout(pending);
      disconnectTimers.delete(timerKey(roomId, memberId));
      await removeMember(roomId, memberId);
      return json(res, 200, { ok: true });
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
        const ref = roomRef(roomId);
        await db.runTransaction(async transaction => {
          const snapshot = await transaction.get(ref);
          if (!snapshot.exists) return;
          const current = snapshot.data();
          if (!current.members?.[targetId]) return;
          const members = { ...current.members, [targetId]: { ...current.members[targetId], muted } };
          transaction.update(ref, { members, updatedAt: Date.now() });
        });
        broadcast(roomId, { type: "mute", memberId: targetId, active: muted });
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
      const snapshot = await rooms.get();
      const all = [];
      for (const doc of snapshot.docs) {
        if (!/^11\d{4}$/.test(doc.id)) continue;
        const room = doc.data();
        if (Date.now() - Number(room.createdAt || 0) > ROOM_TTL_MS) {
          await deleteRoom(doc.id);
          continue;
        }
        all.push(publicRoom(doc.id, room));
      }
      return json(res, 200, { rooms: all });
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
      await deleteRoom(roomId);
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

    await db.runTransaction(async transaction => {
      const ref = roomRef(roomId);
      const snapshot = await transaction.get(ref);
      if (!snapshot.exists) return;
      const current = snapshot.data();
      transaction.update(ref, {
        ["presence." + memberId]: { connectedAt: Date.now() }
      });
    });
    const peerList = Object.entries(room.members || {}).filter(([id]) => id !== memberId).map(([id, item]) => ({
      memberId: id, displayName: String(item.displayName || "Guest"),
      muted: Boolean(item.muted), screenSharing: Boolean(item.screenSharing)
    }));
    ws.send(JSON.stringify({ type: "ready", selfId: memberId, peers: peerList }));
    broadcast(roomId, {
      type: "peer-joined", memberId, displayName: member.displayName || "Guest",
      muted: Boolean(member.muted), screenSharing: Boolean(member.screenSharing)
    }, memberId);

    const deliveredSignalIds = new Set();
    const signalQuery = signalCollection(roomId).where("targetMemberId", "==", memberId);
    const unsubscribeSignals = signalQuery.onSnapshot(snapshot => {
      for (const doc of snapshot.docs) {
        if (deliveredSignalIds.has(doc.id)) continue;
        deliveredSignalIds.add(doc.id);
        if (ws.readyState === WebSocket.OPEN) {
          try { ws.send(JSON.stringify(doc.data().payload)); } catch {}
        }
        doc.ref.delete().catch(error => console.error("party_s4_signal_delete_failed", error.message));
      }
    }, error => {
      console.error("party_s4_signal_listener_failed", error.message);
      if (ws.readyState === WebSocket.OPEN) ws.close(1011, "Signalling storage unavailable");
    });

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
        await signalCollection(roomId).add({ targetMemberId: target, payload: forwarded, createdAt: Date.now() });
        return;
      }
      if (type === "mute" || type === "screen-share") {
        const ref = roomRef(roomId);
        await db.runTransaction(async transaction => {
          const snapshot = await transaction.get(ref);
          if (!snapshot.exists) return;
          const current = snapshot.data();
          if (!current.members?.[memberId]) return;
          const members = {
            ...current.members,
            [memberId]: {
              ...current.members[memberId],
              ...(type === "mute" ? { muted: Boolean(message.active) } : { screenSharing: Boolean(message.active) })
            }
          };
          transaction.update(ref, { members, updatedAt: Date.now() });
        });
      }
      broadcast(roomId, { ...message, memberId }, memberId);
    });

    ws.on("close", async code => {
      unsubscribeSignals();
      const isCurrentSocket = sockets.get(roomId)?.get(memberId) === ws;
      if (!isCurrentSocket) return;
      sockets.get(roomId).delete(memberId);
      if (sockets.get(roomId)?.size === 0) sockets.delete(roomId);
      await db.runTransaction(async transaction => {
        const ref = roomRef(roomId);
        const snapshot = await transaction.get(ref);
        if (!snapshot.exists) return;
        const current = snapshot.data();
        const presence = { ...(current.presence || {}) };
        delete presence[memberId];
        transaction.update(ref, { presence });
      }).catch(error => console.error("party_s4_presence_cleanup_failed", error.message));
      broadcast(roomId, { type: "peer-left", memberId });
      if (code === 4002) return;
      const disconnectTimer = setTimeout(() => {
        removeMember(roomId, memberId).catch(error => console.error("party_s4_member_cleanup_failed", error.message));
        disconnectTimers.delete(key);
      }, RECONNECT_GRACE_MS);
      disconnectTimers.set(key, disconnectTimer);
    });
  });

  const cleanupTimer = setInterval(async () => {
    try {
      const snapshot = await rooms.where("expiresAt", "<=", Date.now()).limit(100).get();
      await Promise.all(snapshot.docs.map(doc => deleteRoom(doc.id)));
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
        }).catch(error => {
          console.error("party_s4_websocket_upgrade_failed", error.message);
          socket.destroy();
        });
      });
    }
  };
}
