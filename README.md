# OptiKPI Push SDK

Client SDKs that show OptiKPI push notifications, sent through Firebase Cloud Messaging, and
report impression and click back to OptiKPI. Every SDK reads the same payload, so a push looks and
behaves the same everywhere.

## Platforms

| Platform | Folder | Status | Channel apps pin | Latest release |
|---|---|---|---|---|
| Web (JS) | [`js/`](js/) | Available | `js-v0` | `js-v0.1.0` |
| Java Android | [`java-android/`](java-android/) | Available | `java-android-v0` | `java-android-v0.2.1` |
| Flutter (Android, iOS) | [`flutter/`](flutter/) | Available | `flutter-v0` | `flutter-v0.2.1` |
| React Native (Android, iOS) | [`react-native/`](react-native/) | Available | `react-native-v0` | `react-native-v0.2.1` |
| iOS Notification Service Extension | [`ios-notification-service/`](ios-notification-service/) | Available, for Flutter and React Native apps | `ios-extension-v0` | |

## What's in the repo

| Path | |
|---|---|
| [`contract/push-payload.md`](contract/push-payload.md) | The FCM payload, button actions and tracking call every SDK follows. |
| [`contract/fixtures/payload-cases.json`](contract/fixtures/payload-cases.json) | Shared test data: how every SDK must read buttons, tap targets, tracking ids, carousels and push styles. Each SDK's tests run it. |
| [`js/`](js/) | The web SDK and its integration guide. |
| [`java-android/`](java-android/) | The Java Android library (`com.optikpi.push`) and its guide. |
| [`flutter/`](flutter/) | The Flutter package (`optikpi_push`) and its guide. |
| [`react-native/`](react-native/) | The React Native package and its guide. |
| [`android-rich/`](android-rich/) | Carousel and banner-overlay drawing on Android, compiled into the Java, Flutter and React Native SDKs. |
| [`ios-notification-service/`](ios-notification-service/) | A Notification Service Extension for iOS apps: pictures, style text and impressions on pushes iOS draws. |
| [`CONTEXT.md`](CONTEXT.md) | Why this repo exists, where push already runs, and the known limits. Read first. |

## Quick start

### Web

`npm install "github:gamingcrafts/optikpi-firebase-sdk#js-v0"` for the page part; the service worker loads from jsDelivr, so new releases reach your site by themselves:

```js
// /firebase-messaging-sw.js
importScripts("https://cdn.jsdelivr.net/gh/gamingcrafts/optikpi-firebase-sdk@js-v0/optikpi-push-sw.js");
OptikpiPushSW.init({ firebaseConfig, trackUrl: "/api/push/track" });
```

```js
import { initOptikpiPush, listenForNotificationClicks, logoutOptikpiPush } from "@optikpi/push-web";

listenForNotificationClicks((url) => router.push(url));        // every page load
const token = await initOptikpiPush({ firebaseConfig, vapidKey }); // after login: send to your server
await logoutOptikpiPush();                                       // on logout
```

All steps and options are in [`js/README.md`](js/README.md).

### Java Android

Include the Gradle module under `java-android/library`, from the `java-android-v0` channel (for example as a
git submodule), then:

```java
OptikpiPush.init(this, new OptikpiPush.Config.Builder()
    .trackUrl("https://your-site.example/api/push/track")
    .onOpen((activity, target) -> router.open(activity, target))
    .build());                                                   // Application.onCreate

OptikpiPush.getToken(token -> sendTokenToYourServer(token));     // after login
OptikpiPush.logout(null);                                        // on logout
```

All steps and options are in [`java-android/README.md`](java-android/README.md).

### Flutter and React Native

```dart
await OptikpiPush.init(trackUrl: 'https://your-site.example/api/push/track',
    onOpen: (target) => router.go(target));                     // after Firebase.initializeApp
final token = await OptikpiPush.getToken();                      // after login
await OptikpiPush.logout();                                      // on logout
```

React Native is the same shape: `OptikpiPush.configure(...)` in `index.js`, `OptikpiPush.start({ onOpen })`
once navigation is ready. See [`flutter/README.md`](flutter/README.md) and
[`react-native/README.md`](react-native/README.md); iOS apps also add the
[Notification Service Extension](ios-notification-service/).

### Your server

For every platform, your server stores the player's push token in the customer profile it sends
OptiKPI (clearing it on logout), and serves `trackUrl`, forwarding each report to OptiKPI's ingest
URL with your ingest token. See [`contract/push-payload.md`](contract/push-payload.md#tracking).

## Releases

Each SDK is versioned and tagged on its own, as `{platform}-v{version}`: `js-v0.1.0`,
`java-android-v0.1.0`, `flutter-v0.1.0`, `react-native-v0.1.0`, `ios-extension-v0.1.0`. Every SDK
has its own `CHANGELOG.md` in its folder.

### Channels: releases without changes in the customer's app

Apps pin a **channel**, `{platform}-v{major}` (`flutter-v0`, `js-v0`, …), not a tag. Pushing a
release tag runs the `channels` workflow ([`.github/scripts/move-channel.sh`](.github/scripts/move-channel.sh)),
which moves that channel to the release when it's the newest of its major; for `js` it also
clears jsDelivr's copy. So a release costs the customer:

| Platform | To take a release |
|---|---|
| Web | Nothing: the service worker loads from jsDelivr. The page part, when it changes: rerun `npm install`, deploy. |
| Flutter | `flutter pub upgrade optikpi_push`, then a build. |
| React Native | Rerun the same `npm install "github:…#react-native-v0"`, then a build. |
| Java Android | `git submodule update --remote`, then a build. |
| iOS extension | Xcode → File → Packages → Update to Latest Package Versions, then a build. |

The `js` and `react-native` channels hold their package folder at the root (npm can't install a
folder of a repository); the others hold the whole repository. To set a channel by hand, run the
`channels` workflow with the tag.

**A channel never breaks the customer's code.** Within a major:

- don't remove or rename anything public (functions, options, `Info.plist` keys, manifest
  entries), and add no required option or setup step;
- a new feature is driven by the payload OptiKPI sends, or by an option that defaults to the
  current behaviour, so it works the moment the app builds with it;
- a payload change stays backward compatible (below), so older app builds still in players'
  hands keep working.

A change that needs the customer's code to change goes to the next major (`flutter-v1`), with
the steps in its `CHANGELOG.md`; apps move channels when they're ready.

**Taking a release back.** A channel always holds the newest release tag of its major on GitHub,
so running the workflow with an older tag doesn't move it back. Either:

- release the fix or a revert as the next patch (`js-v0.1.2`): safest, and every channel only
  moves forward; or, faster,
- delete the bad tag on GitHub (`git push origin :refs/tags/js-v0.1.1`), then run the
  `channels` workflow with the previous tag (`js-v0.1.0`). The channel goes back to it; for
  `js`, jsDelivr's copy is cleared too.

Web sites take a release with no deployment of theirs, so tag a `js` release only from a
`master` commit whose CI passed. Changes to `move-channel.sh` run
[`move-channel.test.sh`](.github/scripts/move-channel.test.sh) in CI.

A release means: bump the version (`js/package.json`, plus the `SDK_VERSION` / `OPTIKPI_PUSH_VERSION`
constants in both `js/` scripts; `OptikpiPush.VERSION` for Java Android; `pubspec.yaml` and
`lib/src/version.dart` for Flutter; `package.json` and `src/version.js` for React Native), add the
`CHANGELOG.md` entry, merge, then tag the merge commit. The tests check the version matches the
changelog. Nothing is published to npm, pub.dev or Maven Central: apps install from the
channel, or pin a tag.

A change to `contract/` affects every SDK. Make it backward compatible (new optional fields, new
button types), and update the fixtures with it.

The old web push SDK (`optikpi-push-sdk.js`, which sent subscriptions to `push.optikpi.com`) is
replaced by this one. It is in the git history before this version.

## License

MIT, see [`LICENSE`](LICENSE).
