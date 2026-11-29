import 'dart:math' as math;

import 'package:flutter/foundation.dart';

import '../ui/adaptive/yoin_window_info.dart';
import 'now_playing_chrome.dart';

/// How Now Playing lays itself out in the current window
/// (NowPlayingPresentation.kt). ONE chain for every size: Closed → [panel] →
/// Full, where Full is the window's player for its tier — [phone] on
/// Compact, [enlarged] on Medium, [dualPane] on Wide. The panel's corner
/// toggle switches Panel ⇄ Full; back steps Full → Panel → Closed.
enum NowPlayingPresentation {
  /// Handsets and panes < 600 (480 tall or more): the single column, full window.
  phone,

  /// Medium or Wide and tall: the phone page in a phone-width panel sliding
  /// in from the end, the content beside it still usable.
  panel,

  /// Medium, Full: the phone column enlarged and centred.
  enlarged,

  /// Wide (≥ 840) and tall, Full: the two-column player.
  dualPane,

  /// A window under 480 tall at any width (a phone on its side): the two-column player's dense form
  /// (NowPlayingChrome.isDenseTwoColumn; owner 2026-11-27, PR 3 — no Expanded state, no wide / narrow cliff).
  landscape,

  /// Half folded on a horizontal hinge (kickstand): the display (cover, title,
  /// lyrics) above the hinge, the control deck below it.
  tabletop,
}

/// What of the pill grows into the player as it opens.
enum PillMorph { none, cover, coverAndText }

extension NowPlayingPresentationMorph on NowPlayingPresentation {
  // Landscape and the two columns fly the cover only: their titles sit
  // where no pill text can travel to. The hinge layout keeps no shared cover
  // (a posture swap resizes the window mid-flight).
  PillMorph get pillMorph => switch (this) {
    NowPlayingPresentation.phone || NowPlayingPresentation.enlarged => PillMorph.coverAndText,
    NowPlayingPresentation.dualPane || NowPlayingPresentation.landscape => PillMorph.cover,
    NowPlayingPresentation.panel || NowPlayingPresentation.tabletop => PillMorph.none,
  };

  /// Only the side panel leaves the host usable beside it.
  bool get coversHost => this != NowPlayingPresentation.panel;
}

abstract final class NowPlayingPanelTokens {
  /// The content beside the panel keeps at least a phone column.
  static const double minContentWidth = 320;
  static const double minWidth = 360;
  static const double maxWidth = 420;

  /// The panel's shadow (PanelShadowElevation). Its start corners take the
  /// screen's corner (screenCornerRadiusProvider), as on Android.
  static const double shadowElevation = 16;

  /// Drag-to-dismiss toward the end: the phone's distance / velocity.
  static const double dismissDistance = 90;
  static const double dismissVelocity = 300;

  /// The enlarged column: window − 2 × 80, in 360..640; scales from 400.
  static const double enlargedSideMargin = 80;
  static const double enlargedMaxColumn = 640;
  static const double phoneColumn = 400;

  /// The corner toggle (44 dp, OpenInFull / CloseFullscreen).
  static const double toggleSize = 44;
}

typedef _P = NowPlayingPanelTokens;

/// Half the window, clamped to phone widths (fold 690 → 360, tablet 800 → 400).
double nowPlayingPanelWidth(double windowWidth) => (windowWidth * 0.5).clamp(_P.minWidth, _P.maxWidth);

/// A tall Medium or Wide window keeping [minContentWidth] beside the panel
/// (never Tabletop: the hinge layout is the whole window).
bool canOpenNowPlayingPanel(YoinWindowInfo window, {double minContentWidth = _P.minContentWidth}) =>
    !window.isCompactHeight &&
    (window.layoutMode == LayoutMode.medium || window.layoutMode == LayoutMode.wide) &&
    window.width - nowPlayingPanelWidth(window.width) >= math.max(minContentWidth, _P.minContentWidth);

NowPlayingPresentation resolveNowPlayingPresentation(
  YoinWindowInfo window, {
  required bool fullscreen,
  double minContentWidth = _P.minContentWidth,
}) {
  if (window.layoutMode == LayoutMode.tabletop) return NowPlayingPresentation.tabletop;
  if (!window.isTabletop && NowPlayingChrome.isDenseTwoColumn(window.height)) return NowPlayingPresentation.landscape;
  final panel = canOpenNowPlayingPanel(window, minContentWidth: minContentWidth);
  return switch (window.layoutMode) {
    LayoutMode.compact => NowPlayingPresentation.phone,
    LayoutMode.medium => panel && !fullscreen ? NowPlayingPresentation.panel : NowPlayingPresentation.enlarged,
    LayoutMode.wide => panel && !fullscreen ? NowPlayingPresentation.panel : NowPlayingPresentation.dualPane,
    LayoutMode.tabletop => NowPlayingPresentation.tabletop,
  };
}

/// Now Playing's frame in this window: what every party (the overlay, the
/// content beside a panel, the bar) reads from the same inputs.
@immutable
final class NowPlayingFrame {
  const NowPlayingFrame({required this.presentation, required this.panelAvailable, required this.windowWidth});

  /// [minContentWidth] is what the host must keep beside the panel: a phone
  /// column, or two columns and the gutter while the detail column is open
  /// (adaptive-principles §4, Android rememberNowPlayingFrame(minContentWidth)).
  /// Where that cannot fit, the panel does not exist and Full opens directly.
  factory NowPlayingFrame.resolve(
    YoinWindowInfo window, {
    required bool fullscreen,
    double minContentWidth = _P.minContentWidth,
  }) => NowPlayingFrame(
    presentation: resolveNowPlayingPresentation(window, fullscreen: fullscreen, minContentWidth: minContentWidth),
    panelAvailable: canOpenNowPlayingPanel(window, minContentWidth: minContentWidth),
    windowWidth: window.width,
  );

  final NowPlayingPresentation presentation;

  /// A Medium or Wide window where the Panel ⇄ Full pair (and its toggle) exists.
  final bool panelAvailable;
  final double windowWidth;

  double get panelWidth => nowPlayingPanelWidth(windowWidth);

  /// Panel and its Full states share one container sliding in from the end.
  bool get panelFamily =>
      panelAvailable &&
      (presentation == NowPlayingPresentation.panel ||
          presentation == NowPlayingPresentation.enlarged ||
          presentation == NowPlayingPresentation.dualPane);

  @override
  bool operator ==(Object other) =>
      other is NowPlayingFrame &&
      other.presentation == presentation &&
      other.panelAvailable == panelAvailable &&
      other.windowWidth == windowWidth;

  @override
  int get hashCode => Object.hash(presentation, panelAvailable, windowWidth);
}

/// The enlarged phone column (tablet portrait 800 → 640; fold ≈ 530). Its rating column stays 56
/// (owner 2026-11-27: things in the card don't scale with the window).
@immutable
final class NowPlayingEnlargedSpec {
  const NowPlayingEnlargedSpec({required this.columnWidth, required this.ratingColumn, required this.controlSize});

  final double columnWidth;
  final double ratingColumn;
  final double controlSize;

  @override
  bool operator ==(Object other) =>
      other is NowPlayingEnlargedSpec &&
      other.columnWidth == columnWidth &&
      other.ratingColumn == ratingColumn &&
      other.controlSize == controlSize;

  @override
  int get hashCode => Object.hash(columnWidth, ratingColumn, controlSize);
}

double nowPlayingEnlargedColumnWidth(double windowWidth) =>
    (windowWidth - _P.enlargedSideMargin * 2).clamp(_P.minWidth, _P.enlargedMaxColumn);

NowPlayingEnlargedSpec nowPlayingEnlargedSpec(double windowWidth) {
  final column = nowPlayingEnlargedColumnWidth(windowWidth);
  final scale = column / _P.phoneColumn;
  return NowPlayingEnlargedSpec(
    columnWidth: column,
    ratingColumn: NowPlayingChrome.ratingColumn,
    controlSize: scale >= 1.4 ? 60 : 56,
  );
}

/// The size class Now Playing's Full flag reacts to: height first, so a
/// short window counts as Compact whatever its width.
LayoutMode nowPlayingSizeClass(YoinWindowInfo window) =>
    window.isCompactHeight ? LayoutMode.compact : window.layoutMode;

/// Size switches while open (fullscreenAfterLayoutChange): growing out of
/// Compact lands in Full; Medium ⇄ Wide keeps the choice; any other arrival
/// starts as the panel. Outside the panel tiers the flag is inert.
bool fullscreenAfterLayoutChange({
  required LayoutMode? previous,
  required LayoutMode current,
  required bool expanded,
  required bool wasFullscreen,
}) {
  if (current != LayoutMode.medium && current != LayoutMode.wide) return wasFullscreen;
  if (previous == LayoutMode.compact && expanded) return true;
  if (previous == LayoutMode.medium || previous == LayoutMode.wide) return wasFullscreen;
  return false;
}
