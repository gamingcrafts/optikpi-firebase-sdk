# OptiKPI push SDK: Java Android

Draws OptiKPI pushes (text, picture, banner, up to 3 action buttons), opens their target on tap,
and reports impression and click. Payload: [`../contract/push-payload.md`](../contract/push-payload.md).

Package `com.optikpi.push`, minSdk 24, Java 17. Needs Firebase in the app
(`google-services.json` and the `com.google.gms.google-services` plugin).

## Add it

Include the module from the `java-android-v0` channel, which moves to every 0.x release and
never breaks your code (see [Releases](../README.md#releases)), for example as a git submodule:

```bash
git submodule add -b java-android-v0 https://github.com/gamingcrafts/optikpi-firebase-sdk.git third_party/optikpi-firebase-sdk
```

To take the newest release: `git submodule update --remote third_party/optikpi-firebase-sdk`,
commit, build. To pin one release, check out its tag (`java-android-v0.4.1`, see
[`CHANGELOG.md`](CHANGELOG.md)) instead.

Then:

```kotlin
// settings.gradle.kts
include(":optikpi-push")
project(":optikpi-push").projectDir = file("third_party/optikpi-firebase-sdk/java-android/library")

// app/build.gradle.kts
dependencies { implementation(project(":optikpi-push")) }
```

## Integrate

**1. Application.onCreate**: pushes can arrive before any activity starts.

```java
OptikpiPush.init(this, new OptikpiPush.Config.Builder()
    .apiKey("<your SDK key>")                             // reports go to OptiKPI: see SDK key below
    .smallIcon(R.drawable.ic_stat_notification)           // white on transparent; default: a bell
    .launchActivity(MainActivity.class)                   // defaults to the launcher activity
    .appLinks(Map.of("deposit", "/wallet/deposit"))       // app://deposit links (push or button)
    .customActionRoutes(Map.of("wallet", "/wallet"))      // custom button actions
    .onOpen((activity, target) -> router.open(activity, target))  // a path or an http(s) URL
    .onNewToken(token -> sendTokenToYourServer(token))
    .build());
```

Without `onOpen`, http(s) targets open in the browser and paths do nothing.

**2. The launch activity** hands every new intent to the SDK. A tap while the activity is open
arrives in `onNewIntent`, where `getIntent()` is still the old intent: pass the new one. When
Android restores the activity (`savedInstanceState` isn't null) it hands back the intent that
first opened it, which was already handled.

`handleIntent` opens the target first and sends the reports in the background. It handles only
OptiKPI push taps and returns false for anything else. A tap on a notification the SDK drew
carries a secret made once per install, so another app can't start your activity with a made-up
push and a URL of its choice. A tap on a push Android drew itself in the background can't carry
it, so that one opens only paths inside your app (`/...`) and OptiKPI's campaign links, not other URLs.

A tap doesn't clear the activities above the launch activity, so the screen the player is on
stays. With the default launch mode, a tap while the app is open starts the launch activity
again on top; set `android:launchMode="singleTop"` (or `singleTask`) on it to get `onNewIntent`
instead.

```java
@Override protected void onCreate(Bundle savedInstanceState) {
  super.onCreate(savedInstanceState);
  if (savedInstanceState == null) OptikpiPush.handleIntent(this, getIntent());
}

@Override protected void onNewIntent(Intent intent) {
  super.onNewIntent(intent);
  setIntent(intent);
  OptikpiPush.handleIntent(this, intent);
}
```

**3. After login**, ask for `POST_NOTIFICATIONS` (Android 13+), then send the token to your server:

```java
OptikpiPush.getToken(token -> { if (token != null) sendTokenToYourServer(token); });
```

**4. On logout** you don't need to do anything: keep the token, so pushes still reach the device.
If you want them to stop, delete the token and clear
it from the player's profile:

```java
OptikpiPush.logout(isDeleted -> { /* optional */ });
```

Firebase later makes a new token and passes it to `onNewToken`: if you deleted the token, don't
send the new one until the next login.

**5. Your server** saves the token as the player's `android_push_token` in the customer profile
it sends OptiKPI. With only `apiKey`, reports need nothing from it (with neither
`apiKey` nor `trackUrl`, nothing is reported). Only if you set `trackUrl`, it forwards the JSON body to
OptiKPI's ingest URL with `Authorization: Bearer <ingest token>`. The token stays on the server.

However reports are sent: use `trackingHeaders(data -> Map.of(...))` to add headers your endpoint needs, and
`reportFields(List.of("environment"))` to copy push data keys into the report's body. Every report
carries `x-sdk-version: optikpi_push-java-android/{version}`. Each report is kept before it's
sent, so it survives Android ending the process; one that fails (no network, server down) is sent
again after the next report that gets through, or at the next `init`, so the endpoint may get the
same report more than once; OptiKPI counts it once. A kept report holds only the tracking id,
status, attempts and `reportFields`, and on a resend `trackingHeaders` gets only `trackingId` and
those fields.

### Already have a FirebaseMessagingService?

Only one service gets FCM messages. Remove the SDK's and call it from yours. `handleMessage`
handles only OptiKPI pushes (they carry a tracking id or `optikpiKey`) and returns false for the
rest, which stay yours:

```xml
<service android:name="com.optikpi.push.OptikpiPushMessagingService" tools:node="remove" />
```

```java
@Override public void onMessageReceived(RemoteMessage message) {
  if (OptikpiPush.handleMessage(this, message)) return;
  // Your own pushes.
}
@Override public void onNewToken(String token) { OptikpiPush.handleNewToken(token); }
```

## SDK key (optional)

From OptiKPI you can get an SDK key and give it to the SDK. Every impression and click report then
carries `Authorization: Bearer <apiKey>`:

```java
OptikpiPush.init(this, new OptikpiPush.Config.Builder()
    .apiKey("<your SDK key>")       // reports to OptiKPI; add .trackUrl(...) to keep your endpoint
    .onOpen((activity, target) -> router.open(activity, target))
    .build());
```

- With `trackUrl`, reports go there as before, now with the key. Without `trackUrl`, they go
  straight to OptiKPI's ingest URL, `<baseUrl>/apigw/ingest/firebase` (`baseUrl` defaults to
  `https://app.optikpi.com`), so you need no tracking endpoint of your own.
- Without `apiKey` nothing changes, and `baseUrl` is ignored.
- The key goes only to that report URL: a report with the key doesn't follow redirects (a redirect fails it). It is never kept with a report waiting
  for a resend (a resend reads it from your config) and never logged, also in debug mode.
- The key replaces an `Authorization` header you add with `trackingHeaders`.
- **Use a `webhook` key made for your apps, not the one your server uses, so you can revoke it on its
  own.** Anything in an app or a web page can be read by whoever has it. Never use the `data` key: it
  would let anyone send customers, deposits and events for your brand.
- **OptiKPI's Firebase ingest route doesn't check the key yet**, so for now nothing enforces it; it
  labels your reports so they can be checked once the route does.

## Debug and test

- `OptikpiPush.setDebug(true)` logs pushes, taps and reports with the `OptikpiPush` tag.
- `OptikpiPush.showTest(context, data)` draws a push from sample FCM data, without Firebase or
  OptiKPI, to check how it looks and where its tap and buttons go. Nothing is reported:

```java
OptikpiPush.showTest(this, Map.of(
    "title", "Welcome bonus",
    "body", "Deposit today for 50 free spins",
    "bannerImageUrl", "https://picsum.photos/720/360",
    "url", "/promotions",
    "buttons", "[{\"label\":\"Deposit\",\"action\":{\"type\":\"deeplink\",\"value\":\"app://deposit\"}}]"));
```

## Push styles

The fields are in [`../contract/push-payload.md`](../contract/push-payload.md#push-styles)
(the fields OptiKPI's push composer sends).

- **Timer**: a live countdown in the header; with `dismiss_on_expire` (the default) the push is
  removed at the end, and one that arrives after its end isn't shown.
- **Progress**: a progress bar; `indeterminate` is a moving bar.
- **Carousel**: one image at a time in the expanded notification (up to 5), with previous/next
  arrows and dots; `transition: auto` also flips about every 5 seconds, later when Android delays it (an arrow tap stops it).
- **Banner overlay**: title and body drawn over the banner at `bannerTextPosition` (top, center or
  bottom) in the expanded notification.

Only pushes the SDK draws get styles, so OptiKPI should send them to Android as data-only pushes.

## Build and test

JDK 17 or 21:

```bash
./gradlew :library:testDebugUnitTest :library:assembleRelease
```

The unit tests include the payload cases every push SDK shares
([`../contract/fixtures/payload-cases.json`](../contract/fixtures/payload-cases.json)).
