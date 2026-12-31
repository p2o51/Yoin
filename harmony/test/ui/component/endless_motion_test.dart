import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/gemini_wash.dart';
import 'package:yoin/ui/component/equalizer_glyph.dart';

// What loops for as long as it shows stops with the system's reduced motion, and starts again after it.

void main() {
  Widget host(Widget child, {required bool reduced}) => MaterialApp(
    home: MediaQuery(
      data: MediaQueryData(disableAnimations: reduced),
      child: Center(child: SizedBox.square(dimension: 100, child: child)),
    ),
  );

  Future<void> followsTheSetting(WidgetTester tester, Widget child) async {
    Future<bool> runs({required bool reduced}) async {
      await tester.pumpWidget(host(child, reduced: reduced));
      await tester.pump(const Duration(seconds: 2));
      await tester.pump(const Duration(milliseconds: 100));
      return tester.binding.hasScheduledFrame;
    }

    expect(await runs(reduced: true), isFalse);
    expect(await runs(reduced: false), isTrue);
    expect(await runs(reduced: true), isFalse, reason: 'turned on while it shows');
    await tester.pumpWidget(const SizedBox());
  }

  testWidgets('should_followTheSetting_when_theEqualizerPlays', (tester) async {
    await followsTheSetting(tester, const EqualizerGlyph(playing: true));
  });

  testWidgets('should_followTheSetting_when_geminiThinks', (tester) async {
    await followsTheSetting(tester, const GeminiWash(thinking: true, keyHint: false));
  });
}
