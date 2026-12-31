# Changelog

## 0.4.1

- Android: a timer push no longer counts down before its `timer_start_at`. Until then it shows the
  whole duration, standing still, in `timer_format`. No new permission is needed.
- Android: a timer or progress push without pictures no longer sometimes stays without OptiKPI's
  countdown or bar (Android hadn't listed the notification yet).
- Android: `timer_format` `HH:mm:ss` keeps its leading zeros (`01:59:45`, `00:05:00`). `mm:ss` from an
  hour, `ss` and `dd:HH:mm:ss` still run in Android's own format (contract, *Timer countdown on Android*).

## 0.4.0

- A tap on a push whose target is `app://<name>` (`data.url`) opens that name's path from `appLinks`,
  as a button does. A name that isn't in `appLinks` still reaches `onOpen` as it is.

## 0.3.1

- Impression and click reports no longer carry the device's FCM token (`token`). The token reaches
  OptiKPI only through the player's profile.
- Docs: the token doesn't need clearing on logout; `apiKey` is a `webhook` key made for apps.

## 0.3.0

- Each report carries the device's FCM token as `token` (contract/push-payload.md, *Tracking*), read when the report is sent and never kept with a report waiting for a resend. Without a token (none yet, or Firebase unavailable) the field is left out.
- A blank `trackUrl` (empty or spaces) counts as unset, the same in every SDK.
- Optional `apiKey` and `baseUrl` in `OptikpiPush.init`. With an `apiKey`, every impression and click report
  carries `Authorization: Bearer <apiKey>` and goes to `trackUrl` (as before) or, without one, to
  OptiKPI's ingest URL `<baseUrl>/apigw/ingest/firebase` (`baseUrl` defaults to
  `https://app.optikpi.com`). The key is sent only to that URL (the request doesn't follow redirects), is never kept with a
  report waiting for a resend (a resend reads it from the config), and is never logged, also with
  debug on. Without `apiKey` nothing changes. Use a narrowly scoped SDK key, never the brand's
  `data` or `webhook` key; OptiKPI's Firebase ingest route doesn't check the key yet.
- The SDK key replaces an `Authorization` header from `trackingHeaders`. It is saved with the rest
  of the config for the background isolate, as `trackingHeaders` already are; never in the report
  queue.
- Reads the payload's optional `contractVersion` (contract/push-payload.md, *Contract version*).
  Absent or blank is version 1, as every push sent so far, so nothing changes for them. A push of a
  version this SDK doesn't know (greater than 1, or not a whole number) is drawn as a plain push:
  its text, picture, banner and tap target, without push style, carousel or buttons. Impression and
  click are reported as before. `PushPayload.contractVersion` is the highest version it reads.
- iOS: the Notification Service Extension doesn't read `contractVersion` yet. A push iOS draws in
  the background still gets its version 1 picture and style text there, and the extension reports
  its impression with its own `Info.plist` settings, without the SDK key.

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
- Android: a tap that launches the app opens its link once (it opened twice, about 4 s apart,
  and reported the click twice).

## 0.1.1

- Android: a carousel's slides share the 12 s image budget with the banner and icon, so drawing a
  push stays within the time Android gives a background message.

## 0.1.0

First release, on the same payload contract and fixtures as the web and Java Android SDKs.

- Carousel auto-flip about every 5 s (Android's alarm floor). README: the iOS AppDelegate step.
- `onOtherInitialMessage`: the launch tap of another sender's push goes back to the app. iOS
  foreground presentation is left as the app set it.
- Draws OptiKPI pushes in the foreground and data-only pushes in the background: title, body,
  picture, banner and up to 3 action buttons (Android).
- Push styles, from the fields OptiKPI's push composer sends: timer (Android: live countdown,
  removed at the end), progress (Android: progress bar), carousel (arrows,
  dots, auto-flip) and banner overlay (Android).
  On iOS the timer's end time and a text progress bar go under the body.
- Routes taps and buttons (`appLinks`, `customActionRoutes`, `onOpen`), also the tap that
  launched the app, and taps on pushes the OS drew.
- `reportFields`: push data keys (such as `environment`) copied into each report's body, and kept
  with reports that wait for a resend.
- Reports impression and click once per push, keeps failed reports and sends them again.
- `requestPermission`, `getToken`, `logout` (deletes the FCM token) and `showTest`.
- Draws a push once when FCM delivers it twice, and draws nothing (and reports no impression) while notifications are off.
- Never opens a target that starts with `//` or uses an unsafe scheme such as `javascript:` or `intent:`.
- Acts only on OptiKPI's pushes (a tracking id or `optikpiKey`): `handleMessage` and
  `handleBackgroundMessage` return false for other messages, and taps on other notifications
  are passed to `onOtherNotificationResponse`.
- Takes over nothing unasked: the background handler is registered only with
  `registerBackgroundHandler: true`, and an app that initializes flutter_local_notifications
  itself passes `initializeLocalNotifications: false` and forwards responses to
  `handleNotificationResponse`.
- Opens a tap's target before its reports are sent; handles the launch tap once.
- Reads OptiKPI's field names: `notification_type` (`timer`, `progress_bar`), `timer_end_at`
  (epoch or ISO 8601), `dismiss_on_expire`, `progress_current`, `progress_max`. The earlier
  names still work.
- Kept reports hold only the tracking id, status and attempts. Image downloads stop once over
  5 MB. Notification ids are random, so two pushes at once never replace each other. Deep-link
  targets pass the same safety check as every other link. Drops the unused `firebase_core`
  dependency.
