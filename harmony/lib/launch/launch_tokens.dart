/// The launch splash's measures and timings (YOI-74; Android ui/launch/LaunchSplash.kt and SplashMarkFlight.kt,
/// iOS App/LaunchSplash.swift).
library;

import 'dart:ui';

import '../theme/tokens.dart';

abstract final class LaunchTokens {
  /// The start window's colours (ohos resources base/dark `start_window_background`): the middle of Home's page
  /// gradient (surfaceContainerLow) in Yoin's own seed. Change them together.
  static const Color surfaceLight = Color(0xFFF9F1FF);
  static const Color surfaceDark = Color(0xFF161022);

  static Color surface(Brightness brightness) => brightness == Brightness.dark ? surfaceDark : surfaceLight;

  /// The mark's arms in the launcher's colours, arm order (pink, violet, navy), and their centre lines.
  static const List<Color> brand = [Color(0xFFFF59CD), Color(0xFF9113FF), Color(0xFF192396)];
  static const Color line = Color(0xFFFFFFFF);

  /// The start window's picture (`launch_mark`), as wide as this many vp, holds the mark's 1024 box this wide, its
  /// [pivot] (the centre of the arms' smallest enclosing circle, splash_yoin_mark.xml) in the picture's centre.
  static const double canvas = 200;
  static const double mark = 190;
  static const Offset pivot = Offset(492, 496);

  /// The longest the splash holds, from its first frame (Android HoldLimitMs).
  static const Duration holdLimit = Duration(milliseconds: 2500);

  /// Home has been ready and nothing on it has moved for this long: it is built.
  static const Duration quiet = Duration(milliseconds: 120);

  /// Home is up with nothing on it (its shelves still coming, or none to come): held this much longer for them.
  static const Duration emptyGrace = Duration(milliseconds: 1000);

  /// Home's covers still being read hold the splash no longer than this after Home is ready.
  static const Duration coverGrace = Duration(milliseconds: 600);

  /// The system may fade its start window out over ours: ours moves only after that.
  static const Duration startWindowFade = Duration(milliseconds: 200);

  /// The mark's flight into Home's header (Android FlightMs) on Material's emphasized curve; the surface is gone
  /// after the first [flightFade] of it, the arms change colour between [recolorFrom] and [recolorTo].
  static const Duration flight = Duration(milliseconds: 560);
  static const double flightFade = 0.4;
  static const double recolorFrom = 0.15;
  static const double recolorTo = 0.85;

  /// Frames the flown mark stays over Home's own after landing.
  static const int lingerFrames = 3;

  /// Home's mark, landed on, holds open this long before it spins away (Android LandedHoldMs).
  static const int landedHoldMs = 260;

  /// No mark to land on: the arms spring open by this much (1024 view units, degrees, scale) …
  static const double openDistance = 74;
  static const double openTurn = 14;
  static const double openScale = 0.06;
  static const SpringToken open = SpringToken(0.72, 420);

  /// … each a beat after the last. The mark fades as it opens, and the surface only then: the mark is gone before
  /// what is under it can be read, so it never hangs over it.
  static const Duration openStagger = Duration(milliseconds: 26);
  static const Duration surfaceDelay = Duration(milliseconds: 150);
  static const SpringToken surfaceFade = SpringToken(1, 420);
  static const Duration markDelay = Duration(milliseconds: 40);
  static const SpringToken markFade = SpringToken(1, 700);

  /// Reduced motion: a plain fade.
  static const SpringToken plainFade = SpringToken(1, 1000);
}

/// The side in device pixels of the start window's picture at [devicePixelRatio]. The system draws the picture at
/// its own pixels (no scaling), choosing it by the display's density class, so ours takes the same size: one per
/// ohos resource folder (mdpi … xxxldpi `media/launch_mark.png`), near [LaunchTokens.canvas] vp in each class.
int launchCanvasPx(double devicePixelRatio) {
  final dpi = devicePixelRatio * 160;
  for (final (limit, side) in launchCanvasSizes) {
    if (dpi <= limit + 0.5) return side;
  }
  return launchCanvasSizes.last.$2;
}

/// (the class's highest dpi, the picture's side in px), mdpi first.
const List<(int, int)> launchCanvasSizes = [(160, 200), (240, 300), (320, 400), (480, 560), (640, 680)];

/// The mark's 1024 box in a window of [size], where the start window drew it.
Rect launchMarkBox(Size size, double devicePixelRatio) {
  final side = launchCanvasPx(devicePixelRatio) / devicePixelRatio * LaunchTokens.mark / LaunchTokens.canvas;
  return Rect.fromLTWH(
    size.width / 2 - LaunchTokens.pivot.dx / 1024 * side,
    size.height / 2 - LaunchTokens.pivot.dy / 1024 * side,
    side,
    side,
  );
}
