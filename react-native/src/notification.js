import * as payload from "./payload.js";
import { BUTTON_ACTION_PREFIX } from "./taps.js";

export const CHANNEL_ID = "optikpi_push";
export const CHANNEL_NAME = "Notifications";
export const CHANNEL_DESCRIPTION = "Offers and account updates";
/** The push data rides in the notification's data under this key, as a JSON string. */
export const DATA_KEY = "optikpi_push";
/** Android's progress bar resolution. */
export const PROGRESS_SCALE = 1000;

/**
 * The Notifee notification for a push, or null when it isn't shown (no text, or a timer push
 * that has ended). `notifee` holds Notifee's AndroidStyle and AndroidImportance enums, passed in
 * so this stays pure. On Android, Notifee downloads the images itself.
 */
export function buildNotification({ id, data, title, body, imageUrl, config, platform, now, notifee }) {
  if (title == null && body == null) return null;
  const style = payload.pushStyle(data);
  if (style.type === "timer" && style.dismissOnExpire && style.endsAt <= now) return null;
  // A carousel's or overlay's banner is drawn natively on Android (RichPush), from the downloads
  // index.js prefetches: Notifee would download it again before even posting the text.
  const isNativeBanner =
    platform === "android" && (style.type === "carousel" || style.type === "bannerOverlay");
  const banner = isNativeBanner ? null : payload.bannerUrl(data);
  const isTimer = style.type === "timer";
  const isProgress = style.type === "progress";

  const pressAction = { id: "default", launchActivity: "default" };
  const android = {
    channelId: CHANNEL_ID,
    smallIcon: config.androidSmallIcon,
    importance: notifee.AndroidImportance.HIGH,
    pressAction,
    autoCancel: true,
    style: banner
      ? { type: notifee.AndroidStyle.BIGPICTURE, picture: banner }
      : body
        ? { type: notifee.AndroidStyle.BIGTEXT, text: body }
        : undefined,
    actions: payload.buttons(data).map((button, index) => ({
      title: button.label,
      // A dismiss button only closes; the others open the app.
      pressAction:
        button.type === "dismiss"
          ? { id: `${BUTTON_ACTION_PREFIX}${index}` }
          : { id: `${BUTTON_ACTION_PREFIX}${index}`, launchActivity: "default" },
    })),
  };
  if (imageUrl) android.largeIcon = imageUrl;
  if (isTimer) {
    // Not before the timer's start: nothing counts down yet.
    if ((style.startsAt ?? 0) <= now) {
      Object.assign(android, {
        showTimestamp: true,
        timestamp: style.endsAt,
        showChronometer: true,
        chronometerDirection: "down",
      });
    }
    if (style.dismissOnExpire) android.timeoutAfter = style.endsAt - now;
  }
  if (isProgress) {
    android.progress =
      style.progressDirection === "indeterminate"
        ? { indeterminate: true }
        : {
            max: PROGRESS_SCALE,
            current: Math.round((style.progressValue / style.progressMax) * PROGRESS_SCALE),
          };
  }

  // iOS attaches only local files, so the image is left to the Notification Service Extension
  // (ios-notification-service), which handles the pushes iOS draws.
  const ios = { foregroundPresentationOptions: { banner: true, list: true, sound: true } };
  const isIos = platform === "ios";
  return {
    id,
    title: title ?? undefined,
    body: (isIos ? payload.styledBody(body, style) : body) ?? undefined,
    data: { [DATA_KEY]: JSON.stringify(data) },
    android,
    ios,
  };
}

/**
 * The push data of a notification the SDK drew, or of an OptiKPI push iOS drew itself (on iOS
 * Notifee gets presses on those too, with the push's own data and Firebase's message id); null
 * for any other notification, such as the app's own Notifee ones.
 */
export function readNotificationData(notification, platform) {
  const raw = notification?.data?.[DATA_KEY];
  if (typeof raw !== "string") {
    const data = payload.toStringMap(notification?.data);
    const isIosRemote = platform === "ios" && Boolean(data["gcm.message_id"]);
    return isIosRemote && payload.isOptikpiPush(data) ? data : null;
  }
  try {
    const data = JSON.parse(raw);
    return data && typeof data === "object" ? payload.toStringMap(data) : null;
  } catch {
    return null;
  }
}
