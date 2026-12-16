package com.optikpi.push;

import com.facebook.react.bridge.Promise;
import com.facebook.react.bridge.ReactApplicationContext;
import com.facebook.react.bridge.ReactContextBaseJavaModule;
import com.facebook.react.bridge.ReactMethod;
import com.facebook.react.bridge.ReadableArray;
import com.optikpi.push.rich.RichPush;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Draws carousel and banner-overlay pushes ({@link RichPush}) after the JS side posted them with
 * Notifee, which posts with no tag and its string id's hashCode as the Android id.
 */
public final class OptikpiPushRichModule extends ReactContextBaseJavaModule {
  private static final ExecutorService WORKER = Executors.newCachedThreadPool();

  OptikpiPushRichModule(ReactApplicationContext context) {
    super(context);
  }

  @Override
  public String getName() {
    return "OptikpiPushRich";
  }

  @ReactMethod
  public void decorate(
      String notifeeId,
      String style,
      String title,
      String body,
      ReadableArray images,
      boolean autoRotate,
      String textPosition,
      double timeoutMs,
      Promise promise) {
    List<String> urls = new ArrayList<>();
    for (int index = 0; index < images.size(); index++) urls.add(images.getString(index));
    // Downloads the images: off the JS thread.
    // The slides get what is left of the JS side's image budget.
    long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos((long) timeoutMs);
    WORKER.execute(() -> promise.resolve(RichPush.decorate(getReactApplicationContext(), null,
        notifeeId.hashCode(), style, title, body, urls, autoRotate, textPosition, deadlineNanos)));
  }
}
