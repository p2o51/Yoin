/// The launch splash's hand-off to the app (YOI-74, Android ui/launch/LaunchSplash.kt): the system's start window
/// gives way to the same surface and mark drawn by Flutter ([LaunchSplashOverlay]), which holds until Home has
/// something to show, then flies its mark into the one in Home's header, or leaves by itself.
///
/// Once per cold start: main.dart calls [begin]. Home, the shell and whatever opens over them report here; without
/// [begin] (a widget test, a warm return) nothing holds and Home plays as ever.
library;

import 'package:flutter/foundation.dart';
import 'package:flutter/painting.dart';

enum LaunchPhase {
  /// No launch splash to hand over from.
  idle,

  /// The splash is up, or its mark on its way: Home's header mark waits for it, unseen.
  waiting,

  /// The flown mark sits on Home's: Home's shows from here and its intro carries on.
  landed,

  /// No flight this time: Home's mark plays its own bloom.
  skipped,
}

/// Home's header mark: its 1024 box in window coordinates and the colours it wears.
@immutable
final class LaunchMarkTarget {
  const LaunchMarkTarget({required this.box, required this.arms, required this.line});

  final Rect box;
  final List<Color> arms;
  final Color line;
}

abstract final class LaunchSplash {
  static final ValueNotifier<LaunchPhase> phase = ValueNotifier(LaunchPhase.idle);

  /// The splash stands over the app.
  static bool get covers => phase.value == LaunchPhase.waiting;

  static bool _homeReady = false;
  static bool _homeEmpty = false;
  static bool _covered = false;
  static bool _undecided = false;
  static int _changes = 0;
  static LaunchMarkTarget? Function()? _mark;

  /// Home has something to show: its feed, or its error page.
  static bool get homeReady => _homeReady;

  /// Home is up, but with nothing on it so far.
  static bool get homeEmpty => _homeEmpty && !_homeReady;

  /// Something else opened over Home (the landing, Now Playing from a card, a shared link): no reason to hold.
  static bool get covered => _covered;

  /// Whether the first-run landing opens is still being looked up: there is only a bare page below.
  static bool get undecided => _undecided;

  /// Ticks when what is under the splash changes shape: the hold's quiet spell starts over.
  static int get changes => _changes;

  static void begin() {
    _homeReady = false;
    _homeEmpty = false;
    _covered = false;
    _undecided = false;
    _mark = null;
    phase.value = LaunchPhase.waiting;
  }

  /// [empty]: up, but with nothing on it so far.
  static void onHomeReady({bool empty = false}) {
    if (!covers || _homeReady) return;
    if (empty) {
      _homeEmpty = true;
      return;
    }
    _homeReady = true;
    _changes++;
  }

  static void onCovered() {
    if (covers) _covered = true;
  }

  static void onLandingUndecided() {
    if (covers) _undecided = true;
  }

  /// The landing opens (then [onCovered] too) or the shell shows: its quiet spell starts here.
  static void onLandingDecided() {
    if (!_undecided) return;
    _undecided = false;
    onLayoutChanged();
  }

  static void onLayoutChanged() {
    if (covers) _changes++;
  }

  /// Home's header mark, while it waits; asked each frame, so a layout or palette landing mid-flight is followed.
  static void attachMark(LaunchMarkTarget? Function() mark) => _mark = mark;
  static void detachMark(LaunchMarkTarget? Function() mark) {
    if (_mark == mark) _mark = null;
  }

  static LaunchMarkTarget? get mark => _mark?.call();

  /// Runs [action] once the splash is on its way out; now, with none up.
  static void afterHold(VoidCallback action) {
    if (!covers) return action();
    void once() {
      if (covers) return;
      phase.removeListener(once);
      action();
    }

    phase.addListener(once);
  }

  static void land() {
    if (covers) phase.value = LaunchPhase.landed;
  }

  static void skip() {
    if (covers) phase.value = LaunchPhase.skipped;
  }

  @visibleForTesting
  static void reset() {
    _homeReady = false;
    _homeEmpty = false;
    _covered = false;
    _undecided = false;
    _mark = null;
    phase.value = LaunchPhase.idle;
  }
}
