import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';

import '../overlay_controller.dart';
import 'ink_color.dart';
import 'interact.dart';
import 'key_inks.dart';
import 'solo_layout.dart';

/// Where a layout puts its Focus, in the stage's own coordinates: said by whichever layout is on screen (phone
/// column, two columns, short landscape), read by the stage every frame. It is the settled pose, not the moment's.
@immutable
class FocusInkPlan {
  const FocusInkPlan({
    required this.twoColumn,
    required this.restCover,
    required this.focusCover,
    this.easeCover,
    required this.lyricLeft,
    required this.lyricWidth,
    this.typeColumn = double.nan,
    required this.lyricsTop,
    required this.lyricsBottom,
    required this.controls,
    required this.title,
    this.titleSink = 0,
    this.titleInk = 0,
    this.about = true,
    this.solo,
  });

  final bool twoColumn;

  /// The app's cover before Focus, and in it.
  final Rect restCover;
  final Rect focusCover;

  /// The cover once the controls have stepped away, where it grows into their room.
  final Rect? easeCover;

  /// The lyric column; [typeColumn] is the width its type size goes by, where that is another.
  final double lyricLeft;
  final double lyricWidth;
  final double typeColumn;
  final double lyricsTop;
  final double lyricsBottom;

  /// The transport and the artist with the title.
  final Rect controls;
  final Rect title;

  /// How far the title sinks as the controls step away, and how wide its type is set.
  final double titleSink;
  final double titleInk;

  /// There is room for the song's facts above the title.
  final bool about;

  /// Without lyrics: where the cover stands, and the column beside it.
  final FocusSolo? solo;

  /// This, with the controls [ease] of the way gone.
  FocusInkPlan eased(double ease) {
    final to = easeCover;
    if (ease <= 0 || (to == null && titleSink == 0)) return this;
    return FocusInkPlan(
      twoColumn: twoColumn,
      restCover: restCover,
      focusCover: to == null ? focusCover : Rect.lerp(focusCover, to, ease)!,
      lyricLeft: lyricLeft,
      lyricWidth: lyricWidth,
      typeColumn: typeColumn,
      lyricsTop: lyricsTop,
      lyricsBottom: lyricsBottom,
      controls: controls,
      title: title.shift(Offset(0, titleSink * ease)),
      titleInk: titleInk,
      about: about,
      solo: solo,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is FocusInkPlan &&
      other.twoColumn == twoColumn &&
      other.restCover == restCover &&
      other.focusCover == focusCover &&
      other.lyricLeft == lyricLeft &&
      other.lyricWidth == lyricWidth &&
      (other.typeColumn == typeColumn || (other.typeColumn.isNaN && typeColumn.isNaN)) &&
      other.lyricsTop == lyricsTop &&
      other.lyricsBottom == lyricsBottom &&
      other.controls == controls &&
      other.title == title &&
      other.easeCover == easeCover &&
      other.titleSink == titleSink &&
      other.titleInk == titleInk &&
      other.about == about &&
      other.solo?.side == solo?.side &&
      listEquals(other.solo?.cover, solo?.cover) &&
      other.solo?.columnX == solo?.columnX &&
      other.solo?.columnWidth == solo?.columnWidth;

  @override
  int get hashCode => Object.hash(twoColumn, restCover, focusCover, lyricLeft, lyricWidth, controls, title);
}

/// The colours the title, the artist, the times and the keys take in the ink; [shown] of the way from the theme's own.
@immutable
class FocusInkLook {
  const FocusInkLook({required this.shown, required this.title, required this.dim, required this.keys});
  final double shown;
  final Rgb title;
  final Rgb dim;
  final FocusKeyInks keys;
}

/// Whose progress the player's layouts follow.
enum FocusInkRoute {
  /// The app's own: there is no ink (yet), and the old field stands behind the player.
  app,

  /// The stage's: one progress drives the ink, the cover, the layout and the chrome.
  ink,
}

/// The channel between Now Playing and its ink stage: the layouts say where things are, the stage says how far it
/// is and what it paints. Whatever the stage paints, the app's own widget is kept for taps and screen readers, unseen.
class FocusInkHost {
  FocusInkHost(this.controller) {
    controller.focus.animation.addListener(_follow);
    for (final a in _dismissing) {
      a.addListener(_dismiss);
    }
    _follow();
  }

  final NowPlayingOverlayController controller;

  List<Listenable> get _dismissing => [
    controller.dragDy.animation,
    controller.dragDx.animation,
    controller.open.animation,
  ];

  /// How far the player is pulled down or leaving: the ink fades with it, and the app's own cover flies on.
  final ValueNotifier<double> dismissed = ValueNotifier(0);

  void _dismiss() {
    dismissed.value = controller.expanded
        ? math.max(controller.dismissFraction, controller.panelDismissFraction)
        : math.max(dismissed.value, 1 - controller.open.value.clamp(0.0, 1.0));
  }

  FocusInkPlan? _plan;
  FocusInkPlan? get plan => _plan;
  set plan(FocusInkPlan? value) {
    if (value == _plan) return;
    _plan = value;
    // (a layout says so while it is being built)
    scheduleMicrotask(wake);
  }

  /// How far Focus is, for the layouts: 0 the resting player, 1 Focus.
  final ValueNotifier<double> pose = ValueNotifier(0);

  /// The same for the old colour field and the dotted list, which only stand in while there is no ink.
  final ValueNotifier<double> field = ValueNotifier(0);

  /// The chrome round the stage (top bar, rating, pills): out first, back last.
  final ValueNotifier<double> chrome = ValueNotifier(0);

  /// The stage's own progress, for what it lays over the ink.
  final ValueNotifier<double> stage = ValueNotifier(0);

  /// How much of the cover and of the lyrics the stage paints; the app's own are drawn at the rest.
  final ValueNotifier<double> coverOwned = ValueNotifier(0);
  final ValueNotifier<double> lyricsOwned = ValueNotifier(0);
  final ValueNotifier<bool> poolActive = ValueNotifier(false);

  /// No glyphs could be made: the app's own list stands in for the ink's lines.
  final ValueNotifier<bool> linesFailed = ValueNotifier(false);
  final ValueNotifier<FocusInkLook?> look = ValueNotifier(null);

  /// The format tags beside the artist: for a moment after the player opens.
  final ValueNotifier<bool> formatShown = ValueNotifier(true);

  // ---- how much room the app's own type takes over the ink: the paper comes up under it by as much ----

  /// The spine's fact, and the facts above the title (null: none) with how much of them shows.
  final ValueNotifier<double> spineInk = ValueNotifier(0);
  final ValueNotifier<Size?> aboutInk = ValueNotifier(null);
  final ValueNotifier<double> aboutShown = ValueNotifier(0);

  FocusInkRoute _route = FocusInkRoute.app;
  FocusInkRoute get route => _route;
  bool _leaving = false;
  set route(FocusInkRoute value) {
    _leaving = false;
    if (value == _route) return;
    _route = value;
    _follow();
  }

  /// The stage is through: the app's own progress takes over once it is at rest too (they needn't arrive together).
  void leave() {
    if (_route == FocusInkRoute.app) return;
    _leaving = true;
    _follow();
  }

  void _follow() {
    final app = controller.focus.value.clamp(0.0, 1.0);
    if (_leaving && app <= 0.001) {
      _leaving = false;
      _route = FocusInkRoute.app;
    }
    if (_route == FocusInkRoute.app) {
      pose.value = app;
      field.value = app;
      chrome.value = app;
    } else {
      field.value = 0;
    }
  }

  /// The stage wants another frame: something it reads changed. Set by the stage.
  VoidCallback? onWake;
  void wake() => onWake?.call();

  /// [pose], [field] and [chrome] as the player's own animations take them.
  late final Animation<double> poseOf = FocusInkProgress(pose);
  late final Animation<double> fieldOf = FocusInkProgress(field);
  late final Animation<double> chromeOf = FocusInkProgress(chrome);

  /// How far the layout only the ink has (without lyrics, or in the wide column) is on: 0 while the app's own
  /// Focus stands in.
  double get inkPose => math.min(pose.value, stage.value);

  /// How much of the transport shows.
  double Function() controlsShown = () => 1;

  /// A key of the transport took the input focus, or lost it, by the keyboard.
  ValueChanged<bool>? keysFocused;

  // ---- what was tapped, for the stage's next frame (its own coordinates) ----
  Offset? summonRequest;
  Offset? stirRequest;
  Offset? likeRequest;
  FocusLyricTap? seekRequest;

  /// The ink's lyric line at a place, and whether a place is on the ink's cover or in its lyric column. Set by the
  /// stage.
  FocusLyricTap? Function(Offset at)? lineAt;
  bool Function(Offset at)? onCover;
  bool Function(Offset at)? onColumn;

  /// Whether a place is the transport's or the title's own, or ([near]) just beside one.
  bool Function(Offset at, {bool near})? keysAt;

  /// Focus stands open on the ink: taps are the stage's.
  bool get settled => poolActive.value && stage.value >= 0.999;

  void dispose() {
    controller.focus.animation.removeListener(_follow);
    for (final a in _dismissing) {
      a.removeListener(_dismiss);
    }
    onWake = null;
    for (final n in [
      pose,
      field,
      chrome,
      stage,
      coverOwned,
      lyricsOwned,
      poolActive,
      look,
      formatShown,
      linesFailed,
      dismissed,
      spineInk,
      aboutInk,
      aboutShown,
    ]) {
      n.dispose();
    }
  }
}

/// A [ValueListenable] as the [Animation] the player's transitions take.
class FocusInkProgress extends Animation<double> {
  const FocusInkProgress(this.of);
  final ValueListenable<double> of;

  @override
  double get value => of.value;
  @override
  AnimationStatus get status => AnimationStatus.forward;
  @override
  void addListener(VoidCallback listener) => of.addListener(listener);
  @override
  void removeListener(VoidCallback listener) => of.removeListener(listener);
  @override
  void addStatusListener(AnimationStatusListener listener) {}
  @override
  void removeStatusListener(AnimationStatusListener listener) {}
}

class FocusInkScope extends InheritedWidget {
  const FocusInkScope({super.key, required this.host, required super.child});
  final FocusInkHost host;

  static FocusInkHost? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<FocusInkScope>()?.host;

  @override
  bool updateShouldNotify(FocusInkScope oldWidget) => !identical(host, oldWidget.host);
}
