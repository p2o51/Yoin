// The Dart port of the Sing slider's curve against the golden vectors :shared Kotlin writes and checks.
import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/sing/sing_gain_curve.dart';

void main() {
  final golden = (jsonDecode(File('../shared/src/commonTest/resources/golden/sing-mix.json').readAsStringSync())
      as Map<String, dynamic>)['gainCurve'] as Map<String, dynamic>;

  void replay(String name, double Function(double) port) {
    final cases = golden[name] as List<dynamic>;
    expect(cases, isNotEmpty);
    for (final entry in cases.cast<List<dynamic>>()) {
      final input = (entry[0] as num).toDouble();
      expect(port(input), closeTo((entry[1] as num).toDouble(), 1e-6), reason: '$name($input)');
    }
  }

  test('should_matchConstants_when_comparedWithShared', () {
    expect(SingGainCurve.rangeDb, golden['rangeDb']);
    expect(SingGainCurve.knee, golden['knee']);
    expect(SingGainCurve.defaultGain, golden['defaultGain']);
    expect(SingGainCurve.defaultPosition, closeTo((golden['defaultPosition'] as num).toDouble(), 1e-6));
    expect(SingGainCurve.snapLowGain, golden['snapLowGain']);
    expect(SingGainCurve.snapHighGain, golden['snapHighGain']);
  });

  test('should_matchGainFor_when_replayingGolden', () => replay('gainFor', SingGainCurve.gainFor));
  test('should_matchPositionFor_when_replayingGolden', () => replay('positionFor', SingGainCurve.positionFor));
  test('should_matchSnap_when_replayingGolden', () => replay('snap', SingGainCurve.snap));
}
