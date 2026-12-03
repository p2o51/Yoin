import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/detail/detail_page.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/theme/tokens.dart';
import 'package:yoin/ui/component/doodle/doodle.dart';
import 'package:yoin/ui/component/doodle/empty_doodles.dart';
import 'package:yoin/ui/component/empty_state_panel.dart';

// The doodle hand (Doodle.kt) and the empty / error states' doodles (EmptyDoodles.kt, PR #440): the
// paths as Android draws them, the draw-in, reduced motion showing the finished drawing, and the state
// pages' quiet tone (one onSurfaceVariant line, no panel).

/// The marks per doodle in Android's EmptyDoodles.kt, in order.
const _androidMarkCounts = {
  EmptyDoodle.lyricsMissing: 16,
  EmptyDoodle.noResults: 12,
  EmptyDoodle.emptyLibrary: 12,
  EmptyDoodle.offline: 12,
  EmptyDoodle.memories: 12,
  EmptyDoodle.emptyPlaylist: 13,
  EmptyDoodle.elsewhere: 16,
};

Widget _host(Widget child, {bool reduced = false, Brightness brightness = Brightness.light}) => MaterialApp(
  theme: yoinTheme(brightness),
  home: Builder(
    builder: (context) => MediaQuery(
      data: MediaQuery.of(context).copyWith(disableAnimations: reduced),
      child: Scaffold(body: child),
    ),
  ),
);

/// The progress every mark of the (only) doodle on screen is painted at.
List<double> _painted(WidgetTester tester) {
  final paint = tester.widget<CustomPaint>(
    find.descendant(of: find.byType(Doodle), matching: find.byType(CustomPaint)).first,
  );
  return (paint.painter! as DoodlePainter).progress;
}

void main() {
  test('should_drawEveryMarkOfAndroid_when_buildingTheEmptyDoodles', () {
    for (final doodle in EmptyDoodle.values) {
      final marks = emptyDoodleMarks(doodle);
      expect(marks, hasLength(_androidMarkCounts[doodle]), reason: doodle.name);
      // Built once: the same marks every time (the draw-in doesn't restart on a rebuild).
      expect(identical(emptyDoodleMarks(doodle), marks), isTrue);
      final box = const Rect.fromLTWH(0, 0, doodleViewBoxWidth, doodleViewBoxHeight);
      for (final m in marks) {
        final b = m.path.getBounds();
        expect(b.isEmpty && b.width == 0 && b.height == 0, isFalse, reason: '${doodle.name} has an empty mark');
        expect(
          box.inflate(1).contains(b.topLeft) && box.inflate(1).contains(b.bottomRight),
          isTrue,
          reason: '${doodle.name}: $b leaves the 260 × 170 box',
        );
      }
      // In the order they draw in, never all at once: the delays only ever add up to the drawing.
      expect(marks.map((m) => m.delayMs).reduce((a, b) => a > b ? a : b), greaterThan(2000));
    }
  });

  test('should_useAndroidsWeightsAndInks_when_drawingTheNoResultsMagnifier', () {
    final marks = emptyDoodleMarks(EmptyDoodle.noResults);
    final handle = marks[5] as DoodleLine;
    expect(handle.width, DoodleWeight.bold);
    expect(handle.ink, DoodleInk.secondary);
    final lens = marks[4] as DoodleLine;
    expect(lens.width, DoodleWeight.ribbon);
    expect(lens.long, isTrue);
    expect(lens.ink, DoodleInk.primary);
    expect(marks.whereType<DoodleFill>().map((m) => m.ink), containsAllInOrder([DoodleInk.paper, DoodleInk.outline]));
    // The memories polaroid waits with a caret; nothing else does.
    expect(emptyDoodleMarks(EmptyDoodle.memories).last, isA<DoodleCaret>());
  });

  test('should_blinkThreeTimesThenStayOn_when_drawn', () {
    expect(doodleCaretBlink(0), 1);
    expect(doodleCaretBlink(600), 0);
    expect(doodleCaretBlink(1200), 1);
    expect(doodleCaretBlink(1600), 0);
    expect(doodleCaretBlink(2600), 0);
    expect(doodleCaretBlink(3000), 1);
    expect(doodleCaretBlink(99999), 1);
  });

  test('should_readArcsSmoothCurvesAndRelativeLines_when_parsingThePrototypePaths', () {
    final dot = doodlePath('M25 104 a5 5 0 1 0 10 0 a5 5 0 1 0 -10 0 Z').getBounds();
    expect(dot.left, closeTo(25, 0.01));
    expect(dot.right, closeTo(35, 0.01));
    expect(dot.top, closeTo(99, 0.01));
    expect(dot.bottom, closeTo(109, 0.01));
    final wave = doodlePath('M30 104 C44 78 58 128 74 104 S102 78 116 104').getBounds();
    expect(wave.left, closeTo(30, 0.01));
    expect(wave.right, closeTo(116, 0.01));
    final tick = doodlePath('M232 66 l8 -8').getBounds();
    expect(tick, const Rect.fromLTRB(232, 58, 240, 66));
    expect(() => doodlePath('M0 0 Q1 1 2 2'), throwsFormatException);
    final circle = doodlePath(doodleCircle(97, 80, 15)).getBounds();
    expect(circle.center.dx, closeTo(97, 0.01));
    expect(circle.width, closeTo(30, 0.1));
    final sparkle = doodleSparkle(const Offset(226, 34), 10).getBounds();
    expect(sparkle, const Rect.fromLTRB(216, 24, 236, 44));
  });

  test('should_fitTheBoxOrDropOut_when_sizingADoodle', () {
    expect(doodleSize(400, 600, reserve: 96), const Size(220, 220 * 170 / 260));
    expect(doodleSize(130, 600, reserve: 96)!.width, 130);
    expect(doodleSize(400, 150, reserve: 96), isNull);
    expect(doodleSize(400, 600, reserve: 48, widest: 180)!.width, 180);
  });

  testWidgets('should_drawItselfInThenRest_when_motionIsOn', (tester) async {
    await tester.pumpWidget(
      _host(
        const Center(
          child: SizedBox(width: 220, height: 144, child: EmptyStateDoodle(doodle: EmptyDoodle.offline)),
        ),
      ),
    );
    await tester.pump(const Duration(milliseconds: 16));
    expect(_painted(tester), contains(0.0), reason: 'later marks wait their turn');
    expect(tester.binding.hasScheduledFrame, isTrue);
    await tester.pumpAndSettle();
    expect(_painted(tester), everyElement(1.0));
    expect(tester.binding.hasScheduledFrame, isFalse, reason: 'a drawn doodle asks for no frames');
  });

  testWidgets('should_showTheFinishedDrawing_when_motionIsReduced', (tester) async {
    for (final doodle in EmptyDoodle.values) {
      await tester.pumpWidget(
        _host(
          Center(
            child: SizedBox(width: 220, height: 144, child: EmptyStateDoodle(doodle: doodle)),
          ),
          reduced: true,
        ),
      );
      expect(_painted(tester), everyElement(1.0), reason: doodle.name);
      await tester.pump(const Duration(milliseconds: 16));
      expect(_painted(tester), everyElement(1.0), reason: doodle.name);
      expect(tester.binding.hasScheduledFrame, isFalse, reason: '${doodle.name} animates nothing');
    }
  });

  testWidgets('should_finishAtOnce_when_reducedMotionArrivesMidDraw', (tester) async {
    Widget at(bool reduced) => _host(
      const Center(
        child: SizedBox(width: 220, height: 144, child: EmptyStateDoodle(doodle: EmptyDoodle.memories)),
      ),
      reduced: reduced,
    );
    await tester.pumpWidget(at(false));
    await tester.pump(const Duration(milliseconds: 300));
    expect(_painted(tester), contains(0.0));
    await tester.pumpWidget(at(true));
    expect(_painted(tester), everyElement(1.0));
  });

  testWidgets('should_restartTheDrawIn_when_theDoodleChanges', (tester) async {
    Widget at(EmptyDoodle d) => _host(
      Center(
        child: SizedBox(width: 220, height: 144, child: EmptyStateDoodle(doodle: d)),
      ),
    );
    await tester.pumpWidget(at(EmptyDoodle.noResults));
    await tester.pumpAndSettle();
    expect(_painted(tester), everyElement(1.0));
    await tester.pumpWidget(at(EmptyDoodle.emptyLibrary));
    await tester.pump(const Duration(milliseconds: 16));
    expect(_painted(tester), contains(0.0));
    await tester.pumpAndSettle();
  });

  testWidgets('should_dropTheDoodle_when_theBoxIsTooShort', (tester) async {
    Widget sized(double h) => _host(
      Align(
        alignment: Alignment.topLeft,
        child: SizedBox(
          width: 400,
          height: h,
          child: const EmptyDoodleColumn(doodle: EmptyDoodle.offline, reserve: 120, child: EmptyStateLine('Offline')),
        ),
      ),
      reduced: true,
    );
    await tester.pumpWidget(sized(600));
    expect(find.byType(EmptyStateDoodle), findsOneWidget);
    expect(tester.getSize(find.byType(EmptyStateDoodle)).width, DoodleTokens.maxWidth);
    // The line sits under the doodle, centred.
    expect(
      tester.getTopLeft(find.text('Offline')).dy,
      greaterThan(tester.getBottomLeft(find.byType(EmptyStateDoodle)).dy),
    );
    expect(tester.getCenter(find.text('Offline')).dx, closeTo(200, 0.5));
    await tester.pumpWidget(sized(200));
    expect(find.byType(EmptyStateDoodle), findsNothing);
    expect(find.text('Offline'), findsOneWidget);
  });

  for (final brightness in Brightness.values) {
    testWidgets('should_centreOneQuietLineWithNoPanel_when_aViewIsEmpty_${brightness.name}', (tester) async {
      await tester.pumpWidget(
        _host(
          const EmptyStatePanel(message: 'No results found', doodle: EmptyDoodle.noResults),
          reduced: true,
          brightness: brightness,
        ),
      );
      final scheme = yoinTheme(brightness).colorScheme;
      final doodle = tester.widget<EmptyStateDoodle>(find.byType(EmptyStateDoodle));
      expect(doodle.doodle, EmptyDoodle.noResults);
      final text = tester.widget<Text>(find.text('No results found'));
      expect(text.style!.color, scheme.onSurfaceVariant);
      expect(text.textAlign, TextAlign.center);
      // No card behind it (the old EmptyStatePanel's surfaceContainerHighest panel).
      expect(
        find.descendant(
          of: find.byType(EmptyStatePanel),
          matching: find.byWidgetPredicate((w) => w is DecoratedBox && w.decoration is ShapeDecoration),
        ),
        findsNothing,
      );
    });
  }

  testWidgets('should_sayTheErrorInOnSurfaceVariant_when_aDetailPageFailsToLoad', (tester) async {
    await tester.pumpWidget(_host(DetailErrorView(message: "Couldn't load this album", onRetry: () {}), reduced: true));
    final scheme = yoinTheme(Brightness.light).colorScheme;
    final text = tester.widget<Text>(find.text("Couldn't load this album"));
    expect(text.style!.color, scheme.onSurfaceVariant);
    expect(text.style!.color, isNot(scheme.error));
    expect(tester.widget<EmptyStateDoodle>(find.byType(EmptyStateDoodle)).doodle, EmptyDoodle.offline);
    expect(find.byType(TextButton), findsOneWidget);
  });
}
