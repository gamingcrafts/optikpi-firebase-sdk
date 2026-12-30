package com.optikpi.push.flutter;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.optikpi.push.rich.RichPush;
import io.flutter.embedding.engine.plugins.FlutterPlugin;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Draws carousel and banner-overlay pushes ({@link RichPush}) after the Dart side posted them with
 * flutter_local_notifications. Also registered in the background isolate's engine.
 */
public final class OptikpiPushPlugin implements FlutterPlugin, MethodChannel.MethodCallHandler {
  private static final ExecutorService WORKER = Executors.newCachedThreadPool();
  private final Handler main = new Handler(Looper.getMainLooper());
  private MethodChannel channel;
  private Context context;

  @Override
  public void onAttachedToEngine(FlutterPluginBinding binding) {
    context = binding.getApplicationContext();
    channel = new MethodChannel(binding.getBinaryMessenger(), "optikpi_push/rich");
    channel.setMethodCallHandler(this);
  }

  @Override
  public void onDetachedFromEngine(FlutterPluginBinding binding) {
    channel.setMethodCallHandler(null);
  }

  @Override
  public void onMethodCall(MethodCall call, MethodChannel.Result result) {
    if ("discardPrefetch".equals(call.method)) {
      Integer id = call.argument("id");
      if (id != null) RichPush.discardPrefetch(call.argument("tag"), id);
      result.success(null);
      return;
    }
    if ("prefetch".equals(call.method)) {
      Integer id = call.argument("id");
      List<String> images = call.argument("images");
      // Only starts the downloads: quick enough for the main thread.
      if (id != null && images != null) {
        RichPush.prefetch(call.argument("tag"), id, call.argument("style"), images);
      }
      result.success(null);
      return;
    }
    if ("timer".equals(call.method) || "progress".equals(call.method)) {
      meter(call, result);
      return;
    }
    if (!"decorate".equals(call.method)) {
      result.notImplemented();
      return;
    }
    String tag = call.argument("tag");
    Integer id = call.argument("id");
    String style = call.argument("style");
    String title = call.argument("title");
    String body = call.argument("body");
    List<String> images = call.argument("images");
    Boolean autoRotate = call.argument("autoRotate");
    String textPosition = call.argument("textPosition");
    // What is left of the Dart side's image budget: the slides share it with the banner.
    Number timeoutMs = call.argument("timeoutMs");
    // Downloads the images: off the main thread.
    WORKER.execute(() -> {
      List<String> urls = images == null ? Collections.<String>emptyList() : images;
      boolean isRotating = Boolean.TRUE.equals(autoRotate);
      boolean isDrawn = id != null && (timeoutMs == null
          ? RichPush.decorate(context, tag, id, style, title, body, urls, isRotating, textPosition)
          : RichPush.decorate(context, tag, id, style, title, body, urls, isRotating, textPosition,
              System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs.longValue())));
      main.post(() -> result.success(isDrawn));
    });
  }

  /** RichPush.timer / RichPush.progress: posts the notification again, off the main thread. */
  private void meter(MethodCall call, MethodChannel.Result result) {
    String tag = call.argument("tag");
    Integer id = call.argument("id");
    String title = call.argument("title");
    String body = call.argument("body");
    boolean isTimer = "timer".equals(call.method);
    Number startsAt = call.argument("startsAt");
    Number endsAt = call.argument("endsAt");
    String format = call.argument("format");
    Number value = call.argument("value");
    Number max = call.argument("max");
    WORKER.execute(() -> {
      boolean isDrawn = id != null && (isTimer
          ? endsAt != null && RichPush.timer(context, tag, id, title, body,
              startsAt == null ? 0 : startsAt.longValue(), endsAt.longValue(), format,
              !Boolean.FALSE.equals(call.argument("dismissOnExpire")))
          : RichPush.progress(context, tag, id, title, body,
              value == null ? 0 : value.doubleValue(), max == null ? 100 : max.doubleValue(),
              Boolean.TRUE.equals(call.argument("indeterminate"))));
      main.post(() -> result.success(isDrawn));
    });
  }
}
