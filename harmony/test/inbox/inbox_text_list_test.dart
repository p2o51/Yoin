// A text split into songs and put right by hand (docs/copied-text.md): the rules, one line turned round, left out,
// joined with the next or cut at a word; the page pasted text has, and what it keeps.
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/inbox/image/copied_things.dart';
import 'package:yoin/data/inbox/text_song_list.dart';
import 'package:yoin/inbox/inbox_text_lines.dart';
import 'package:yoin/theme/theme.dart';
import 'package:yoin/ui/component/cookie_tick.dart';

void main() {
  late CopiedText text;

  Future<void> pump(WidgetTester tester, String raw, {Size size = const Size(412, 915), double scale = 1}) async {
    text = CopiedText.of(raw, TextSongListParser.parse(raw), TextSongRule.auto);
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        theme: yoinTheme(Brightness.light).copyWith(splashFactory: NoSplash.splashFactory),
        home: MediaQuery(
          data: MediaQueryData(size: size, textScaler: TextScaler.linear(scale)),
          child: Scaffold(
            body: StatefulBuilder(
              builder: (context, set) => CustomScrollView(
                slivers: [InboxTextLines(text: text, onChange: (t) => set(() => text = t))],
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  const list = '1. Glass Harbour - Half Lantern\n2. Slow Ferry - Marlow Pines\nCedar Smoke';

  testWidgets('should_readTheLinesAnotherWay_when_anotherRuleIsChosen', (tester) async {
    await pump(tester, list);
    expect(find.text('3 of 3 songs'), findsOneWidget);
    expect(find.text('Half Lantern'), findsOneWidget);
    await tester.ensureVisible(find.text('Artist first'));
    await tester.tap(find.text('Artist first'));
    await tester.pumpAndSettle();
    expect([for (final l in text.lines) l.title], ['Half Lantern', 'Marlow Pines', 'Cedar Smoke']);
    await tester.ensureVisible(find.text('Title only'));
    await tester.tap(find.text('Title only'));
    await tester.pumpAndSettle();
    expect(text.lines.first.title, 'Glass Harbour - Half Lantern');
    expect(find.text('Swap all titles and artists'), findsNothing, reason: 'nobody named to swap with');
  });

  testWidgets('should_leaveALineOut_andSwapAll', (tester) async {
    await pump(tester, list);
    await tester.tap(find.byType(CookieTick).at(1));
    await tester.pumpAndSettle();
    expect(find.text('2 of 3 songs'), findsOneWidget);
    await tester.tap(find.text('Swap all titles and artists'));
    await tester.pumpAndSettle();
    expect(text.lines.first.title, 'Half Lantern');
    expect(text.lines[1].isSong, isFalse, reason: 'left out it stays');
  });

  testWidgets('should_joinALineWithTheNext_andCutItAtAWord', (tester) async {
    await pump(tester, 'Slow Ferry\nMarlow Pines');
    await tester.tap(find.text('Slow Ferry').first);
    await tester.pumpAndSettle();
    await tester.tap(find.text('Merge with next line'));
    await tester.pumpAndSettle();
    expect(text.lines, hasLength(1));
    expect(text.lines.single.text, 'Slow Ferry\nMarlow Pines');
    // Its tools are still out: cut again, at a word.
    await tester.tap(find.bySemanticsLabel('Split line before Marlow'));
    await tester.pumpAndSettle();
    expect([for (final l in text.lines) l.text], ['Slow Ferry', 'Marlow Pines']);
  });

  testWidgets('should_fit_when_typeIsLarge', (tester) async {
    await pump(tester, list, size: const Size(320, 568), scale: 2);
    await tester.tap(find.text('Glass Harbour').first);
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });
}
