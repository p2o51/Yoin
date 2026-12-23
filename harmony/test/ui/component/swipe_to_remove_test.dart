import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/ui/component/swipe_to_remove.dart';

void main() {
  late int removed;
  Widget host() => MaterialApp(
    home: Align(
      alignment: Alignment.topLeft,
      child: SizedBox(
        width: 400,
        child: SwipeToRemove(
          enabled: true,
          onRemove: () => removed++,
          semanticLabel: 'Remove',
          child: const SizedBox(height: 60, width: 400, child: Text('row')),
        ),
      ),
    ),
  );

  setUp(() => removed = 0);

  testWidgets('should_closeUpAsSoonAsTheRowIsOut_when_swiped', (tester) async {
    await tester.pumpWidget(host());
    await tester.timedDrag(find.byType(SwipeToRemove), const Offset(-250, 0), const Duration(milliseconds: 200));
    var bare = 0;
    for (var i = 0; i < 120 && removed == 0; i++) {
      await tester.pump(const Duration(milliseconds: 16));
      final out = tester.getTopLeft(find.text('row')).dx <= -399;
      if (out && tester.getSize(find.byType(SwipeToRemove)).height > 59) bare++;
    }
    expect(removed, 1);
    expect(bare, lessThanOrEqualTo(3), reason: 'frames the bare backdrop stood there');
  });

  testWidgets('should_removeTheRow_when_draggedAllTheWayOut', (tester) async {
    await tester.pumpWidget(host());
    final finger = await tester.startGesture(const Offset(390, 30));
    for (var i = 0; i < 9; i++) {
      await finger.moveBy(const Offset(-50, 0));
      await tester.pump(const Duration(milliseconds: 16));
    }
    await finger.up();
    for (var i = 0; i < 120; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(removed, 1);
  });

  testWidgets('should_springBack_when_letGoShortOfTheEdge', (tester) async {
    await tester.pumpWidget(host());
    await tester.timedDrag(find.byType(SwipeToRemove), const Offset(-60, 0), const Duration(milliseconds: 400));
    await tester.pumpAndSettle();
    expect(removed, 0);
    expect(tester.getTopLeft(find.text('row')).dx, closeTo(0, 0.5));
  });
}
