# Changelog

## 0.4.1

- A tap on a push Android drew itself (a normal push in the background) now opens OptiKPI's campaign
  link, which also counts the click. Before, the tap only opened the app and the click was lost. Other
  web URLs on such a push still aren't opened: any app can start your activity with made-up push data.
  When the link isn't opened, the SDK reports the click itself.
- Android: a timer push no longer counts down before its `timer_start_at`. Until then it shows the
  whole duration, standing still, in `timer_format`. No new permission is needed.
- Android: a timer or progress push without pictures no longer sometimes stays without OptiKPI's
  countdown or bar (Android hadn't listed the notification yet).
- Android: `timer_format` `HH:mm:ss` keeps its leading zeros (`01:59:45`, `00:05:00`). `mm:ss` from an
  hour, `ss` and `dd:HH:mm:ss` still run in Android's own format (contract, *Timer countdown on Android*).

## 0.4.0

- A tap on a push whose target is `app://<name>` (`data.url`) opens that name's path from `appLinks`,
  as a button does. A name that isn't in `appLinks` still reaches `onOpen` as it is.
  This also works for a push Android drew itself: the mapped path is an app path.

## 0.3.1

- Impression and click reports no longer carry the device's FCM token (`token`). The token reaches
  OptiKPI only through the player's profile.
- Docs: the token doesn't need clearing on logout; `apiKey` is a `webhook` key made for apps.

## 0.3.0

- Each report carries the device's FCM token as `token` (contract/push-payload.md, *Tracking*), read when the report is sent and never kept with a report waiting for a resend. Without a token (none yet, or Firebase unavailable) the field is left out.
- A blank `trackUrl` (empty or spaces) counts as unset, the same in every SDK.
- Optional `apiKey` and `baseUrl` in `OptikpiPush.Config.Builder`. With an `apiKey`, every impression and click report
  carries `Authorization: Bearer <apiKey>` and goes to `trackUrl` (as before) or, without one, to
  OptiKPI's ingest URL `<baseUrl>/apigw/ingest/firebase` (`baseUrl` defaults to
  `https://app.optikpi.com`). The key is sent only to that URL (the request doesn't follow redirects), is never kept with a
  report waiting for a resend (a resend reads it from the config), and is never logged, also with
  debug on. Without `apiKey` nothing changes. Use a narrowly scoped SDK key, never the brand's
  `data` or `webhook` key; OptiKPI's Firebase ingest route doesn't check the key yet.
- The SDK key replaces an `Authorization` header from `trackingHeaders`.
- Reads the payload's optional `contractVersion` (contract/push-payload.md, *Contract version*).
  Absent or blank is version 1, as every push sent so far, so nothing changes for them. A push of a
  version this SDK doesn't know (greater than 1, or not a whole number) is drawn as a plain push:
  its text, picture, banner and tap target, without push style, carousel or buttons. Impression and
  click are reported as before. `PushPayload.CONTRACT_VERSION` is the highest version it reads.

## 0.2.1

- Android: timer and progress pushes stay in the notification panel on every Android version. On
  some versions the panel couldn't draw their view ("Failed to resolve attribute") and removed the
  push; the progress bar no longer uses a style that needs the phone's theme.
- Android: carousel slides (and a text-overlay banner) start downloading as soon as the push
  arrives, and each image is downloaded once. Before, they started only after the icon and banner,
  so on a slow connection slides were dropped: a carousel showed fewer slides, or one image with no
  arrows, or none. A single slide that loads in time now shows as the banner.

## 0.2.0

- Android: timer and progress pushes look like OptiKPI's push preview. Timer: a countdown
  (`5:00`) in the accent colour and `remaining` under the text. Progress: the percentage and
  `Progress` over a rounded bar. The picture sits beside the title, the banner below; light and
  dark colours follow the phone's theme.

## 0.1.0

First Java Android release.
- Carousel auto-flip about every 5 s (Android's alarm floor).
- Draws OptiKPI pushes from FCM: title, body, picture (large icon), banner, and up to 3 action buttons. Push styles, from the fields OptiKPI's push composer sends: timer (live countdown, removed at the end), progress bar, carousel (arrows, dots, auto-flip) and banner overlay.
- Opens a tap's or button's target through the app's `onOpen` listener (paths) or the browser (http(s) URLs), with `appLinks` and `customActionRoutes` for button actions.
- `Config.Builder.reportFields(keys)`: push data keys (such as `environment`) copied into each report's body, and kept with reports that wait for a resend.
- Reports impression and click to the app's `trackUrl`, once per push and status. A failed report is kept and sent again after the next report that gets through, or at the next `init`.
- `OptikpiPush.logout(callback)` deletes the FCM token.
- `OptikpiPush.showTest(context, data)` draws a sample push without Firebase or OptiKPI; nothing is reported.
- `OptikpiPush.setDebug(true)` logs with the `OptikpiPush` tag.
- Sends `x-sdk-version: optikpi_push-java-android/0.1.0` with every report.
- Tests run the shared payload cases in `contract/fixtures/payload-cases.json`.
- Published from `gamingcrafts/optikpi-firebase-sdk` (`java-android/`, tag `java-android-v0.1.0`). Package `com.optikpi.push`, minSdk 24.
- Draws a push once when FCM delivers it twice, and draws nothing (and reports no impression) while notifications are off.
- Never opens a target that starts with `//` or uses an unsafe scheme such as `javascript:` or `intent:`.
