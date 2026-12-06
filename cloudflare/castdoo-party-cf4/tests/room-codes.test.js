import test from "node:test";
import assert from "node:assert/strict";
import {
  generateRoomCode,
  roomDirectoryNameFor,
  roomPrefixFor,
  roomSuffixLengthFor,
  validRoomCode
} from "../src/index.js";

test("CF4 room IDs are 10 plus exactly four digits", () => {
  const env = { ROOM_PREFIX: "10" };
  assert.equal(roomPrefixFor(env), "10");
  assert.equal(roomSuffixLengthFor(env), 4);
  assert.equal(generateRoomCode(env, () => 0.4827), "104827");
  assert.equal(generateRoomCode(env, () => 0), "100000");
  assert.equal(generateRoomCode(env, () => 0.99999), "109999");
  assert.equal(validRoomCode(env, "104827"), true);
  assert.equal(validRoomCode(env, "100000"), true);
  assert.equal(validRoomCode(env, "109999"), true);
  assert.equal(validRoomCode(env, "10482"), false);
  assert.equal(validRoomCode(env, "1048270"), false);
  assert.equal(validRoomCode(env, "904827"), false);
});

test("existing CF1 and CF2 prefixes still validate five-digit suffixes", () => {
  for (const prefix of ["8", "9"]) {
    const env = { ROOM_PREFIX: prefix };
    const code = generateRoomCode(env, () => 0.12345);
    assert.equal(code.length, 6);
    assert.equal(code.slice(0, 1), prefix);
    assert.equal(validRoomCode(env, code), true);
    assert.equal(validRoomCode(env, prefix + "1234"), false);
  }
});

test("CF4 uses a distinct Durable Object directory partition", () => {
  assert.equal(roomDirectoryNameFor({ ROOM_PREFIX: "10" }, "104827"), "rooms-10");
  assert.equal(roomDirectoryNameFor({ ROOM_PREFIX: "10" }, "912345"), "rooms-global");
  assert.equal(roomDirectoryNameFor({ ROOM_PREFIX: "9" }, "912345"), "rooms-9");
});
