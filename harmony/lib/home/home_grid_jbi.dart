/// Jump Back In on the two-column grid (Android ui/home/HomeGridJbi.kt, owner 2026-11-27, 「三个这个摆成一排，
/// 零作用」): a half cell on a foldable showed nothing but memory 1×2s, one to a row. The view model hands the
/// shelf over wide cards first (every memory and note the longer phone shelves can take), and the grid packed
/// that list row-major with no signal budget: at three cover columns each 1×2 left one column the next 1×2
/// didn't fit, so every unit row was a 1×2 and a hole, and the covers never came. Here the grid seats it by the
/// shelf's own rules: the signal budget of the phone and the templated panes ([jbiSignalLimit],
/// [jbiSparseSignalLimit]), never more than a quarter of the cells and one to a row, a single one in a half;
/// each sits in its row's right-hand lane (its copy ends the row, as the templates prefer), the next on the
/// left, spread down the rows ([jbiSpreadRows]); covers fill every other cell in reading order, so no row has a
/// hole while covers last.
library;

import 'dart:math' as math;

import '../data/home/home_grid_rules.dart';
import 'home_jbi_template.dart';
import 'home_ui_state.dart';

const int _signalSpan = 2;
const int _signalMinColumns = 3;
const int _cellsPerSignal = 4;

/// Signal cards (rating / note 1×2s) Jump Back In takes on a grid of [columns] × [units] with [covers] covers
/// to hand: [jbiSignalLimit] and [jbiSparseSignalLimit], at most a quarter of the cells (a single row of three
/// or four is all covers), one to a row, and one in a [half] cell. None on fewer than three columns: a 1×2
/// there would be the whole row. Pure.
int homeGridJbiSignalLimit({required int columns, required int units, required int covers, required bool half}) {
  if (columns < _signalMinColumns || units < 1) return 0;
  final cells = columns * units;
  final limit = [
    jbiSignalLimit(units, cells),
    jbiSparseSignalLimit(covers, columns),
    (cells - 1) ~/ _cellsPerSignal,
    units,
  ].reduce(math.min);
  return half ? math.min(limit, 1) : limit;
}

/// [cards] (the view model's order: wide cards first, then covers by rank) seated on [columns] × [units] cells:
/// each [HomeGridCell.index] points into [cards]. The signals [homeGridJbiSignalLimit] allows, spread down the
/// rows ([jbiSpreadRows]) and alternating right-hand lane / left; covers row-major around them. The others wait
/// for a larger count. Pure.
List<HomeGridCell> homeGridJbiSeat(List<HomeWidgetCard> cards, {required int columns, required int units, required bool half}) {
  final cols = math.max(columns, 1);
  final rows = math.max(units, 1);
  final covers = [for (var i = 0; i < cards.length; i++) if (!cards[i].expanded) i];
  final signalIndices = [for (var i = 0; i < cards.length; i++) if (cards[i].expanded) i];
  final count = math.min(
    signalIndices.length,
    homeGridJbiSignalLimit(columns: cols, units: rows, covers: covers.length, half: half),
  );
  // A short shelf spreads its signals over the rows it fills, not over empty ones.
  final filled = ((count * _signalSpan + covers.length + cols - 1) ~/ cols).clamp(1, rows);
  final signalRows = jbiSpreadRows(count, filled);
  final taken = List.generate(rows, (_) => List.filled(cols, false));
  final out = <HomeGridCell>[];
  for (var k = 0; k < count; k++) {
    final row = signalRows[k];
    final column = k.isEven ? cols - _signalSpan : 0;
    taken[row][column] = true;
    taken[row][column + 1] = true;
    out.add(HomeGridCell(signalIndices[k], row, column, _signalSpan));
  }
  var next = 0;
  for (var r = 0; r < rows; r++) {
    for (var c = 0; c < cols; c++) {
      if (taken[r][c] || next >= covers.length) continue;
      out.add(HomeGridCell(covers[next++], r, c, 1));
    }
  }
  out.sort((a, b) => a.row != b.row ? a.row.compareTo(b.row) : a.column.compareTo(b.column));
  return out;
}
