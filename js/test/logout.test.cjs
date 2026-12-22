const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

/** The page module with Firebase stubbed: imports dropped, exports turned into globals. */
function loadPage({ deleteToken }) {
  const source = fs
    .readFileSync(path.join(__dirname, "..", "optikpi-push.js"), "utf8")
    .replace(/^import[\s\S]*?;$/gm, "")
    .replace(/^export /gm, "");
  const registrations = {};
  const lookedUp = [];
  const registrationFor = (scriptPath) => {
    let subscribed = true;
    return {
      active: { scriptURL: `https://site.example${scriptPath}`, state: "activated", postMessage() {} },
      pushManager: {
        getSubscription: async () =>
          subscribed
            ? { options: {}, unsubscribe: async () => ((subscribed = false), true) }
            : null,
      },
    };
  };
  const context = vm.createContext({
    URL,
    Uint8Array,
    window: { location: { origin: "https://site.example", href: "https://site.example/" } },
    location: { origin: "https://site.example", href: "https://site.example/" },
    Notification: { permission: "granted", requestPermission: async () => "granted" },
    navigator: {
      serviceWorker: {
        addEventListener() {},
        register: async (scriptPath) => (registrations[scriptPath] ??= registrationFor(scriptPath)),
        getRegistration: async (scope) => (lookedUp.push(scope), undefined),
        getRegistrations: async () => (lookedUp.push("*"), []),
        ready: Promise.resolve(),
      },
    },
    getApps: () => [],
    initializeApp: () => ({}),
    getMessaging: () => ({}),
    isSupported: async () => true,
    getToken: async () => "token",
    onMessage() {},
    deleteToken,
    setTimeout,
    clearTimeout,
    console,
  });
  vm.runInContext(source, context);
  return { context, lookedUp };
}

test("logout offline ends the subscription of a custom service worker without its path", async () => {
  const { context, lookedUp } = loadPage({
    deleteToken: async () => {
      throw new Error("offline");
    },
  });
  await context.initOptikpiPush({ firebaseConfig: {}, vapidKey: "AAAA", serviceWorkerPath: "/custom-sw.js" });
  assert.equal(await context.logoutOptikpiPush(), true);
  assert.deepEqual(lookedUp, []);
});
