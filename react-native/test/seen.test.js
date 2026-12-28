import test from "node:test";
import assert from "node:assert/strict";

import { isFirstDelivery, isFirstLaunchTap, MAX_LAUNCH_TAPS, MAX_SEEN, SEEN_KEEP_MS } from "../src/seen.js";
import { batchStorage, memoryStorage } from "./helpers.js";

const NOW = Date.UTC(2026, 11, 1);

test("a message is drawn once", async () => {
  const storage = memoryStorage();
  assert.equal(await isFirstDelivery(storage, "m1", NOW), true);
  assert.equal(await isFirstDelivery(storage, "m1", NOW + 1000), false);
  assert.equal(await isFirstDelivery(storage, "m2", NOW), true);
});

test("a message without an id is always drawn", async () => {
  const storage = memoryStorage();
  assert.equal(await isFirstDelivery(storage, undefined, NOW), true);
  assert.equal(await isFirstDelivery(storage, undefined, NOW), true);
  assert.equal(storage.map.size, 0);
});

test("an id is forgotten after the keep time", async () => {
  const storage = memoryStorage();
  await isFirstDelivery(storage, "m1", NOW);
  assert.equal(await isFirstDelivery(storage, "m1", NOW + SEEN_KEEP_MS + 1), true);
});

test("keeps at most MAX_SEEN ids, dropping the oldest", async () => {
  const storage = memoryStorage();
  for (let i = 0; i < MAX_SEEN + 5; i++) await isFirstDelivery(storage, `m${i}`, NOW + i);
  assert.equal(storage.map.size, MAX_SEEN);
  assert.equal(storage.map.has("optikpi_push.seen.m0"), false);
  assert.equal(await isFirstDelivery(storage, `m${MAX_SEEN + 4}`, NOW + 999), false);
});

test("reads the kept ids in one batch where the storage can", async () => {
  const storage = batchStorage();
  for (let i = 0; i < 50; i++) await isFirstDelivery(storage, `m${i}`, NOW + i);
  storage.calls.getItem = 0;
  storage.calls.multiGet = 0;
  assert.equal(await isFirstDelivery(storage, "new", NOW + 100), true);
  assert.equal(storage.calls.multiGet, 1);
  assert.equal(storage.calls.getItem, 1);
});

test("a launch tap opens once, also when another tap launched the app in between", async () => {
  const storage = memoryStorage();
  assert.equal(await isFirstLaunchTap(storage, "optikpi_a_0:default"), true);
  assert.equal(await isFirstLaunchTap(storage, "fcm:m1"), true);
  assert.equal(await isFirstLaunchTap(storage, "optikpi_a_0:default"), false);
  assert.equal(await isFirstLaunchTap(storage, "fcm:m1"), false);
});

test("keeps the newest launch taps only", async () => {
  const storage = memoryStorage();
  for (let i = 0; i <= MAX_LAUNCH_TAPS; i++) await isFirstLaunchTap(storage, `tap${i}`);
  assert.equal(await isFirstLaunchTap(storage, `tap${MAX_LAUNCH_TAPS}`), false);
  assert.equal(await isFirstLaunchTap(storage, "tap0"), true);
});

test("a launch tap still opens when storage fails", async () => {
  const fail = async () => {
    throw new Error("storage");
  };
  assert.equal(await isFirstLaunchTap({ getItem: fail, setItem: fail }, "tap"), true);
});
