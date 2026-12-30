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

From the `react-native-v0` channel, which moves to every 0.x release and never breaks your code
(see [Releases](../README.md#releases)). The channel holds this package at its root, so npm
installs it straight from git:

```bash
npm install "github:gamingcrafts/optikpi-firebase-sdk#react-native-v0"
npm install @react-native-firebase/app @react-native-firebase/messaging @notifee/react-native @react-native-async-storage/async-storage
```

The lockfile keeps the release you built with. To take the newest, run the first command again,
then build. To pin one release, copy the `react-native` folder from its tag
(`react-native-v0.4.1`, see [`CHANGELOG.md`](CHANGELOG.md)) into the app and
`npm install ./vendor/optikpi-push`.

Set up React Native Firebase first ([rnfirebase.io](https://rnfirebase.io)).

**Android** (minSdk 24): add a small notification icon (a white, transparent drawable) and pass
its name as `androidSmallIcon`; the default `ic_launcher` shows as a grey square on most phones.

Also keep the newest intent in `MainActivity.kt`. When Android has killed the app in the background,
a tap reaches the activity before React Native is ready, and React Native drops it: the app opens,
but not the push's link.

```kotlin
override fun onNewIntent(intent: Intent) { // import android.content.Intent
  setIntent(intent)
  super.onNewIntent(intent)
}
```

**iOS**: enable the Push Notifications capability and Background Modes → Remote notifications,
and upload your APNs key to Firebase. Leave `messaging_ios_foreground_presentation_options` out
of `firebase.json`: the SDK draws foreground pushes itself, and iOS would show them twice. For
pictures, the timer and progress lines and impression reports on pushes iOS draws itself, add the
[Notification Service Extension](../ios-notification-service) (it needs your SDK key in its
`Info.plist`).

## Integrate

**Before you start:** your app already gets its FCM token, has permission to show notifications, and
sends the token to OptiKPI in the player's profile (`android_push_token` or `ios_push_token`). The SDK only handles delivery: it
shows OptiKPI's pushes, opens their taps and reports impressions and clicks.

At the top of `index.js`, before `AppRegistry.registerComponent`, because a push can arrive in
the background with no screen mounted:

```js
import { OptikpiPush } from "@optikpi/push-react-native";

OptikpiPush.configure({
  apiKey: "<your SDK key>",                        // reports go to OptiKPI: see SDK key below
  appLinks: { deposit: "/wallet/deposit" },        // app://deposit links (push or button)
  customActionRoutes: { wallet: "/wallet" },       // button action { type: "custom" }
  reportFields: ["environment"],                   // push data keys sent with each report
  androidSmallIcon: "ic_notification",
  registerBackgroundHandlers: true,                // see below
});
```

Once navigation is ready, start it:

```js
useEffect(() => {
  const started = OptikpiPush.start({
    onOpen: (target) => navigate(target),       // "/wallet" or a web URL
    // The launch tap is handed out once and start() reads it; your own goes back to you:
    onOtherInitialNotification: (initial) => handleMyLaunch(initial), // Notifee's
    onOtherInitialMessage: (message) => handleMyLaunch(message),      // Firebase's
  });
  return () => { started.then((stop) => stop()); };
}, []);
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

The SDK also has optional helpers (`requestPermission`, `getToken`, `onNewToken`, `logout`) for apps without their own Firebase token code. You don't need
them otherwise.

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
  apiKey: "<your SDK key>", // reports to OptiKPI; add trackUrl to keep your endpoint
});
```

- With `trackUrl`, reports go there as before, now with the key. Without `trackUrl`, they go
  straight to OptiKPI's ingest URL, `<baseUrl>/apigw/ingest/firebase` (`baseUrl` defaults to
  `https://app.optikpi.com`), so you need no tracking endpoint of your own.
- Without `apiKey` nothing changes, and `baseUrl` is ignored.
- The key goes only to that report URL: React Native's `fetch` always follows redirects, but doesn't carry the key to another host: on Android (OkHttp) a redirect to another host drops `Authorization`, and on iOS React Native sends only cookies with a redirected request. Still, point the SDK at a URL that doesn't redirect. It is never kept with a report waiting
  for a resend (a resend reads it from your config) and never logged, also in debug mode.
- The key replaces an `Authorization` header in `trackingHeaders`.
- **iOS: the Notification Service Extension doesn't take the key yet.** It reports the impression
  of a push iOS draws in the background itself, to `OptikpiPushTrackUrl` in its `Info.plist` with
  the headers in `OptikpiPushTrackHeaders`. With only `apiKey` set (no `trackUrl`), set those two
  to the report URL and `Authorization: Bearer <apiKey>`, or those impressions aren't reported.
  Taps are reported by the SDK with the key.
- **Use a `webhook` key made for your apps, not the one your server uses, so you can revoke it on its
  own.** Anything in an app or a web page can be read by whoever has it. Never use the `data` key: it
  would let anyone send customers, deposits and events for your brand.
- **OptiKPI checks the key.** A wrong key is refused (403), and a report for another brand's push is
  dropped. Reports without a key are still accepted, unless OptiKPI requires one for your brand.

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
