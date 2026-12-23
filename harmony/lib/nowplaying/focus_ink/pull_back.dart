import 'dart:math' as math;

import 'ink_math.dart';

// Pulling the player down out of Focus moves the finished picture, never the ink's own progress. (Android's back
// gesture previews the same way; HarmonyOS tells an app of no progress.)

/// The share of the close the player shows while the finger is down.
const double focusPullPreviewShare = 0.2;

/// How far the player moves for a pull of [pullPx]: 1:1 at first, easing toward [focusPullPreviewShare] of the close
/// and never past it.
double focusPullTravel(double pullPx, double closeTravelPx) {
  if (pullPx <= 0 || closeTravelPx <= 0) return 0;
  final cap = closeTravelPx * focusPullPreviewShare;
  return cap * (1 - math.exp(-pullPx / cap));
}

/// The speed (closes per second) the departure starts at from the finger's.
double focusPullDepartureSpeed(double velocityPx, double closeTravelPx) =>
    closeTravelPx <= 0 ? 0 : (velocityPx / closeTravelPx).clamp(0.0, 5.0);

/// The departure runs a little past the close, so nothing of the player is left at the foot.
const double focusPullDepartureEnd = 1.08;

/// How far the stage has faded for a pull-down at [progress] (0..1).
double focusDismissFade(double progress) => sstep(0, 1, progress);
