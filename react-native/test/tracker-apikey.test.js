// The optional SDK key (apiKey) and baseUrl: contract/push-payload.md, "SDK key".
import test from "node:test";
import assert from "node:assert/strict";

import { createTracker, IMPRESSION, reportHeaders, reportUrl } from "../src/tracker.js";
import { fakeServer, memoryStorage } from "./helpers.js";

console.warn = () => {};
const KEY = "sk_test_9f2c";

function setup(config) {
  const server = fakeServer();
  const storage = memoryStorage();
  const tracker = () => createTracker({ config, platform: "android", storage, fetchImpl: server.fetch });
  return { server, storage, tracker };
}

test("without apiKey a report has no Authorization header and no redirect option, as before", async () => {
  const { server, tracker } = setup({ trackUrl: "https://op.example/track", trackingHeaders: {} });
  await tracker().track({ analyticsLabel: "t1" }, IMPRESSION);
  const [{ url, init }] = server.requests;
  assert.equal(url, "https://op.example/track");
  assert.equal(init.headers.Authorization, undefined);
  assert.equal("redirect" in init, false);
});

test("without apiKey or trackUrl nothing is reported, whatever baseUrl says", async () => {
  const { server, tracker } = setup({ trackUrl: null, baseUrl: "https://app.optikpi.com" });
  await tracker().track({ analyticsLabel: "t1" }, IMPRESSION);
  await tracker().flush();
  assert.deepEqual(server.requests, []);
});

test("with apiKey the report carries the Bearer key, replacing the app's Authorization header", async () => {
  const { server, tracker } = setup({
    trackUrl: "https://op.example/track",
    apiKey: KEY,
    trackingHeaders: { authorization: "Bearer other", "x-env": "stage" },
  });
  await tracker().track({ analyticsLabel: "t1" }, IMPRESSION);
  const [{ url, init }] = server.requests;
  assert.equal(url, "https://op.example/track");
  assert.equal(init.headers.Authorization, `Bearer ${KEY}`);
  assert.equal(init.headers.authorization, undefined);
  assert.equal(init.headers["x-env"], "stage");
  assert.equal(init.redirect, "error");
});

test("with apiKey and no trackUrl, reports go to OptiKPI's ingest URL under baseUrl", async () => {
  assert.equal(reportUrl({ apiKey: KEY }), "https://app.optikpi.com/apigw/ingest/firebase");
  assert.equal(
    reportUrl({ apiKey: KEY, baseUrl: "https://dev.optikpi.example/" }),
    "https://dev.optikpi.example/apigw/ingest/firebase"
  );
  assert.equal(reportUrl({ trackUrl: "https://op.example/t", apiKey: KEY, baseUrl: "https://b.example" }), "https://op.example/t");
  assert.equal(reportUrl({ baseUrl: "https://b.example" }), null);
  // A blank trackUrl counts as unset, as in every SDK.
  assert.equal(reportUrl({ trackUrl: "  ", apiKey: KEY }), "https://app.optikpi.com/apigw/ingest/firebase");
  assert.equal(reportUrl({ trackUrl: "", apiKey: null }), null);
  assert.equal(reportHeaders({}).Authorization, undefined);

  const { server, tracker } = setup({ apiKey: KEY });
  await tracker().track({ analyticsLabel: "t1" }, IMPRESSION);
  assert.equal(server.requests[0].url, "https://app.optikpi.com/apigw/ingest/firebase");
});

test("a failed report is kept without the key and resent with the key from config", async () => {
  const { server, storage, tracker } = setup({ trackUrl: "https://op.example/track", apiKey: KEY });
  server.status = 503;
  await tracker().track({ analyticsLabel: "t1" }, IMPRESSION);
  const kept = JSON.stringify([...storage.map.entries()]);
  assert.match(kept, /t1/);
  assert.doesNotMatch(kept, new RegExp(KEY));
  assert.doesNotMatch(kept, /Bearer|op\.example/);

  server.status = 200;
  await tracker().track({ analyticsLabel: "t2" }, IMPRESSION);
  assert.deepEqual(server.sent.slice(-2), ["impression_t2", "impression_t1"]);
  for (const { init } of server.requests) assert.equal(init.headers.Authorization, `Bearer ${KEY}`);
  assert.doesNotMatch(JSON.stringify([...storage.map.entries()]), new RegExp(KEY));
});

test("the key is never logged, also in debug mode", async () => {
  const { setDebug } = await import("../src/log.js");
  const lines = [];
  const saved = { warn: console.warn, log: console.log, debug: console.debug, info: console.info };
  for (const name of Object.keys(saved)) console[name] = (...args) => lines.push(args.join(" "));
  setDebug(true);
  try {
    const { server, tracker } = setup({ trackUrl: "https://op.example/track", apiKey: KEY });
    server.status = 500;
    await tracker().track({ analyticsLabel: "t1" }, IMPRESSION);
    server.status = 200;
    await tracker().track({ analyticsLabel: "t2" }, IMPRESSION);
  } finally {
    setDebug(false);
    Object.assign(console, saved);
  }
  assert.ok(lines.length > 0);
  assert.equal(lines.some((line) => line.includes(KEY)), false, lines.join("\n"));
});

test("an error that quotes the key (a malformed key) isn't logged with it", async () => {
  const lines = [];
  const saved = console.warn;
  console.warn = (...args) => lines.push(args.join(" "));
  try {
    const failing = async () => {
      throw new TypeError(`Invalid header value: "Bearer ${KEY}"`);
    };
    await createTracker({
      config: { trackUrl: "https://op.example/track", apiKey: KEY },
      platform: "android",
      storage: memoryStorage(),
      fetchImpl: failing,
    }).track({ analyticsLabel: "t1" }, IMPRESSION);
  } finally {
    console.warn = saved;
  }
  assert.ok(lines.some((line) => line.includes("TypeError")), lines.join("\n"));
  assert.equal(lines.some((line) => line.includes(KEY)), false, lines.join("\n"));
});

// ---------- The device's FCM token in reports ----------

test("a report carries the device token when Firebase has one, and none otherwise", async () => {
  const server = fakeServer();
  const storage = memoryStorage();
  const config = { trackUrl: "https://op.example/track", trackingHeaders: {} };
  const make = (deviceToken) => createTracker({ config, platform: "ios", storage, fetchImpl: server.fetch, deviceToken });
  await make(undefined).track({ analyticsLabel: "t1" }, IMPRESSION);
  await make(async () => "fcm-token").track({ analyticsLabel: "t2" }, IMPRESSION);
  await make(async () => {
    throw new Error("APNs token not set");
  }).track({ analyticsLabel: "t3" }, IMPRESSION);
  assert.equal("token" in server.reports[0], false);
  assert.equal(server.reports[1].token, "fcm-token");
  assert.equal("token" in server.reports[2], false);
});

test("a kept report holds no token and is resent with the current one", async () => {
  const server = fakeServer();
  const storage = memoryStorage();
  const config = { trackUrl: "https://op.example/track", trackingHeaders: {} };
  const make = (token) =>
    createTracker({ config, platform: "android", storage, fetchImpl: server.fetch, deviceToken: async () => token });
  server.status = 503;
  await make("old-token").track({ analyticsLabel: "t1" }, IMPRESSION);
  assert.ok(storage.map.size > 0);
  assert.equal(JSON.stringify([...storage.map]).includes("old-token"), false);
  server.status = 200;
  await make("new-token").track({ analyticsLabel: "t2" }, IMPRESSION);
  assert.equal(server.sent.at(-1), "impression_t1");
  assert.equal(server.reports.at(-1).token, "new-token");
});
