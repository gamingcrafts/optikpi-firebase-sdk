# OptiKPI web push SDK

Shows OptiKPI pushes in the browser through Firebase Cloud Messaging: background and foreground,
with action buttons and banner image, and reports impression and click to OptiKPI.

It acts only on OptiKPI's pushes (those with a tracking id or `optikpiKey`): the page forwards
only those to the service worker, and the service worker draws and tracks only those. Your site's
own pushes stay with Firebase and your own `onMessage` handler.

## Files

| File | Runs in | |
|---|---|---|
| `optikpi-push.js` (`@optikpi/push-web`) | the page (ES module, needs the `firebase` npm package) | Permission, service worker, FCM token, foreground pushes, tap navigation, logout. |
| `optikpi-push-sw.js` | the service worker (classic script) | Draws pushes, handles taps and buttons, tracking. |

## Get the SDK

Both files come from the `js-v0` channel, a branch that moves to every 0.x release and never
breaks your integration (see [Releases](../README.md#releases)). New releases reach your site
without a change on your side.

- **`optikpi-push-sw.js`**: nothing to host. Your service worker imports it from jsDelivr (step 1)
  and the browser takes each release at a later service-worker update check. That can take up to a
  week, because Firebase's `getToken` registers the worker with the browser's cache on. To get
  releases at the next page visit, register the file yourself with `{ updateViaCache: "none" }` and pass
  the registration to `getToken` as `serviceWorkerRegistration`.
- **`optikpi-push.js`**: install the channel with npm. Your bundler (Vite, webpack, Next.js…)
  resolves its `firebase/app` and `firebase/messaging` imports, so also `npm install firebase`
  (version 10 or later):

  ```bash
  npm install "github:gamingcrafts/optikpi-firebase-sdk#js-v0"
  ```

  To take a newer release of the page part, run the same command again and deploy. Most changes
  are in the service worker, which updates by itself.

If your Content Security Policy limits scripts, allow `https://cdn.jsdelivr.net` and
`https://www.gstatic.com` (where the worker loads Firebase from). If a policy also covers the service worker file (its own
response headers), its `connect-src` must allow `https://app.optikpi.com`, or your `baseUrl` or
cross-origin `trackUrl`: the browser blocks the reports otherwise.

To pin one release instead: import the worker from
`https://cdn.jsdelivr.net/gh/gamingcrafts/optikpi-firebase-sdk@js-v0.3.0/js/optikpi-push-sw.js`
(a tag holds the whole repository, hence `/js/`) and copy `js/optikpi-push.js` from that tag
into your source.

## Integration

**Before you start:** your app already gets its FCM token, has permission to show notifications, and
sends the token to OptiKPI in the player's profile (`push_token`). The SDK only handles delivery: it
shows OptiKPI's pushes, opens their taps and reports impressions and clicks.

You need your Firebase web config, and the same Firebase project's service account key set up in OptiKPI.

**1. Service worker.** Create `/firebase-messaging-sw.js` in your site's root, or add these lines at
the top of the one you have (see below). Firebase's `getToken` registers that file by itself; if your
site registers another one, put these lines there:

```js
importScripts("https://cdn.jsdelivr.net/gh/gamingcrafts/optikpi-firebase-sdk@js-v0/optikpi-push-sw.js");
OptikpiPushSW.init({
  firebaseConfig: { apiKey: "…", projectId: "…", messagingSenderId: "…", appId: "…" },
  apiKey: "<your SDK key>",                  // reports go straight to OptiKPI: see SDK key below
  defaultPath: "/",                          // where a push without a link opens
  appLinks: { deposit: "/wallet/deposit" },  // app://deposit links (push or button)
  customActionRoutes: { wallet: "/wallet" }, // custom button actions
  // debug: true,                            // logs to the worker's console
});
```

If you already have the file, keep it and add the SDK to it. The SDK starts Firebase itself, so it must
not be started twice:

- Remove your own Firebase lines: its `importScripts`, `initializeApp`, `messaging()` and
  `onBackgroundMessage`. Your own pushes with a `notification` block still show; if you draw your own
  data-only pushes there, talk to us first.
- Keep your other code below the SDK's lines.
- In your own `notificationclick` handler, skip the SDK's notifications, or a tap can open two pages:
  `if (event.notification.data?.optikpi) return;`

**2. On every page load**, install the page listener. While a page is open,
Firebase delivers pushes to it instead of drawing them: without the listener those pushes aren't
shown. It also lets a tapped push navigate an open tab with your router (without a router, the
SDK does a full page load):

```js
import { listenForNotificationClicks } from "@optikpi/push-web";
listenForNotificationClicks((url) => router.push(url));
```

If the page has its own Firebase `onMessage` handler, skip OptiKPI's pushes in it
(`isOptikpiPush(payload.data)`), or they can show twice.

**3. Only if you set `trackUrl`** (with only `apiKey`, reports go straight to OptiKPI; with neither,
nothing is reported), your server forwards the JSON body to your OptiKPI ingest URL with
`Authorization: Bearer <ingest token>`. Keep the ingest token on the server. The body's fields are in
[`../contract/push-payload.md`](../contract/push-payload.md#tracking). A report that fails is
tried again (twice right away, then with the next push or tap), so the endpoint may get the
same report more than once; OptiKPI counts it once.

The SDK also has optional helpers (`initOptikpiPush` asks for permission, registers the worker and returns
the token; `logoutOptikpiPush` ends it) for apps without their own Firebase token code. You don't need
them otherwise.

## Options

| Where | Option | |
|---|---|---|
| `OptikpiPushSW.init` | `firebaseConfig` | Required. Your Firebase web config. |
| | `trackUrl` | Your tracking endpoint. Without it (and without `apiKey`) nothing is reported. |
| | `apiKey`, `baseUrl` | Optional SDK key for reports, see [SDK key](#sdk-key-optional). |
| | `defaultPath` | Where a push without a link opens. Default `/`. |
| | `appLinks`, `customActionRoutes` | Push and button targets, see [`../contract/push-payload.md`](../contract/push-payload.md#buttons). |
| | `debug` | Logs pushes, taps and reports with the `[OptikpiPush]` prefix. |
| | `firebaseVersion` | The Firebase scripts the worker loads. Default `12.18.0`. |
| `initOptikpiPush` | `firebaseConfig`, `vapidKey` | Required. |
| | `serviceWorkerPath` | Default `/firebase-messaging-sw.js`. Pass the same to `logoutOptikpiPush` and `showTestPush`. |

Reports to a `trackUrl` on your site's own origin carry `x-sdk-version: optikpi_push-web/{version}`.
A `trackUrl` on another origin gets no extra header, so its CORS answer only has to allow `POST` with
`Content-Type` (a JSON body always needs a preflight cross-origin).

## SDK key (optional)

From OptiKPI you can get an SDK key and give it to the SDK. Every impression and click report then
carries `Authorization: Bearer <apiKey>`:

```js
OptikpiPushSW.init({ firebaseConfig, apiKey: "<your SDK key>" });             // reports to OptiKPI
OptikpiPushSW.init({ firebaseConfig, trackUrl: "/api/push/track", apiKey }); // to your endpoint
```

- With `trackUrl`, reports go there as before, now with the key. Without `trackUrl`, they go
  straight to OptiKPI's ingest URL, `<baseUrl>/apigw/ingest/firebase` (`baseUrl` defaults to
  `https://app.optikpi.com`), so you need no tracking endpoint of your own.
- Without `apiKey` nothing changes, and `baseUrl` is ignored.
- The key goes only to that report URL: a redirect fails the report instead of following it. It is never kept with a report waiting
  for a resend (a resend reads it from your config) and never logged, also in debug mode.
- Only the service worker takes the key: the page part sends no reports. A report URL on another
  origin (OptiKPI's, or yours) must allow the `Authorization` header in its CORS answer;
  `x-sdk-version` is still sent to a same-origin `trackUrl` only.
- **Use a `webhook` key made for your apps, not the one your server uses, so you can revoke it on its
  own.** Anything in an app or a web page can be read by whoever has it. Never use the `data` key: it
  would let anyone send customers, deposits and events for your brand.
- **OptiKPI checks the key.** A wrong key is refused (403), and a report for another brand's push is
  dropped. Reports without a key are still accepted, unless OptiKPI requires one for your brand.

## Try it without OptiKPI

Once the service worker is registered and notifications are allowed, draw a sample push to check how it looks and where its tap
and buttons go. Nothing is reported:

```js
import { showTestPush } from "@optikpi/push-web";
await showTestPush({
  data: {
    title: "Welcome bonus",
    body: "Deposit today for 50 free spins",
    bannerImageUrl: "https://picsum.photos/720/360",
    url: "/promotions",
    buttons: JSON.stringify([{ label: "Deposit", action: { type: "deeplink", value: "app://deposit" } }]),
  },
});
```

## Test

```bash
npm test
```

Runs the SDK's tests and the payload cases every push SDK shares
([`../contract/fixtures/payload-cases.json`](../contract/fixtures/payload-cases.json)).
