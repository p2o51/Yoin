// Yoin's check box (Android's CookieTickTest): a check box to a finger and a screen reader, whatever it looks like.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/cookie_tick.dart';

void main() {
  Future<void> show(WidgetTester tester, {bool reduced = false, bool on = false}) => tester.pumpWidget(
    MaterialApp(
      theme: yoinTheme(Brightness.light),
      home: MediaQuery(
        data: MediaQueryData(disableAnimations: reduced),
        child: Material(
          child: Center(child: _Kept(on: on)),
        ),
      ),
    ),
  );

  CookieTickPainter frame(WidgetTester tester) => tester
      .widgetList<CustomPaint>(find.descendant(of: find.byType(CookieTick), matching: find.byType(CustomPaint)))
      .map((p) => p.painter)
      .whereType<CookieTickPainter>()
      .single;

  /// Frames of 8 ms until [done].
  Future<int> framesTo(WidgetTester tester, bool Function(CookieTickPainter) done) async {
    var frames = 0;
    while (!done(frame(tester)) && frames < 400) {
      await tester.pump(const Duration(milliseconds: 8));
      frames++;
    }
    return frames;
  }

  testWidgets('should_beACheckBox_ofAFingersSize', (tester) async {
    final handle = tester.ensureSemantics();
    await show(tester);
    expect(tester.getSize(find.byType(CookieTick)).shortestSide, greaterThanOrEqualTo(48));
    final box = find.bySemanticsLabel('Slow Ferry');
    expect(tester.getSemantics(box), isSemantics(hasCheckedState: true, isChecked: false, hasTapAction: true));
    await tester.tap(find.byType(CookieTick));
    await tester.pumpAndSettle();
    expect(tester.getSemantics(box), isSemantics(hasCheckedState: true, isChecked: true));
    await tester.tap(find.byType(CookieTick));
    await tester.pumpAndSettle();
    expect(tester.getSemantics(box), isSemantics(hasCheckedState: true, isChecked: false));
    handle.dispose();
  });

  testWidgets('should_growIntoTheCookie_andOnlyThenDrawTheTick', (tester) async {
    await show(tester);
    expect(frame(tester).across, 22);
    await tester.tap(find.byType(CookieTick));
    await tester.pump();
    var past = 0.0;
    for (var i = 0; i < 200; i++) {
      await tester.pump(const Duration(milliseconds: 8));
      final f = frame(tester);
      if (f.drawn > 0) expect(f.turn, greaterThanOrEqualTo(CookieTick.tickStarts));
      if (f.drawn > past) past = f.drawn;
    }
    expect(past, greaterThan(1), reason: 'a little past its end and back');
    expect(frame(tester).across, closeTo(30, .1));
    expect(frame(tester).drawn, closeTo(1, .01));
  });

  testWidgets('should_beTheRingAgainSooner_whenTakenOff', (tester) async {
    await show(tester);
    await tester.tap(find.byType(CookieTick));
    await tester.pump();
    final there = await framesTo(tester, (f) => f.turn >= 1 && f.drawn >= 1);
    await tester.pumpAndSettle();
    await tester.tap(find.byType(CookieTick));
    await tester.pump();
    final back = await framesTo(tester, (f) => f.turn <= 0 && f.drawn <= 0);
    expect(back, lessThan(there));
  });

  testWidgets('should_onlyFade_when_motionIsReduced', (tester) async {
    await show(tester, reduced: true);
    await tester.tap(find.byType(CookieTick));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 16));
    final f = frame(tester);
    expect(f.reduced, isTrue);
    expect((f.across, f.turn, f.drawn), (30, 1, 1), reason: 'the whole cookie from the start');
    expect(f.filled, inExclusiveRange(0, 1));
    await tester.pumpAndSettle();
    expect(frame(tester).filled, closeTo(1, .001));
  });
}

class _Kept extends StatefulWidget {
  const _Kept({required this.on});
  final bool on;

  @override
  State<_Kept> createState() => _KeptState();
}

class _KeptState extends State<_Kept> {
  late bool _on = widget.on;

  @override
  Widget build(BuildContext context) =>
      CookieTick(checked: _on, onChanged: (v) => setState(() => _on = v), label: 'Slow Ferry');
}
