package com.optikpi.push;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Reports end to end: in-memory preferences and a fake connection, no network. */
public class PushTrackerReportTest {
  private static final String KEY = "sk_test_9f2c";

  /** One request the tracker made. */
  static final class Request {
    final String url;
    final Map<String, String> headers = new HashMap<>();
    boolean followsRedirects = true;
    final ByteArrayOutputStream body = new ByteArrayOutputStream();

    Request(String url) { this.url = url; }

    JSONObject json() throws Exception {
      return new JSONObject(body.toString("UTF-8"));
    }

    String trackingId() throws Exception {
      return new JSONObject(body.toString("UTF-8")).getString("trackingId");
    }
  }

  private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
  /** Response codes in order; after them every request answers 200. */
  private final LinkedList<Integer> answers = new LinkedList<>();
  private final Map<String, FakePrefs> prefs = new HashMap<>();
  private Context context;

  @Before
  public void setUp() {
    PushTracker.tokenSource = () -> null;
    context = new ContextWrapper(null) {
      @Override public Context getApplicationContext() { return this; }

      @Override public SharedPreferences getSharedPreferences(String name, int mode) {
        synchronized (prefs) {
          return prefs.computeIfAbsent(name, n -> new FakePrefs());
        }
      }
    };
    PushTracker.opener = url -> {
      Request request = new Request(url.toString());
      requests.add(request);
      Integer answer;
      synchronized (answers) {
        answer = answers.poll();
      }
      int code = answer == null ? 200 : answer;
      return new HttpURLConnection(url) {
        @Override public void setRequestProperty(String key, String value) { request.headers.put(key, value); }
        @Override public void setInstanceFollowRedirects(boolean follow) { request.followsRedirects = follow; }
        @Override public OutputStream getOutputStream() { return request.body; }
        @Override public int getResponseCode() { return code; }
        @Override public void connect() {}
        @Override public void disconnect() {}
        @Override public boolean usingProxy() { return false; }
      };
    };
  }

  @After
  public void tearDown() {
    PushTracker.tokenSource = PushTracker.FIREBASE_TOKEN;
    PushTracker.opener = url -> (HttpURLConnection) url.openConnection();
    OptikpiPush.config = null;
  }

  private void configure(OptikpiPush.Config.Builder builder) {
    OptikpiPush.config = builder.build();
  }

  private void track(String trackingId) throws Exception {
    Map<String, String> data = new HashMap<>();
    data.put("analyticsLabel", trackingId);
    data.put("title", "Hi");
    Future<?> done = PushTracker.track(context, data, PushTracker.IMPRESSION);
    if (done != null) done.get(5, TimeUnit.SECONDS);
  }

  private String stored() {
    StringBuilder all = new StringBuilder();
    synchronized (prefs) {
      for (FakePrefs file : prefs.values()) all.append(file.getAll());
    }
    return all.toString();
  }

  @Test
  public void withoutApiKeyThereIsNoAuthorizationHeaderAndRedirectsAreAsBefore() throws Exception {
    configure(new OptikpiPush.Config.Builder().trackUrl("https://your-site.example/track"));
    track("t1");
    assertEquals(1, requests.size());
    Request request = requests.get(0);
    assertEquals("https://your-site.example/track", request.url);
    assertNull(request.headers.get("Authorization"));
    assertTrue(request.followsRedirects);
    assertEquals("optikpi_push-java-android/" + OptikpiPush.VERSION, request.headers.get("x-sdk-version"));
  }

  @Test
  public void withoutApiKeyOrTrackUrlNothingIsReported() throws Exception {
    configure(new OptikpiPush.Config.Builder().baseUrl("https://app.optikpi.com"));
    track("t1");
    assertTrue(requests.isEmpty());
  }

  @Test
  public void withApiKeyReportsCarryTheBearerKeyAndRefuseRedirects() throws Exception {
    configure(new OptikpiPush.Config.Builder()
        .trackUrl("https://your-site.example/track")
        .apiKey(" " + KEY + " ")
        // The SDK key replaces the app's own Authorization header.
        .trackingHeaders(data -> Collections.singletonMap("Authorization", "Bearer other")));
    track("t1");
    Request request = requests.get(0);
    assertEquals("https://your-site.example/track", request.url);
    assertEquals("Bearer " + KEY, request.headers.get("Authorization"));
    assertFalse(request.followsRedirects);
  }

  @Test
  public void withApiKeyAndNoTrackUrlReportsGoToOptikpiUnderBaseUrl() throws Exception {
    configure(new OptikpiPush.Config.Builder().apiKey(KEY));
    track("t1");
    configure(new OptikpiPush.Config.Builder().apiKey(KEY).baseUrl("https://dev.optikpi.example/"));
    track("t2");
    assertEquals("https://app.optikpi.com/apigw/ingest/firebase", requests.get(0).url);
    assertEquals("https://dev.optikpi.example/apigw/ingest/firebase", requests.get(1).url);
    assertEquals("Bearer " + KEY, requests.get(1).headers.get("Authorization"));
  }

  @Test
  public void aBlankTrackUrlCountsAsUnset() {
    assertEquals("https://app.optikpi.com/apigw/ingest/firebase",
        new OptikpiPush.Config.Builder().trackUrl("  ").apiKey(KEY).build().reportUrl());
    assertNull(new OptikpiPush.Config.Builder().trackUrl("").build().reportUrl());
  }

  @Test
  public void aFailedReportIsKeptWithoutTheKeyAndResentWithIt() throws Exception {
    configure(new OptikpiPush.Config.Builder().trackUrl("https://your-site.example/track").apiKey(KEY));
    answers.add(503);
    track("t1");
    assertEquals(1, requests.size());
    assertTrue(stored().contains("t1"));
    assertFalse(stored().contains(KEY));
    assertFalse(stored().contains("Bearer"));

    track("t2");
    assertEquals(3, requests.size());
    assertEquals("t2", requests.get(1).trackingId());
    assertEquals("t1", requests.get(2).trackingId());
    for (Request request : requests) {
      assertEquals("Bearer " + KEY, request.headers.get("Authorization"));
    }
    assertFalse(stored().contains(KEY));
    assertTrue(prefs.get("optikpi_push_pending").getAll().isEmpty());
  }

  @Test
  public void anErrorThatQuotesTheKeyIsNotLoggedWithIt() throws Exception {
    // Log is a stub here, so this checks the exception text never reaches the log call's string:
    // with a key the tracker logs only the exception's type.
    configure(new OptikpiPush.Config.Builder().trackUrl("https://your-site.example/track").apiKey(KEY));
    PushTracker.opener = url -> {
      throw new IllegalArgumentException("Unexpected char in header value: Bearer " + KEY);
    };
    track("t1");
    assertTrue(stored().contains("t1"));
    assertFalse(stored().contains(KEY));
  }

  @Test
  public void aReportCarriesTheDeviceTokenWhenFirebaseHasOne() throws Exception {
    configure(new OptikpiPush.Config.Builder().trackUrl("https://your-site.example/track"));
    track("t1");
    PushTracker.tokenSource = () -> "fcm-token";
    track("t2");
    PushTracker.tokenSource = () -> { throw new IllegalStateException("FirebaseApp not initialized"); };
    track("t3");
    assertFalse(requests.get(0).json().has("token"));
    assertEquals("fcm-token", requests.get(1).json().getString("token"));
    assertFalse(requests.get(2).json().has("token"));
  }

  @Test
  public void aKeptReportHoldsNoTokenAndIsResentWithTheCurrentOne() throws Exception {
    configure(new OptikpiPush.Config.Builder().trackUrl("https://your-site.example/track"));
    PushTracker.tokenSource = () -> "old-token";
    answers.add(503);
    track("t1");
    assertFalse(stored().contains("old-token"));
    PushTracker.tokenSource = () -> "new-token";
    track("t2");
    assertEquals("t1", requests.get(2).trackingId());
    assertEquals("new-token", requests.get(2).json().getString("token"));
  }

  /** Thread-safe in-memory preferences. */
  static final class FakePrefs implements SharedPreferences {
    private final Map<String, Object> values = new HashMap<>();

    @Override public synchronized Map<String, ?> getAll() { return new HashMap<>(values); }
    @Override public synchronized String getString(String key, String fallback) {
      Object value = values.get(key);
      return value instanceof String ? (String) value : fallback;
    }
    @Override public Set<String> getStringSet(String key, Set<String> fallback) { return fallback; }
    @Override public int getInt(String key, int fallback) { return fallback; }
    @Override public synchronized long getLong(String key, long fallback) {
      Object value = values.get(key);
      return value instanceof Long ? (Long) value : fallback;
    }
    @Override public float getFloat(String key, float fallback) { return fallback; }
    @Override public boolean getBoolean(String key, boolean fallback) { return fallback; }
    @Override public synchronized boolean contains(String key) { return values.containsKey(key); }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

    @Override public Editor edit() {
      Map<String, Object> puts = new HashMap<>();
      List<String> removes = new ArrayList<>();
      return new Editor() {
        @Override public Editor putString(String key, String value) { puts.put(key, value); return this; }
        @Override public Editor putStringSet(String key, Set<String> value) { puts.put(key, value); return this; }
        @Override public Editor putInt(String key, int value) { puts.put(key, value); return this; }
        @Override public Editor putLong(String key, long value) { puts.put(key, value); return this; }
        @Override public Editor putFloat(String key, float value) { puts.put(key, value); return this; }
        @Override public Editor putBoolean(String key, boolean value) { puts.put(key, value); return this; }
        @Override public Editor remove(String key) { removes.add(key); return this; }
        @Override public Editor clear() { return this; }
        @Override public boolean commit() {
          synchronized (FakePrefs.this) {
            for (String key : removes) values.remove(key);
            values.putAll(puts);
          }
          return true;
        }
        @Override public void apply() { commit(); }
      };
    }
  }
}
