// CastDoo creator tools: alerts, polls, reactions, schedule, moderation, analytics,
// clip markers and co-stream guest invites.
//
// Like voice rooms, everything here is intentionally ephemeral and in memory: no database,
// no stream keys, no payment data. A channel is created by the broadcaster, who receives a
// secret owner token. Owner-only actions need that token in the X-Owner-Token header;
// viewer actions (vote, react, moderation check, join co-stream) are open but rate limited.
import { randomBytes, timingSafeEqual } from "node:crypto";

export const CHANNEL_TTL_MS = 12 * 60 * 60 * 1000;
const MAX_CHANNELS = 2000;
const MAX_BODY = 8 * 1024;
const MAX_ALERTS = 100;
const MAX_CLIPS = 200;
const MAX_SCHEDULE = 30;
const MAX_ANALYTICS_SAMPLES = 2000;
const MAX_GUESTS = 3;
const MAX_BLOCKED_WORDS = 200;
const REACTION_EMOJI = new Set(["❤️", "🔥", "😂", "👏", "😮", "🎉", "👍", "💯"]);
const ALERT_TYPES = new Set(["follow", "subscribe", "raid", "milestone", "custom"]);
const PLATFORMS = new Set(["youtube", "twitch", "kick", "facebook", "custom"]);

export const OVERLAY_TEMPLATES = [
  { id: "clean-lower-third", name: "Clean lower third", kind: "lower-third", description: "Name and title bar at the bottom left." },
  { id: "neon-frame", name: "Neon frame", kind: "frame", description: "Glowing border around the whole scene." },
  { id: "webcam-bubble", name: "Webcam bubble", kind: "webcam", description: "Round camera frame in the bottom corner." },
  { id: "chat-box", name: "Chat box", kind: "chat", description: "Translucent live-chat panel on the right." },
  { id: "starting-soon", name: "Starting soon", kind: "full-screen", description: "Countdown card shown before going live." },
  { id: "be-right-back", name: "Be right back", kind: "full-screen", description: "Break card with a short message." },
  { id: "alert-banner", name: "Alert banner", kind: "alert", description: "Top banner used for follow and subscribe alerts." },
  { id: "poll-card", name: "Poll card", kind: "poll", description: "Live poll with bars for each option." }
];

export const STREAM_PRESETS = [
  { id: "low-latency", name: "Low latency", width: 1280, height: 720, fps: 30, videoKbps: 2500, audioKbps: 96, keyframeSeconds: 1,
    note: "Keyframe every second and a moderate bitrate so viewers see you with the least delay. Platform low-latency mode must also be on." },
  { id: "balanced", name: "Balanced", width: 1280, height: 720, fps: 30, videoKbps: 3500, audioKbps: 128, keyframeSeconds: 2, note: "Good default for most phones and networks." },
  { id: "quality", name: "High quality", width: 1920, height: 1080, fps: 60, videoKbps: 6000, audioKbps: 160, keyframeSeconds: 2, note: "Needs a strong device and a stable upload." },
  { id: "data-saver", name: "Data saver", width: 854, height: 480, fps: 30, videoKbps: 1200, audioKbps: 96, keyframeSeconds: 2, note: "For weak mobile data." }
];

const channels = new Map();
const ipHits = new Map();

export class ApiError extends Error {
  constructor(status, message) { super(message); this.status = status; }
}

export function clean(value, max) {
  return String(value ?? "").replace(/[\u0000-\u001f\u007f]/g, " ").replace(/\s+/g, " ").trim().slice(0, max);
}
function int(value, min, max, fallback) {
  const n = Math.floor(Number(value));
  return Number.isFinite(n) ? Math.min(max, Math.max(min, n)) : fallback;
}
function newId(bytes) { return randomBytes(bytes).toString("hex"); }

export function createChannel(now = Date.now()) {
  prune(now);
  if (channels.size >= MAX_CHANNELS) throw new ApiError(503, "Creator tools are at capacity. Try again later.");
  const channel = {
    channelId: newId(6), ownerToken: newId(24), createdAt: now, updatedAt: now,
    alerts: [], alertSeq: 0, poll: null, reactions: {}, schedule: [], clips: [],
    moderation: { blockedWords: [], maxLinks: 0, floodLimit: 8, defaultTimeoutSec: 60 },
    timeouts: new Map(), recent: new Map(), analytics: [], invites: new Map(), guests: new Map()
  };
  channels.set(channel.channelId, channel);
  return channel;
}

export function resetForTests() { channels.clear(); ipHits.clear(); }

function prune(now) {
  for (const [id, channel] of channels) if (now - channel.updatedAt > CHANNEL_TTL_MS) channels.delete(id);
  for (const [ip, hits] of ipHits) if (!hits.some(t => now - t < 60000)) ipHits.delete(ip);
}

function checkOwner(channel, token) {
  const a = Buffer.from(String(token || ""));
  const b = Buffer.from(channel.ownerToken);
  if (a.length !== b.length || !timingSafeEqual(a, b)) throw new ApiError(401, "Owner token required.");
}

// ---------- alerts ----------
export function addAlert(channel, input, now = Date.now()) {
  const type = ALERT_TYPES.has(input?.type) ? input.type : "custom";
  const alert = {
    seq: ++channel.alertSeq, type, at: now,
    name: clean(input?.name, 40), message: clean(input?.message, 140),
    amount: input?.amount === undefined ? undefined : int(input.amount, 0, 1_000_000, 0)
  };
  if (!alert.name && !alert.message) throw new ApiError(400, "Alert needs a name or message.");
  channel.alerts.push(alert);
  if (channel.alerts.length > MAX_ALERTS) channel.alerts.splice(0, channel.alerts.length - MAX_ALERTS);
  return alert;
}
export function alertsSince(channel, since) {
  const after = int(since, 0, Number.MAX_SAFE_INTEGER, 0);
  return { alerts: channel.alerts.filter(a => a.seq > after), latest: channel.alertSeq };
}

// ---------- polls & reactions ----------
export function createPoll(channel, input, now = Date.now()) {
  const question = clean(input?.question, 120);
  const options = (Array.isArray(input?.options) ? input.options : []).map(o => clean(o, 50)).filter(Boolean);
  if (!question) throw new ApiError(400, "Poll needs a question.");
  if (options.length < 2 || options.length > 6) throw new ApiError(400, "Poll needs 2 to 6 options.");
  const durationSec = int(input?.durationSec, 10, 3600, 120);
  channel.poll = { id: newId(4), question, options, votes: options.map(() => 0), voters: new Map(), startedAt: now, endsAt: now + durationSec * 1000, closed: false };
  return publicPoll(channel.poll, now);
}
export function publicPoll(poll, now = Date.now()) {
  if (!poll) return null;
  const closed = poll.closed || now >= poll.endsAt;
  const total = poll.votes.reduce((a, b) => a + b, 0);
  return { id: poll.id, question: poll.question, closed, endsAt: poll.endsAt, totalVotes: total,
    options: poll.options.map((text, i) => ({ text, votes: poll.votes[i], percent: total ? Math.round(poll.votes[i] * 100 / total) : 0 })) };
}
export function votePoll(channel, input, now = Date.now()) {
  const poll = channel.poll;
  if (!poll || poll.closed || now >= poll.endsAt) throw new ApiError(409, "No poll is open.");
  const voterId = clean(input?.voterId, 64);
  const index = Number(input?.optionIndex);
  if (!voterId) throw new ApiError(400, "voterId is required.");
  if (!Number.isInteger(index) || index < 0 || index >= poll.options.length) throw new ApiError(400, "Invalid option.");
  if (poll.voters.has(voterId)) throw new ApiError(409, "Already voted.");
  poll.voters.set(voterId, index);
  poll.votes[index] += 1;
  return publicPoll(poll, now);
}
export function addReaction(channel, input) {
  const emoji = String(input?.emoji || "");
  if (!REACTION_EMOJI.has(emoji)) throw new ApiError(400, "Unsupported reaction.");
  channel.reactions[emoji] = (channel.reactions[emoji] || 0) + 1;
  return { ...channel.reactions };
}

// ---------- schedule ----------
export function addSchedule(channel, input, now = Date.now()) {
  const title = clean(input?.title, 80);
  const startsAt = Date.parse(String(input?.startsAt || ""));
  if (!title) throw new ApiError(400, "Schedule needs a title.");
  if (!Number.isFinite(startsAt)) throw new ApiError(400, "startsAt must be an ISO date-time.");
  if (startsAt < now - 60000) throw new ApiError(400, "startsAt is in the past.");
  if (channel.schedule.length >= MAX_SCHEDULE) throw new ApiError(409, "Schedule is full.");
  const platform = PLATFORMS.has(input?.platform) ? input.platform : "custom";
  const entry = { id: newId(4), title, startsAt: new Date(startsAt).toISOString(), platform, note: clean(input?.note, 200) };
  channel.schedule.push(entry);
  channel.schedule.sort((a, b) => a.startsAt.localeCompare(b.startsAt));
  return entry;
}
export function upcoming(channel, now = Date.now()) {
  return channel.schedule.filter(e => Date.parse(e.startsAt) >= now - 3600000);
}

// ---------- moderation ----------
export function setModeration(channel, input) {
  const words = (Array.isArray(input?.blockedWords) ? input.blockedWords : [])
    .map(w => clean(w, 40).toLowerCase()).filter(Boolean).slice(0, MAX_BLOCKED_WORDS);
  channel.moderation = {
    blockedWords: [...new Set(words)],
    maxLinks: int(input?.maxLinks, 0, 10, 0),
    floodLimit: int(input?.floodLimit, 2, 60, 8),
    defaultTimeoutSec: int(input?.defaultTimeoutSec, 5, 86400, 60)
  };
  return channel.moderation;
}
export function timeoutUser(channel, userId, seconds, now = Date.now()) {
  const id = clean(userId, 64);
  if (!id) throw new ApiError(400, "userId is required.");
  const secs = int(seconds, 1, 86400, channel.moderation.defaultTimeoutSec);
  channel.timeouts.set(id, now + secs * 1000);
  return { userId: id, until: now + secs * 1000 };
}
export function checkMessage(channel, input, now = Date.now()) {
  const userId = clean(input?.userId, 64);
  const text = String(input?.text ?? "").slice(0, 500);
  if (!userId) throw new ApiError(400, "userId is required.");
  const until = channel.timeouts.get(userId);
  if (until && until > now) return { allowed: false, reason: "timeout", retryAfterSec: Math.ceil((until - now) / 1000) };
  if (until) channel.timeouts.delete(userId);
  const hits = (channel.recent.get(userId) || []).filter(t => now - t < 10000);
  hits.push(now);
  channel.recent.set(userId, hits);
  if (channel.recent.size > 5000) channel.recent.clear();
  if (hits.length > channel.moderation.floodLimit) return { allowed: false, reason: "flood" };
  const lower = text.toLowerCase();
  const squashed = lower.replace(/[^a-z0-9ऀ-ॿ]+/g, "");
  for (const word of channel.moderation.blockedWords) {
    if (lower.includes(word) || squashed.includes(word.replace(/[^a-z0-9ऀ-ॿ]+/g, ""))) return { allowed: false, reason: "blocked-word" };
  }
  const links = (lower.match(/https?:\/\/|www\./g) || []).length;
  if (links > channel.moderation.maxLinks) return { allowed: false, reason: "links" };
  return { allowed: true };
}

// ---------- analytics ----------
export function addSample(channel, input, now = Date.now()) {
  const sample = { at: now, viewers: int(input?.viewers, 0, 10_000_000, 0), chatMessages: int(input?.chatMessages, 0, 10_000_000, 0) };
  channel.analytics.push(sample);
  if (channel.analytics.length > MAX_ANALYTICS_SAMPLES) channel.analytics.splice(0, channel.analytics.length - MAX_ANALYTICS_SAMPLES);
  return sample;
}
export function summarize(channel) {
  const s = channel.analytics;
  if (!s.length) return { samples: 0, peakViewers: 0, averageViewers: 0, totalChatMessages: 0, peakAt: null, durationSec: 0 };
  let peak = s[0];
  let sum = 0;
  for (const item of s) { sum += item.viewers; if (item.viewers > peak.viewers) peak = item; }
  return { samples: s.length, peakViewers: peak.viewers, peakAt: new Date(peak.at).toISOString(),
    averageViewers: Math.round(sum / s.length), totalChatMessages: Math.max(...s.map(x => x.chatMessages)),
    durationSec: Math.round((s[s.length - 1].at - s[0].at) / 1000) };
}

// ---------- clip markers ----------
// Markers only record WHERE on the local recording a highlight is. The video itself never
// leaves the device; the Video Editor trims the recording using these markers.
export function addClip(channel, input, now = Date.now()) {
  if (channel.clips.length >= MAX_CLIPS) throw new ApiError(409, "Clip marker limit reached.");
  const clip = { id: newId(4), at: now, atSeconds: int(input?.atSeconds, 0, 86400, 0),
    durationSec: int(input?.durationSec, 5, 300, 30), title: clean(input?.title, 80) || "Highlight" };
  channel.clips.push(clip);
  return clip;
}

// ---------- co-stream guests ----------
export function createInvite(channel, input) {
  if (channel.invites.size >= 10) throw new ApiError(409, "Too many open invites.");
  const code = String(100000 + (randomBytes(4).readUInt32BE() % 900000));
  const invite = { code, label: clean(input?.label, 40) || "Guest", voiceRoomId: /^\d{6}$/.test(String(input?.voiceRoomId || "")) ? String(input.voiceRoomId) : null };
  channel.invites.set(code, invite);
  return invite;
}
export function joinInvite(channel, input, now = Date.now()) {
  const invite = channel.invites.get(String(input?.code || ""));
  if (!invite) throw new ApiError(404, "Invite not found.");
  if (channel.guests.size >= MAX_GUESTS) throw new ApiError(409, "Co-stream is full.");
  const displayName = clean(input?.displayName, 32);
  if (!displayName) throw new ApiError(400, "displayName is required.");
  const guest = { guestId: newId(4), displayName, joinedAt: now, voiceRoomId: invite.voiceRoomId };
  channel.guests.set(guest.guestId, guest);
  channel.invites.delete(invite.code);
  return guest;
}

// ---------- HTTP ----------
async function readBody(req) {
  let raw = "";
  for await (const chunk of req) {
    raw += chunk;
    if (raw.length > MAX_BODY) throw new ApiError(413, "Request too large.");
  }
  if (!raw) return {};
  try { return JSON.parse(raw); } catch { throw new ApiError(400, "Invalid JSON."); }
}

function limited(ip, now = Date.now()) {
  const hits = (ipHits.get(ip) || []).filter(t => now - t < 60000);
  hits.push(now);
  ipHits.set(ip, hits);
  return hits.length > 240;
}

const ROUTE = /^\/api\/creator\/channels\/([a-f0-9]{12})\/([a-z]+)(?:\/([a-z]+))?$/;

/** Returns true when the request belonged to creator tools (and was answered). */
export async function handleCreator(req, res, url, send) {
  if (!url.pathname.startsWith("/api/creator/")) return false;
  try {
    const now = Date.now();
    if (limited(req.socket?.remoteAddress || "unknown", now)) throw new ApiError(429, "Too many requests.");
    const method = req.method;
    if (method === "GET" && url.pathname === "/api/creator/overlays/templates") return send(res, 200, { templates: OVERLAY_TEMPLATES }), true;
    if (method === "GET" && url.pathname === "/api/creator/presets") return send(res, 200, { presets: STREAM_PRESETS }), true;
    if (method === "POST" && url.pathname === "/api/creator/channels") {
      const c = createChannel(now);
      return send(res, 201, { channelId: c.channelId, ownerToken: c.ownerToken }), true;
    }
    const m = ROUTE.exec(url.pathname);
    if (!m) throw new ApiError(404, "Not found.");
    const channel = channels.get(m[1]);
    if (!channel) throw new ApiError(404, "Channel not found or expired.");
    channel.updatedAt = now;
    const owner = () => checkOwner(channel, req.headers["x-owner-token"]);
    const [, , area, sub] = m;
    const body = method === "POST" || method === "PUT" ? await readBody(req) : {};
    const key = `${method} ${area}${sub ? "/" + sub : ""}`;
    switch (key) {
      case "POST alerts": owner(); return send(res, 201, addAlert(channel, body, now)), true;
      case "GET alerts": return send(res, 200, alertsSince(channel, url.searchParams.get("since"))), true;
      case "POST polls": owner(); return send(res, 201, createPoll(channel, body, now)), true;
      case "GET polls": return send(res, 200, { poll: publicPoll(channel.poll, now) }), true;
      case "POST polls/vote": return send(res, 200, votePoll(channel, body, now)), true;
      case "POST polls/close": owner(); if (channel.poll) channel.poll.closed = true; return send(res, 200, { poll: publicPoll(channel.poll, now) }), true;
      case "POST reactions": return send(res, 200, { reactions: addReaction(channel, body) }), true;
      case "GET reactions": return send(res, 200, { reactions: channel.reactions }), true;
      case "POST schedule": owner(); return send(res, 201, addSchedule(channel, body, now)), true;
      case "GET schedule": return send(res, 200, { entries: upcoming(channel, now) }), true;
      case "DELETE schedule": {
        owner();
        const id = url.searchParams.get("id");
        channel.schedule = channel.schedule.filter(e => e.id !== id);
        return send(res, 200, { entries: upcoming(channel, now) }), true;
      }
      case "PUT moderation": owner(); return send(res, 200, setModeration(channel, body)), true;
      case "GET moderation": owner(); return send(res, 200, channel.moderation), true;
      case "POST moderation/check": return send(res, 200, checkMessage(channel, body, now)), true;
      case "POST moderation/timeout": owner(); return send(res, 200, timeoutUser(channel, body?.userId, body?.seconds, now)), true;
      case "POST analytics": owner(); return send(res, 201, addSample(channel, body, now)), true;
      case "GET analytics": owner(); return send(res, 200, summarize(channel)), true;
      case "POST clips": owner(); return send(res, 201, addClip(channel, body, now)), true;
      case "GET clips": owner(); return send(res, 200, { clips: channel.clips }), true;
      case "DELETE clips": {
        owner();
        const id = url.searchParams.get("id");
        channel.clips = channel.clips.filter(c => c.id !== id);
        return send(res, 200, { clips: channel.clips }), true;
      }
      case "POST costream/invite": owner(); return send(res, 201, createInvite(channel, body)), true;
      case "POST costream/join": return send(res, 201, joinInvite(channel, body, now)), true;
      case "GET costream": owner(); return send(res, 200, { guests: [...channel.guests.values()], invites: [...channel.invites.values()] }), true;
      case "DELETE costream": {
        owner();
        channel.guests.delete(url.searchParams.get("guestId") || "");
        return send(res, 200, { guests: [...channel.guests.values()] }), true;
      }
      default: throw new ApiError(404, "Not found.");
    }
  } catch (error) {
    const status = error instanceof ApiError ? error.status : 500;
    send(res, status, { error: status === 500 ? "Internal error." : error.message });
    return true;
  }
}
