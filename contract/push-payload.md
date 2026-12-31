# OptiKPI push payload

What OptiKPI sends through Firebase Cloud Messaging (FCM), and what every OptiKPI push SDK
(web, Java Android, Flutter, React Native and the iOS extension) reads. FCM `data` values are always **strings**:
arrays and objects arrive JSON-encoded.

## Contract version

This document is **contract version 1**. A push names its version in `data.contractVersion`;
OptiKPI's pushes today leave it out, which means `1`, so every push sent so far is a version 1
push and is read exactly as before.

| `contractVersion` | What an SDK that knows versions up to N does |
|---|---|
| absent or blank | Reads it as version 1. |
| a whole number from `1` to N: digits only, at most 9 of them (spaces around it allowed) | Reads it fully. |
| greater than N, or anything else (`0`, `1.5`, `two`, 10 or more digits) | Draws it as a **plain push** (below). |

A **plain push** (for a version the SDK doesn't know) is the push's text (`title`, `body`, …), picture
(`imageUrl`) and banner (`bannerImageUrl`), opening its tap target. Its push style
(`notification_type` and the style fields), `carousel` and `buttons` are not read, because a newer
version may give them another meaning. Everything else still works as in version 1: whether it is an
OptiKPI push, its tracking id, impression and click, and the safe-target rules.

Within a version, readers ignore what they don't know, so a sender can add to a version without
breaking older SDKs:

- an unknown field is ignored;
- an unknown `notification_type` falls back to the picture styles, and an unknown or unusable style
  is a plain push;
- an unknown button action `type` drops that button;
- an unknown value of a known field (e.g. `bannerTextPosition`) takes that field's default.

So `contractVersion` goes up **only** when a version 1 SDK would draw the push *wrongly* by reading it
as version 1: a field whose meaning changes, or a push that makes no sense without new fields. A push
that only adds something (a new style that degrades to a plain push, a new field) keeps version 1 and
works on every SDK released so far. Each SDK names the highest version it reads: web
`OptikpiPushSW.contractVersion`, Java `PushPayload.CONTRACT_VERSION`, Flutter
`PushPayload.contractVersion`, React Native `PushPayload.CONTRACT_VERSION`. The iOS extension doesn't
read `contractVersion` yet: it draws its style text and picture from the version 1 fields.

### Next: blocks (not in version 1)

A later version is planned to describe a push as a list of blocks
(`layout: {"v": 2, "blocks": [...]}`: title, body, image, banner, countdown, progress, carousel,
buttons…), so templates and themes become data and a new combination needs no SDK release. It is not
part of this contract yet; no SDK reads `layout`. Its rules, when written: unknown block skipped,
unknown layout version drawn as a plain push, one renderer per platform. Until then a push with
`layout` must also carry the version 1 fields, which SDKs keep drawing.

## Message shape

- **Normal push**: a `notification` block (`title`, `body`, `image`) plus `data`. In the background
  the browser or Android draws it itself, so it can't have action buttons.
- **Data-only push**: no `notification` block; `title` and `body` are in `data`. OptiKPI sends this
  when the push needs custom drawing (action buttons, carousel), so the SDK draws it.

## `data` fields

| Field | Meaning |
|---|---|
| `title`, `body` | Text, on data-only pushes. Android also reads `message` (before `body`). |
| `supplemental` | Android: an extra line under the body, except on `type: betting` pushes (there it's a page path). |
| `imageUrl` (or `image`) | The push's picture, shown as the notification **icon**. |
| `bannerImageUrl` | The large banner image (Chrome/Edge show it expanded; Safari ignores it). |
| `carousel` | JSON string `{"transition": …, "images": ["https://…", …]}`. Web shows the first http(s) image. |
| `buttons` | JSON string, array of buttons (below). Browsers show at most `Notification.maxActions` (often 2; Safari 0). |
| `url` | Where a tap goes. A path on the operator's site or app, an http(s) URL, or `app://<name>`. |
| `webUrl` | Web only: where a tap goes on the web when it differs from the apps' `url`. An http(s) URL. Android and iOS ignore it. |
| `clickLink` | OptiKPI's campaign redirect link (data-only pushes, and normal pushes to apps). It records the click itself. |
| `ctaLink` | Older name of `clickLink` (Android). |
| `analyticsLabel` (or `analytics_label`, `trackingId`; Android also `notification_id`) | The tracking ID sent with impression and click. |
| `optikpiKey` | Sent by OptiKPI's provider on every push (blank on a Library "Send test"). |
| `contractVersion` | Optional. The version of this contract the push is written to, a whole number as a string. Absent or blank means `1`. See *Contract version*. |

**Only OptiKPI pushes.** The SDKs draw, track and route the taps of a push only when it carries a
tracking ID or an `optikpiKey` field (even a blank one: send tests have no tracking ID). Any other push (the operator's own backend, another CRM) is left to
the app, so it isn't drawn twice.

`fcmOptions.link` (web) is the same campaign redirect as `clickLink`, on normal pushes.

**Tap target**, first one present: `data.webUrl` (web), `data.url`, `data.click_action`, `fcmOptions.link` (web),
`data.clickLink`, `data.ctaLink` (Android). Web then tries the first URL in the body, else its
`defaultPath`, and fixes sender typos like `https//host`; Android just opens the app.

On a push Android drew itself, the Java SDK opens only app paths and, from 0.4.1, OptiKPI's own
campaign links: any app can start the launch activity with made-up push data.

A target `app://<name>` is mapped through the operator's `appLinks`, as for a `deeplink` button. A
name that isn't in `appLinks` is left as it is: the app's open handler gets `app://<name>`, and the
web opens its `defaultPath`. SDKs before web 0.3.0 and Java, Flutter and React Native 0.4.0 map it
for buttons only.

A target the SDKs never open, from a tap or a button, is skipped (a tap then tries the next
field): one starting with `//` or `\`, or with the scheme `javascript`, `data`, `vbscript`,
`file`, `blob`, `about`, `intent` or `content`. On the web only an http(s) page opens; any other
scheme opens `defaultPath`.

## Buttons

```json
[
  { "label": "Deposit", "action": { "type": "deeplink", "value": "app://deposit" } },
  { "label": "Open", "action": { "type": "url", "value": "https://example.com" } },
  { "label": "Later", "action": { "type": "dismiss" } },
  { "label": "Wallet", "action": { "type": "custom", "customData": [{ "key": "type", "value": "wallet" }] } }
]
```

Same action contract as in-app pop-up buttons. Entries without a label or with an unknown `type`
are dropped. Android shows at most 3.

| `type` | Target |
|---|---|
| `deeplink` | A `/path`, an http(s) URL, or `app://<name>` mapped through the operator's `appLinks`. |
| `url` | An http(s) URL; anything else does nothing. |
| `custom` | `customData.type` mapped through the operator's `customActionRoutes`; `openHtmlLink` opens the http(s) URL in `customData.supplemental`. |
| `dismiss` | Only closes. Not a click. |

## Push styles

The fields OptiKPI's push composer sends (`optikpi_app_next`, `firebasePushNotification.utils.ts`).
A push without them is drawn as a plain push.

| Field | Meaning |
|---|---|
| `notification_type` | `timer` or `progress_bar` (any letter case). Absent or anything else: the picture styles below. |
| `timer_end_at` | When the offer ends: epoch milliseconds, epoch seconds (fewer than 12 digits; digits only, at most 13), or an ISO 8601 time with `Z` or an offset, e.g. `2026-01-01T05:00:00+05:00`. |
| `dismiss_on_expire` | `true`, `1` or `yes` (any case) removes the timer push at its end; anything else keeps it. Default `true`. |
| `timer_start_at` | When the countdown starts, written like `timer_end_at`. Missing, unusable, or not before the end: it runs from arrival. |
| `timer_format` | `ss`, `mm:ss`, `HH:mm:ss` or `dd:HH:mm:ss` (any case); anything else is `mm:ss`. How far Android follows it: *Timer countdown on Android*. |
| `progress_current`, `progress_max` | Numbers. `progress_max` defaults to 100 and is at least 1; `progress_current` defaults to 0 and is clamped to `0…progress_max`. |
| `progress_direction` | `increment`, `decrement`, `static` or `indeterminate` (any case); anything else is `static`. |
| `carousel` | JSON string `{"transition": "auto" \| "manual", "images": ["https://…", …]}`. |
| `bannerTextOverlay` | `true`, `1` or `yes` (any case): title and body drawn over the banner. |
| `bannerTextPosition` | `top`, `center` or `bottom` (any case); anything else is `bottom`. |

Which style a push gets, first match:

| Style | When |
|---|---|
| `timer` | `notification_type: timer` and a valid `timer_end_at` (without one: plain push) |
| `progress` | `notification_type: progress_bar` |
| `carousel` | 2 or more http(s) carousel images (the first 5 are used) |
| `bannerOverlay` | `bannerTextOverlay` on, and a banner (`bannerImageUrl`, else the first carousel image) |
| `plain` | anything else; a one-image carousel shows that image as the banner, as before |

A timer push that arrives after `timer_end_at` isn't shown, and no impression is sent, unless
`dismiss_on_expire` is off.

How each platform draws them:

| Style | Android (Java, Flutter, React Native) | Web | iOS (Flutter, React Native) |
|---|---|---|---|
| `timer` | As OptiKPI's preview: under the text, a live countdown (`05:00`) in the accent colour and `remaining`; the picture beside the title and the banner below. Removed at the end when `dismiss_on_expire`. Until that view is drawn (or if Android refuses it), a countdown in the header. | `⏱` and the end's local time under the body; notification `timestamp` set to the end. | The same `⏱` line. |
| `progress` | As OptiKPI's preview: the percentage and `Progress` over a rounded bar in the accent colour; `indeterminate` is a moving bar with no percentage. Until that view is drawn, the system progress bar. | A text bar under the body, e.g. `▰▰▰▰▰▰▱▱▱▱ 60%` (none for `indeterminate`). | The same text bar. |
| `carousel` | The expanded notification shows one image at a time with previous/next arrows and dots; `transition: auto` also flips about every 5 seconds, later when Android delays the alarm (20 flips at most; an arrow tap stops it). Until it's drawn, or when it can't be, the first image as the banner. | The first image as the banner. | The first image as the attachment. |
| `bannerOverlay` | Title and body drawn over the banner at `bannerTextPosition`. | Banner with the text above it. | The banner as the attachment. |

**Timer countdown on Android.** Before `timer_start_at` the push shows the whole duration, standing
still, in `timer_format` (`120:00 remaining`), as OptiKPI's preview does. At the start it becomes a
live countdown to `timer_end_at`. The swap is an alarm that doesn't wake a sleeping phone and needs no
permission. If Android still holds it back (battery saver), the push stands still a little longer;
the time it then counts is right. While it runs, Android itself draws the digits (nothing else ticks while the app is closed):

| `timer_format` | Under an hour | From an hour |
|---|---|---|
| `mm:ss` | `05:00` | `1:59:45` |
| `HH:mm:ss` | `00:05:00` | `01:59:45` |
| `ss`, `dd:HH:mm:ss` | as `mm:ss` | as `mm:ss` |

The text bar is 10 cells: `round(value / max × 10)` filled (`▰`), the rest empty (`▱`), then the
percentage, rounded.

**Not drawn yet** (the OptiKPI casino app's own Android code does these; the SDKs read the fields
where noted, so a later version can add them):
- `timer_format` `ss` and `dd:HH:mm:ss`, and `mm:ss` from an hour, while the countdown runs (*Timer
  countdown on Android*).
- `timer_start_at` on the web and iOS: they show the end's time, not a countdown.
- `progress_direction` `increment` / `decrement`: the bar stays at `progress_current`; it doesn't
  step through `update_thresholds` over time.

## Tracking

The SDK reports each push once per status:

```
POST <trackUrl>
{ "trackingId": "<analyticsLabel>", "status": "impression" | "click", "platform": "web" | "android" | "ios" }
```

- **impression**: when the push is shown.
- **click**: on a tap or a non-dismiss button, **except** when the tap opens the campaign redirect
  link (`clickLink`, `ctaLink`, `fcmOptions.link`): OptiKPI already counted that click. A button
  other than `dismiss` always counts as a click.
- Android also sends the impression when a push it didn't draw (Android drew it in the
  background) is tapped.

The SDKs add `x-sdk-version: optikpi_push-{platform}/{version}`, with platform `web`,
`java-android`, `flutter`, `react-native` or `ios-extension`. The web SDK adds it only when
`trackUrl` is on the site's own origin, because a custom header on a cross-origin request must be
allowed by the endpoint's CORS response. A report that fails is kept and sent again later: the apps send
kept reports after the next report that gets through, the web SDK with the next report, and all
stop at the first kept report that fails, so a down endpoint isn't hit with every kept report at
once. The endpoint may get the same report more than once.

`trackUrl` is the **operator's** server, which forwards the body to OptiKPI's ingest URL with its
ingest token (`Authorization: Bearer …`). The ingest token must stay server-side. OptiKPI counts each
`trackingId` + `status` once, so retries are safe.

A report body may gain optional fields later. An endpoint must accept and ignore fields it doesn't
know, and forward the body as it is (js 0.2.0 and the 0.3.0 apps also send `token`).

### SDK key (`apiKey`, optional)

An app or site may give the SDK an **SDK key** in its `init`. With one, every report carries
`Authorization: Bearer <apiKey>`, and the report goes to:

1. `trackUrl`, when set (as before, now with the header); else
2. `<baseUrl>/apigw/ingest/firebase`, OptiKPI's ingest URL, where `baseUrl` defaults to
   `https://app.optikpi.com`.

Without `apiKey` nothing changes: reports go to `trackUrl` only, with no `Authorization` header, and
`baseUrl` is ignored. Rules every SDK keeps:

- The key goes only to the report URL above, never to another origin: an SDK that can turn off
  redirects does so for a report that carries the key (a redirect is then a failed report).
- It is never kept with a report waiting for a resend; a resend reads it from the current config.
- It is never logged, also not in debug mode.
- Set by the SDK, it replaces an `Authorization` header from the app's own `trackingHeaders`.

Use a `webhook` key made for apps, separate from the brand's server key, so it can be revoked on its own
(an app or page can be read by anyone who has it). Never the `data` key: it would let anyone send
customers, deposits and events. OptiKPI refuses a wrong key (403) and drops a
report for another brand's push. Reports without a key are still accepted, unless the brand requires one.

## Shared test data

[`fixtures/payload-cases.json`](fixtures/payload-cases.json) has the cases every SDK's tests run:
buttons, button targets, tap target, `app://` tap targets, whether a tap counts as a click, tracking id, whether a
push is OptiKPI's, carousel image and push style. A change to this contract updates them too.
