import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';

import 'focus_ink_drive.dart';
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
    this.appCover,
    required this.lyricLeft,
    required this.lyricWidth,
    this.typeColumn = double.nan,
    required this.lyricsTop,
    required this.lyricsBottom,
    this.easeLyricsBottom,
    required this.controls,
    this.controlsRise = 0,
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

  /// Where the app's own Focus has the cover, if elsewhere: the ink starts there when it comes in over that.
  final Rect? appCover;

  /// The lyric column; [typeColumn] is the width its type size goes by, where that is another.
  final double lyricLeft;
  final double lyricWidth;
  final double typeColumn;
  final double lyricsTop;
  final double lyricsBottom;

  /// The column's foot once the controls have stepped away, where the lines go on into their room.
  final double? easeLyricsBottom;

  /// The transport and the artist with the title.
  final Rect controls;
  final Rect title;

  /// How far the transport comes up on the way out of Focus, in the single column: the lines over it go up with it.
  final double controlsRise;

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
    final foot = easeLyricsBottom;
    if (ease <= 0 || (to == null && titleSink == 0 && foot == null)) return this;
    return FocusInkPlan(
      twoColumn: twoColumn,
      restCover: restCover,
      focusCover: to == null ? focusCover : Rect.lerp(focusCover, to, ease)!,
      appCover: appCover,
      lyricLeft: lyricLeft,
      lyricWidth: lyricWidth,
      typeColumn: typeColumn,
      lyricsTop: lyricsTop,
      lyricsBottom: foot == null ? lyricsBottom : lerpDouble(lyricsBottom, foot, ease)!,
      controls: controls,
      controlsRise: controlsRise,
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
      other.controlsRise == controlsRise &&
      other.title == title &&
      other.easeCover == easeCover &&
      other.appCover == appCover &&
      other.easeLyricsBottom == easeLyricsBottom &&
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
  FocusInkHost(this.drive) {
    drive.focus.addListener(_follow);
    for (final a in drive.dismissing) {
      a.addListener(_dismiss);
    }
    _follow();
  }

  final FocusInkDrive drive;

  /// How far the player is pulled down or leaving: the ink fades with it, and the app's own cover flies on.
  final ValueNotifier<double> dismissed = ValueNotifier(0);

  void _dismiss() => dismissed.value = drive.dismissedAfter(dismissed.value);

  FocusInkPlan? _plan;
  FocusInkPlan? get plan => _plan;
  set plan(FocusInkPlan? value) {
    if (value == _plan) return;
    _plan = value;
    // (a layout says so while it is being built)
    scheduleMicrotask(wake);
  }

  /// The plan of a window of another size, for a stage that fills the window: it is drawn for the new size in the very
  /// frame that first shows it.
  FocusInkPlan? Function(Size size)? planFor;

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

  /// The ink is gone, whether or not it came to its end: the app's own player has everything back.
  void rest() {
    stage.value = 0;
    coverOwned.value = 0;
    lyricsOwned.value = 0;
    poolActive.value = false;
    look.value = null;
    linesFailed.value = false;
    statusIcons.value = null;
  }

  void _follow() {
    final app = drive.focus.value.clamp(0.0, 1.0);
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

  /// How much of the app's own lyric list stands in for the ink's lines (a translation, reading on, picking lines).
  final ValueNotifier<double> listShown = ValueNotifier(0);

  /// Where that list stands: the paper comes up under it.
  Rect? listAt;

  /// On the way out the lines settle on the player's own list, which goes on with them. Without one behind Focus they
  /// fade with the title.
  bool lyricsReturn = true;

  /// The ink line under the mouse.
  int? hoverLine;

  /// Where the middle of the line being sung comes to rest. Set by the stage.
  double? Function()? settledLineY;

  /// Everything the way in needs is there: it can start on the ink. Set by the stage.
  bool Function()? ready;

  /// The song moved on to another line.
  VoidCallback? onLine;

  /// The status bar's icons over the ink: made for a light cover or a dark one. Null: the page's own.
  final ValueNotifier<Brightness?> statusIcons = ValueNotifier(null);

  /// The system draws its status bar over the stage. (A desktop window has only its own buttons there.)
  bool statusBar = true;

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
    drive.focus.removeListener(_follow);
    for (final a in drive.dismissing) {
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
      listShown,
      statusIcons,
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
