/// The parts of an opened Inbox picture's page on their way to where
/// [ImagePlan] has them (YOI-226; Android `LivePlan`, `LivePicture`).
library;

import 'dart:math' as math;

import 'package:flutter/widgets.dart';

import 'inbox_image_parts.dart';
import 'inbox_image_plan.dart';

/// Every number of [ImagePlan] that is seen, each on its own spring.
final class LivePlan extends MovingParts {
  LivePlan._(this._space, super.parts);

  factory LivePlan(TickerProvider vsync, ImagePlan plan, ImageSpace space) =>
      LivePlan._(space, [for (final v in _numbers(plan)) Moving(vsync, v)]);

  static List<double> _numbers(ImagePlan p) => [
    p.middle,
    p.pictureTop,
    p.pictureHeight,
    p.dotsY,
    p.columnLeft,
    p.columnWidth,
    p.copiedTop,
    p.copiedHeight,
    p.rowsTop,
    p.rowsHeight,
    p.barTop,
    p.toolsLeft,
    p.toolsTop,
    p.toolsWidth,
    p.toolsHeight,
  ];

  ImageSpace _space;

  double _at(int i) => parts[i].value;
  double get middle => _at(0);
  double get top => _at(1);
  double get height => _at(2);
  double get dotsY => _at(3);
  double get columnLeft => _at(4);
  double get columnWidth => _at(5);
  double get copiedTop => _at(6);
  double get copiedHeight => _at(7);
  double get rowsTop => _at(8);
  double get rowsHeight => math.max(0, _at(9));
  double get barTop => _at(10);
  double get toolsLeft => _at(11);
  double get toolsTop => _at(12);
  double get toolsWidth => _at(13);
  double get toolsHeight => _at(14);

  /// Where the keys and the bar will be this wide.
  double get columnGoal => parts[5].target;
  double get toolsGoal => parts[13].target;

  /// On to [plan]. Another window (turned, folded, resized): everything is there at once. The keyboard is not one.
  void go(ImagePlan plan, ImageSpace space, {required bool reduced}) {
    final moved = !sameWindow(_space, space);
    _space = space;
    final numbers = _numbers(plan);
    for (final (i, to) in numbers.indexed) {
      // Gone, they keep their height: they shrink away as they are.
      if ((i == 7 || i == 14) && to <= 0) continue;
      parts[i].to(to, ImageSprings.place, reduced: reduced || moved);
    }
  }
}

/// Whether [a] and [b] are the same window, the keyboard aside.
bool sameWindow(ImageSpace a, ImageSpace b) =>
    a.width == b.width &&
    a.height == b.height &&
    a.top == b.top &&
    a.left == b.left &&
    a.right == b.right &&
    a.low == b.low &&
    a.hinge == b.hinge;

/// One picture's own part of the page, on its way to its [PictureFrame].
final class LivePicture extends MovingParts {
  LivePicture._(super.parts);

  factory LivePicture(TickerProvider vsync, PictureFrame frame, {required double place, required double shown}) =>
      LivePicture._([
        Moving(vsync, frame.width),
        Moving(vsync, frame.height),
        Moving(vsync, 0),
        Moving(vsync, 1),
        Moving(vsync, 0),
        Moving(vsync, place),
        Moving(vsync, shown),
      ]);

  Moving get width => parts[0];
  Moving get height => parts[1];

  /// How far it is moved up in its window, ≤ 0.
  Moving get pan => parts[2];

  /// How much larger than its window two fingers have made it, and how far it is then moved to the left, ≤ 0.
  Moving get zoom => parts[3];
  Moving get shift => parts[4];

  /// Its place among the pictures, and how much of it is there.
  Moving get place => parts[5];
  Moving get shown => parts[6];

  /// The furthest [pan] and [shift] can go.
  double leastPan(PictureFrame frame) => math.min(0, frame.height - frame.imageHeight * zoom.value);
  double leastShift(PictureFrame frame) => math.min(0, frame.width * (1 - zoom.value));
}
