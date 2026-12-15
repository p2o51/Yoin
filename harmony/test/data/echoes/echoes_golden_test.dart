// The Dart 回响 / Echoes core (lib/data/echoes/) against the shared golden
// vectors, which :shared Kotlin writes through YoinEchoes
// (shared/src/androidHostTest/.../echoes/EchoesGoldenTest.kt) and replays on
// the JVM and the iOS simulator. A failure here means the port drifted from
// Android; regenerate the file only from the Kotlin side.
//
// Each vector is its inputs followed by the answer; every answer is rendered
// here in the Kotlin classes' JSON shape and compared as EchoesGolden.replay
// does: equal JSON, numbers within 1e-4 (scores are 32-bit floats).
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/echoes/echoes.dart';

const _goldenPath = '../shared/src/commonTest/resources/golden/echoes.json';

const _sections = [
  'isLeapYear', 'observedOn', 'onThisDay', 'queryDays', 'anniversaryYears', 'daysBetween', 'day', 'upcoming', //
  'home',
];

typedef _Json = Map<String, dynamic>;

void main() {
  final golden = jsonDecode(File(_goldenPath).readAsStringSync()) as _Json;

  test('should_coverEverySection_when_read', () {
    for (final section in _sections) {
      expect(golden[section], isA<List<dynamic>>(), reason: 'missing section $section');
    }
    final total = _sections.fold<int>(0, (n, s) => n + (golden[s] as List).length);
    expect(total, 62);
  });

  test('should_keepKotlinsCap_when_read', () => expect(YoinEchoes.homeMaxCards, 5));

  for (final section in _sections) {
    group(section, () {
      final vectors = (golden[section] as List).cast<_Json>();
      for (var i = 0; i < vectors.length; i++) {
        final vector = vectors[i];
        final name = vector['name'] as String?;
        final label = name == null || name.isEmpty ? '' : ' ($name)';
        test('should_answerAsKotlin_when_${section}_$i$label', () {
          for (final entry in _outputs(section, vector).entries) {
            final diff = _diff(vector[entry.key], entry.value, entry.key);
            expect(diff, isNull, reason: '$section[$i]$label: $diff');
          }
        });
      }
    });
  }
}

EchoDate _date(_Json v, String key) => EchoDate.fromJson(v[key] as _Json);

List<EchoWriting> _writings(_Json v) => [
  for (final w in (v['writings'] as List).cast<_Json>()) EchoWriting.fromJson(w),
];

List<EchoRelease> _releases(_Json v) => [
  for (final r in (v['releases'] as List).cast<_Json>()) EchoRelease.fromJson(r),
];

List<EchoListen> _listens(_Json v) => [for (final l in (v['listens'] as List).cast<_Json>()) EchoListen.fromJson(l)];

/// What the Dart facade answers for one vector's inputs (EchoesGolden.outputs).
_Json _outputs(String section, _Json v) {
  switch (section) {
    case 'isLeapYear':
      return {'leap': YoinEchoes.isLeapYear(v['year'] as int)};
    case 'observedOn':
      return {'observed': YoinEchoes.observedOn(v['month'] as int, v['day'] as int, v['year'] as int).toJson()};
    case 'onThisDay':
      return {'echoes': YoinEchoes.onThisDay(_date(v, 'date'), _date(v, 'today'))};
    case 'queryDays':
      return {
        'days': [for (final d in YoinEchoes.queryDays(_date(v, 'today'))) d.toJson()],
      };
    case 'anniversaryYears':
      return {'years': YoinEchoes.anniversaryYears(_date(v, 'released'), _date(v, 'today'))};
    case 'daysBetween':
      return {'days': YoinEchoes.daysBetween(_date(v, 'from'), _date(v, 'to'))};
    case 'day':
      return {'day': YoinEchoes.day(_date(v, 'today'), _writings(v), _releases(v), _listens(v)).toJson()};
    case 'upcoming':
      return {'upcoming': YoinEchoes.upcoming(_date(v, 'today'), _releases(v))?.toJson()};
    case 'home':
      final day = YoinEchoes.day(_date(v, 'today'), _writings(v), _releases(v), _listens(v));
      return {'home': YoinEchoes.home(day, v['maxCards'] as int, v['fallbackCount'] as int).toJson()};
  }
  throw ArgumentError('unknown section $section');
}

/// Where [expected] and [actual] differ (null: they don't), numbers within 1e-4.
String? _diff(Object? expected, Object? actual, String path) {
  if (expected is Map && actual is Map) {
    if (!(expected.keys.toSet().containsAll(actual.keys) && actual.keys.toSet().containsAll(expected.keys))) {
      return '$path: keys ${expected.keys} vs ${actual.keys}';
    }
    for (final k in expected.keys) {
      final d = _diff(expected[k], actual[k], '$path.$k');
      if (d != null) return d;
    }
    return null;
  }
  if (expected is List && actual is List) {
    if (expected.length != actual.length) return '$path: ${expected.length} items vs ${actual.length}';
    for (var i = 0; i < expected.length; i++) {
      final d = _diff(expected[i], actual[i], '$path[$i]');
      if (d != null) return d;
    }
    return null;
  }
  if (expected is num && actual is num) return (expected - actual).abs() < 1e-4 ? null : '$path: $expected vs $actual';
  return expected == actual ? null : '$path: $expected vs $actual';
}
