import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/ui/component/spring_placement.dart';

Widget _list(List<String> ids, {bool lazy = false, bool reduced = false, ScrollController? scroll}) => MaterialApp(
  home: MediaQuery(
    data: MediaQueryData(disableAnimations: reduced),
    child: SpringPlacement(
      orderKey: ids.join(','),
      child: lazy
          ? ListView.builder(
              controller: scroll,
              itemCount: ids.length,
              findChildIndexCallback: (key) => ids.indexOf((key as ValueKey<String>).value),
              itemBuilder: (_, i) => SpringPlaced(
                key: ValueKey(ids[i]),
                child: SizedBox(height: 50, child: Text(ids[i])),
              ),
            )
          : Column(
              children: [
                for (final id in ids)
                  SpringPlaced(
                    key: ValueKey(id),
                    child: SizedBox(height: 50, child: Text(id)),
                  ),
              ],
            ),
    ),
  ),
);

void main() {
  double top(WidgetTester tester, String id) => tester.getTopLeft(find.text(id)).dy;

  for (final lazy in [false, true]) {
    testWidgets('should_travelFromTheOldPlace_when_theOrderChanges (lazy: $lazy)', (tester) async {
      await tester.pumpWidget(_list(['a', 'b', 'c'], lazy: lazy));
      await tester.pumpWidget(_list(['c', 'a', 'b'], lazy: lazy));
      expect(top(tester, 'c'), 100, reason: 'the first frame shows it where it was');
      expect(top(tester, 'a'), 0);
      await tester.pump(const Duration(milliseconds: 16));
      await tester.pump(const Duration(milliseconds: 50));
      expect(top(tester, 'c'), allOf(greaterThan(0), lessThan(100)));
      await tester.pumpAndSettle();
      expect(
        [top(tester, 'c'), top(tester, 'a'), top(tester, 'b')],
        [closeTo(0, 0.01), closeTo(50, 0.01), closeTo(100, 0.01)],
      );
    });
  }

  testWidgets('should_travelByItsKey_when_itIsBuiltUnderAnotherParent', (tester) async {
    Widget grid(List<List<String>> lines, {bool acrossParents = true}) => MaterialApp(
      home: SpringPlacement(
        orderKey: lines.toString(),
        acrossParents: acrossParents,
        child: Column(
          children: [
            for (final (i, line) in lines.indexed)
              Row(
                key: ValueKey(i),
                children: [
                  for (final id in line)
                    SpringPlaced(key: ValueKey(id), child: SizedBox.square(dimension: 50, child: Text(id))),
                ],
              ),
          ],
        ),
      ),
    );
    await tester.pumpWidget(grid([['a', 'b'], ['c', 'd']]));
    await tester.pumpWidget(grid([['d', 'a'], ['b', 'c']]));
    expect(tester.getTopLeft(find.text('d')), const Offset(50, 50));
    expect(tester.getTopLeft(find.text('b')), const Offset(50, 0));
    await tester.pumpAndSettle();
    expect((tester.getTopLeft(find.text('d')) - Offset.zero).distance, lessThan(0.01));
    // Only when asked: elsewhere a row under a new parent is a new row.
    await tester.pumpWidget(const SizedBox());
    await tester.pumpWidget(grid([['a', 'b'], ['c', 'd']], acrossParents: false));
    await tester.pumpWidget(grid([['d', 'a'], ['b', 'c']], acrossParents: false));
    expect(tester.getTopLeft(find.text('d')), Offset.zero);
  });

  testWidgets('should_goOnFromWhereItIsShown_when_theOrderChangesMidway', (tester) async {
    await tester.pumpWidget(_list(['a', 'b', 'c']));
    await tester.pumpWidget(_list(['c', 'a', 'b']));
    await tester.pump(const Duration(milliseconds: 16));
    await tester.pump(const Duration(milliseconds: 60));
    final midway = top(tester, 'c');
    await tester.pumpWidget(_list(['a', 'b', 'c']));
    expect(top(tester, 'c'), closeTo(midway, 0.01));
    await tester.pumpAndSettle();
    expect(top(tester, 'c'), closeTo(100, 0.01));
  });

  testWidgets('should_countTheWayOnce_when_aPlacedRowHoldsAnother', (tester) async {
    Widget nested(List<String> ids) => MaterialApp(
      home: SpringPlacement(
        orderKey: ids.join(','),
        child: Column(
          children: [
            for (final id in ids)
              SpringPlaced(
                key: ValueKey(id),
                // Its own layer: painted before the row around it.
                child: RepaintBoundary(
                  child: SpringPlaced(
                    key: ValueKey('in-$id'),
                    child: SizedBox(height: 50, child: Text(id)),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
    await tester.pumpWidget(nested(['a', 'b', 'c']));
    await tester.pumpWidget(nested(['c', 'a', 'b']));
    expect(top(tester, 'c'), 100);
    await tester.pumpAndSettle();
    expect(top(tester, 'c'), closeTo(0, 0.01));
  });

  testWidgets('should_moveAtOnce_when_motionIsReduced', (tester) async {
    await tester.pumpWidget(_list(['a', 'b', 'c'], reduced: true));
    await tester.pumpWidget(_list(['c', 'a', 'b'], reduced: true));
    expect(top(tester, 'c'), 0);
  });

  testWidgets('should_followTheFinger_when_theListScrolls', (tester) async {
    final scroll = ScrollController();
    addTearDown(scroll.dispose);
    final ids = [for (var i = 0; i < 40; i++) 'r$i'];
    await tester.pumpWidget(_list(ids, lazy: true, scroll: scroll));
    scroll.jumpTo(100);
    await tester.pump();
    expect(top(tester, 'r4'), 100);
    // The order changes after a scroll: rows start from where they were on screen.
    await tester.pumpWidget(_list([ids[4], ...ids.where((id) => id != ids[4])], lazy: true, scroll: scroll));
    expect(top(tester, 'r5'), 150);
  });

  testWidgets('should_beInItsPlace_when_scrolledToAfterAnOrderChangedOutOfItsSight', (tester) async {
    final scroll = ScrollController();
    addTearDown(scroll.dispose);
    Widget list(List<int> order) => MaterialApp(
      home: SpringPlacement(
        orderKey: order.join(','),
        child: ListView.builder(
          controller: scroll,
          itemCount: order.length,
          itemBuilder: (_, i) =>
              SpringPlaced(key: ValueKey(order[i]), child: SizedBox(height: 60, child: Text('row ${order[i]}'))),
        ),
      ),
    );
    final order = [for (var i = 0; i < 40; i++) i];
    await tester.pumpWidget(list(order));
    await tester.pumpWidget(list([1, 0, ...order.skip(2)]));
    await tester.pumpAndSettle();
    scroll.jumpTo(200);
    await tester.pump();
    await tester.pump();
    for (var i = 4; i < 13; i++) {
      expect(tester.getTopLeft(find.text('row $i')).dy, closeTo(i * 60 - 200, 0.5), reason: 'row $i');
    }
  });
}
