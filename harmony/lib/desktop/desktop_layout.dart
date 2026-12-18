/// When the desktop shell applies, and its frame's arithmetic (Android ui/desktop/DesktopLayout.kt and
/// DesktopShellMetrics.kt; docs/design.md「桌面外壳」). Pure functions, unit-tested; the widgets only read them.
library;

import 'dart:math' as math;

import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../app/providers.dart';
import '../theme/tokens.dart';

/// Settings › Appearance › Desktop layout. Auto follows the window ([useDesktopShell]); On uses the
/// desktop shell on any window that is big enough, a tablet's full screen included; Off keeps the touch shell.
enum DesktopLayoutMode {
  auto('Auto'),
  on('On'),
  off('Off');

  const DesktopLayoutMode(this.key);

  /// Stored as Android stores it (the enum's name).
  final String key;

  static DesktopLayoutMode fromKey(String? key) =>
      values.firstWhere((m) => m.key == key, orElse: () => DesktopLayoutMode.auto);
}

/// The stored [DesktopLayoutMode], one per install (Android DesktopLayoutPreference). The default shows
/// until the store answers; a choice made meanwhile wins.
class DesktopLayoutPreference extends Notifier<DesktopLayoutMode> {
  /// Android's SharedPreferences key.
  static const key = 'desktop_layout_mode';

  bool _touched = false;

  @override
  DesktopLayoutMode build() {
    _load();
    return DesktopLayoutMode.auto;
  }

  Future<void> _load() async {
    final String? raw;
    try {
      raw = await ref.read(keyValueStoreProvider).read(key);
    } catch (_) {
      return;
    }
    if (!ref.mounted || _touched || raw == null) return;
    state = DesktopLayoutMode.fromKey(raw);
  }

  /// The user's choice: the shell follows at once, and it is stored.
  Future<void> select(DesktopLayoutMode mode) async {
    _touched = true;
    if (state != mode) state = mode;
    try {
      await ref.read(keyValueStoreProvider).write(key, mode.key);
    } catch (_) {
      // Kept for this session.
    }
  }
}

final desktopLayoutModeProvider = NotifierProvider<DesktopLayoutPreference, DesktopLayoutMode>(
  DesktopLayoutPreference.new,
);

/// A desktop-class window: one the system frames as a PC window — a HarmonyOS 2-in-1 / PC window or a
/// free (floating) window, whose title bar the app draws into ([captionActive], `yoin/window`) — or a
/// desktop platform's window ([desktopPlatform], the later Windows build). Input devices never decide it:
/// a mouse or keyboard on a tablet changes hover and shortcuts, not the shell.
bool isDesktopWindow({required bool captionActive, bool desktopPlatform = false}) => captionActive || desktopPlatform;

/// The decision record (2026-12-03): the desktop shell needs a desktop window AND at least 960 × 600;
/// dragging the window smaller falls back to the touch shell. [DesktopLayoutMode.on] skips the
/// desktop-window test, never the size.
bool useDesktopShell({
  required DesktopLayoutMode mode,
  required bool desktopWindow,
  required double width,
  required double height,
}) {
  final bigEnough = width >= DesktopShellTokens.minWidth && height >= DesktopShellTokens.minHeight;
  return switch (mode) {
    DesktopLayoutMode.off => false,
    DesktopLayoutMode.on => bigEnough,
    DesktopLayoutMode.auto => desktopWindow && bigEnough,
  };
}

/// Where the stage starts with a Library [railWidth] wide: the window's gap, the Library and the gutter.
/// [fullScreen] (0…1): the Library filling the content area — its room and its gutter give way to the stage.
double desktopStageStart([double railWidth = DesktopShellTokens.railWidth, double fullScreen = 0]) =>
    DesktopShellTokens.gap + (railWidth + DesktopShellTokens.gap) * (1 - fullScreen.clamp(0.0, 1.0));

/// The Now Playing panel's width in a window of [windowWidth]: 360, narrowing so the stage keeps
/// [DesktopShellTokens.stageMinWidth], never below [DesktopShellTokens.panelMinWidth] (a 960 window: 292).
double desktopPanelWidth(double windowWidth) {
  final room = windowWidth - desktopStageStart() - DesktopShellTokens.gap * 2 - DesktopShellTokens.stageMinWidth;
  return room.clamp(DesktopShellTokens.panelMinWidth, DesktopShellTokens.panelWidth);
}

/// The stage's width in a window of [windowWidth] with the panel [panelFraction] of the way open, a Library
/// [railWidth] wide and [fullScreen] of the way to the full-screen Library.
double desktopStageWidth(
  double windowWidth,
  double panelFraction, {
  double railWidth = DesktopShellTokens.railWidth,
  double fullScreen = 0,
}) {
  final panel = (desktopPanelWidth(windowWidth) + DesktopShellTokens.gap) * panelFraction.clamp(0.0, 1.0);
  return math.max(0, windowWidth - desktopStageStart(railWidth, fullScreen) - DesktopShellTokens.gap - panel);
}

/// The Library panel in a window (YOI-93, the Mac's ShellLayout.compute): its [width], whether it is [open]
/// (names, chips, its search) rather than the rail, and the most it may be dragged to ([maxWidth]).
typedef DesktopLibraryLayout = ({double width, bool open, double maxWidth});

/// The Library panel in a window of [windowWidth]: the rail unless [open] is wanted; open, [wantedWidth] held
/// between [DesktopShellTokens.libraryMinOpen] and [desktopLibraryMaxShare] of the window. The stage keeps
/// [DesktopShellTokens.stageMinWidth] beside it and the Now Playing panel: as the window narrows the open
/// Library narrows first, down to its least, then folds to the rail (the panel narrows after, on its own).
DesktopLibraryLayout desktopLibraryLayout(
  double windowWidth, {
  required bool open,
  required bool panelOpen,
  double wantedWidth = DesktopShellTokens.libraryDefaultWidth,
}) {
  double stage(double library) => desktopStageWidth(windowWidth, panelOpen ? 1 : 0, railWidth: library);
  const rail = DesktopShellTokens.railWidth;
  const least = DesktopShellTokens.libraryMinOpen;
  const stageMin = DesktopShellTokens.stageMinWidth;
  double library = open ? wantedWidth.clamp(least, math.max(least, desktopLibraryMaxShare(windowWidth))) : rail;
  if (library > rail && stage(library) < stageMin) {
    library = math.max(least, library - (stageMin - stage(library)));
    if (stage(library) < stageMin) library = rail;
  }
  // What leaves the stage its least beside the panel, never more than the window's share.
  final room = stage(0) - stageMin;
  final max = math.max(rail, math.min(desktopLibraryMaxShare(windowWidth), room));
  return (width: library, open: library > rail, maxWidth: max);
}

/// The open Library's most in a window [windowWidth] wide.
double desktopLibraryMaxShare(double windowWidth) => windowWidth * DesktopShellTokens.libraryMaxShare;

/// Dragged narrower than this, the Library snaps to its rail: half way between the rail and its least open width.
const double desktopLibrarySnap = (DesktopShellTokens.railWidth + DesktopShellTokens.libraryMinOpen) / 2;

/// The gutter dragged to [raw]: under [desktopLibrarySnap] the rail, else held within the open range up to [max].
double desktopLibraryDragWidth(double raw, double max) => raw < desktopLibrarySnap
    ? DesktopShellTokens.railWidth
    : raw.clamp(DesktopShellTokens.libraryMinOpen, math.max(DesktopShellTokens.libraryMinOpen, max));

/// Home lays out in two columns in a stage [stageWidth] wide (the Mac's homeTwoColumns): beside the rail on a
/// 1280 window, never beside an open Library there — one column is the phone's Home.
bool desktopHomeTwoColumns(double stageWidth) => stageWidth >= DesktopShellTokens.homeTwoColumnMinWidth;

/// Where the title row sits: in a caption strip of [captionHeight], centred on the window buttons' centre
/// line [buttonsCentre] (default the strip's middle) — the row is 2 × that tall, so its keys and the
/// system's buttons share one line — and at least [DesktopShellTokens.stripHeight] − 4 tall, so 40 keys
/// fit (then it overhangs the line, never above the window's top). Without a caption,
/// [DesktopShellTokens.stripTop] below the top. Returns the row's top and height, and the rooms' top.
({double top, double height, double roomsTop}) desktopTitleRow(double captionHeight, {double? buttonsCentre}) {
  if (captionHeight <= 0) {
    const top = DesktopShellTokens.stripTop;
    const height = DesktopShellTokens.stripHeight;
    return (top: top, height: height, roomsTop: top + height + DesktopShellTokens.roomsGap);
  }
  final centre = buttonsCentre != null && buttonsCentre > 0 ? buttonsCentre : captionHeight / 2;
  final height = math.max(centre * 2, DesktopShellTokens.stripHeight - 4);
  final top = math.max(0.0, centre - height / 2);
  return (top: top, height: height, roomsTop: math.max(captionHeight, top + height) + DesktopShellTokens.roomsGap);
}

/// The search field's width in a title row of [rowWidth]: shrinks with the window; null = only the round key.
double? desktopSearchWidth(double rowWidth) {
  final width = math.min(rowWidth * DesktopShellTokens.searchFraction, DesktopShellTokens.searchMaxWidth);
  return width >= DesktopShellTokens.searchMinWidth ? width : null;
}

/// The playback bar's measures ([desktopBarLayout]).
typedef DesktopBarLayout = ({double waveWidth, bool volumeSlider, double titleWidth});

/// The playback bar in a window of [windowWidth] (bar v3e, prototype dkBar3, as the Mac and Android): the
/// wave is 20 % of the window, 200–340; the title and artist take what is left, up to
/// [DesktopShellTokens.barTitleMax], and the volume slider gives way when they would keep less than
/// [DesktopShellTokens.barTitleMin]. [tools]: the round keys on the right (3, or 4 with Devices).
DesktopBarLayout desktopBarLayout(double windowWidth, {required int tools}) {
  final wave = (windowWidth * DesktopShellTokens.barWaveFraction).clamp(
    DesktopShellTokens.barWaveMin,
    DesktopShellTokens.barWaveMax,
  );
  double titleRoom(bool slider) =>
      windowWidth -
      DesktopShellTokens.gap * 2 -
      desktopBarFixedWidth(wave, slider: slider, tools: tools) -
      DesktopShellTokens.barSpacerMin;
  final slider = titleRoom(true) >= DesktopShellTokens.barTitleMin;
  return (
    waveWidth: wave,
    volumeSlider: slider,
    titleWidth: titleRoom(slider).clamp(0.0, DesktopShellTokens.barTitleMax),
  );
}

/// Everything in the bar but the title block and the spacer, with [tools] round keys on the right.
double desktopBarFixedWidth(double wave, {required bool slider, required int tools}) =>
    DesktopShellTokens.barStartPadding +
    wave +
    DesktopShellTokens.barTransportExtra +
    (slider ? DesktopShellTokens.barVolumeWithSlider : DesktopShellTokens.barVolumeKey) +
    DesktopShellTokens.toolSize * tools +
    DesktopShellTokens.barSongFixed +
    DesktopShellTokens.barEndPadding;

/// What the bar takes from the window's bottom (with its gaps).
const double desktopShellBarReserve = DesktopShellTokens.barHeight + DesktopShellTokens.gap * 2;

/// The scrapbook's width beside the album's list in a page [pageWidth] wide: a little over half, kept
/// readable, never leaving the list less than [DesktopShellTokens.albumListMinWidth] (it gives way first,
/// down to [DesktopShellTokens.scrapbookFloor]).
double desktopScrapbookWidth(double pageWidth) => math.max(
  DesktopShellTokens.scrapbookFloor,
  math.min(
    (pageWidth * DesktopShellTokens.scrapbookFraction).clamp(
      DesktopShellTokens.scrapbookMin,
      DesktopShellTokens.scrapbookMax,
    ),
    pageWidth - DesktopShellTokens.albumListMinWidth,
  ),
);

/// True inside the desktop shell: pages read it to take their desktop form (Home's header, the album
/// page) and the detail column steps aside (the stage is the page).
class DesktopShellScope extends InheritedWidget {
  const DesktopShellScope({super.key, required this.active, required super.child});

  final bool active;

  static bool of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<DesktopShellScope>()?.active ?? false;

  /// Without registering a dependency (callbacks, controllers).
  static bool read(BuildContext context) => context.getInheritedWidgetOfExactType<DesktopShellScope>()?.active ?? false;

  @override
  bool updateShouldNotify(DesktopShellScope oldWidget) => oldWidget.active != active;
}
