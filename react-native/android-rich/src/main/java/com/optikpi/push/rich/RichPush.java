package com.optikpi.push.rich;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.RemoteViews;
import com.optikpi.push.R;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * Carousel and banner-overlay pushes on Android, shared by the Java, Flutter and React Native
 * SDKs. Their notification libraries post the push as usual (text, icon, first image, buttons,
 * taps); {@link #decorate} then posts that same notification again with a custom expanded view.
 * Only the expanded view changes, so taps, buttons and reports stay with the SDK that posted it.
 *
 * <p>A carousel shows one slide with arrows and dots. Arrows, and every {@link #FLIP_MS} for an
 * {@code auto} carousel, post it again on another slide: notification views stop flipping on
 * their own on Android 11+. Slides are kept as files so a flip needs no download.
 */
public final class RichPush {
  public static final String CAROUSEL = "carousel";
  public static final String BANNER_OVERLAY = "bannerOverlay";

  private static final String TAG = "OptikpiPush";
  /** The alarm that draws a timer push again ({@link #redrawTimer}). */
  static final String TIMER_KIND = "timer";
  private static final String EXTRA_TITLE = "optikpi_push_rich_title";
  private static final String EXTRA_BODY = "optikpi_push_rich_body";
  private static final String EXTRA_STARTS_AT = "optikpi_push_rich_starts_at";
  private static final String EXTRA_FORMAT = "optikpi_push_rich_format";
  private static final String EXTRA_REDRAW_AT = "optikpi_push_rich_redraw_at";
  private static final String EXTRA_DISMISS_ON_EXPIRE = "optikpi_push_rich_dismiss_on_expire";
  /** On the notification and its alarm: an alarm never redraws a newer push with the same id. */
  private static final String EXTRA_ENDS_AT = "optikpi_push_rich_ends_at";
  /** How long each slide shows in an {@code auto} carousel. */
  // Android holds an alarm less than ~5 s ahead to 5 s, and an inexact one (no exact-alarm
  // permission) can come later still.
  static final long FLIP_MS = 5_000;
  /** About a minute of rotation, then it stays (the arrows still work). */
  static final int MAX_AUTO_FLIPS = 20;
  private static final int MAX_SLIDES = 5;
  /** RGB_565 at this size stays well under the ~1MB a notification can carry. */
  private static final int MAX_SIDE = 720;
  private static final long DOWNLOAD_SECONDS = 10;
  private static final long MAX_BYTES = 5L * 1024 * 1024;
  /** Slides of pushes nobody dismissed are cleared after a day. */
  private static final long KEEP_FILES_MS = 24L * 60 * 60 * 1000;
  /** Notification.EXTRA_PICTURE_ICON, API 31. */
  private static final String EXTRA_PICTURE_ICON = "android.pictureIcon";
  /** setProgressBar resolution: 2.5 of 4 still draws as 62.5%. */
  private static final int PROGRESS_SCALE = 1000;
  private static final long POSTED_WAIT_MS = 1_000;
  private static final ExecutorService DOWNLOADS = Executors.newCachedThreadPool();
  /** Downloads {@link #prefetch} started, by {@link #key}, until {@link #decorate} takes them. */
  private static final Map<String, Prefetch> PREFETCHED = new ConcurrentHashMap<>();
  /** Prefetched images nobody took (the push was tapped or dismissed first) are dropped after this. */
  private static final long PREFETCH_KEEP_MS = 60_000;
  private static final ScheduledThreadPoolExecutor PREFETCH_EXPIRY = new ScheduledThreadPoolExecutor(1);

  static {
    // A cancelled expiry leaves the queue at once, so it no longer holds the downloads' bitmaps.
    PREFETCH_EXPIRY.setRemoveOnCancelPolicy(true);
  }

  /** One push's prefetched downloads, and the task that drops them if nobody takes them. */
  private static final class Prefetch {
    final List<Future<Bitmap>> downloads;
    ScheduledFuture<?> expiry;

    Prefetch(List<Future<Bitmap>> downloads) {
      this.downloads = downloads;
    }

    /** The downloads, with the expiry stopped: nothing else keeps them (or their bitmaps). */
    List<Future<Bitmap>> take() {
      expiry.cancel(false);
      return downloads;
    }
  }

  private RichPush() {}

  /**
   * Starts downloading a carousel's slides (or an overlay's banner) for the push ({@code tag},
   * {@code id}) as soon as it arrives, before the push is posted: {@link #decorate} then uses
   * them. Without it, the slides started only after the icon and banner had loaded, and on a slow
   * connection the rest of the time budget wasn't enough for them. A later prefetch for the same
   * push replaces this one.
   */
  public static void prefetch(String tag, int id, String style, List<String> imageUrls) {
    if (imageUrls == null || imageUrls.isEmpty()) return;
    List<Future<Bitmap>> downloads = new ArrayList<>();
    for (String url : slideUrls(style, imageUrls)) downloads.add(DOWNLOADS.submit(() -> download(url)));
    String key = prefetchKey(tag, id);
    Prefetch prefetch = new Prefetch(downloads);
    // A caller that never decorates or discards (an SDK bridge, a crash) doesn't keep the bitmaps.
    // Scheduled before the prefetch is visible, so whoever takes it can always stop this.
    prefetch.expiry = PREFETCH_EXPIRY.schedule(() -> {
      if (PREFETCHED.remove(key, prefetch)) cancel(prefetch.downloads);
    }, PREFETCH_KEEP_MS, TimeUnit.MILLISECONDS);
    Prefetch replaced = PREFETCHED.put(key, prefetch);
    if (replaced != null) cancel(replaced.take());
  }

  /** Expiry tasks still waiting: what keeps prefetched bitmaps alive besides the map (tests). */
  static int pendingExpiries() {
    return PREFETCH_EXPIRY.getQueue().size();
  }

  /** The prefetch map's key: no file name, so no encoding (and no Android call). */
  private static String prefetchKey(String tag, int id) {
    return tag + "\u0000" + id;
  }

  private static void cancel(List<Future<Bitmap>> downloads) {
    for (Future<Bitmap> download : downloads) download.cancel(true);
  }

  /** The first prefetched image (the carousel's first slide), waiting for it until {@code deadlineNanos}. */
  public static Bitmap prefetchedFirst(String tag, int id, long deadlineNanos) {
    Prefetch prefetch = PREFETCHED.get(prefetchKey(tag, id));
    if (prefetch == null || prefetch.downloads.isEmpty()) return null;
    try {
      return prefetch.downloads.get(0).get(Math.max(0, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS);
    } catch (Exception error) {
      return null;
    }
  }

  /** Drops what {@link #prefetch} started for a push that won't be decorated. */
  public static void discardPrefetch(String tag, int id) {
    Prefetch prefetch = PREFETCHED.remove(prefetchKey(tag, id));
    if (prefetch != null) cancel(prefetch.take());
  }

  private static List<String> slideUrls(String style, List<String> imageUrls) {
    return imageUrls.subList(0, Math.min(imageUrls.size(), CAROUSEL.equals(style) ? MAX_SLIDES : 1));
  }

  /**
   * Gives the posted notification ({@code tag}, {@code id}) its carousel or overlay view. Blocks
   * while the images download: call it off the main thread. False when it is left as posted (the
   * notification is gone, the style is unknown, or too few images loaded).
   */
  public static boolean decorate(
      Context context,
      String tag,
      int id,
      String style,
      String title,
      String body,
      List<String> imageUrls,
      boolean autoRotate,
      String textPosition) {
    return decorate(context, tag, id, style, title, body, imageUrls, autoRotate, textPosition,
        System.nanoTime() + TimeUnit.SECONDS.toNanos(DOWNLOAD_SECONDS));
  }

  /**
   * As above, with the downloads ending at {@code deadlineNanos} ({@link System#nanoTime}), so a
   * caller that already spent part of its message time on images stays within it.
   */
  public static boolean decorate(
      Context context,
      String tag,
      int id,
      String style,
      String title,
      String body,
      List<String> imageUrls,
      boolean autoRotate,
      String textPosition,
      long deadlineNanos) {
    Context app = context.getApplicationContext();
    Prefetch taken = PREFETCHED.remove(prefetchKey(tag, id));
    List<Future<Bitmap>> prefetched = taken == null ? null : taken.take();
    boolean isCarousel = CAROUSEL.equals(style);
    List<String> urls = slideUrls(style, imageUrls);
    StatusBarNotification posted = isCarousel || BANNER_OVERLAY.equals(style) ? find(app, tag, id) : null;
    if (posted == null) {
      if (prefetched != null) cancel(prefetched);
      return false;
    }
    deleteOldFiles(app);
    // Kept as a file: once drawn, the notification no longer carries it as its large icon.
    Bitmap icon = largeIcon(app, posted.getNotification());
    File iconFile = iconFile(app, tag, id);
    if (icon == null || !savePng(iconFile, icon)) iconFile.delete();

    List<Future<Bitmap>> downloads = prefetched;
    if (downloads == null || downloads.size() != urls.size()) {
      if (downloads != null) cancel(downloads);
      downloads = new ArrayList<>();
      for (String url : urls) downloads.add(DOWNLOADS.submit(() -> download(url)));
    }
    int count = 0;
    for (Future<Bitmap> download : downloads) {
      Bitmap bitmap;
      try {
        bitmap = download.get(Math.max(0, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS);
      } catch (Exception error) {
        download.cancel(true);
        bitmap = null;
      }
      // A slide that didn't load is skipped; the others keep their order.
      if (bitmap != null && save(slideFile(app, tag, id, count), bitmap)) count++;
    }
    if (count < (isCarousel ? 2 : 1)) {
      // One slide in time: it shows as a plain banner, so the push still has its picture (the
      // Flutter and React Native SDKs leave a carousel's banner to this).
      if (count == 1) showBanner(app, tag, id, BitmapFactory.decodeFile(slideFile(app, tag, id, 0).getPath()));
      deleteFiles(app, tag, id);
      return false;
    }

    try {
      JSONObject spec = new JSONObject()
          .put("style", style)
          .put("title", title == null ? "" : title)
          .put("body", body == null ? "" : body)
          .put("count", count)
          .put("position", textPosition == null ? "bottom" : textPosition);
      write(specFile(app, tag, id), spec.toString());
    } catch (Exception error) {
      Log.w(TAG, "rich push not kept: " + error);
      return false;
    }
    return show(app, tag, id, 0, isCarousel && autoRotate ? MAX_AUTO_FLIPS : 0);
  }

  /**
   * Gives the posted timer push ({@code tag}, {@code id}) OptiKPI's countdown line under its text
   * ("05:00 remaining"), counting down to {@code endsAt} (epoch ms). Its picture and banner stay.
   * False when it is left as posted (the notification is gone or the view was refused).
   */
  public static boolean timer(
      Context context, String tag, int id, String title, String body, long endsAt, boolean dismissOnExpire) {
    return timer(context, tag, id, title, body, 0, endsAt, null, dismissOnExpire);
  }

  /**
   * The same, in {@code format} ({@code timer_format}) as far as Android can. Until {@code startsAt}
   * (epoch ms, 0 for none) the whole duration stands still; an alarm then starts the countdown.
   */
  public static boolean timer(
      Context context, String tag, int id, String title, String body, long startsAt, long endsAt,
      String format, boolean dismissOnExpire) {
    Context app = context.getApplicationContext();
    StatusBarNotification posted = awaitPosted(app, tag, id);
    if (posted == null) return false;
    Notification notification = posted.getNotification();
    Bitmap icon = largeIcon(app, notification);
    Bitmap banner = bigPicture(app, notification.extras);
    if (Countdown.nextRedraw(System.currentTimeMillis(), startsAt, endsAt, format) > 0) {
      // The redraw can't take them back out of the view. Kept a day past the end.
      deleteOldFiles(app);
      // One it doesn't have is deleted: a push it replaced (same tag and id) may have left its own.
      File iconFile = iconFile(app, tag, id);
      if (icon == null || !savePng(iconFile, icon)) iconFile.delete();
      else keepUntil(iconFile, endsAt);
      File bannerFile = slideFile(app, tag, id, 0);
      if (banner == null || !save(bannerFile, banner)) bannerFile.delete();
      else keepUntil(bannerFile, endsAt);
    }
    return drawTimer(app, posted, posted.getPostTime(), title, body, icon, banner, startsAt, endsAt,
        format, dismissOnExpire);
  }

  /** The alarm {@link #drawTimer} set: the timer started, or its leading zeros change. */
  static void redrawTimer(Context app, String tag, int id, Intent alarm) {
    StatusBarNotification posted = find(app, tag, id);
    long endsAt = alarm.getLongExtra(EXTRA_ENDS_AT, 0);
    // Tapped, dismissed, or another push took its id.
    if (posted == null || posted.getNotification().extras.getLong(EXTRA_ENDS_AT) != endsAt) return;
    long redrawAt = alarm.getLongExtra(EXTRA_REDRAW_AT, 0);
    if (System.currentTimeMillis() < redrawAt) {
      scheduleRedraw(app, redrawAt, new Intent(alarm));
      return;
    }
    drawTimer(app, posted, posted.getNotification().when, alarm.getStringExtra(EXTRA_TITLE),
        alarm.getStringExtra(EXTRA_BODY), BitmapFactory.decodeFile(iconFile(app, tag, id).getPath()),
        BitmapFactory.decodeFile(slideFile(app, tag, id, 0).getPath()),
        alarm.getLongExtra(EXTRA_STARTS_AT, 0), endsAt, alarm.getStringExtra(EXTRA_FORMAT),
        alarm.getBooleanExtra(EXTRA_DISMISS_ON_EXPIRE, true));
  }

  private static boolean drawTimer(
      Context app, StatusBarNotification posted, long when, String title, String body, Bitmap icon,
      Bitmap banner, long startsAt, long endsAt, String format, boolean dismissOnExpire) {
    long now = System.currentTimeMillis();
    if (dismissOnExpire && endsAt <= now) return false;
    Notification.Builder builder = meterBuilder(app, posted, when,
        timerView(app, false, title, body, icon, null, now, startsAt, endsAt, format),
        timerView(app, true, title, body, icon, banner, now, startsAt, endsAt, format));
    builder.getExtras().putLong(EXTRA_ENDS_AT, endsAt);
    // Removal counts from this post.
    if (dismissOnExpire) builder.setTimeoutAfter(endsAt - now);
    if (!postMeter(app, posted, builder)) return false;

    long redrawAt = Countdown.nextRedraw(now, startsAt, endsAt, format);
    if (redrawAt > 0) {
      Intent intent = slideReceiverIntent(app, posted.getTag(), posted.getId(), TIMER_KIND)
          .putExtra(EXTRA_TITLE, title)
          .putExtra(EXTRA_BODY, body)
          .putExtra(EXTRA_STARTS_AT, startsAt)
          .putExtra(EXTRA_ENDS_AT, endsAt)
          .putExtra(EXTRA_FORMAT, format)
          .putExtra(EXTRA_DISMISS_ON_EXPIRE, dismissOnExpire)
          .putExtra(EXTRA_REDRAW_AT, redrawAt);
      scheduleRedraw(app, redrawAt, intent);
    }
    return true;
  }

  /** Straight to {@code redrawAt} when the app may set exact alarms, else in steps towards it. */
  private static void scheduleRedraw(Context app, long redrawAt, Intent intent) {
    AlarmManager alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
    boolean isExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms();
    long at = isExact ? redrawAt : Countdown.nextAlarm(System.currentTimeMillis(), redrawAt);
    schedule(app, at, broadcast(app, intent));
  }

  /**
   * Gives the posted progress push ({@code tag}, {@code id}) OptiKPI's bar: its percentage and a
   * rounded bar at {@code value} of {@code max}, or a moving bar when {@code indeterminate}.
   */
  public static boolean progress(
      Context context, String tag, int id, String title, String body, double value, double max,
      boolean indeterminate) {
    Context app = context.getApplicationContext();
    StatusBarNotification posted = awaitPosted(app, tag, id);
    if (posted == null) return false;
    Notification notification = posted.getNotification();
    Bitmap icon = largeIcon(app, notification);
    Bitmap banner = bigPicture(app, notification.extras);
    return postMeter(app, posted, meterBuilder(app, posted, posted.getPostTime(),
        progressView(app, false, title, body, icon, null, value, max, indeterminate),
        progressView(app, true, title, body, icon, banner, value, max, indeterminate)));
  }

  /** The posted timer or progress push with OptiKPI's views, collapsed and expanded. */
  private static Notification.Builder meterBuilder(
      Context app, StatusBarNotification posted, long when, RemoteViews collapsed, RemoteViews expanded) {
    Notification.Builder builder = Notification.Builder.recoverBuilder(app, posted.getNotification())
        .setStyle(new Notification.DecoratedCustomViewStyle())
        .setCustomContentView(collapsed)
        .setCustomBigContentView(expanded)
        // The countdown and the bar are in the views now, not the header or the system bar.
        .setUsesChronometer(false)
        .setWhen(when)
        .setProgress(0, 0, false)
        .setLargeIcon((Icon) null)
        .setOnlyAlertOnce(true);
    // The banner and its summary are in the views too; the extras would only add to the size.
    builder.getExtras().remove(Notification.EXTRA_SUMMARY_TEXT);
    builder.getExtras().remove(Notification.EXTRA_PICTURE);
    builder.getExtras().remove(EXTRA_PICTURE_ICON);
    return builder;
  }

  private static boolean postMeter(Context app, StatusBarNotification posted, Notification.Builder builder) {
    try {
      notificationManager(app).notify(posted.getTag(), posted.getId(), builder.build());
      return true;
    } catch (RuntimeException error) {
      Log.w(TAG, "timer/progress view not shown: " + error);
      return false;
    }
  }

  /** The text, icon and banner of a timer or progress view, expanded or collapsed. */
  private static RemoteViews meterView(
      Context context, boolean isExpanded, String title, String body, Bitmap icon, Bitmap banner) {
    RemoteViews view = new RemoteViews(context.getPackageName(),
        isExpanded ? R.layout.optikpi_push_rich_meter : R.layout.optikpi_push_rich_meter_collapsed);
    boolean hasTitle = title != null && !title.isEmpty();
    // The collapsed layout has no message or banner (a missing view would fail the whole push).
    if (isExpanded) {
      view.setTextViewText(R.id.optikpi_push_rich_title, hasTitle ? title : "");
      view.setViewVisibility(R.id.optikpi_push_rich_title, hasTitle ? View.VISIBLE : View.GONE);
      view.setTextViewText(R.id.optikpi_push_rich_body, body == null ? "" : body);
      view.setViewVisibility(R.id.optikpi_push_rich_body, body != null ? View.VISIBLE : View.GONE);
    } else {
      // A push with only a message shows it in the title's place.
      view.setTextViewText(R.id.optikpi_push_rich_title, hasTitle ? title : (body == null ? "" : body));
    }
    if (icon != null) {
      view.setImageViewBitmap(R.id.optikpi_push_rich_icon, icon);
      view.setViewVisibility(R.id.optikpi_push_rich_icon, View.VISIBLE);
    }
    if (isExpanded && banner != null) {
      view.setImageViewBitmap(R.id.optikpi_push_rich_image, banner);
      view.setViewVisibility(R.id.optikpi_push_rich_image, View.VISIBLE);
    }
    return view;
  }

  private static RemoteViews timerView(
      Context context, boolean isExpanded, String title, String body, Bitmap icon, Bitmap banner,
      long now, long startsAt, long endsAt, String format) {
    RemoteViews view = meterView(context, isExpanded, title, body, icon, banner);
    view.setViewVisibility(R.id.optikpi_push_rich_timer, View.VISIBLE);
    if (startsAt > now) {
      // A Chronometer that isn't running is a plain text view.
      view.setTextViewText(R.id.optikpi_push_rich_countdown, Countdown.text(endsAt - startsAt, format));
      return view;
    }
    long left = endsAt - now;
    view.setChronometerCountDown(R.id.optikpi_push_rich_countdown, true);
    view.setChronometer(R.id.optikpi_push_rich_countdown,
        SystemClock.elapsedRealtime() + left, Countdown.chronometerFormat(left, format), true);
    return view;
  }

  private static RemoteViews progressView(
      Context context, boolean isExpanded, String title, String body, Bitmap icon, Bitmap banner,
      double value, double max, boolean indeterminate) {
    RemoteViews view = meterView(context, isExpanded, title, body, icon, banner);
    double share = max > 0 ? Math.max(0, Math.min(1, value / max)) : 0;
    view.setViewVisibility(R.id.optikpi_push_rich_progress, View.VISIBLE);
    view.setTextViewText(R.id.optikpi_push_rich_percent, indeterminate ? "" : Math.round(share * 100) + "%");
    view.setProgressBar(R.id.optikpi_push_rich_bar, PROGRESS_SCALE,
        (int) Math.round(share * PROGRESS_SCALE), indeterminate);
    return view;
  }

  /** The posted banner (BigPictureStyle), at most {@link #MAX_SIDE} in RGB_565 like the slides. */
  private static Bitmap bigPicture(Context context, android.os.Bundle extras) {
    Object picture = extras.get(Notification.EXTRA_PICTURE);
    Bitmap bitmap = null;
    if (picture instanceof Bitmap) {
      bitmap = (Bitmap) picture;
    } else if (extras.get(EXTRA_PICTURE_ICON) instanceof Icon) {
      bitmap = toBitmap(((Icon) extras.get(EXTRA_PICTURE_ICON)).loadDrawable(context));
    }
    if (bitmap == null) return null;
    float scale = Math.min(1f, (float) MAX_SIDE / Math.max(bitmap.getWidth(), bitmap.getHeight()));
    Bitmap scaled = scale >= 1f ? bitmap : Bitmap.createScaledBitmap(bitmap,
        Math.max(1, Math.round(bitmap.getWidth() * scale)),
        Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
    return scaled.copy(Bitmap.Config.RGB_565, false);
  }

  /** The posted notification ({@code tag}, {@code id}) again with {@code picture} as its banner. */
  private static void showBanner(Context context, String tag, int id, Bitmap picture) {
    StatusBarNotification posted = find(context, tag, id);
    if (posted == null || picture == null) return;
    Notification notification = posted.getNotification();
    CharSequence body = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
    Notification.Builder builder = Notification.Builder.recoverBuilder(context, notification)
        .setStyle(new Notification.BigPictureStyle().bigPicture(picture).setSummaryText(body))
        .setOnlyAlertOnce(true);
    try {
      notificationManager(context).notify(tag, id, builder.build());
    } catch (RuntimeException error) {
      Log.w(TAG, "banner not shown: " + error);
    }
  }

  /** Posts the notification again on slide {@code index}; false (and cleans up) once it's gone. */
  static boolean show(Context context, String tag, int id, int index, int autoFlipsLeft) {
    StatusBarNotification posted = find(context, tag, id);
    JSONObject spec = readSpec(context, tag, id);
    if (posted == null || spec == null) {
      deleteFiles(context, tag, id);
      return false;
    }
    boolean isCarousel = CAROUSEL.equals(spec.optString("style"));
    int count = spec.optInt("count");
    int slide = ((index % count) + count) % count;
    Bitmap image = BitmapFactory.decodeFile(slideFile(context, tag, id, slide).getPath());
    if (image == null) return false;

    Notification notification = posted.getNotification();
    RemoteViews view = new RemoteViews(context.getPackageName(),
        isCarousel ? R.layout.optikpi_push_rich_carousel : R.layout.optikpi_push_rich_overlay);
    view.setImageViewBitmap(R.id.optikpi_push_rich_image, image);
    view.setTextViewText(R.id.optikpi_push_rich_title, spec.optString("title"));
    view.setTextViewText(R.id.optikpi_push_rich_body, spec.optString("body"));
    Bitmap icon = BitmapFactory.decodeFile(iconFile(context, tag, id).getPath());
    if (icon != null) {
      view.setImageViewBitmap(R.id.optikpi_push_rich_icon, icon);
      view.setViewVisibility(R.id.optikpi_push_rich_icon, View.VISIBLE);
    }
    if (isCarousel) {
      carousel(context, view, tag, id, slide, count);
    } else {
      overlay(view, spec.optString("position"));
    }

    Notification.Builder builder = Notification.Builder.recoverBuilder(context, notification)
        .setStyle(new Notification.DecoratedCustomViewStyle())
        .setCustomBigContentView(view)
        .setOnlyAlertOnce(true);
    // The banner style's summary would otherwise show in the header.
    builder.getExtras().remove(Notification.EXTRA_SUMMARY_TEXT);
    if (icon != null) {
      // Android keeps the large icon's column in the expanded view too, narrowing the picture:
      // the icon is drawn in these views instead, collapsed and beside the title.
      builder.setLargeIcon((Icon) null);
      RemoteViews collapsed = new RemoteViews(context.getPackageName(), R.layout.optikpi_push_rich_collapsed);
      collapsed.setTextViewText(R.id.optikpi_push_rich_title, spec.optString("title"));
      collapsed.setTextViewText(R.id.optikpi_push_rich_body, spec.optString("body"));
      collapsed.setImageViewBitmap(R.id.optikpi_push_rich_icon, icon);
      builder.setCustomContentView(collapsed);
    }
    try {
      notificationManager(context).notify(tag, id, builder.build());
    } catch (RuntimeException error) {
      // A view the system refuses (too large) leaves the push as the library posted it.
      Log.w(TAG, "rich push not shown: " + error);
      return false;
    }
    if (isCarousel && autoFlipsLeft > 0) scheduleFlip(context, tag, id, slide + 1, autoFlipsLeft - 1);
    return true;
  }

  private static void carousel(Context context, RemoteViews view, String tag, int id, int slide, int count) {
    int[] dots = {
      R.id.optikpi_push_rich_dot_0, R.id.optikpi_push_rich_dot_1, R.id.optikpi_push_rich_dot_2,
      R.id.optikpi_push_rich_dot_3, R.id.optikpi_push_rich_dot_4,
    };
    for (int dot = 0; dot < dots.length; dot++) {
      view.setViewVisibility(dots[dot], dot < count ? View.VISIBLE : View.GONE);
      view.setImageViewResource(dots[dot],
          dot == slide ? R.drawable.optikpi_push_rich_dot_active : R.drawable.optikpi_push_rich_dot);
    }
    view.setOnClickPendingIntent(R.id.optikpi_push_rich_previous,
        slideIntent(context, tag, id, slide - 1, "previous", 0));
    view.setOnClickPendingIntent(R.id.optikpi_push_rich_next,
        slideIntent(context, tag, id, slide + 1, "next", 0));
  }

  private static void overlay(RemoteViews view, String position) {
    int gravity;
    int fade;
    if ("top".equals(position)) {
      gravity = Gravity.TOP;
      fade = R.drawable.optikpi_push_rich_scrim_top;
    } else if ("center".equals(position)) {
      gravity = Gravity.CENTER_VERTICAL;
      fade = R.drawable.optikpi_push_rich_scrim_center;
    } else {
      gravity = Gravity.BOTTOM;
      fade = R.drawable.optikpi_push_rich_scrim_bottom;
    }
    view.setInt(R.id.optikpi_push_rich_overlay_box, "setGravity", gravity);
    view.setInt(R.id.optikpi_push_rich_overlay_text, "setBackgroundResource", fade);
  }

  /** An arrow (kind previous/next) or the next automatic flip (kind auto). */
  static PendingIntent slideIntent(
      Context context, String tag, int id, int slide, String kind, int autoFlipsLeft) {
    return broadcast(context, slideReceiverIntent(context, tag, id, kind)
        .putExtra(SlideReceiver.EXTRA_SLIDE, slide)
        .putExtra(SlideReceiver.EXTRA_AUTO_FLIPS_LEFT, autoFlipsLeft));
  }

  private static Intent slideReceiverIntent(Context context, String tag, int id, String kind) {
    return new Intent(context, SlideReceiver.class)
        // One per push and kind: a newer one replaces it, and auto can be cancelled.
        .setData(Uri.parse("optikpi-push-rich://" + Uri.encode(String.valueOf(tag)) + "/" + id + "/" + kind))
        .putExtra(SlideReceiver.EXTRA_TAG, tag)
        .putExtra(SlideReceiver.EXTRA_ID, id);
  }

  private static PendingIntent broadcast(Context context, Intent intent) {
    return PendingIntent.getBroadcast(
        context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
  }

  private static void scheduleFlip(Context context, String tag, int id, int slide, int autoFlipsLeft) {
    schedule(context, System.currentTimeMillis() + FLIP_MS,
        slideIntent(context, tag, id, slide, "auto", autoFlipsLeft));
  }

  private static void schedule(Context context, long at, PendingIntent redraw) {
    AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
    // RTC, not RTC_WAKEUP: redrawing a notification is no reason to wake a sleeping phone. Exact
    // only when the app may: otherwise Android delivers it a little later.
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarms.canScheduleExactAlarms()) {
        alarms.set(AlarmManager.RTC, at, redraw);
      } else {
        alarms.setExact(AlarmManager.RTC, at, redraw);
      }
    } catch (SecurityException error) {
      alarms.set(AlarmManager.RTC, at, redraw);
    }
  }

  /** The player took over with an arrow: no more automatic flips. */
  static void cancelAutoFlip(Context context, String tag, int id) {
    AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
    alarms.cancel(slideIntent(context, tag, id, 0, "auto", 0));
  }

  /**
   * {@link #find}, for a push posted just now: Android lists it a few (seen: 40) ms after notify(),
   * and giving up at once left the push without its countdown or bar. Not for the main thread.
   */
  private static StatusBarNotification awaitPosted(Context context, String tag, int id) {
    long deadline = SystemClock.elapsedRealtime() + POSTED_WAIT_MS;
    StatusBarNotification posted = find(context, tag, id);
    while (posted == null && SystemClock.elapsedRealtime() < deadline) {
      SystemClock.sleep(20);
      posted = find(context, tag, id);
    }
    return posted;
  }

  private static StatusBarNotification find(Context context, String tag, int id) {
    try {
      for (StatusBarNotification posted : notificationManager(context).getActiveNotifications()) {
        if (posted.getId() == id && Objects.equals(posted.getTag(), tag)) return posted;
      }
    } catch (RuntimeException error) {
      Log.w(TAG, "active notifications unknown: " + error);
    }
    return null;
  }

  private static NotificationManager notificationManager(Context context) {
    return (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
  }

  private static Bitmap largeIcon(Context context, Notification notification) {
    Icon icon = notification.getLargeIcon();
    if (icon == null) return null;
    return toBitmap(icon.loadDrawable(context));
  }

  private static Bitmap toBitmap(Drawable drawable) {
    if (drawable instanceof BitmapDrawable) return ((BitmapDrawable) drawable).getBitmap();
    if (drawable == null || drawable.getIntrinsicWidth() <= 0 || drawable.getIntrinsicHeight() <= 0) {
      return null;
    }
    Bitmap bitmap = Bitmap.createBitmap(
        drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight(), Bitmap.Config.ARGB_8888);
    drawable.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
    drawable.draw(new Canvas(bitmap));
    return bitmap;
  }

  /** An http(s) picture, scaled down to {@link #MAX_SIDE}; null when it doesn't load. */
  private static Bitmap download(String url) {
    if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return null;
    HttpURLConnection connection = null;
    try {
      connection = (HttpURLConnection) new URL(url).openConnection();
      // The caller's deadline bounds the whole download; on a weak mobile connection opening it
      // alone can take more than 5 s.
      connection.setConnectTimeout(10_000);
      connection.setReadTimeout(10_000);
      if (connection.getResponseCode() / 100 != 2) return null;
      byte[] bytes = readAll(connection.getInputStream());
      if (bytes == null) return null;
      BitmapFactory.Options bounds = new BitmapFactory.Options();
      bounds.inJustDecodeBounds = true;
      BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
      BitmapFactory.Options options = new BitmapFactory.Options();
      options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE);
      options.inPreferredConfig = Bitmap.Config.RGB_565;
      Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
      if (bitmap == null) return null;
      float scale = Math.min(1f, (float) MAX_SIDE / Math.max(bitmap.getWidth(), bitmap.getHeight()));
      if (scale >= 1f) return bitmap;
      return Bitmap.createScaledBitmap(bitmap,
          Math.max(1, Math.round(bitmap.getWidth() * scale)),
          Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
    } catch (Exception error) {
      Log.w(TAG, "push image not loaded: " + error);
      return null;
    } finally {
      if (connection != null) connection.disconnect();
    }
  }

  /** The largest power of two that keeps the decoded picture at least {@code maxSide}. */
  static int sampleSize(int width, int height, int maxSide) {
    int sample = 1;
    while (Math.max(width, height) / (sample * 2) >= maxSide) sample *= 2;
    return sample;
  }

  private static byte[] readAll(InputStream input) throws java.io.IOException {
    try (InputStream in = input; java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
      byte[] buffer = new byte[16 * 1024];
      int read;
      while ((read = in.read(buffer)) != -1) {
        out.write(buffer, 0, read);
        if (out.size() > MAX_BYTES) return null;
      }
      return out.toByteArray();
    }
  }

  private static File dir(Context context) {
    File dir = new File(context.getCacheDir(), "optikpi_push_rich");
    //noinspection ResultOfMethodCallIgnored
    dir.mkdirs();
    return dir;
  }

  private static String key(String tag, int id) {
    return Uri.encode(String.valueOf(tag)) + "_" + id;
  }

  private static File slideFile(Context context, String tag, int id, int slide) {
    return new File(dir(context), key(tag, id) + "_" + slide + ".jpg");
  }

  private static File iconFile(Context context, String tag, int id) {
    return new File(dir(context), key(tag, id) + "_icon.png");
  }

  private static boolean savePng(File file, Bitmap bitmap) {
    try (OutputStream out = new FileOutputStream(file)) {
      return bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
    } catch (Exception error) {
      return false;
    }
  }

  private static File specFile(Context context, String tag, int id) {
    return new File(dir(context), key(tag, id) + ".json");
  }

  private static boolean save(File file, Bitmap bitmap) {
    try (OutputStream out = new FileOutputStream(file)) {
      return bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
    } catch (Exception error) {
      return false;
    }
  }

  private static void write(File file, String text) throws java.io.IOException {
    try (OutputStream out = new FileOutputStream(file)) {
      out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
  }

  private static JSONObject readSpec(Context context, String tag, int id) {
    File file = specFile(context, tag, id);
    if (!file.exists()) return null;
    try (InputStream in = new java.io.FileInputStream(file)) {
      byte[] bytes = readAll(in);
      return bytes == null ? null : new JSONObject(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
    } catch (Exception error) {
      return null;
    }
  }

  private static void deleteFiles(Context context, String tag, int id) {
    File[] files = dir(context).listFiles();
    if (files == null) return;
    String prefix = key(tag, id);
    for (File file : files) {
      String name = file.getName();
      if (name.equals(prefix + ".json") || name.startsWith(prefix + "_")) {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
      }
    }
  }

  /** {@link #deleteOldFiles} counts the file's day from {@code time}: a timer can last longer. */
  private static void keepUntil(File file, long time) {
    //noinspection ResultOfMethodCallIgnored
    file.setLastModified(time);
  }

  private static void deleteOldFiles(Context context) {
    File[] files = dir(context).listFiles();
    if (files == null) return;
    long before = System.currentTimeMillis() - KEEP_FILES_MS;
    for (File file : files) {
      //noinspection ResultOfMethodCallIgnored
      if (file.lastModified() < before) file.delete();
    }
  }
}
