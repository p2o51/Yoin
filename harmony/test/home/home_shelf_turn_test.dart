import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/home/home_feed_rows.dart';
import 'package:yoin/home/home_selection.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

/// A half shelf's ‹ › turn a page on the swipe's own spring (Android HomeShelfPager.kt's turn).
void main() {
  Future<ScrollPosition> pump(WidgetTester tester, {bool reduced = false}) async {
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: MediaQueryData(size: const Size(800, 600), disableAnimations: reduced),
          child: Scaffold(
            body: HomeGridShelf(
              title: 'Recently added',
              frame: homeFeedFrame(600, homeColumnDensity(600)),
              half: true,
              cardWidth: 140,
              height: 180,
              cardCount: 12,
              cardBuilder: (_, i) => Text('card $i'),
            ),
          ),
        ),
      ),
    );
    return tester
        .state<ScrollableState>(find.descendant(of: find.byType(HomeGridShelf), matching: find.byType(Scrollable)))
        .position;
  }

  testWidgets('should_springPastAndSettleOnThePage_when_theArrowIsTapped', (tester) async {
    final position = await pump(tester);
    await tester.tap(find.byIcon(YoinSymbols.chevronRight));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 80));
    final between = position.pixels;
    var furthest = between;
    for (var i = 0; i < 120; i++) {
      await tester.pump(const Duration(milliseconds: 16));
      if (position.pixels > furthest) furthest = position.pixels;
    }
    final page = position.pixels;
    expect(between, inExclusiveRange(0, page));
    expect(furthest, greaterThan(page), reason: 'the spatial spring goes a little past');

    // A page back, and a swipe still turns its own page.
    await tester.tap(find.byIcon(YoinSymbols.chevronLeft));
    await tester.pumpAndSettle();
    expect(position.pixels, closeTo(0, 0.5));
    await tester.fling(find.text('card 1'), const Offset(-200, 0), 900);
    await tester.pumpAndSettle();
    expect(position.pixels, closeTo(page, 1));
  });

  testWidgets('should_turnAtOnce_when_motionIsReduced', (tester) async {
    final position = await pump(tester, reduced: true);
    await tester.tap(find.byIcon(YoinSymbols.chevronRight));
    expect(position.pixels, greaterThan(0));
    expect(position.isScrollingNotifier.value, isFalse);
  });
}
