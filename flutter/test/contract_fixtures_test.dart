import 'package:flutter_test/flutter_test.dart';
import 'package:optikpi_push/optikpi_push.dart';

import 'support/contract_fixtures.dart';

/// Runs the payload cases every push SDK shares: contract/fixtures/payload-cases.json.
void main() {
  final cases = readPayloadCases();
  List<Map<String, dynamic>> section(String name) => (cases[name] as List).cast();

  test('buttons', () {
    for (final c in section('buttons')) {
      final buttons = PushPayload.buttons(stringMap(c['data']));
      final got = [
        for (final b in buttons)
          {'label': b.label, 'type': b.type, 'value': b.value, 'customData': b.customData},
      ];
      expect(got, c['expected'], reason: c['name'] as String);
    }
  });

  test('button targets', () {
    final targets = cases['buttonTargets'] as Map<String, dynamic>;
    final appLinks = stringMap(targets['appLinks']);
    final routes = stringMap(targets['customActionRoutes']);
    for (final c in (targets['cases'] as List).cast<Map<String, dynamic>>()) {
      final data = {'buttons': jsonEncodeButtons(c['action'])};
      final button = PushPayload.buttons(data).single;
      expect(
        PushPayload.buttonTarget(button, appLinks: appLinks, customActionRoutes: routes),
        c['expected'],
        reason: '${c['action']}',
      );
    }
  });

  test('tap target', () {
    for (final c in section('tapTarget')) {
      expect(PushPayload.tapTarget(stringMap(c['data'])), c['expected'], reason: '${c['data']}');
    }
  });

  test('app links as a tap target', () {
    final links = cases['tapAppLinks'] as Map<String, dynamic>;
    final appLinks = stringMap(links['appLinks']);
    for (final c in (links['cases'] as List).cast<Map<String, dynamic>>()) {
      final target = c['target'] as String;
      expect(PushPayload.resolveAppLink(target, appLinks), c['expected'], reason: target);
    }
  });

  test('whether a tap counts as a click', () {
    for (final c in section('trackTapClick')) {
      expect(
        PushPayload.shouldTrackTapClick(stringMap(c['data'])),
        c['expected'],
        reason: c['name'] as String,
      );
    }
  });

  test('tracking id', () {
    for (final c in section('trackingId')) {
      expect(PushPayload.trackingId(stringMap(c['data'])), c['expected'], reason: '${c['data']}');
    }
  });

  test('carousel image', () {
    for (final c in section('carouselImage')) {
      expect(
        PushPayload.firstCarouselImage(stringMap(c['data'])),
        c['expected'],
        reason: '${c['data']}',
      );
    }
  });

  test('OptiKPI push or not', () {
    for (final c in section('isOptikpiPush')) {
      expect(
        PushPayload.isOptikpiPush(stringMap(c['data'])),
        c['expected'],
        reason: '${c['data']}',
      );
    }
  });

  test('contract version', () {
    for (final c in section('contractVersion')) {
      expect(
        PushPayload.isKnownContract(stringMap(c['data'])),
        c['expected'],
        reason: '${c['data']}',
      );
    }
    expect(PushPayload.contractVersion, 1);
  });

  test('a newer contract version is a plain push with its text, picture, banner and target', () {
    final push = {
      'contractVersion': '2',
      'analyticsLabel': 't1',
      'title': 'Hi',
      'imageUrl': 'https://img/i.png',
      'url': '/games',
      'carousel': '{"images":["https://img/1.png","https://img/2.png"]}',
    };
    expect(PushPayload.style(push).type, PushStyleType.plain);
    expect(PushPayload.bannerUrl(push), isNull);
    expect(PushPayload.imageUrl(push), 'https://img/i.png');
    expect(PushPayload.tapTarget(push), '/games');
    expect(PushPayload.trackingId(push), 't1');
    expect(
      PushPayload.bannerUrl({...push, 'bannerImageUrl': 'https://img/b.png'}),
      'https://img/b.png',
    );
  });

  test('push style', () {
    for (final c in section('pushStyle')) {
      final style = PushPayload.style(stringMap(c['data']));
      final got = {
        'type': style.name,
        'endsAt': style.endsAt,
        'startsAt': style.startsAt,
        'timerFormat': style.timerFormat,
        'dismissOnExpire': style.dismissOnExpire,
        'progressValue': style.progressValue,
        'progressMax': style.progressMax,
        'progressDirection': style.progressDirection,
        'images': style.images,
        'autoRotate': style.autoRotate,
        'textPosition': style.textPosition,
      };
      expect(got, c['expected'], reason: c['name'] as String);
    }
  });

  test('progress text', () {
    for (final c in section('progressText')) {
      expect(
        PushPayload.progressText((c['value'] as num).toDouble(), (c['max'] as num).toDouble()),
        c['expected'],
        reason: '${c['value']} of ${c['max']}',
      );
    }
  });
}
