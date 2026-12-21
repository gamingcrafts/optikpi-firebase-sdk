# OptiKPI push SDK: React Native

Draws OptiKPI pushes (text, picture, banner, up to 3 action buttons on Android, timer and
progress styles), opens their target on tap, and reports impression and click. Android and iOS.
Payload: [`../contract/push-payload.md`](../contract/push-payload.md).

Package `@optikpi/push-react-native`, plain JavaScript with TypeScript types. It works with the
app's own copies of these (peer dependencies):

| Package | Version | For |
|---|---|---|
| `@react-native-firebase/app`, `@react-native-firebase/messaging` | 22 or later (built on 27) | FCM token and messages |
| `@notifee/react-native` | 9.1.8 or later | Drawing the push, buttons, taps |
| `@react-native-async-storage/async-storage` | 2 or later | Remembering reports across restarts |

Notifee's last release is 9.1.8 (December 2024). It works with current React Native, but check
its issues before a React Native upgrade.

## Add it

The SDK isn't on npm, and npm can't install a folder of a git repository. Copy the
`react-native` folder from a release tag, `react-native-v{version}` (see
[`CHANGELOG.md`](CHANGELOG.md)), into the app, for example as `vendor/optikpi-push`, then:

```bash
npm install ./vendor/optikpi-push
npm install @react-native-firebase/app @react-native-firebase/messaging @notifee/react-native @react-native-async-storage/async-storage
```

To update, replace the folder with the one from the newer tag. (pnpm can install it straight
from git: `pnpm add "github:gamingcrafts/optikpi-firebase-sdk#react-native-v0.2.1&path:/react-native"`.)

Set up React Native Firebase first ([rnfirebase.io](https://rnfirebase.io)).

**Android** (minSdk 24): add a small notification icon (a white, transparent drawable) and pass
its name as `androidSmallIcon`; the default `ic_launcher` shows as a grey square on most phones.

**iOS**: enable the Push Notifications capability and Background Modes → Remote notifications,
and upload your APNs key to Firebase. Leave `messaging_ios_foreground_presentation_options` out
of `firebase.json`: the SDK draws foreground pushes itself, and iOS would show them twice. For
pictures, the timer and progress lines and impression reports on pushes iOS draws itself, add the
[Notification Service Extension](../ios-notification-service).

## Integrate

At the top of `index.js`, before `AppRegistry.registerComponent`, because a push can arrive in
the background with no screen mounted:

```js
import { OptikpiPush } from "@optikpi/push-react-native";

OptikpiPush.configure({
  trackUrl: "https://api.example.com/push/track", // your endpoint that forwards to OptiKPI
  appLinks: { deposit: "/wallet/deposit" },        // deeplink button value "app://deposit"
  customActionRoutes: { wallet: "/wallet" },       // button action { type: "custom" }
  trackingHeaders: { "x-api-key": "…" },
  reportFields: ["environment"],                   // push data keys sent with each report
  androidSmallIcon: "ic_notification",
  registerBackgroundHandlers: true,                // see below
});
```

Once navigation is ready, start it and ask for permission at a moment that suits your app:

```js
useEffect(() => {
  const started = OptikpiPush.start({
    onOpen: (target) => navigate(target),       // "/wallet" or a web URL
    onNewToken: (token) => api.saveFcmToken(token),
    // The launch tap is handed out once and start() reads it; your own goes back to you:
    onOtherInitialNotification: (initial) => handleMyLaunch(initial), // Notifee's
    onOtherInitialMessage: (message) => handleMyLaunch(message),      // Firebase's
  });
  return () => { started.then((stop) => stop()); };
}, []);

// e.g. after login
if (await OptikpiPush.requestPermission()) {
  const token = await OptikpiPush.getToken();
  if (token) await api.saveFcmToken(token);
}

// on logout
await OptikpiPush.logout();
```

Taps that arrive before `start`, such as the tap that launched the app, wait and open once
`start` has run and the app is in the foreground. Without `onOpen`, web URLs open in the browser
and app paths are logged.

**The SDK only acts on OptiKPI's pushes** (those with a tracking id or `optikpiKey`); other
messages and notifications are left to the app. A tap opens its target first, and the impression
and click are sent alongside, so a slow network never holds up the tap.

It takes over nothing of the app's unless asked. FCM and Notifee keep one background handler
each per app. With `registerBackgroundHandlers: true`, `configure` registers the SDK's (they
ignore everything that isn't OptiKPI's). If the app has its own, leave it false (the default)
and call the SDK from them; each resolves to false for what isn't OptiKPI's:

```js
setBackgroundMessageHandler(getMessaging(), async (message) => {
  if (await OptikpiPush.handleBackgroundMessage(message)) return;
  // your own messages
});
notifee.onBackgroundEvent(async (event) => {
  if (await OptikpiPush.handleBackgroundEvent(event)) return;
  // your own notifications
});
```

Without either, data-only pushes aren't drawn in the background. Foreground listeners
(`onMessage`, `notifee.onForegroundEvent`) allow many, so the app's own keep working.

## What draws what

| The push arrives… | Android | iOS |
|---|---|---|
| App in the foreground | The SDK draws it, with buttons and styles. | The SDK draws it (no buttons; style text under the body). |
| In the background, data-only | The SDK draws it. | The SDK draws it, if iOS wakes the app (not guaranteed). |
| In the background, with a `notification` block | Android draws it: no buttons or styles, impression reported on tap. | iOS draws it; the [extension](../ios-notification-service) adds the image and style text and reports the impression. |

So OptiKPI should send **data-only pushes to Android** (buttons, styles, impressions) and pushes
**with a `notification` block and `mutable-content` to iOS**.

On Android a carousel shows one image at a time with arrows and dots (`transition: auto` also
flips about every 5 seconds, later when Android delays it), and a banner overlay draws the title and body over the banner. Both come
from the SDK's Android part, shared with the Java SDK. The package carries its own copy in
`android-rich/` (of the repo's [android-rich](../android-rich)), so a copied or vendored package
builds on its own; rebuild
the app after adding or updating the SDK. The timer counts down in the header and the push
is removed at the end, unless `dismiss_on_expire` is `false`; a timer push that arrives after its
end isn't shown. A progress push shows
a progress bar.

## SDK key (optional)

From OptiKPI you can get an SDK key and give it to the SDK. Every impression and click report then
carries `Authorization: Bearer <apiKey>`:

```js
OptikpiPush.configure({
  trackUrl: "https://your-site.example/api/push/track", // keep it: see below
  apiKey: "<your SDK key>",
});
```

- With `trackUrl`, reports go there as before, now with the key. Without `trackUrl`, they go
  straight to OptiKPI's ingest URL, `<baseUrl>/apigw/ingest/firebase` (`baseUrl` defaults to
  `https://app.optikpi.com`), once OptiKPI enables that (see below).
- Without `apiKey` nothing changes, and `baseUrl` is ignored.
- The key goes only to that report URL: React Native's `fetch` always follows redirects, but doesn't carry the key to another host: on Android (OkHttp) a redirect to another host drops `Authorization`, and on iOS React Native sends only cookies with a redirected request. Still, point the SDK at a URL that doesn't redirect. It is never kept with a report waiting
  for a resend (a resend reads it from your config) and never logged, also in debug mode.
- The key replaces an `Authorization` header in `trackingHeaders`.
- **iOS: the Notification Service Extension doesn't take the key yet.** It reports the impression
  of a push iOS draws in the background itself, to `OptikpiPushTrackUrl` in its `Info.plist` with
  the headers in `OptikpiPushTrackHeaders`. With only `apiKey` set (no `trackUrl`), set those two
  to the report URL and `Authorization: Bearer <apiKey>`, or those impressions aren't reported.
  Taps are reported by the SDK with the key.
- **Never use your brand's `data` or `webhook` key here.** Anything in an app or a web page can be
  read by whoever has it, and a `data` key lets anyone send customers, deposits and events for your
  brand. OptiKPI has no push-only key yet; ask OptiKPI which key to use.
- **Reports straight to OptiKPI aren't ready yet.** It hasn't been confirmed that OptiKPI's ingest
  route takes reports from apps and browsers with an SDK key, so a report without `trackUrl` may be
  refused, and then kept for a resend that doesn't get through either. Keep your `trackUrl` until
  OptiKPI says the route is ready.

## Debug and test

- `OptikpiPush.debug = true` logs pushes, taps and reports with the `[OptikpiPush]` prefix.
- `OptikpiPush.showTest(data)` draws a push from sample FCM data, without Firebase or OptiKPI,
  to check how it looks and where its tap and buttons go. Nothing is reported:

```js
await OptikpiPush.showTest({
  title: "Welcome bonus",
  body: "Deposit today for 50 free spins",
  bannerImageUrl: "https://picsum.photos/720/360",
  url: "/promotions",
  notification_type: "progress_bar",
  progress_current: "60",
  progress_max: "100",
  buttons: '[{"label":"Deposit","action":{"type":"deeplink","value":"app://deposit"}}]',
});
```

## Build and test

```bash
npm test
```

No install is needed: the tests cover the modules without native code (payload, tracker, taps,
notification builder), including the payload cases every push SDK shares
([`../contract/fixtures/payload-cases.json`](../contract/fixtures/payload-cases.json)). The
facade in `src/index.js` needs a device or simulator.
