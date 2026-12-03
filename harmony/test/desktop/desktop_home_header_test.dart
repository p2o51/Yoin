import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/app/providers.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/desktop/desktop_home_header.dart';
import 'package:yoin/theme/tokens.dart';

const _cards = [
  MemoryDeckCard(1, CoverSourceRelative('a')),
  MemoryDeckCard(2, CoverSourceRelative('b')),
  MemoryDeckCard(3, CoverSourceRelative('c')),
];

Widget _deck({bool reduced = false}) => ProviderScope(
  overrides: [activeSourceProvider.overrideWith((ref) async => null)],
  child: MaterialApp(
    home: MediaQuery(
      data: MediaQueryData(disableAnimations: reduced),
      child: const Scaffold(body: Center(child: HomeMemoryDeck(cards: _cards))),
    ),
  ),
);

/// The card on top: the last child of the hand's Stack.
Key? _top(WidgetTester tester) {
  final stack = tester.widget<Stack>(
    find.descendant(of: find.byType(HomeMemoryDeck), matching: find.byType(Stack)).first,
  );
  return stack.children.last.key;
}

void main() {
  testWidgets('should_bringNextCardUp_when_handRestsIdle', (tester) async {
    await tester.pumpWidget(_deck());
    expect(_top(tester), const ValueKey('deck-0'));
    await tester.pump(const Duration(milliseconds: DesktopShellTokens.memoryDeckCycleMs + 50));
    for (var i = 0; i < 90; i++) {
      await tester.pump(const Duration(milliseconds: 16));
    }
    expect(_top(tester), const ValueKey('deck-1'));
    await tester.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('should_keepHandStill_when_reducedMotion', (tester) async {
    await tester.pumpWidget(_deck(reduced: true));
    await tester.pump(const Duration(milliseconds: DesktopShellTokens.memoryDeckCycleMs * 3));
    expect(_top(tester), const ValueKey('deck-0'));
    await tester.pumpWidget(const SizedBox.shrink());
  });
}
