// The optional SDK key (apiKey) and baseUrl: contract/push-payload.md, "SDK key".
import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/testing.dart';
import 'package:optikpi_push/src/config.dart';
import 'package:optikpi_push/src/log.dart';
import 'package:optikpi_push/src/tracker.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'support/fakes.dart';

const String key = 'sk_test_9f2c';

void main() {
  late FakeTrackServer server;

  PushTracker tracker(PushConfig config) =>
      PushTracker(config: config, platform: 'android', client: server.client);

  setUp(() {
    useEmptyPreferences();
    server = FakeTrackServer();
  });

  test(
    'without apiKey a report has no Authorization header and follows redirects, as before',
    () async {
      await tracker(
        const PushConfig(trackUrl: 'https://op.example/track'),
      ).track({'analyticsLabel': 't1'}, PushTracker.impression);
      expect(server.urls.single, Uri.parse('https://op.example/track'));
      expect(server.headers.single.containsKey('authorization'), isFalse);
      expect(server.followsRedirects.single, isTrue);
    },
  );

  test('without apiKey or trackUrl nothing is reported, whatever baseUrl says', () async {
    final t = tracker(const PushConfig(baseUrl: 'https://app.optikpi.com'));
    await t.track({'analyticsLabel': 't1'}, PushTracker.impression);
    await t.flush();
    expect(server.reports, isEmpty);
  });

  test("with apiKey the report carries the Bearer key, replacing the app's header", () async {
    await tracker(
      const PushConfig(
        trackUrl: 'https://op.example/track',
        apiKey: key,
        trackingHeaders: {'authorization': 'Bearer other', 'x-env': 'stage'},
      ),
    ).track({'analyticsLabel': 't1'}, PushTracker.impression);
    expect(server.urls.single, Uri.parse('https://op.example/track'));
    expect(server.headers.single['authorization'], 'Bearer $key');
    expect(server.headers.single['x-env'], 'stage');
    expect(server.followsRedirects.single, isFalse);
  });

  test("with apiKey and no trackUrl, reports go to OptiKPI's ingest URL under baseUrl", () async {
    expect(
      const PushConfig(apiKey: key).reportUrl,
      'https://app.optikpi.com/apigw/ingest/firebase',
    );
    expect(
      const PushConfig(apiKey: key, baseUrl: 'https://dev.optikpi.example/').reportUrl,
      'https://dev.optikpi.example/apigw/ingest/firebase',
    );
    expect(
      const PushConfig(
        trackUrl: 'https://op.example/t',
        apiKey: key,
        baseUrl: 'https://b.example',
      ).reportUrl,
      'https://op.example/t',
    );
    expect(const PushConfig(baseUrl: 'https://b.example').reportUrl, isNull);
    // A blank trackUrl counts as unset, as in every SDK.
    expect(
      const PushConfig(trackUrl: '  ', apiKey: key).reportUrl,
      'https://app.optikpi.com/apigw/ingest/firebase',
    );
    expect(const PushConfig(trackUrl: '').reportUrl, isNull);
    await tracker(const PushConfig(apiKey: key)).track({'analyticsLabel': 't1'}, PushTracker.click);
    expect(server.urls.single, Uri.parse('https://app.optikpi.com/apigw/ingest/firebase'));
  });

  test('a failed report is kept without the key and resent with the key from config', () async {
    const config = PushConfig(trackUrl: 'https://op.example/track', apiKey: key);
    server.status = 503;
    await tracker(config).track({'analyticsLabel': 't1'}, PushTracker.impression);
    final kept = await SharedPreferencesAsync().getAll();
    expect(kept.keys.where((k) => k.startsWith('optikpi_push.pending.')), isNotEmpty);
    expect('$kept', isNot(contains(key)));
    expect('$kept', isNot(contains('Bearer')));

    server.status = 200;
    await tracker(config).track({'analyticsLabel': 't2'}, PushTracker.impression);
    expect(server.sent.skip(1), ['impression_t2', 'impression_t1']);
    expect(server.headers.map((h) => h['authorization']).toSet(), {'Bearer $key'});
    expect('${await SharedPreferencesAsync().getAll()}', isNot(contains(key)));
  });

  test('the key is never logged, also in debug mode', () async {
    final lines = <String>[];
    final saved = debugPrint;
    debugPrint = (String? message, {int? wrapWidth}) => lines.add('$message');
    pushDebugLogging = true;
    try {
      const config = PushConfig(trackUrl: 'https://op.example/track', apiKey: key);
      server.status = 500;
      await tracker(config).track({'analyticsLabel': 't1'}, PushTracker.impression);
      server.status = 200;
      await tracker(config).track({'analyticsLabel': 't2'}, PushTracker.impression);
    } finally {
      pushDebugLogging = false;
      debugPrint = saved;
    }
    expect(lines, isNotEmpty);
    expect(lines.where((line) => line.contains(key)), isEmpty);
  });

  test("an error that quotes the key (a malformed key) isn't logged with it", () async {
    final lines = <String>[];
    final saved = debugPrint;
    debugPrint = (String? message, {int? wrapWidth}) => lines.add('$message');
    try {
      final failing = MockClient(
        (_) async => throw FormatException('Invalid HTTP header field value: "Bearer $key"'),
      );
      await PushTracker(
        config: const PushConfig(trackUrl: 'https://op.example/track', apiKey: key),
        platform: 'android',
        client: failing,
      ).track({'analyticsLabel': 't1'}, PushTracker.impression);
    } finally {
      debugPrint = saved;
    }
    expect(lines.where((line) => line.contains('FormatException')), isNotEmpty);
    expect(lines.where((line) => line.contains(key)), isEmpty);
  });

  test(
    'PushConfig keeps apiKey and baseUrl through its stored copy (for the background isolate)',
    () {
      const config = PushConfig(apiKey: key, baseUrl: 'https://dev.optikpi.example');
      final stored = PushConfig.fromJson(config.toJson());
      expect(stored.apiKey, key);
      expect(stored.baseUrl, 'https://dev.optikpi.example');
      expect(PushConfig.fromJson(const PushConfig().toJson()).apiKey, isNull);
    },
  );

  test('a report carries the device token when Firebase has one, and none otherwise', () async {
    const config = PushConfig(trackUrl: 'https://op.example/track');
    await PushTracker(
      config: config,
      platform: 'android',
      client: server.client,
    ).track({'analyticsLabel': 't1'}, PushTracker.impression);
    await PushTracker(
      config: config,
      platform: 'android',
      client: server.client,
      deviceToken: () async => 'fcm-token',
    ).track({'analyticsLabel': 't2'}, PushTracker.impression);
    await PushTracker(
      config: config,
      platform: 'ios',
      client: server.client,
      deviceToken: () async => throw StateError('APNs token not set'),
    ).track({'analyticsLabel': 't3'}, PushTracker.impression);
    expect(server.reports[0].containsKey('token'), isFalse);
    expect(server.reports[1]['token'], 'fcm-token');
    expect(server.reports[2].containsKey('token'), isFalse);
  });

  test('a kept report holds no token and is resent with the current one', () async {
    const config = PushConfig(trackUrl: 'https://op.example/track');
    server.status = 503;
    await PushTracker(
      config: config,
      platform: 'android',
      client: server.client,
      deviceToken: () async => 'old-token',
    ).track({'analyticsLabel': 't1'}, PushTracker.impression);
    expect('${await SharedPreferencesAsync().getAll()}', isNot(contains('old-token')));

    server.status = 200;
    await PushTracker(
      config: config,
      platform: 'android',
      client: server.client,
      deviceToken: () async => 'new-token',
    ).track({'analyticsLabel': 't2'}, PushTracker.impression);
    expect(server.sent.last, 'impression_t1');
    expect(server.reports.last['token'], 'new-token');
  });
}
