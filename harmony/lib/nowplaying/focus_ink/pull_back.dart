import 'dart:math' as math;

import 'package:flutter/animation.dart';
import 'package:flutter/gestures.dart' show LeastSquaresSolver;

import 'ink_math.dart';

/// Pulling the player down out of Focus, and the back gesture's preview: both move the finished picture,
/// never the ink's own progress.

/// The share of the close a preview shows while the finger is down, and the most it moves.
const double focusPullPreviewShare = 0.2;
const double focusBackPreviewMaxPx = 1200;

/// Where the closing player sits at back [progress] with the close travelling [closeTravelPx].
double focusBackPreviewTravel(double progress, double closeTravelPx) =>
    progress.clamp(0.0, 1.0) * math.min(focusBackPreviewMaxPx, math.max(closeTravelPx, 0) * focusPullPreviewShare);

/// How far the player moves for a pull of [pullPx]: 1:1 at first, easing toward the back preview's full
/// travel and never past it.
double focusPullTravel(double pullPx, double closeTravelPx) {
  if (pullPx <= 0 || closeTravelPx <= 0) return 0;
  final cap = focusBackPreviewTravel(1, closeTravelPx);
  return cap * (1 - math.exp(-pullPx / cap));
}

/// A pull let go closes the player: far enough, or fast enough (physical px, px/s).
bool focusPullCommits(double pullPx, double velocityPx) => pullPx > 240 || velocityPx > 800;

/// The speed (closes per second) the departure starts at from the finger's.
double focusPullDepartureSpeed(double velocityPx, double closeTravelPx) =>
    closeTravelPx <= 0 ? 0 : (velocityPx / closeTravelPx).clamp(0.0, 5.0);

/// The departure runs a little past the close, so nothing of the player is left at the foot.
const double focusPullDepartureEnd = 1.08;

/// How far the stage has faded for a pull-down at [progress] (0..1).
double focusDismissFade(double progress) => sstep(0, 1, progress);

/// The back gesture's own ease (AOSP).
const Cubic focusBackEasing = Cubic(0.1, 0.1, 0, 1);

/// The stage shrinks to this share at a full preview, and keeps this margin (dp) to the display's edge.
const double focusBackScale = 0.9;
const double focusBackMargin = 8;

/// Where the stage stands during a back preview: a card about its own centre.
class FocusBackPose {
  const FocusBackPose({required this.scale, required this.dx, required this.dy, required this.radius});

  static const FocusBackPose rest = FocusBackPose(scale: 1, dx: 0, dy: 0, radius: 0);

  final double scale;
  final double dx;
  final double dy;
  final double radius;
}

/// The pose at eased [progress] in a [width] x [height] stage (dp). A swipe from the left edge
/// ([fromLeft]) carries the card right; it follows the finger's vertical travel [touchDy] a little; its
/// corners grow to [corner].
FocusBackPose focusBackPose(
  double progress, {
  required double width,
  required double height,
  required bool fromLeft,
  double touchDy = 0,
  double corner = 0,
}) {
  if (progress <= 0) return FocusBackPose.rest;
  final scale = 1 - (1 - focusBackScale) * progress;
  final dx = fromLeft ? math.max(0.0, width * (1 - scale) / 2 - focusBackMargin) * progress : 0.0;
  var dy = 0.0;
  if (touchDy != 0 && height > 0) {
    final half = height / 2;
    final ratio = math.min(half, touchDy.abs()) / half;
    final decelerated = 1 - (1 - ratio) * (1 - ratio);
    dy = math.max(0.0, height * (1 - scale) / 2 - focusBackMargin) * decelerated * touchDy.sign;
  }
  return FocusBackPose(scale: scale, dx: dx, dy: dy, radius: corner * math.min(progress, 1));
}

/// Follows one back gesture: the pose snaps to every event (no chase), going on from where the preview is
/// when it was caught on its way home; on release it gives the finger's speed to the spring home.
class FocusBackFollow {
  double _from = 0;
  double _startY = double.nan;
  final List<(int, double)> _samples = [];

  /// The eased pose, 0..1 (more, briefly, while the caller's spring carries it).
  double pose = 0;
  double touchDy = 0;
  bool fromLeft = true;

  /// The gesture begins; [now] is where the preview stands.
  void begin(double now) {
    _from = now.clamp(0.0, 1.0);
    pose = _from;
    touchDy = 0;
    _startY = double.nan;
    _samples.clear();
  }

  /// One back event at [progress] (0..1, linear).
  double update(double progress, {required double touchY, required bool leftEdge, required int nowMs}) {
    if (_startY.isNaN) _startY = touchY;
    fromLeft = leftEdge;
    touchDy = touchY - _startY;
    pose = _from + (1 - _from) * focusBackEasing.transform(progress.clamp(0.0, 1.0));
    _samples.add((nowMs, pose));
    return pose;
  }

  /// The gesture ended, either way: the preview's speed (per second) as the finger let go; 0 once it has
  /// rested, or where no progress came.
  double release(int nowMs) {
    if (_samples.isEmpty || nowMs - _samples.last.$1 > _fingerRestMs) return 0;
    final last = _samples.last.$1;
    // the last 100 ms, as far back as the finger kept moving (Android's own tracker)
    final recent = <(int, double)>[];
    for (final s in _samples.reversed) {
      if (last - s.$1 > 100 || (recent.isNotEmpty && recent.last.$1 - s.$1 > 40)) break;
      recent.add(s);
    }
    if (recent.length < 3) return 0;
    final fit = LeastSquaresSolver(
      [for (final s in recent) (s.$1 - last).toDouble()],
      [for (final s in recent) s.$2],
      List.filled(recent.length, 1.0),
    ).solve(2);
    return focusBackReleaseVelocity(fit == null ? 0 : fit.coefficients[1] * 1000);
  }

  /// No back event for this long: the finger is resting.
  static const int _fingerRestMs = 60;
}

/// The speed a released back gesture hands to the spring that takes the preview home, short of throwing
/// the card far past the preview's own depth.
double focusBackReleaseVelocity(double finger) => finger.isFinite ? finger.clamp(-10.0, 10.0) : 0;
