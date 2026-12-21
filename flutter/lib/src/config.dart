import 'dart:convert';

/// What `OptikpiPush.init` was given that a push handled in the background also needs. Stored,
/// because a background message runs in its own isolate, which never sees `init`.
final class PushConfig {
  const PushConfig({
    this.trackUrl,
    this.apiKey,
    this.baseUrl,
    this.appLinks = const {},
    this.customActionRoutes = const {},
    this.trackingHeaders = const {},
    this.reportFields = const [],
    this.androidIcon = defaultAndroidIcon,
  });

  /// The app's launcher icon. A monochrome drawable looks better in the status bar.
  static const String defaultAndroidIcon = '@mipmap/ic_launcher';

  /// Your server's tracking endpoint; it forwards to OptiKPI with your ingest token.
  final String? trackUrl;

  /// Where reports go with an [apiKey] and no [trackUrl]: `<baseUrl>` + this path.
  static const String defaultBaseUrl = 'https://app.optikpi.com';
  static const String _ingestPath = '/apigw/ingest/firebase';

  /// OptiKPI SDK key: each report then carries `Authorization: Bearer <apiKey>`, sent only to
  /// [reportUrl]. It replaces an `Authorization` header in [trackingHeaders]. Never kept with a
  /// report waiting for a resend, never logged. Null: nothing changes.
  final String? apiKey;

  /// With an [apiKey] and no [trackUrl], reports go to `<baseUrl>/apigw/ingest/firebase`
  /// (default [defaultBaseUrl]).
  final String? baseUrl;

  /// Where reports go: [trackUrl] when set; else, with an [apiKey], OptiKPI's ingest URL under
  /// [baseUrl]; else nowhere (null).
  String? get reportUrl {
    // A blank trackUrl counts as unset, as in every SDK.
    final track = trackUrl?.trim() ?? '';
    if (track.isNotEmpty) return track;
    final key = apiKey?.trim() ?? '';
    if (key.isEmpty) return null;
    var base = baseUrl?.trim() ?? '';
    if (base.isEmpty) base = defaultBaseUrl;
    return '${base.replaceFirst(RegExp(r'/+$'), '')}$_ingestPath';
  }

  /// `app://<name>` button links → paths, e.g. `deposit` → `/wallet/deposit`.
  final Map<String, String> appLinks;

  /// Custom button action types → paths, e.g. `wallet` → `/wallet`.
  final Map<String, String> customActionRoutes;

  /// Extra headers on each tracking report, e.g. your environment header.
  final Map<String, String> trackingHeaders;

  /// Push data keys copied into each report's body, e.g. `environment`, so a report goes where
  /// its push came from. Kept with reports that wait for a resend.
  final List<String> reportFields;

  /// The status-bar icon on Android, as a resource name (`@mipmap/…` or `@drawable/…`).
  final String androidIcon;

  /// Stored for the background isolate, which never sees `init`. The SDK key is in it, as in the
  /// app itself; reports kept for a resend never hold it.
  String toJson() => jsonEncode({
    'trackUrl': trackUrl,
    'apiKey': apiKey,
    'baseUrl': baseUrl,
    'appLinks': appLinks,
    'customActionRoutes': customActionRoutes,
    'trackingHeaders': trackingHeaders,
    'reportFields': reportFields,
    'androidIcon': androidIcon,
  });

  /// The stored config; an unreadable one is the default (no tracking).
  static PushConfig fromJson(String? json) {
    if (json == null) return const PushConfig();
    try {
      final map = jsonDecode(json) as Map<String, dynamic>;
      Map<String, String> strings(Object? value) =>
          value is Map ? value.map((key, value) => MapEntry('$key', '$value')) : const {};
      final trackUrl = map['trackUrl'];
      final apiKey = map['apiKey'];
      final baseUrl = map['baseUrl'];
      final icon = map['androidIcon'];
      return PushConfig(
        trackUrl: trackUrl is String && trackUrl.isNotEmpty ? trackUrl : null,
        apiKey: apiKey is String && apiKey.isNotEmpty ? apiKey : null,
        baseUrl: baseUrl is String && baseUrl.isNotEmpty ? baseUrl : null,
        appLinks: strings(map['appLinks']),
        customActionRoutes: strings(map['customActionRoutes']),
        trackingHeaders: strings(map['trackingHeaders']),
        reportFields: map['reportFields'] is List
            ? [for (final key in map['reportFields'] as List) '$key']
            : const [],
        androidIcon: icon is String && icon.isNotEmpty ? icon : defaultAndroidIcon,
      );
    } on Object {
      return const PushConfig();
    }
  }
}
