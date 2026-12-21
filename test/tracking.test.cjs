// The service worker's reports, end to end: a fake fetch, a fake IndexedDB and a fake Firebase.
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const SOURCE = fs.readFileSync(path.join(__dirname, "../optikpi-push-sw.js"), "utf8");
const ORIGIN = "https://casino.example";
const KEY = "sk_test_9f2c";

/** Just enough IndexedDB for the worker's queue: one store, keyed puts, getAll, count. */
function fakeIndexedDB() {
  const stores = new Map();
  return {
    stores,
    open(name) {
      const request = {};
      queueMicrotask(() => {
        const isNew = !stores.has(name);
        if (isNew) stores.set(name, new Map());
        const data = stores.get(name);
        request.result = {
          createObjectStore() {},
          close() {},
          transaction() {
            const transaction = {};
            let pending = 0;
            const run = (work) => {
              pending++;
              const op = {};
              queueMicrotask(() => {
                op.result = work();
                op.onsuccess?.();
                pending--;
                queueMicrotask(() => {
                  if (pending === 0 && !transaction.isDone) {
                    transaction.isDone = true;
                    transaction.oncomplete?.();
                  }
                });
              });
              return op;
            };
            const store = {
              getKey: (key) => run(() => (data.has(key) ? key : undefined)),
              get: (key) => run(() => (data.has(key) ? structuredClone(data.get(key)) : undefined)),
              put: (value, key) => run(() => void data.set(key, structuredClone(value))),
              delete: (key) => run(() => void data.delete(key)),
              count: () => run(() => data.size),
              getAll: () => run(() => [...data.values()].map((value) => structuredClone(value))),
            };
            transaction.objectStore = () => store;
            return transaction;
          },
        };
        if (isNew) request.onupgradeneeded?.();
        request.onsuccess?.();
      });
      return request;
    },
  };
}

/**
 * A worker with `options` passed to init. `responses` are the fetch answers in order (a status,
 * or "throw"); after them every fetch answers 200.
 */
function startWorker(options, responses = [], indexedDB = fakeIndexedDB()) {
  const calls = [];
  const logs = [];
  let onBackgroundMessage = null;
  const log = (...args) => logs.push(args.map(String).join(" "));
  const context = {
    URL,
    JSON,
    AbortSignal,
    structuredClone,
    console: { debug: log, warn: log, log, error: log },
    setTimeout: (fn) => queueMicrotask(fn), // the retry waits pass at once
    clearTimeout() {},
    location: { origin: ORIGIN },
    indexedDB,
    addEventListener() {},
    importScripts() {},
    skipWaiting() {},
    clients: { claim: async () => {} },
    registration: { showNotification: async () => {}, getNotifications: async () => [] },
    firebase: {
      initializeApp() {},
      messaging: () => ({ onBackgroundMessage: (handler) => (onBackgroundMessage = handler) }),
    },
    fetch: async (url, init) => context.fetchImpl(url, init),
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      const answer = responses.shift() ?? 200;
      if (answer === "throw") throw new Error("network down");
      return { ok: answer >= 200 && answer < 300, status: answer };
    },
  };
  vm.runInNewContext(SOURCE, context);
  context.OptikpiPushSW.init({ firebaseConfig: {}, debug: true, ...options });
  const push = (trackingId) =>
    onBackgroundMessage({ messageId: `m-${trackingId}`, data: { analyticsLabel: trackingId, title: "Hi" } });
  const stored = () => JSON.stringify([...(indexedDB.stores.get("optikpi-push")?.values() ?? [])]);
  const setFetch = (impl) => (context.fetchImpl = impl);
  const bodies = () => calls.map((call) => JSON.parse(call.init.body));
  return { calls, logs, push, stored, setFetch, bodies, indexedDB, sw: context.OptikpiPushSW };
}

test("without apiKey a report has no Authorization header and follows redirects as before", async () => {
  const worker = startWorker({ trackUrl: "/api/push/track" });
  await worker.push("t1");
  assert.equal(worker.calls.length, 1);
  const [{ url, init }] = worker.calls;
  assert.equal(url, "/api/push/track");
  assert.equal(init.headers.Authorization, undefined);
  assert.equal(init.headers["x-sdk-version"], `optikpi_push-web/${worker.sw.version}`);
  assert.equal("redirect" in init, false);
});

test("without apiKey or trackUrl nothing is reported, whatever baseUrl says", async () => {
  const worker = startWorker({ baseUrl: "https://app.optikpi.com" });
  await worker.push("t1");
  assert.equal(worker.calls.length, 0);
});

test("with apiKey a report to trackUrl carries the Bearer key and refuses redirects", async () => {
  const worker = startWorker({ trackUrl: "/api/push/track", apiKey: ` ${KEY} ` });
  await worker.push("t1");
  const [{ url, init }] = worker.calls;
  assert.equal(url, "/api/push/track");
  assert.equal(init.headers.Authorization, `Bearer ${KEY}`);
  // x-sdk-version rules are unchanged: same origin only.
  assert.equal(init.headers["x-sdk-version"], `optikpi_push-web/${worker.sw.version}`);
  assert.equal(init.redirect, "error");
});

test("with apiKey and a cross-origin trackUrl: Bearer key, still no x-sdk-version", async () => {
  const worker = startWorker({ trackUrl: "https://api.other.example/track", apiKey: KEY });
  await worker.push("t1");
  const [{ init }] = worker.calls;
  assert.equal(init.headers.Authorization, `Bearer ${KEY}`);
  assert.equal(init.headers["x-sdk-version"], undefined);
});

test("with apiKey and no trackUrl, reports go to OptiKPI's ingest URL under baseUrl", async () => {
  const byDefault = startWorker({ apiKey: KEY });
  await byDefault.push("t1");
  assert.equal(byDefault.calls[0].url, "https://app.optikpi.com/apigw/ingest/firebase");

  const dev = startWorker({ apiKey: KEY, baseUrl: "https://dev.optikpi.example/" });
  await dev.push("t1");
  assert.equal(dev.calls[0].url, "https://dev.optikpi.example/apigw/ingest/firebase");
  assert.equal(dev.calls[0].init.headers.Authorization, `Bearer ${KEY}`);
});

test("trackUrl wins over baseUrl", () => {
  const { sw } = startWorker({});
  assert.equal(sw.reportUrl({ trackUrl: "/t", apiKey: KEY, baseUrl: "https://b.example" }), "/t");
  assert.equal(sw.reportUrl({ trackUrl: null, apiKey: null, baseUrl: "https://b.example" }), null);
  // A blank trackUrl counts as unset, as in every SDK.
  assert.equal(sw.reportUrl({ trackUrl: "  ", apiKey: KEY }), "https://app.optikpi.com/apigw/ingest/firebase");
  assert.equal(sw.reportUrl({ trackUrl: "", apiKey: null }), null);
});

test("a failed report is kept without the key and resent with the key from config", async () => {
  // t1: three tries fail, so it's kept. t2 then gets through and the kept t1 follows.
  const worker = startWorker({ trackUrl: "https://api.other.example/track", apiKey: KEY }, [503, "throw", 503]);
  await worker.push("t1");
  assert.equal(worker.calls.length, 3);
  assert.match(worker.stored(), /"trackingId":"t1"/);
  assert.doesNotMatch(worker.stored(), new RegExp(KEY));
  assert.doesNotMatch(worker.stored(), /Bearer|Authorization|api\.other/);

  await worker.push("t2");
  const sent = worker.calls.slice(3).map(({ init }) => JSON.parse(init.body).trackingId).sort();
  assert.deepEqual(sent, ["t1", "t2"]);
  for (const { url, init } of worker.calls) {
    assert.equal(url, "https://api.other.example/track");
    assert.equal(init.headers.Authorization, `Bearer ${KEY}`);
  }
  assert.equal(worker.stored(), "[]");
});

test("the key is never logged, also in debug mode", async () => {
  const worker = startWorker({ trackUrl: "/api/push/track", apiKey: KEY }, [500, 500, 500]);
  await worker.push("t1");
  await worker.push("t2");
  assert.ok(worker.logs.length > 0);
  assert.equal(worker.logs.some((line) => line.includes(KEY)), false, worker.logs.join("\n"));
});

test("an error that quotes the key (a malformed key) isn't logged with it", async () => {
  const worker = startWorker({ trackUrl: "/api/push/track", apiKey: KEY });
  // fetch rejects a header value it can't send, quoting it.
  worker.setFetch(async () => {
    throw new TypeError(`Invalid header value: "Bearer ${KEY}"`);
  });
  await worker.push("t1");
  assert.ok(worker.logs.some((line) => line.includes("TypeError")), worker.logs.join("\n"));
  assert.equal(worker.logs.some((line) => line.includes(KEY)), false, worker.logs.join("\n"));
});

// ---------- The device's FCM token in reports ----------

const TOKEN = "fcm-token-of-this-browser";

test("a report carries the device token the page handed over, and none before", async () => {
  const worker = startWorker({ trackUrl: "/api/push/track" });
  await worker.push("t1");
  await worker.sw.setDeviceToken(TOKEN);
  await worker.push("t2");
  assert.equal("token" in worker.bodies()[0], false);
  assert.deepEqual(worker.bodies()[1], { trackingId: "t2", status: "impression", platform: "web", token: TOKEN });
});

test("logout forgets the token: later reports carry none", async () => {
  const worker = startWorker({ trackUrl: "/api/push/track", apiKey: KEY });
  await worker.sw.setDeviceToken(TOKEN);
  await worker.sw.setDeviceToken(null);
  await worker.push("t1");
  assert.equal("token" in worker.bodies()[0], false);
});

test("the token outlasts the worker: a restarted worker reads it back", async () => {
  const first = startWorker({ trackUrl: "/api/push/track" });
  await first.sw.setDeviceToken(TOKEN);
  const restarted = startWorker({ trackUrl: "/api/push/track" }, [], first.indexedDB);
  await restarted.push("t1");
  assert.equal(restarted.bodies()[0].token, TOKEN);
});

test("a kept report holds no token and is resent with the current one", async () => {
  const worker = startWorker({ apiKey: KEY }, ["throw", "throw", "throw"]);
  await worker.sw.setDeviceToken("old-token");
  await worker.push("t1");
  assert.equal(worker.stored().includes("token"), false);
  await worker.sw.setDeviceToken(TOKEN);
  await worker.push("t2");
  const resent = worker.bodies().filter((body) => body.trackingId === "t1").at(-1);
  assert.equal(resent.token, TOKEN);
});
