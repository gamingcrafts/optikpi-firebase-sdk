# OptiKPI Push SDK

Client SDKs that show OptiKPI push notifications, sent through Firebase Cloud Messaging, and
report impression and click back to OptiKPI. Every SDK reads the same payload, so a push looks and
behaves the same everywhere.

## Platforms

| Platform | Folder | Status | Channel apps pin | Latest release |
|---|---|---|---|---|
| Web (JS) | [`js/`](js/) | Available | `js-v0` | `js-v0.3.0` |
| Java Android | [`java-android/`](java-android/) | Available | `java-android-v0` | `java-android-v0.4.1` |
| Flutter (Android, iOS) | [`flutter/`](flutter/) | Available | `flutter-v0` | `flutter-v0.4.1` |
| React Native (Android, iOS) | [`react-native/`](react-native/) | Available | `react-native-v0` | `react-native-v0.4.2` |
| iOS Notification Service Extension | [`ios-notification-service/`](ios-notification-service/) | Available, for Flutter and React Native apps | `ios-extension-v0` | `ios-extension-v0.1.0` |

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
OptikpiPushSW.init({ firebaseConfig, apiKey: "<your SDK key>" }); // reports to OptiKPI
```

```js
import { listenForNotificationClicks } from "@optikpi/push-web";

listenForNotificationClicks((url) => router.push(url)); // every page load
```

All steps and options are in [`js/README.md`](js/README.md).

### Java Android

Include the Gradle module under `java-android/library`, from the `java-android-v0` channel (for example as a
git submodule), then:

```java
OptikpiPush.init(this, new OptikpiPush.Config.Builder()
    .apiKey("<your SDK key>")                                     // reports to OptiKPI
    .onOpen((activity, target) -> router.open(activity, target))
    .build());                                                   // Application.onCreate

// Launch activity: opens taps
if (savedInstanceState == null) OptikpiPush.handleIntent(this, getIntent());  // in onCreate
OptikpiPush.handleIntent(this, intent);                                       // in onNewIntent
```

All steps and options are in [`java-android/README.md`](java-android/README.md).

### Flutter and React Native

```dart
await OptikpiPush.init(apiKey: '<your SDK key>',
    onOpen: (target) => router.go(target),
    registerBackgroundHandler: true);                           // after Firebase.initializeApp
```

React Native is the same shape: `OptikpiPush.configure(...)` in `index.js`, `OptikpiPush.start({ onOpen })`
once navigation is ready. See [`flutter/README.md`](flutter/README.md) and
[`react-native/README.md`](react-native/README.md); iOS apps also add the
[Notification Service Extension](ios-notification-service/).

### Tokens and reports

The SDKs don't manage push tokens: your app gets its FCM token as it does today and sends it to
OptiKPI in the player's profile, as `push_token` (web), `android_push_token` or `ios_push_token`.
Your server needs nothing for reports (the iOS extension takes the key in its `Info.plist`): with `apiKey` (a `webhook` key made for your apps, never the
`data` key) the SDK sends them straight to OptiKPI. To have them pass through your server instead,
set `trackUrl` and forward each report to OptiKPI's ingest URL with your key. See [`contract/push-payload.md`](contract/push-payload.md#tracking).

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
| Web | Nothing: the service worker loads from jsDelivr. The page part, when it changes: rerun the same `npm install "github:…#js-v0"`, deploy. |
| Flutter | `flutter pub upgrade optikpi_push`, then a build. |
| React Native | Rerun the same `npm install "github:…#react-native-v0"`, then a build. |
| Java Android | `git submodule update --remote`, then a build. |
| iOS extension | Xcode → File → Packages → Update to Latest Package Versions, then a build. |

The `js` and `react-native` channels hold their package folder at the root (npm can't install a
folder of a repository); the others hold the whole repository. Running the `channels` workflow
by hand (with any release tag of the major) sets the channel to the newest release of that major;
to move it back, see *Taking a release back*.

**A channel never breaks the customer's code.** Within a major:

- don't remove or rename anything public (functions, options, `Info.plist` keys, manifest
  entries), and add no required option or setup step;
- a new feature is driven by the payload OptiKPI sends, or by an option that defaults to the
  current behaviour, so it works the moment the app builds with it;
- a payload change stays backward compatible (below), so older app builds still in players'
  hands keep working.

A change that needs the customer's code to change goes to the next major (`flutter-v1`), with
the steps in its `CHANGELOG.md`; apps move channels when they're ready.

**Who may release.** Only the repository's maintainers (today Zahid and Puru) push release tags,
run the `channels` workflow, or move a channel by hand. A release tag goes on a `master` commit
whose CI passed; web sites take a `js` release with no deployment of theirs, so this matters most
there. Never delete or move a released tag: an app or lockfile that pinned it would stop resolving.

**Taking a release back.** A channel always holds the newest release tag of its major on GitHub,
so running the workflow with an older tag doesn't move it back. Say `js-v0.1.1` is bad: the fix is
the next patch, `js-v0.1.2` (a revert or a fix). Until it's tagged, a maintainer moves the channel
back to the last good release, `js-v0.1.0`, by hand from a clone of this repository:

```bash
CHANNEL=js-v0 GOOD=js-v0.1.0     # the channel, and the release it goes back to
(                                # a subshell: a failed check stops here, not your shell
set -e
[[ $GOOD == "${CHANNEL}".* ]] || { echo "$GOOD is not a release of $CHANNEL"; exit 1; }
git fetch origin --tags --force
cur=$(git rev-parse "origin/$CHANNEL")
case $CHANNEL in
  js-v* | react-native-v*)       # these channels hold the package folder at their root
    new=$(git commit-tree "$GOOD^{commit}:${CHANNEL%-v*}" -p "$cur" -m "Roll $CHANNEL back to $GOOD") ;;
  *)                             # flutter, java-android, ios-extension: the whole repository
    new=$(git rev-parse "$GOOD^{commit}") ;;
esac
git push --force-with-lease="refs/heads/$CHANNEL:$cur" origin "$new:refs/heads/$CHANNEL"
)

# js only: clear jsDelivr's copy, so sites get the good release now, not in up to 12 hours.
for file in optikpi-push-sw.js optikpi-push.js; do
  curl -fsS "https://purge.jsdelivr.net/gh/gamingcrafts/optikpi-firebase-sdk@$CHANNEL/$file"; echo
done
```

The lease makes the push fail if the channel moved meanwhile: run it again. The bad tag stays, so
**any later run of the `channels` workflow for that major moves the channel forward to it again**
(a re-run, or another release tag of the same major). Tag the fix as the next patch straight away; its
run moves the channel to the fix. Apps that already built with the bad release get the good one at
their next update, as in the table above (`flutter pub upgrade optikpi_push`, the same
`npm install "github:…#react-native-v0"` again, `git submodule update --remote`, Xcode's Update to
Latest Package Versions); web sites at the service worker's next update check.

Changes to `move-channel.sh` run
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
