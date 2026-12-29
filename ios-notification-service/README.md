# iOS Notification Service Extension

iOS draws a push that arrives while the app is in the background or closed, before any app code
runs, so the Flutter and React Native SDKs can't change it. This extension can. It:

- adds the banner (`bannerImageUrl`, else the first carousel image, else `imageUrl`) as the
  notification's image;
- puts the timer label or the progress text bar (`▰▰▰▰▰▰▱▱▱▱ 60%`) under the body;
- reports the impression (to OptiKPI, or to your `trackUrl`), so pushes that are never tapped are counted too.

Taps still go through the SDK (`onMessageOpenedApp`), which reports the click and opens the
target. iOS can't add per-push buttons; buttons need categories registered ahead of time.

> **Not built or tested here.** The cloud machine that wrote this has no Xcode. Build it in the
> app and check it on a device before release.

## Add it to the app

1. In Xcode: **File → New → Target → Notification Service Extension**, named e.g.
   `OptikpiNotificationService`, iOS 15 or later. Don't activate its scheme.
2. Add the SDK as a Swift package to the extension target: **File → Add Package Dependencies…**,
   `https://github.com/gamingcrafts/optikpi-firebase-sdk.git`, rule **Branch**
   `ios-extension-v0` (the channel, which moves to every 0.x release and never breaks your code;
   see [Releases](../README.md#releases)), product `OptikpiNotificationService`, added to the
   extension target only. Then make the generated `NotificationService.swift` just:

   ```swift
   import OptikpiNotificationService

   class NotificationService: OptikpiNotificationService {}
   ```

   To take a newer release: **File → Packages → Update to Latest Package Versions**, then build.
   (Without the package, copying [`NotificationService.swift`](NotificationService.swift) over the
   generated one still works, but every release means copying it again.)
3. In the extension's `Info.plist`, add where to report and your SDK key (the extension
   doesn't take `apiKey`):

   ```xml
   <key>OptikpiPushTrackUrl</key>
   <string>https://app.optikpi.com/apigw/ingest/firebase</string>
   <key>OptikpiPushTrackHeaders</key>
   <dict>
     <key>Authorization</key>
     <string>Bearer YOUR_SDK_KEY</string>
   </dict>
   ```

   Leave the URL out to skip impression reports from the extension. If you set `trackUrl` in the
   app, put this in place of the lines above (each key only once), with your URL and the headers your
   endpoint needs (the app's `trackingHeaders`):

   ```xml
   <key>OptikpiPushTrackUrl</key>
   <string>https://your-site.example/api/push/track</string>
   <key>OptikpiPushTrackHeaders</key>
   <dict>
     <key>x-api-key</key>
     <string>…</string>
   </dict>
   ```
4. Flutter: in `ios/Podfile`, nothing is needed (the extension uses no pods). React Native: the
   same.

The extension changes only OptiKPI's pushes (a tracking id or `optikpiKey`); your app's other
pushes pass through as they came. It picks the picture's type from the file's first bytes (PNG,
JPEG, GIF, WebP), so a server that sends `application/octet-stream` still works.

## What OptiKPI's sender needs to send

iOS runs the extension only for a push with a visible alert and `mutable-content`:

```json
{
  "notification": { "title": "…", "body": "…" },
  "data": { "analyticsLabel": "…", "bannerImageUrl": "https://…", "url": "/promotions" },
  "apns": { "payload": { "aps": { "mutable-content": 1 } } }
}
```

A data-only push (no `notification`) reaches iOS only as a background update, which iOS may
delay or drop, so iOS pushes should carry a `notification` block.

## Known limits

- A timer push that arrives after its end is still shown (hiding it needs Apple's notification
  filtering entitlement), but no impression is sent.
- The app's SDK reports the impression again when the push is tapped; OptiKPI counts each
  `trackingId` + `status` once.
- The extension sends each impression once, with no retry: iOS gives it about 30 seconds and
  keeps nothing between runs. An impression lost offline is sent by the app when the push is
  tapped.
- An image over about 10 MB, or one that takes longer than its timeout, is left off; the push
  is shown without it.
