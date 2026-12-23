// Showing or hiding the translations (Android LyricsFullscreenPane's translation wave): the lines open one after
// another outward from the line being sung, which keeps its place; the Translate symbol moves while one is looked up.
import 'dart:math';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/haptics.dart';
import 'package:yoin/nowplaying/lyrics_logic.dart';
import 'package:yoin/nowplaying/lyrics_view.dart';
import 'package:yoin/nowplaying/now_playing_view_model.dart';
import 'package:yoin/nowplaying/playhead_clock.dart';
import 'package:yoin/platform/haptics/haptics_host.dart';
import 'package:yoin/playback/playhead.dart';
import 'package:yoin/ui/component/translate_symbol.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

const _lineMs = 4000;
const _frame = Duration(milliseconds: 16);

class _Page {
  _Page(this.tester) : clock = PlayheadClock(now: () => 0) {
    addTearDown(clock.dispose);
    addTearDown(follow.dispose);
  }

  final WidgetTester tester;
  final PlayheadClock clock;
  final ValueNotifier<bool> follow = ValueNotifier(true);
  late final LyricSheet sheet = LyricSheet([
    for (var i = 0; i < 40; i++) LyricRow('line $i', startMs: i * _lineMs, translation: 'said $i'),
  ]);

  void sing(int line) =>
      clock.update(Playhead(entryId: 'a', positionMs: line * _lineMs + 50, sampledAtMs: 0, durationMs: 400000));

  Future<void> show(bool translation, {bool reduced = false}) => tester.pumpWidget(
    MaterialApp(
      home: MediaQuery(
        data: MediaQueryData(size: const Size(800, 600), disableAnimations: reduced),
        child: Material(
          child: LyricsView(
            mode: LyricsListMode.full,
            lyrics: LyricsReady(sheet),
            songKey: 'a',
            title: 'Song',
            artist: 'Artist',
            clock: clock,
            autoFollow: follow,
            showTranslation: translation,
            onSeek: (_) {},
          ),
        ),
      ),
    ),
  );

  double top(int line) => tester.getRect(find.text('line $line')).top;

  /// How far line [line]'s translation has opened (0 → 1).
  double open(int line) {
    final text = find.text('said $line');
    if (text.evaluate().isEmpty) return 0;
    return tester.widget<Align>(find.ancestor(of: text, matching: find.byType(Align)).first).heightFactor ?? 1;
  }
}

void main() {
  for (final showing in [true, false]) {
    testWidgets('should_rippleOutwardAndHoldTheLineSung_when_translations${showing ? 'Shown' : 'Hidden'}', (
      tester,
    ) async {
      final page = _Page(tester)..sing(20);
      await page.show(!showing);
      await tester.pumpAndSettle();
      final held = page.top(20);
      double done(int line) => showing ? page.open(line) : 1 - page.open(line);
      await page.show(showing);
      var ordered = 0;
      for (var i = 0; i < 120; i++) {
        await tester.pump(_frame);
        expect(page.top(20), closeTo(held, 0.5), reason: 'frame $i');
        // Nearer the line sung is never behind, and both sides travel alike.
        expect(done(20), greaterThanOrEqualTo(done(23) - 0.02));
        expect(done(23), greaterThanOrEqualTo(done(28) - 0.02));
        expect(done(17), closeTo(done(23), 0.001));
        if (done(20) > 0.3 && done(23) < done(20) - 0.1 && done(28) < 0.01) ordered++;
      }
      expect(ordered, greaterThan(2), reason: 'the far lines were still waiting while the near ones opened');
      await tester.pumpAndSettle();
      expect([for (var i = 0; i < 40; i++) done(i)], everyElement(closeTo(1, 0.002)));
      expect(page.top(20), closeTo(held, 0.5));
    });
  }

  testWidgets('should_startAtTheTopOfThePageAndHoldIt_when_theReaderIsElsewhere', (tester) async {
    final page = _Page(tester)..sing(30);
    await page.show(false);
    await tester.pumpAndSettle();
    await tester.drag(find.byType(SingleChildScrollView), const Offset(0, 500));
    await tester.pumpAndSettle();
    expect(page.follow.value, isFalse);
    final first = [for (var i = 0; i < 40; i++) i].firstWhere((i) => page.top(i) + 40 > 0);
    final held = page.top(first);
    await page.show(true);
    for (var i = 0; i < 120; i++) {
      await tester.pump(_frame);
      expect(page.top(first), closeTo(held, 1), reason: 'frame $i');
    }
  });

  testWidgets('should_glideToTheNextLine_when_itStartsDuringTheWave', (tester) async {
    final page = _Page(tester)..sing(20);
    await page.show(false);
    await tester.pumpAndSettle();
    await page.show(true);
    for (var i = 0; i < 8; i++) {
      await tester.pump(_frame);
    }
    page.sing(21);
    var last = page.top(21);
    for (var i = 0; i < 200; i++) {
      await tester.pump(_frame);
      final now = page.top(21);
      expect((now - last).abs(), lessThan(16), reason: 'frame $i');
      last = now;
    }
    final settled = page.top(21);
    // Where a page opened on that line seats it.
    await tester.pumpWidget(const SizedBox());
    await page.show(true);
    await tester.pumpAndSettle();
    expect(settled, closeTo(page.top(21), 1));
  });

  testWidgets('should_openAtOnceWithoutMovingTheLineSung_when_animationsAreOff', (tester) async {
    final page = _Page(tester)..sing(20);
    await page.show(false, reduced: true);
    await tester.pump(const Duration(seconds: 1));
    final held = page.top(20);
    await page.show(true, reduced: true);
    expect([page.open(0), page.open(20), page.open(39)], [1, 1, 1]);
    expect(page.top(20), closeTo(held, 0.5));
    await tester.pump(const Duration(seconds: 3));
    expect(page.top(20), closeTo(held, 0.5));
  });

  test('should_capTheDelay_when_farFromTheOrigin', () {
    expect(translationWaveDelay(5, 5), Duration.zero);
    expect(translationWaveDelay(2, 5), const Duration(milliseconds: 96));
    expect(translationWaveDelay(80, 5), const Duration(milliseconds: 576));
  });

  group('TranslateSymbol', () {
    final moving = find.byKey(const ValueKey('translate-symbol-moving'));
    Future<void> pump(WidgetTester tester, bool translating, {bool reduced = false}) => tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: MediaQueryData(disableAnimations: reduced),
          child: Center(child: TranslateSymbol(translating: translating)),
        ),
      ),
    );

    testWidgets('should_keepSwappingAndComeToRest_when_theWaitEnds', (tester) async {
      await pump(tester, false);
      expect(find.byIcon(YoinSymbols.translate), findsOneWidget);
      await pump(tester, true);
      for (var i = 0; i < 200; i++) {
        await tester.pump(_frame);
        expect(moving, findsOneWidget, reason: 'frame $i');
      }
      await pump(tester, false);
      for (var i = 0; i < 150; i++) {
        await tester.pump(_frame);
      }
      expect(moving, findsNothing);
      expect(find.byIcon(YoinSymbols.translate), findsOneWidget);
    });

    testWidgets('should_keepStill_when_animationsAreOff', (tester) async {
      await pump(tester, true, reduced: true);
      await tester.pump(const Duration(seconds: 1));
      expect(moving, findsNothing);
      expect(find.byIcon(YoinSymbols.translate), findsOneWidget);
    });

    testWidgets('should_breatheInPlace_when_animationsAreOff', (tester) async {
      double alpha() => tester
          .widgetList<Opacity>(find.ancestor(of: find.byIcon(YoinSymbols.translate), matching: find.byType(Opacity)))
          .fold(1.0, (a, o) => a * o.opacity);
      await pump(tester, false, reduced: true);
      await tester.pump(const Duration(seconds: 1));
      expect(alpha(), 1);
      await pump(tester, true, reduced: true);
      final rest = tester.getRect(find.byIcon(YoinSymbols.translate));
      var last = alpha();
      final seen = <double>[];
      for (var i = 0; i < 200; i++) {
        await tester.pump(_frame);
        expect(tester.getRect(find.byIcon(YoinSymbols.translate)), rest);
        expect((alpha() - last).abs(), lessThan(0.2), reason: 'frame $i');
        seen.add(last = alpha());
      }
      expect(seen.take(60).reduce(min), lessThan(0.45));
      expect(seen.skip(140).reduce(min), lessThan(0.45), reason: 'it goes on for as long as the wait');
      expect(seen.skip(140).reduce(max), greaterThan(0.95));
      await pump(tester, false, reduced: true);
      await tester.pumpAndSettle();
      expect(alpha(), closeTo(1, 0.001));
    });

    test('should_tradePlaces_when_halfATurn', () {
      const wen = Offset(8.25, 8.25), latin = Offset(15.75, 15.75);
      expect(translateOrbit(0, wen).shift, Offset.zero);
      expect(translateOrbit(0, wen).scale, closeTo(1, 0.001));
      expect((wen + translateOrbit(1, wen).shift - latin).distance, lessThan(0.001));
      // Halfway: 文 passes in front at the upper right, A behind at the lower left.
      expect(translateOrbit(0.5, wen).scale, closeTo(1.08, 0.001));
      expect(translateOrbit(0.5, latin).scale, closeTo(0.86, 0.001));
      expect(translateOrbit(0.5, latin).alpha, closeTo(0.58, 0.001));
    });
  });

  test('should_ringSofter_when_translationsAreHidden', () {
    final before = YoinHaptics.host;
    addTearDown(() => YoinHaptics.host = before);
    final motor = RecordingHapticsHost(supportsPatterns: true);
    YoinHaptics.host = motor;
    YoinHaptics.pluck(opening: true);
    YoinHaptics.pluck(opening: false);
    expect(motor.patterns, hasLength(2));
    expect(motor.patterns.first, hasLength(4));
    expect(motor.patterns.last.first.intensity, lessThan(motor.patterns.first.first.intensity));
    final plain = RecordingHapticsHost();
    YoinHaptics.host = plain;
    YoinHaptics.pluck(opening: true);
    expect(plain.performed, [YoinHaptic.lightTick]);
  });
}
