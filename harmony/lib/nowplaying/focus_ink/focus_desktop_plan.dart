import 'dart:math' as math;

import 'package:flutter/widgets.dart';

import 'focus_ink_host.dart';
import 'solo_layout.dart';
import 'stage_geometry.dart';

/// The desktop window's Focus on the ink: two columns as on a wide tablet, one where the window is near square or
/// upright. The playback bar stands over the foot of the window, so the title keeps above it, and the lines go on into
/// its room while it is away.
abstract final class FocusDesktopMetrics {
  /// From this many times its height a window has two columns.
  static const double twoColumnRatio = 1.25;

  /// The title's and the lyrics' distance to the window's sides.
  static const double side = 40;

  /// Two columns: where the lyrics start (a tablet's share), and the ink's own margin at their end.
  static const double lyricStart = 0.53;
  static const double lyricEnd = 24;

  /// Under the keys at the top, over the bar, and over the window's edge once the bar is away.
  static const double lyricsTopGap = 8;
  static const double lyricsBarGap = 16;
  static const double lyricsFootEased = 40;

  /// Between the title and the bar.
  static const double titleGap = 20;

  /// Without lyrics in the one column: the least room between the cover and the title.
  static const double aloneGap = 40;

  /// The least of the cover that shows over a short window's title.
  static const double coverMin = 120;

  /// Where nothing says where the cover comes from: this share of its place, in the middle of it.
  static const double seedShare = 0.4;

  /// The window's title: from this height on the large one.
  static const double largeTitleFrom = 800;
}

/// Whether a window of [size] sets its lyrics beside the cover.
bool focusDesktopTwoColumn(Size size) => size.width >= size.height * FocusDesktopMetrics.twoColumnRatio;

/// The settled Focus of a desktop window of [size]. [top]: the foot of the window's keys (the leave key, the lyric
/// tools); [barTop]: the playback bar's upper edge; [titleHeight]: the artist's and the title's lines. [from]: where
/// the cover comes from and goes back to (the bar's own), null where there is none. [appCover]: the stand-in's cover,
/// while that is up.
FocusInkPlan focusDesktopPlan({
  required Size size,
  required double top,
  required double barTop,
  required double titleHeight,
  required double titleInk,
  Rect? from,
  Rect? appCover,
}) {
  const m = FocusDesktopMetrics.side;
  final w = size.width;
  final h = size.height;
  final titleBottom = barTop - FocusDesktopMetrics.titleGap;
  final titleTop = titleBottom - titleHeight;
  final lyricsTop = top + FocusDesktopMetrics.lyricsTopGap;
  if (!focusDesktopTwoColumn(size)) {
    final side = math.max(
      FocusDesktopMetrics.coverMin,
      math.min(w - 2 * m, titleTop - FocusDesktopMetrics.aloneGap - top),
    );
    final cover = Rect.fromLTWH((w - side) / 2, top, side, side);
    final column = Rect.fromLTRB(m, titleTop, w - m, titleBottom);
    return FocusInkPlan(
      twoColumn: false,
      restCover: from ?? _seed(cover),
      focusCover: cover,
      appCover: appCover,
      lyricLeft: m,
      lyricWidth: w - 2 * m,
      lyricsTop: titleTop - focusTwoLinesDp,
      lyricsBottom: titleTop,
      // (the bar has the keys: nothing stands between the lyrics and the title)
      controls: Rect.fromLTWH(m, titleTop, w - 2 * m, 0),
      title: column,
      titleInk: titleInk,
    );
  }
  final lyricLeft = w * FocusDesktopMetrics.lyricStart;
  final lyricWidth = math.min(w - lyricLeft - FocusDesktopMetrics.lyricEnd, w - m - lyricLeft);
  final side = math.max(FocusDesktopMetrics.coverMin, math.min(titleTop - focusSoloAboutHeight, lyricLeft - m));
  final solo = focusSoloLayout(
    width: w,
    height: h,
    textLeft: m,
    textRight: m,
    columnMin: focusSoloColumnMin,
    coverLeft: false,
  );
  return FocusInkPlan(
    twoColumn: true,
    restCover: from ?? _seed(Rect.fromLTWH(0, 0, side, side)),
    focusCover: Rect.fromLTWH(0, 0, side, side),
    appCover: appCover,
    lyricLeft: lyricLeft,
    lyricWidth: lyricWidth,
    lyricsTop: lyricsTop,
    lyricsBottom: barTop - FocusDesktopMetrics.lyricsBarGap,
    easeLyricsBottom: h - FocusDesktopMetrics.lyricsFootEased,
    controls: Rect.fromLTWH(m, titleTop, lyricLeft - 2 * m, 0),
    title: Rect.fromLTRB(m, titleTop, lyricLeft - m, titleBottom),
    titleInk: titleInk,
    solo: FocusSolo(solo, solo, 0),
  );
}

Rect _seed(Rect cover) => Rect.fromCenter(
  center: cover.center,
  width: cover.width * FocusDesktopMetrics.seedShare,
  height: cover.height * FocusDesktopMetrics.seedShare,
);
