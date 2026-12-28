# Changelog

## 0.3.0

- A tap opens `data.webUrl` first when the push has one: the web landing page, for a push whose
  web and app pages differ. Without it (or with one that isn't an http(s) URL) nothing changes:
  `data.url` and the other targets are tried as before. The click is reported as for `data.url`.
- A tap on a push whose target is `app://<name>` opens that name's page from `appLinks`, as a button
  does. A name that isn't there still opens `defaultPath`.

## 0.2.1

- Impression and click reports no longer carry the device's FCM token (`token`). The token reaches
  OptiKPI only through the player's profile. The service worker removes the database 0.2.0 kept the token in.
- Docs: the token doesn't need clearing on logout; `apiKey` is a `webhook` key made for apps.

## 0.2.0

- Each report carries the device's FCM token as `token` (contract/push-payload.md, *Tracking*): `initOptikpiPush` hands it to the service worker, which keeps it in its own IndexedDB database (`optikpi-push-device`) and sends it with every report; `logoutOptikpiPush` clears it. It's never kept with a report waiting for a resend.
- A blank `trackUrl` (empty or spaces) counts as unset, the same in every SDK.
- Optional `apiKey` and `baseUrl` in `OptikpiPushSW.init`. With an `apiKey`, every impression and click report
  carries `Authorization: Bearer <apiKey>` and goes to `trackUrl` (as before) or, without one, to
  OptiKPI's ingest URL `<baseUrl>/apigw/ingest/firebase` (`baseUrl` defaults to
  `https://app.optikpi.com`). The key is sent only to that URL (a redirect fails the report), is never kept with a
  report waiting for a resend (a resend reads it from the config), and is never logged, also with
  debug on. Without `apiKey` nothing changes. Use a narrowly scoped SDK key, never the brand's
  `data` or `webhook` key; OptiKPI's Firebase ingest route doesn't check the key yet.
- `x-sdk-version` rules are unchanged (same-origin `trackUrl` only). A cross-origin report URL
  must allow the `Authorization` header in its CORS answer. The page part (`optikpi-push.js`)
  takes no key: only the service worker sends reports.
- Reads the payload's optional `contractVersion` (contract/push-payload.md, *Contract version*).
  Absent or blank is version 1, as every push sent so far, so nothing changes for them. A push of a
  version this SDK doesn't know (greater than 1, or not a whole number) is drawn as a plain push:
  its text, picture, banner and tap target, without push style, carousel or buttons. Impression and
  click are reported as before. `OptikpiPushSW.contractVersion` is the highest version it reads.

## 0.1.0

First web release, on Firebase Cloud Messaging. Replaces the old web push SDK (`optikpi-push-sdk.js`).
- Draws background and foreground pushes the same way, with action buttons (up to the browser's `Notification.maxActions`) and banner image. A carousel shows its first image. Timer and progress pushes add a text line under the body, from the fields OptiKPI's push composer sends.
- Opens a tap's or button's target in an open tab with the site's router (`listenForNotificationClicks`), else in a new tab.
- Reports impression and click to the operator's `trackUrl`, once per push and status, retrying twice and then keeping the report in IndexedDB; kept reports are sent with the next report, stopping at the first that fails.
- `logoutOptikpiPush()` ends the browser's push subscription on logout.
- `showTestPush(payload)` draws a sample push without Firebase or OptiKPI; nothing is reported.
- `debug: true` in `OptikpiPushSW.init` logs with the `[OptikpiPush]` prefix.
- Sends `x-sdk-version: optikpi_push-web/0.1.0` to a same-origin `trackUrl`.
- Tests run the shared payload cases in `contract/fixtures/payload-cases.json`.
- Published from `gamingcrafts/optikpi-firebase-sdk` (`js/`, tag `js-v0.1.0`).
- Opens only http(s) pages from a push; a target with another scheme opens `defaultPath`.
- Acts only on OptiKPI's pushes (a tracking id or `optikpiKey`): the page forwards only those to
  the service worker, which draws and tracks only those.
- Reads OptiKPI's field names: `notification_type` (`timer`, `progress_bar`), `timer_end_at`
  (epoch or ISO 8601), `progress_current`, `progress_max`. The earlier names still work.
