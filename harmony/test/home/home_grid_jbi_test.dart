import 'dart:math' as math;

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/data/home/home_grid_rules.dart';
import 'package:yoin/data/model/model.dart';
import 'package:yoin/home/home_grid_jbi.dart';
import 'package:yoin/home/home_jbi_template.dart';
import 'package:yoin/home/home_selection.dart';
import 'package:yoin/home/home_ui_state.dart';

/// Port of Android's HomeGridJbiTest (owner 2026-11-27: a half cell on the Fold showed three memory 1×2s
/// stacked and no covers). A half shows mostly covers and one 1×2 at most; a full row keeps the shelf's signal
/// budget; no row has a hole while covers last.
void main() {
  HomeWidgetCard cover(int i) =>
      albumCard(Album(id: MediaId(MediaId.providerSubsonic, 'c$i'), name: 'Cover $i', artist: 'Artist'));

  HomeWidgetCard signal(int i) => HomeWidgetCard(
        stableId: 's$i',
        kind: HomeCardKind.album,
        title: 'Signal $i',
        subtitle: 'Artist',
        target: HomeOpenMemory(i),
        signal: JbiSignal(scoreText: '8.0', comment: 'Note $i'),
      );

  /// The view model's order: every wide card first (the longer shelves' extras too), then covers.
  List<HomeWidgetCard> shelf({int signals = 6, int covers = 40}) => [
        for (var i = 1; i <= signals; i++) signal(i),
        for (var i = 1; i <= covers; i++) cover(i),
      ];

  int signalsOf(List<HomeGridCell> cells, List<HomeWidgetCard> cards) =>
      cells.where((c) => cards[c.index].expanded).length;

  void expectNoHoles(List<HomeGridCell> cells, int columns, int units) {
    final taken = List.generate(units, (_) => List.filled(columns, false));
    for (final cell in cells) {
      for (var c = cell.column; c < cell.column + cell.span; c++) {
        expect(taken[cell.row][c], isFalse, reason: 'overlap at ${cell.row},$c');
        taken[cell.row][c] = true;
      }
    }
    for (var r = 0; r < units; r++) {
      expect(taken[r].every((t) => t), isTrue, reason: 'hole in row $r: ${taken[r]}');
    }
  }

  // Halves: Fold inner (880dp → 398dp halves; the owner's ~410), the 840dp boundary (378dp), Pixel Tablet
  // landscape (1280dp → 598dp halves).
  const halves = [378.0, 398.0, 410.0, 598.0];

  // Full rows of the same windows' content.
  const fullRows = [776.0, 816.0, 1216.0];

  test('should_seatOneSignalAtMostAndMostlyCovers_when_jbiIsAHalfCell', () {
    final cards = shelf();
    for (final width in halves) {
      final columns = homeGridColumns(width);
      expect(columns, greaterThanOrEqualTo(3), reason: '$width: $columns columns');
      for (var units = 1; units <= 4; units++) {
        final cells = homeGridJbiSeat(cards, columns: columns, units: units, half: true);
        final signals = signalsOf(cells, cards);
        final covers = cells.length - signals;
        expect(signals, lessThanOrEqualTo(1), reason: '$width × $units: $signals signals');
        expect(covers, greaterThan(signals * 2), reason: '$width × $units: $covers covers vs $signals signals');
        expectNoHoles(cells, columns, units);
      }
    }
  });

  test('should_beAllCovers_when_aHalfIsOneUnitOfThreeColumns', () {
    final cards = shelf();
    final cells = homeGridJbiSeat(cards, columns: homeGridColumns(398), units: 1, half: true);
    expect(signalsOf(cells, cards), 0);
    expect(cells.length, 3);
  });

  test('should_keepOneSignal_when_theTabletHalfIsOneUnit', () {
    final cards = shelf();
    final columns = homeGridColumns(598);
    expect(columns, 5);
    final cells = homeGridJbiSeat(cards, columns: columns, units: 1, half: true);
    expect(signalsOf(cells, cards), 1);
    // In the right-hand lane: its copy ends the row.
    final signal = cells.singleWhere((c) => cards[c.index].expanded);
    expect(signal.column, columns - 2);
    expectNoHoles(cells, columns, 1);
  });

  test('should_followTheShelfBudget_when_jbiIsAFullRow', () {
    final cards = shelf();
    for (final width in fullRows) {
      final columns = homeGridColumns(width);
      for (var units = 1; units <= 4; units++) {
        final cells = homeGridJbiSeat(cards, columns: columns, units: units, half: false);
        final signals = signalsOf(cells, cards);
        final budget = math.min(jbiSignalLimit(units, columns * units), units);
        expect(signals, lessThanOrEqualTo(budget), reason: '$width × $units: $signals > $budget');
        expect(signals, greaterThanOrEqualTo(1), reason: '$width × $units: no signal');
        // Never two on one row.
        final perRow = <int, int>{};
        for (final c in cells.where((c) => cards[c.index].expanded)) {
          perRow[c.row] = (perRow[c.row] ?? 0) + 1;
        }
        expect(perRow.values.every((n) => n == 1), isTrue);
        expectNoHoles(cells, columns, units);
      }
    }
  });

  test('should_spreadSignalsDownTheRows_when_aFullRowTakesTwo', () {
    final cards = shelf();
    final columns = homeGridColumns(1216);
    final cells = homeGridJbiSeat(cards, columns: columns, units: 4, half: false);
    final signals = cells.where((c) => cards[c.index].expanded).toList();
    expect(signals.length, greaterThanOrEqualTo(2));
    // The first in the right-hand lane on the top row, the next on the left further down.
    final first = signals.firstWhere((c) => c.index == 0);
    final second = signals.firstWhere((c) => c.index == 1);
    expect(first.row, 0);
    expect(first.column, columns - 2);
    expect(second.column, 0);
    expect(second.row, greaterThan(0));
  });

  test('should_seatOnlyCovers_when_thereAreNoSignals', () {
    final cards = shelf(signals: 0, covers: 12);
    final cells = homeGridJbiSeat(cards, columns: 3, units: 3, half: true);
    expect(cells.length, 9);
    expect([for (final c in cells) c.index], [for (var i = 0; i < 9; i++) i]);
  });

  test('should_pointEveryCellIntoTheCards_when_theShelfIsShort', () {
    final cards = shelf(signals: 3, covers: 2);
    final cells = homeGridJbiSeat(cards, columns: 5, units: 3, half: true);
    expect({for (final c in cells) c.index}.length, cells.length);
    expect(cells.every((c) => c.index >= 0 && c.index < cards.length), isTrue);
    expect(signalsOf(cells, cards), lessThanOrEqualTo(1));
  });

  test('should_takeNoSignal_when_theGridHasTwoColumns', () {
    expect(homeGridJbiSignalLimit(columns: 2, units: 4, covers: 40, half: false), 0);
  });
}
