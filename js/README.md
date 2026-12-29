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
  and the browser takes each release at its next service-worker update check, usually the next
  page visit.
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

You need: your Firebase web config and VAPID key (Firebase console → Project settings → Cloud
Messaging), and the Firebase project's server key set up in OptiKPI.

**1. Service worker.** Create `/firebase-messaging-sw.js` in your site's root:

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

**2. After login**, get the token and send it to your server:

```js
import { initOptikpiPush } from "@optikpi/push-web";

const token = await initOptikpiPush({ firebaseConfig, vapidKey });
await fetch("/api/push-token", { method: "POST", body: JSON.stringify({ token }) });
```

It rejects when the browser has no push support or the player declines; catch it and carry on.
Safari and iOS only show the permission prompt from a tap, so there call it from a button.

**3. On every page load**, before login too, install the page listener. While a page is open,
Firebase delivers pushes to it instead of drawing them: without the listener those pushes aren't
shown. It also lets a tapped push navigate an open tab with your router (without a router, the
SDK does a full page load):

```js
import { listenForNotificationClicks } from "@optikpi/push-web";
listenForNotificationClicks((url) => router.push(url));
```

**4. On logout** you don't need to do anything: keep the token, so pushes still reach the device.
If you want them to stop, call `logoutOptikpiPush` to end
the browser's push subscription and clear the token from the player's profile. The next
`initOptikpiPush` returns a token to send again.

```js
import { logoutOptikpiPush } from "@optikpi/push-web";
await logoutOptikpiPush();
```

**5. Your server** saves the token. With only `apiKey`, reports don't need it; with neither `apiKey`
nor `trackUrl`, nothing is reported:

- **Token**: save it as the player's `push_token` in the customer profile you send OptiKPI.
- **Tracking** (only with `trackUrl`, in place of the direct reports): forward the JSON body to your OptiKPI ingest URL with
  `Authorization: Bearer <ingest token>`. Keep the token on the server. The body's fields are in
  [`../contract/push-payload.md`](../contract/push-payload.md#tracking). A report that fails is
  tried again (twice right away, then with the next push or tap), so the endpoint may get the
  same report more than once; OptiKPI counts it once.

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
- **OptiKPI's Firebase ingest route doesn't check the key yet**, so for now nothing enforces it; it
  labels your reports so they can be checked once the route does.

## Try it without OptiKPI

After `initOptikpiPush` has run once, draw a sample push to check how it looks and where its tap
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
