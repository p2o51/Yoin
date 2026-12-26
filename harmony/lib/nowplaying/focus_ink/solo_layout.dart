import 'dart:math' as math;

import 'ink_math.dart';

/// Two-column Focus without lyrics (window dp): the [cover] `[x, y, w, h]` and the text column
/// beside it.
class FocusSoloLayout {
  const FocusSoloLayout({required this.cover, required this.columnX, required this.columnWidth});

  final List<double> cover;
  final double columnX;
  final double columnWidth;
}

/// The cover as high as the window, flush against its side edge (the right one, or the left one,
/// [coverLeft], where the camera cutout is on the right), and everything set in type in one column on
/// the other side. A window too narrow for both keeps the column's [columnMin] and gives the cover
/// less than its height.
FocusSoloLayout focusSoloLayout({
  required double width,
  required double height,
  required double textLeft,
  required double textRight,
  required double columnMin,
  required bool coverLeft,
}) {
  final inset = coverLeft ? textRight : textLeft;
  final room = width - inset - _soloGap;
  final side = math.max(math.min(height, room - columnMin), 0.0);
  final column = (room - side * (1 + _soloDissolve)).clamp(columnMin, _soloColumnMax);
  return FocusSoloLayout(
    cover: [coverLeft ? 0 : width - side, 0, side, side],
    columnX: coverLeft ? width - inset - column : inset,
    columnWidth: column,
  );
}

const double _soloGap = 24;
const double _soloDissolve = 0.13;
const double _soloColumnMax = 440;

/// The least the column keeps: the keys and the wave with its times beside it.
const double focusSoloColumnMin = 300;
const double focusSoloDenseColumnMin = 272;

/// The cover goes left only where the cutout is on the right side alone.
bool focusSoloCoverLeft(double cutoutLeft, double cutoutRight) => cutoutRight > 0 && cutoutLeft == 0;

/// [FocusSoloLayout] as it stands now, [side] on the way from cover right (0) to cover left (1). The
/// caller springs [side] on the stage's spring when the window turns over.
class FocusSolo {
  FocusSolo(FocusSoloLayout right, FocusSoloLayout left, this.side)
    : cover = lerpRect(right.cover, left.cover, side),
      columnX = (side < 0.5 ? right : left).columnX,
      columnWidth = (side < 0.5 ? right : left).columnWidth;

  final double side;
  final List<double> cover;
  final double columnX;
  final double columnWidth;

  /// How far the title and what stands with it are in the column, [solo] into this layout: they slide
  /// where the column is on their own side; to the other side they come up in place.
  double moved(double solo) => side < 0.5 ? solo : (solo < 0.5 ? 0 : 1);

  /// How much of the column shows on its way in, or as the window turns over.
  double shown(double solo) => (side < 0.5 ? 1 : (2 * solo - 1).abs()) * (1 - (1 - (2 * side - 1).abs()) * solo);
}
