import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/home/home_greeting_intro.dart';
import 'package:yoin/home/home_header.dart';
import 'package:yoin/home/home_metrics.dart';
import 'package:yoin/home/home_view_model.dart';
import 'package:yoin/platform/storage/stores.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/yoin_mark.dart';

Future<AnimationController> _pump(WidgetTester tester, {String? greeting, double width = 412}) async {
  tester.view.physicalSize = Size(width, 400);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  final edit = AnimationController(vsync: const TestVSync());
  addTearDown(edit.dispose);
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        homeClockProvider.overrideWithValue(() => DateTime(2026, 11, 27, 9)),
        keyValueStoreProvider.overrideWithValue(InMemoryStore()),
      ],
      child: MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Scaffold(
          body: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Align(
              alignment: Alignment.topCenter,
              // No account: the Settings gear stands where the avatar is, same 48 dp box.
              child: HomeHeader(
                accountTitle: null,
                compactHeight: false,
                editProgress: edit,
                greetingOverride: greeting,
              ),
            ),
          ),
        ),
      ),
    ),
  );
  await tester.pump();
  return edit;
}

double _opacity(WidgetTester tester, String text) => tester
    .widgetList<Opacity>(find.ancestor(of: find.text(text), matching: find.byType(Opacity)))
    .fold(1.0, (a, o) => a * o.opacity);

void main() {
  setUp(() => HomeIntroLatch.reset(played: true));

  testWidgets('should_setHomeAndTheGreetingOnOneRow_when_shown', (tester) async {
    await _pump(tester);
    final home = tester.getRect(find.text('Home'));
    final greeting = tester.getRect(find.text('Good morning'));
    final gear = tester.getRect(find.byTooltip('Settings'));
    expect((home.center.dy - greeting.center.dy).abs(), lessThan(1));
    expect(greeting.left, greaterThan(home.right));
    // Right-aligned 8 dp (+ the 2 dp gap) before the account control's box.
    final header0 = tester.getRect(find.byType(HomeHeader));
    expect(gear.right, closeTo(header0.right, 4.5));
    expect(
      header0.right - greeting.right,
      closeTo(HomeHeaderMetrics.greetingEndGap + HomeHeaderMetrics.avatarGap + HomeHeaderMetrics.touchBox, 0.5),
    );
    // The row is no taller than the avatar's 48 dp box.
    final header = tester.getRect(find.byType(HomeHeader));
    expect(header.bottom - home.top, lessThanOrEqualTo(HomeFeedMetrics.headerMinHeight));
    expect(header.height, lessThanOrEqualTo(MediaQueryData().padding.top + HomeFeedMetrics.headerTopPadding + 48));
  });

  testWidgets('should_wrapTheGreetingToTwoBalancedLines_when_itIsLong', (tester) async {
    const long = 'Still thinking about Blonde from last night?';
    await _pump(tester, greeting: long, width: 360);
    final text = tester.renderObject<RenderParagraph>(find.text(long));
    final lines = text.getBoxesForSelection(const TextSelection(baseOffset: 0, extentOffset: long.length));
    final rows = {for (final b in lines) b.top.round()};
    expect(rows.length, 2);
    expect(tester.getSize(find.text(long)).height, lessThanOrEqualTo(48));
    // Balanced: the box is narrower than the room it had, the two lines close in length.
    final widths = <double>[];
    for (final row in rows) {
      final inRow = lines.where((b) => b.top.round() == row);
      widths.add(inRow.map((b) => b.right).reduce((a, b) => a > b ? a : b) -
          inRow.map((b) => b.left).reduce((a, b) => a < b ? a : b));
    }
    expect((widths[0] - widths[1]).abs(), lessThan(widths.reduce((a, b) => a > b ? a : b) * 0.4));
  });

  testWidgets('should_fadeTheGreetingWithTheIcons_when_editing', (tester) async {
    final edit = await _pump(tester);
    expect(_opacity(tester, 'Good morning'), 1);
    edit.value = 0.25;
    await tester.pump();
    expect(_opacity(tester, 'Good morning'), closeTo(0.5, 0.01));
    edit.value = 0.5;
    await tester.pump();
    expect(_opacity(tester, 'Good morning'), 0);
    edit.value = 1;
    await tester.pump();
    // "Edit Home" over "Home", reaching past where "Home" ends.
    expect(_opacity(tester, 'Edit Home'), 1);
    expect(tester.getRect(find.text('Edit Home')).left, tester.getRect(find.text('Home')).left);
    expect(tester.getSize(find.text('Edit Home')).width, greaterThan(tester.getSize(find.text('Home')).width));
  });

  group('balancedTextWidth', () {
    const style = TextStyle(fontSize: 16, height: 1.5);

    test('should_keepTheRoom_when_theTextFitsOnOneLine', () {
      expect(
        balancedTextWidth(
          text: 'Good morning',
          style: style,
          maxWidth: 300,
          textScaler: TextScaler.noScaling,
          textDirection: TextDirection.ltr,
        ),
        300,
      );
    });

    test('should_narrowToEvenLines_when_theTextWrapsToTwo', () {
      const text = 'Still thinking about Blonde from last night?';
      final width = balancedTextWidth(
        text: text,
        style: style,
        maxWidth: 400,
        textScaler: TextScaler.noScaling,
        textDirection: TextDirection.ltr,
      );
      expect(width, lessThan(400));
      final painter = TextPainter(
        text: const TextSpan(text: text, style: style),
        textDirection: TextDirection.ltr,
      )..layout(maxWidth: width);
      final lines = painter.computeLineMetrics();
      expect(lines.length, 2);
      expect((lines[0].width - lines[1].width).abs(), lessThan(width * 0.4));
      painter.dispose();
    });

    test('should_keepTheRoom_when_theTextNeedsMoreThanTwoLines', () {
      expect(
        balancedTextWidth(
          text: 'A very long greeting that will never fit on two short lines at all',
          style: style,
          maxWidth: 80,
          textScaler: TextScaler.noScaling,
          textDirection: TextDirection.ltr,
        ),
        80,
      );
    });
  });

  testWidgets('should_carryTheIntroOn_when_theAccountComesIn', (tester) async {
    HomeIntroLatch.reset();
    final account = ValueNotifier<String?>(null);
    addTearDown(account.dispose);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          homeClockProvider.overrideWithValue(() => DateTime(2026, 11, 27, 9)),
          keyValueStoreProvider.overrideWithValue(InMemoryStore()),
          secretStoreProvider.overrideWithValue(InMemoryStore()),
        ],
        child: MaterialApp(
          home: Scaffold(
            body: ValueListenableBuilder(
              valueListenable: account,
              builder: (context, title, _) => HomeHeader(accountTitle: title, compactHeight: false),
            ),
          ),
        ),
      ),
    );
    await tester.pump(const Duration(milliseconds: 100));
    expect(find.byType(YoinMark), findsOneWidget);
    account.value = 'Navidrome';
    await tester.pump(const Duration(milliseconds: 100));
    // Still blooming, not cut to the title.
    expect(find.byType(YoinMark), findsOneWidget);
    expect(HomeIntroLatch.running.value, isTrue);
    await tester.pumpWidget(const SizedBox.shrink());
    await tester.pump(const Duration(seconds: 5));
  });
}
