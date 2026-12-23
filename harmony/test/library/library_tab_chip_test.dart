import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/library/library_tab_chip.dart';
import 'package:yoin/theme/theme.dart';

void main() {
  testWidgets('should_unfoldThePartsFromNothing_when_theyComeWithTheFirstTap', (tester) async {
    // As the Inbox's chip: its kinds are only given while it is on.
    var on = false;
    late StateSetter set;
    await tester.pumpWidget(
      MaterialApp(
        theme: yoinTheme(Brightness.light),
        home: Scaffold(
          body: Center(
            child: StatefulBuilder(
              builder: (context, setState) {
                set = setState;
                return LibraryTabChip(
                  label: 'Inbox',
                  selected: on,
                  onTap: () {},
                  parts: on ? LibraryTabParts(labels: const ['All', 'Songs', 'Images'], selected: 0, onSelect: (_) {}, keys: const []) : null,
                );
              },
            ),
          ),
        ),
      ),
    );
    double width() => tester.getSize(find.byType(LibraryTabChip)).width;
    final folded = width();
    set(() => on = true);
    await tester.pump();
    expect(width(), closeTo(folded, 20), reason: 'the pill starts at the size of the chip');
    await tester.pump(const Duration(milliseconds: 48));
    final between = width();
    await tester.pumpAndSettle();
    final open = width();
    expect(open, greaterThan(folded + 80));
    expect(between, lessThan(open - 5), reason: 'and is still on its way');

    set(() => on = false);
    await tester.pump(const Duration(milliseconds: 48));
    expect(width(), greaterThan(folded), reason: 'it folds away too');
    await tester.pumpAndSettle();
    expect(width(), closeTo(folded, 0.5));
  });
}
