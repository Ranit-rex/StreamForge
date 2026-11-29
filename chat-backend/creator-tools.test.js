import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import { handleCreator, resetForTests, createChannel, checkMessage, setModeration, timeoutUser, addSchedule, ApiError } from "./creator-tools.js";

function send(res, status, body) {
  res.writeHead(status, { "Content-Type": "application/json" });
  res.end(JSON.stringify(body));
}

async function withServer(fn) {
  resetForTests();
  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, "http://localhost");
    if (!(await handleCreator(req, res, url, send))) send(res, 404, { error: "x" });
  });
  await new Promise(r => server.listen(0, "127.0.0.1", r));
  const base = `http://127.0.0.1:${server.address().port}`;
  const call = async (method, path, body, token) => {
    const r = await fetch(base + path, { method, headers: { "Content-Type": "application/json", ...(token ? { "X-Owner-Token": token } : {}) }, body: body ? JSON.stringify(body) : undefined });
    return { status: r.status, body: await r.json() };
  };
  try { await fn(call); } finally { await new Promise(r => server.close(r)); resetForTests(); }
}

test("owner-only actions need the token, viewer actions do not", async () => {
  await withServer(async call => {
    const created = await call("POST", "/api/creator/channels");
    assert.equal(created.status, 201);
    const { channelId, ownerToken } = created.body;
    const base = `/api/creator/channels/${channelId}`;
    assert.equal((await call("POST", base + "/alerts", { type: "follow", name: "Asha" })).status, 401);
    assert.equal((await call("POST", base + "/alerts", { type: "follow", name: "Asha" }, "wrong-token")).status, 401);
    assert.equal((await call("POST", base + "/alerts", { type: "follow", name: "Asha" }, ownerToken)).status, 201);
    const fetched = await call("GET", base + "/alerts?since=0");
    assert.equal(fetched.body.alerts.length, 1);
    assert.equal((await call("GET", base + "/alerts?since=1")).body.alerts.length, 0);
    assert.equal((await call("GET", "/api/creator/channels/abcdefabcdef/alerts")).status, 404);
  });
});

test("polls: one vote per viewer, percentages, close", async () => {
  await withServer(async call => {
    const { channelId, ownerToken } = (await call("POST", "/api/creator/channels")).body;
    const base = `/api/creator/channels/${channelId}`;
    assert.equal((await call("POST", base + "/polls", { question: "Q", options: ["only one"] }, ownerToken)).status, 400);
    assert.equal((await call("POST", base + "/polls", { question: "Game?", options: ["A", "B"] }, ownerToken)).status, 201);
    assert.equal((await call("POST", base + "/polls/vote", { voterId: "v1", optionIndex: 0 })).status, 200);
    assert.equal((await call("POST", base + "/polls/vote", { voterId: "v1", optionIndex: 1 })).status, 409);
    assert.equal((await call("POST", base + "/polls/vote", { voterId: "v2", optionIndex: 9 })).status, 400);
    const last = await call("POST", base + "/polls/vote", { voterId: "v3", optionIndex: 0 });
    assert.equal(last.body.totalVotes, 2);
    assert.equal(last.body.options[0].percent, 100);
    const closed = await call("POST", base + "/polls/close", {}, ownerToken);
    assert.equal(closed.body.poll.closed, true);
    assert.equal((await call("POST", base + "/polls/vote", { voterId: "v4", optionIndex: 0 })).status, 409);
  });
});

test("reactions only accept the allowed emoji", async () => {
  await withServer(async call => {
    const { channelId } = (await call("POST", "/api/creator/channels")).body;
    const base = `/api/creator/channels/${channelId}`;
    assert.equal((await call("POST", base + "/reactions", { emoji: "🔥" })).body.reactions["🔥"], 1);
    assert.equal((await call("POST", base + "/reactions", { emoji: "<script>" })).status, 400);
  });
});

test("moderation: blocked words, evasion, links, timeout, flood", () => {
  resetForTests();
  const c = createChannel();
  setModeration(c, { blockedWords: ["badword"], maxLinks: 0, floodLimit: 3 });
  const t = Date.now();
  assert.equal(checkMessage(c, { userId: "u", text: "hello" }, t).allowed, true);
  assert.equal(checkMessage(c, { userId: "u2", text: "you BAD-word" }, t).reason, "blocked-word");
  assert.equal(checkMessage(c, { userId: "u3", text: "see https://x.example" }, t).reason, "links");
  timeoutUser(c, "u4", 30, t);
  assert.equal(checkMessage(c, { userId: "u4", text: "hi" }, t + 1000).reason, "timeout");
  assert.equal(checkMessage(c, { userId: "u4", text: "hi" }, t + 31000).allowed, true);
  for (let i = 0; i < 3; i++) checkMessage(c, { userId: "f", text: "x" }, t);
  assert.equal(checkMessage(c, { userId: "f", text: "x" }, t).reason, "flood");
  assert.equal(checkMessage(c, { userId: "f", text: "x" }, t + 11000).allowed, true);
});

test("schedule rejects past dates and sorts entries", () => {
  resetForTests();
  const c = createChannel();
  const now = Date.parse("2026-12-01T10:00:00Z");
  assert.throws(() => addSchedule(c, { title: "Old", startsAt: "2026-11-01T10:00:00Z" }, now), ApiError);
  addSchedule(c, { title: "Later", startsAt: "2026-12-03T10:00:00Z" }, now);
  addSchedule(c, { title: "Sooner", startsAt: "2026-12-02T10:00:00Z", platform: "youtube" }, now);
  assert.deepEqual(c.schedule.map(e => e.title), ["Sooner", "Later"]);
});

test("analytics summary, clips and co-stream invites", async () => {
  await withServer(async call => {
    const { channelId, ownerToken } = (await call("POST", "/api/creator/channels")).body;
    const base = `/api/creator/channels/${channelId}`;
    await call("POST", base + "/analytics", { viewers: 10, chatMessages: 5 }, ownerToken);
    await call("POST", base + "/analytics", { viewers: 30, chatMessages: 20 }, ownerToken);
    const s = (await call("GET", base + "/analytics", null, ownerToken)).body;
    assert.equal(s.peakViewers, 30);
    assert.equal(s.averageViewers, 20);
    assert.equal(s.totalChatMessages, 20);
    assert.equal((await call("GET", base + "/analytics")).status, 401);

    const clip = await call("POST", base + "/clips", { atSeconds: 125, durationSec: 20, title: "Ace" }, ownerToken);
    assert.equal(clip.body.atSeconds, 125);
    assert.equal((await call("GET", base + "/clips", null, ownerToken)).body.clips.length, 1);

    const invite = (await call("POST", base + "/costream/invite", { label: "Friend", voiceRoomId: "123456" }, ownerToken)).body;
    assert.match(invite.code, /^\d{6}$/);
    const joined = await call("POST", base + "/costream/join", { code: invite.code, displayName: "Rohan" });
    assert.equal(joined.status, 201);
    assert.equal(joined.body.voiceRoomId, "123456");
    assert.equal((await call("POST", base + "/costream/join", { code: invite.code, displayName: "Again" })).status, 404);
  });
});

test("catalog endpoints and oversized bodies", async () => {
  await withServer(async call => {
    assert.ok((await call("GET", "/api/creator/overlays/templates")).body.templates.length >= 6);
    const presets = (await call("GET", "/api/creator/presets")).body.presets;
    assert.ok(presets.some(p => p.id === "low-latency" && p.keyframeSeconds === 1));
    const { channelId, ownerToken } = (await call("POST", "/api/creator/channels")).body;
    const big = await call("POST", `/api/creator/channels/${channelId}/alerts`, { name: "x".repeat(20000) }, ownerToken);
    assert.equal(big.status, 413);
  });
});
