import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/ui/navigation/pushed_page_ground.dart';
import 'package:yoin/ui/navigation/yoin_push_route.dart';

void main() {
  testWidgets('should_settleAndPopBack_when_pushedWithSpring', (tester) async {
    final navigator = GlobalKey<NavigatorState>();
    await tester.pumpWidget(MaterialApp(navigatorKey: navigator, home: const Text('root')));

    navigator.currentState!.push(YoinPushRoute<void>(builder: (_) => const Text('detail')));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 16));
    // Mid-spring: the detail is on stage but still travelling in.
    final mid = tester.widget<Transform>(
      find.ancestor(of: find.text('detail'), matching: find.byType(Transform)).first,
    );
    expect(mid.transform.getTranslation().x, greaterThan(0));

    await tester.pumpAndSettle();
    expect(find.text('root'), findsNothing); // covered and faded out
    expect(find.text('detail'), findsOneWidget);

    navigator.currentState!.pop();
    await tester.pumpAndSettle();
    expect(find.text('detail'), findsNothing);
    expect(find.text('root'), findsOneWidget);
  });

  test('should_neverHaveBothPagesReadable_when_oneCoversTheOther', () {
    for (var p = 0.0; p <= 1; p += 0.01) {
      final incoming = YoinPushRoute.alphaOf(enter: p, cover: 0);
      final covered = YoinPushRoute.alphaOf(enter: 1, cover: p);
      expect(incoming < 0.3 || covered < 0.3, isTrue, reason: 'at $p: $incoming over $covered');
    }
    expect(YoinPushRoute.alphaOf(enter: 1, cover: 0), 1);
    expect(YoinPushRoute.alphaOf(enter: 1, cover: 1), 0);
  });

  testWidgets('should_fadeTheRootToo_when_aPageIsPushedOverIt', (tester) async {
    final navigator = GlobalKey<NavigatorState>();
    await tester.pumpWidget(MaterialApp(navigatorKey: navigator, home: const Text('root')));
    navigator.currentState!.push(YoinPushRoute<void>(builder: (_) => const Text('detail')));
    await tester.pump();
    var faded = false;
    for (var i = 0; i < 20; i++) {
      await tester.pump(const Duration(milliseconds: 16));
      final above = find.ancestor(of: find.text('root'), matching: find.byType(Opacity));
      if (above.evaluate().isEmpty) continue;
      final alpha = tester.widgetList<Opacity>(above).fold(1.0, (a, o) => a * o.opacity);
      if (alpha > 0 && alpha < 1) faded = true;
    }
    expect(faded, isTrue);
    await tester.pumpAndSettle();
  });

  testWidgets('should_neverShowWhatIsBelow_when_aPageWithItsOwnGroundOpensAnother', (tester) async {
    const ground = Color(0xFF123456);
    final navigator = GlobalKey<NavigatorState>();
    final shot = GlobalKey();
    YoinPushRoute<void> page() =>
        YoinPushRoute<void>(builder: (_) => const PushedPageGround(color: ground, child: SizedBox.expand()));
    await tester.pumpWidget(
      MaterialApp(
        navigatorKey: navigator,
        builder: (_, child) => RepaintBoundary(key: shot, child: ColoredBox(color: const Color(0xFFFF0000), child: child)),
        home: const Text('root'),
      ),
    );
    navigator.currentState!.push(page());
    await tester.pumpAndSettle();

    Future<void> onlyGround(String when) async {
      final image = await tester.runAsync(
        () => (shot.currentContext!.findRenderObject()! as RenderRepaintBoundary).toImage(pixelRatio: 0.05),
      );
      final bytes = (await tester.runAsync(() => image!.toByteData()))!;
      for (var i = 0; i < bytes.lengthInBytes; i += 4) {
        expect((bytes.getUint8(i) - 0x12).abs(), lessThan(3), reason: '$when: the red below shows through');
      }
      image!.dispose();
    }

    await onlyGround('at rest');
    navigator.currentState!.push(page());
    await tester.pump();
    for (var i = 0; i < 14; i++) {
      await tester.pump(const Duration(milliseconds: 32));
      await onlyGround('opening, frame $i');
    }
    await tester.pumpAndSettle();
    navigator.currentState!.pop();
    await tester.pump();
    for (var i = 0; i < 14; i++) {
      await tester.pump(const Duration(milliseconds: 32));
      await onlyGround('closing, frame $i');
    }
    await tester.pumpAndSettle();
  });
}
