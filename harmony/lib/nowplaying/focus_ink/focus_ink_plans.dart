import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../../theme/tokens.dart';
import '../focus_budget.dart';
import '../now_playing_chrome.dart';
import '../now_playing_presentation.dart';
import '../stage_budget.dart';
import '../transport.dart' show denseTransportHeight;
import 'focus_ink_host.dart';
import 'ink_text.dart';
import 'solo_layout.dart';
import 'stage_geometry.dart';

/// Each layout's settled Focus as the stage takes it ([FocusInkPlan]), worked out from the budget the layout itself
/// is laid out by.

/// A window this wide and nearly square spreads its lyrics over the whole width (Android InkNearSquare).
const double _nearSquare = 1.3;

/// How much wider than the narrowed column a near-square window sets its title, each side.
double focusColumnSpread({required Size size, required StageFocusPose? focus, NowPlayingEnlargedSpec? enlarged}) =>
    focus != null &&
        size.width >= focusSpineMinWindow &&
        size.height < size.width * _nearSquare &&
        focus.stageWidth <
            (enlarged == null
                ? size.width
                : math.min(size.width, enlarged.columnWidth + 2 * NowPlayingTokens.columnPadding))
    ? math.max(0, (size.width - focus.stageWidth) / 2)
    : 0;

/// The single column (phone, side panel, enlarged): [size] is the column's own box, inside [insets].
FocusInkPlan focusColumnPlan({
  required Size size,
  required EdgeInsets insets,
  required StageColumnBudget rest,
  required StageFocusPose focus,
  required double spread,
  required double titleInk,
}) {
  final w = insets.horizontal + size.width;
  final h = insets.vertical + size.height;
  Rect at(double x, double y, double width, double height) =>
      Rect.fromLTWH(insets.left + x, insets.top + y, width, height);
  const pad = NowPlayingTokens.columnPadding;
  final lyricsTop = focus.top + focus.cover + focus.coverGap;
  final controlsTop = lyricsTop + focus.lyrics;
  final columnLeft = (size.width - focus.stageWidth) / 2;
  final phone = h > w && w < focusSpineMinWindow;
  final inkPad = phone ? pad - 6 : pad;
  final lyricLeft = columnLeft - spread + inkPad;
  return FocusInkPlan(
    twoColumn: false,
    restCover: at((size.width - rest.stageWidth) / 2 + pad, rest.topBar, rest.cover, rest.cover),
    focusCover: at((size.width - focus.cover) / 2, focus.top, focus.cover, focus.cover),
    lyricLeft: insets.left + lyricLeft,
    lyricWidth: focus.stageWidth + 2 * spread - 2 * inkPad,
    typeColumn: spread > 0 ? focus.stageWidth - 2 * pad : double.nan,
    lyricsTop: insets.top + lyricsTop,
    lyricsBottom: insets.top + controlsTop,
    controls: at(columnLeft + pad, controlsTop, focus.stageWidth - 2 * pad, focus.controls),
    controlsRise: controlsTop - (rest.topBar + rest.cover + rest.coverGap + rest.tabs + rest.tabGap + rest.lyrics),
    title: at(
      columnLeft - spread + pad,
      controlsTop + focus.controls,
      focus.stageWidth + 2 * spread - 2 * pad,
      focus.hero,
    ),
    titleInk: titleInk,
  );
}

FocusSolo _solo({
  required Size window,
  required double textLeft,
  required double textRight,
  required double columnMin,
}) {
  // Always the cover on the right, the type where it already stands (Android turns it over for a cutout on the
  // right side; here only the picture runs under one).
  final layout = focusSoloLayout(
    width: window.width,
    height: window.height,
    textLeft: textLeft,
    textRight: textRight,
    columnMin: columnMin,
    coverLeft: false,
  );
  return FocusSolo(layout, layout, 0);
}

/// Two columns in a wide window.
FocusInkPlan focusDualPlan({
  required Size window,
  required EdgeInsets insets,
  required DualPaneBudget budget,
  required StageMetrics metrics,
  required double titleInk,
}) {
  final cover = budget.focusCover ?? budget.cover;
  final left = insets.left + DualPaneTokens.framePadding;
  final top = insets.top + budget.frameTop + DualPaneTokens.topBarHeight + budget.barGap;
  final foot = window.height - budget.frameBottom;
  final transportTop = top + cover + DualPaneTokens.coverToTransportMin;
  final lyricLeft = left + budget.focusSlot + DualPaneTokens.columnGap + NowPlayingTokens.columnPadding;
  final available =
      window.width - insets.right - DualPaneTokens.framePadding - NowPlayingTokens.columnPadding - lyricLeft;
  return FocusInkPlan(
    twoColumn: true,
    restCover: Rect.fromLTWH(left, top, budget.cover, budget.cover),
    focusCover: Rect.fromLTWH(left, top, cover, cover),
    lyricLeft: lyricLeft,
    lyricWidth: focusWideLyricWidth(window.width, window.height, available),
    lyricsTop: top + NowPlayingTokens.tabRowNominal + DualPaneTokens.rightGap,
    lyricsBottom: foot - insets.bottom - DualPaneTokens.rightGap,
    controls: Rect.fromLTWH(left, transportTop, budget.focusSlot, dualPaneTransportHeight(metrics)),
    title: Rect.fromLTRB(left, foot - budget.title, left + budget.focusSlot, foot),
    titleInk: titleInk,
    solo: _solo(
      window: window,
      textLeft: left,
      textRight: insets.right + DualPaneTokens.framePadding,
      columnMin: focusSoloColumnMin,
    ),
  );
}

/// The short window's two columns. [titleRow]: its one title line; [gap]: from it to the transport.
FocusInkPlan focusDensePlan({
  required Size window,
  required EdgeInsets insets,
  required DenseTwoColumn columns,
  required double titleRow,
  required double gap,
  required double pageInset,
  required double Function(double lyricWidth) titleInk,
}) {
  final left = insets.left + NowPlayingChrome.denseFramePadding;
  final top = insets.top + NowPlayingChrome.denseFrameVertical;
  final foot = window.height - insets.bottom - NowPlayingChrome.denseFrameVertical;
  final transport = denseTransportHeight(NowPlayingChrome.denseControlSize);
  final lyricLeft = left + columns.leftWidth + NowPlayingChrome.denseColumnGap + pageInset;
  final lyricWidth = window.width - insets.right - NowPlayingChrome.denseFramePadding - pageInset - lyricLeft;
  Rect cover(double side) => Rect.fromLTWH(left, top, side, side);
  return FocusInkPlan(
    twoColumn: true,
    restCover: cover(columns.restCover),
    focusCover: cover(columns.focusCover),
    easeCover: cover(columns.easeCover),
    lyricLeft: lyricLeft,
    lyricWidth: lyricWidth,
    lyricsTop: top + NowPlayingChrome.denseTopRowHeight + NowPlayingChrome.denseRowGap,
    lyricsBottom: foot - NowPlayingChrome.denseRowGap,
    controls: Rect.fromLTWH(left, foot - transport, columns.leftWidth, transport),
    title: Rect.fromLTWH(left, foot - transport - gap - titleRow, columns.leftWidth, titleRow),
    titleSink: transport + gap,
    titleInk: titleInk(lyricWidth),
    solo: _solo(
      window: window,
      textLeft: left,
      textRight: insets.right + NowPlayingChrome.denseFramePadding,
      columnMin: focusSoloDenseColumnMin,
    ),
  );
}

/// How wide the [title] and the [artist] are set, each on one line, the title at [titleScale] of its size.
double measureFocusTitleInk(
  BuildContext context, {
  required String title,
  required TextStyle titleStyle,
  required String artist,
  required TextStyle artistStyle,
  bool beside = false,
  double gap = 0,
  double titleScale = 1,
}) {
  final scaler = MediaQuery.textScalerOf(context);
  double width(String text, TextStyle style) {
    final painter = TextPainter(
      text: TextSpan(text: text, style: style),
      textDirection: Directionality.of(context),
      textScaler: scaler,
      maxLines: 1,
    )..layout();
    final w = painter.width;
    painter.dispose();
    return w;
  }

  return focusTitleInk(width(title, titleStyle) * titleScale, width(artist, artistStyle), beside: beside, gap: gap);
}
