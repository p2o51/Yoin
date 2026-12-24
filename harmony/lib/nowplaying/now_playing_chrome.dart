/// Now Playing's chrome rules from Android's restructure (PR #377 / #382 / #383, owner 2026-11-27). A port
/// of :shared `com.gpo.yoin.shared.nowplaying.NowPlayingChrome.kt`; it answers exactly as
/// shared/src/commonTest/resources/golden/now-playing-chrome.json says
/// (test/nowplaying/now_playing_chrome_golden_test.dart). Fix a rule on the Kotlin side first, regenerate
/// the vectors there, then follow here.
///
///  - the rating bar's number shows at rest only where the bar is long enough ([ratingLabelFits]);
///  - the time labels sit under the wave in one column, beside it in two ([timeLabelsBeside]);
///  - the Lyrics / About / Note tabs ride the top bar by height alone: only where the resting lyrics fold
///    to one line ([tabsInTopBar]);
///  - the lyrics page's bottom row: Sing · Search · Translate · Back to the current line · Select, keys
///    never under 44, the lowest-priority keys hidden before they would be ([lyricsVisibleKeys],
///    [lyricsKeyFit]);
///  - a window under 480 tall is the two-column player's dense form at every width ([isDenseTwoColumn],
///    [resolveDenseTwoColumn]); its top row drops the tabs to a second line only where one line can't hold
///    them ([denseTopRowOneLine], [denseTopRowLabelWidth]);
///  - a spine fact longer than the spine wraps to two lines where the band holds two ([spineFit]).
library;

import 'dart:math' as math;

import 'package:flutter/foundation.dart';

/// The lyric tools' keys after Sing, in their order on the row (Select at the far right).
enum LyricsTool { search, translate, recenter, select }

/// How a fact sits on the spine.
enum SpineFit {
  /// One line, whole.
  oneLine,

  /// Whole on the band's lines (two or more): the label on the first, the value under it.
  labelOverValue,

  /// Whole on the band's lines (two or more): longer than the spine, wrapping where it must.
  twoLines,

  /// One line that pans: two lines can't hold it, or the band is too thin for two.
  pan,
}

/// How the lyrics row spends its width: each key's width, the gap, and the most the open Sing capsule may take.
@immutable
final class LyricsKeyFit {
  const LyricsKeyFit({required this.keyWidth, required this.gap, required this.capsuleMax});

  final double keyWidth;
  final double gap;
  final double capsuleMax;

  @override
  bool operator ==(Object other) =>
      other is LyricsKeyFit && other.keyWidth == keyWidth && other.gap == gap && other.capsuleMax == capsuleMax;

  @override
  int get hashCode => Object.hash(keyWidth, gap, capsuleMax);

  @override
  String toString() => 'LyricsKeyFit(keyWidth: $keyWidth, gap: $gap, capsuleMax: $capsuleMax)';
}

@immutable
final class DenseTwoColumn {
  const DenseTwoColumn({
    required this.leftWidth,
    required this.restCover,
    required this.focusCover,
    required this.easeCover,
  });

  final double leftWidth;

  /// The cover at rest, the rating column at its right.
  final double restCover;

  /// Focus: the rating column has stepped away.
  final double focusCover;

  /// Focus at ease: the row of keys has folded away under the progress row too.
  final double easeCover;

  @override
  bool operator ==(Object other) =>
      other is DenseTwoColumn &&
      other.leftWidth == leftWidth &&
      other.restCover == restCover &&
      other.focusCover == focusCover &&
      other.easeCover == easeCover;

  @override
  int get hashCode => Object.hash(leftWidth, restCover, focusCover, easeCover);

  @override
  String toString() => 'DenseTwoColumn(left: $leftWidth, rest: $restCover, focus: $focusCover, ease: $easeCover)';
}

abstract final class NowPlayingChrome {
  // ── rating column ────────────────────────────────────────────────────────────────────────────────

  /// The rating column's width in every layout (the enlarged phone too, owner 2026-11-27).
  static const double ratingColumn = 56;

  /// A standing bar shorter than this shows its number only while held (8.4 needs ~31 above its fill).
  static const double ratingLabelMinVertical = 196;

  /// A lying bar shorter than this shows its number only while held.
  static const double ratingLabelMinHorizontal = 120;

  /// Whether a bar [length] long along its fill axis has room for its number at rest.
  static bool ratingLabelFits(double length, {required bool vertical}) =>
      length >= (vertical ? ratingLabelMinVertical : ratingLabelMinHorizontal);

  // ── time labels / tabs / two columns ─────────────────────────────────────────────────────────────

  /// Beside the wave in a two-column form (Wide, phone landscape, tabletop), under it in every single
  /// column (phone, side panel, enlarged phone). No width threshold (the 360 one is gone).
  static bool timeLabelsBeside({required bool twoColumns}) => twoColumns;

  /// Whether the tabs ride the top bar's end: only where the height budget folds the resting lyrics to one line.
  static bool tabsInTopBar({required bool lyricOneLine}) => lyricOneLine;

  /// A window this short (a phone on its side) is the dense two-column player, whatever its width.
  static const double denseMaxHeight = 480;

  static bool isDenseTwoColumn(double windowHeight) => windowHeight < denseMaxHeight;

  // ── lyrics page bottom row ───────────────────────────────────────────────────────────────────────

  static const double lyricsKeyGap = 8;
  static const double lyricsKeyMinGap = 4;

  /// No lyric key narrows below this (touch targets never give way).
  static const double lyricsKeyMinWidth = 44;

  /// The open Sing capsule's natural width beside keys [iconSize] tall.
  static double singCapsuleWidth(double iconSize) => iconSize >= 50 ? 124 : 108;

  /// The keys a row [maxWidth] wide shows: all four while each still gets [lyricsKeyMinWidth] (or the
  /// smaller [iconSize]) with the narrowest gaps and the Sing key at its own size; else Back to the current
  /// line goes first, then Translate. Search and Select always stay. [maxWidth] may be infinite.
  static List<LyricsTool> lyricsVisibleKeys(double maxWidth, double iconSize, {required bool singSupported}) {
    final minKey = _min(lyricsKeyMinWidth, iconSize);
    var shown = List<LyricsTool>.of(LyricsTool.values);
    for (final drop in <LyricsTool?>[null, LyricsTool.recenter, LyricsTool.translate]) {
      if (drop != null) shown = shown.where((k) => k != drop).toList();
      final gaps = (shown.length - 1) + (singSupported ? 1 : 0);
      final needed = minKey * shown.length + lyricsKeyMinGap * gaps + (singSupported ? iconSize : 0);
      if (needed <= maxWidth) return shown;
    }
    return shown;
  }

  /// The gaps give first (to 4), then the keys (to 44), then the open capsule (never less than a key).
  static LyricsKeyFit lyricsKeyFit(
    double maxWidth,
    double iconSize, {
    required int keyCount,
    required bool singSupported,
    required bool singExpanded,
  }) {
    final minKey = _min(lyricsKeyMinWidth, iconSize);
    final desiredCapsule = singCapsuleWidth(iconSize);
    final singSlot = !singSupported ? 0.0 : (singExpanded ? desiredCapsule : iconSize);
    final gapCount = (keyCount - 1 < 0 ? 0 : keyCount - 1) + (singSupported ? 1 : 0);
    final natural = iconSize * keyCount + lyricsKeyGap * gapCount + singSlot;
    if (maxWidth >= natural) return LyricsKeyFit(keyWidth: iconSize, gap: lyricsKeyGap, capsuleMax: desiredCapsule);
    final extraNeeded = natural - maxWidth;
    final gap = gapCount == 0
        ? lyricsKeyGap
        : _clamp(lyricsKeyGap - extraNeeded / (gapCount * 2), lyricsKeyMinGap, lyricsKeyGap);
    final roomForKeys = maxWidth - gap * gapCount - singSlot;
    final keyWidth = keyCount == 0 ? iconSize : _clamp(roomForKeys / keyCount, minKey, iconSize);
    final capsuleMax = _clamp(maxWidth - keyWidth * keyCount - gap * gapCount, iconSize, desiredCapsule);
    return LyricsKeyFit(keyWidth: keyWidth, gap: gap, capsuleMax: capsuleMax);
  }

  // ── dense two columns (phone landscape) ──────────────────────────────────────────────────────────

  /// The standard rating column (56) and its 12 gap at the cover's right.
  static const double dualPaneRatingSide = 68;

  /// The least the dense left column takes: its controls' row of keys (a 320 phone's column less insets).
  static const double denseTransportMin = 272;

  /// The dense left column's widest share of the row, and the least the page keeps beside it.
  static const double denseLeftMaxShare = 0.46;
  static const double denseRightMin = 200;

  /// The gap between the dense columns, and the air between the cover and the title row.
  static const double denseColumnGap = 20;
  static const double denseCoverToControls = 8;

  /// The dense right column's top row: its height, its gaps and the least room the album name takes.
  static const double denseTopRowHeight = 44;
  static const double denseTopRowGap = 8;
  static const double denseLabelMinWidth = 56;

  /// The dense frame inside the system bars, and the gap between its left column's rows.
  static const double denseFramePadding = 16;
  static const double denseFrameVertical = 8;
  static const double denseRowGap = 6;

  /// The dense left column's row of keys (48, never under the 44 line).
  static const double denseControlSize = 48;

  /// Focus left this long without a touch folds the dense controls to the progress row and the title.
  static const int focusIdleMs = 4000;

  /// [rowWidth] × [height] is the frame inside the system bars; [controls] the left column's controls
  /// (title row + progress row + keys), [controlsAtEase] the same without the keys. The left column is what
  /// the cover and its rating column ask for, never less than [denseTransportMin] and, short of that, never
  /// more than [denseLeftMaxShare] of the row or than leaves the page [denseRightMin]. No breakpoint.
  static DenseTwoColumn resolveDenseTwoColumn(
    double rowWidth,
    double height, {
    required double controls,
    required double controlsAtEase,
  }) {
    final coverRoom = _atLeast(height - denseCoverToControls - controls, 0);
    final leftCap = _max(
      _min(rowWidth * denseLeftMaxShare, rowWidth - denseColumnGap - denseRightMin),
      denseTransportMin,
    );
    final left = _clamp(coverRoom + dualPaneRatingSide, denseTransportMin, leftCap);
    final rest = _atLeast(_min(coverRoom, left - dualPaneRatingSide), 0);
    final focus = _atLeast(_min(coverRoom, left), rest);
    final ease = _atLeast(_min(_atLeast(height - denseCoverToControls - controlsAtEase, 0), left), focus);
    return DenseTwoColumn(leftWidth: left, restCover: rest, focusCover: focus, easeCover: ease);
  }

  /// Whether back + tabs + icons fit one top row [width] wide (else the tabs drop to a second line).
  static bool denseTopRowOneLine(double width, {required double back, required double tabs, required double icons}) =>
      back + denseTopRowGap + tabs + denseTopRowGap + icons <= width;

  /// The room the album name gets on the top row; null where it is under [denseLabelMinWidth] (not shown).
  static double? denseTopRowLabelWidth(
    double width, {
    required double back,
    required double tabs,
    required double icons,
  }) {
    final label = denseTopRowOneLine(width, back: back, tabs: tabs, icons: icons)
        ? width - back - tabs - icons - denseTopRowGap * 3
        : width - back - icons - denseTopRowGap * 2;
    return label >= denseLabelMinWidth ? label : null;
  }

  // ── spine ────────────────────────────────────────────────────────────────────────────────────────

  /// The air a two-line spine keeps beyond its two lines.
  static const double spineTwoLineAir = 4;

  /// Whether a spine band [thickness] across holds two lines of [lineHeight] (475 × 751: ~47 holds two).
  static bool spineTwoLineRoom(double thickness, double lineHeight) => spineLines(thickness, lineHeight) >= 2;

  /// How many lines of [lineHeight] a spine band [thickness] across holds (at least one): a wide band
  /// between the cover and the rating column fills with a block of text, never a thin ribbon.
  static int spineLines(double thickness, double lineHeight) =>
      lineHeight <= 0 ? 1 : math.max(1, (thickness - spineTwoLineAir) ~/ lineHeight);

  /// How a fact [oneLineWidth] wide on one line sits on a spine [usable] long whose band does or doesn't
  /// have [twoLineRoom]: whole on one line; else, where the band holds two, the label over the value
  /// ([labelOverValueFits]) or wrapped where it must ([twoLinesFit]); else it pans.
  static SpineFit spineFit(
    double oneLineWidth,
    double usable, {
    required bool twoLineRoom,
    required bool twoLinesFit,
    required bool labelOverValueFits,
  }) {
    if (oneLineWidth <= usable) return SpineFit.oneLine;
    if (twoLineRoom && labelOverValueFits) return SpineFit.labelOverValue;
    if (twoLineRoom && twoLinesFit) return SpineFit.twoLines;
    return SpineFit.pan;
  }

  static double _max(double a, double b) => a >= b ? a : b;
  static double _min(double a, double b) => a <= b ? a : b;
  static double _atLeast(double v, double min) => v < min ? min : v;

  /// Kotlin's coerceIn: [min] wins when the range is empty (it throws there; never asked with min > max).
  static double _clamp(double v, double min, double max) => v < min ? min : (v > max ? max : v);
}
