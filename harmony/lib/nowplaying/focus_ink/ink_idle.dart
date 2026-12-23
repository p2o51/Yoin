import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';

import 'stage_geometry.dart';

/// Focus at ease: when its controls step away and come back, and when Focus counts as having lyrics.

/// The controls leave after this long untouched.
const int focusIdleMs = 4000;

/// ... and after this long when they came up with a tap on a lyric line.
const int focusLyricTapIdleMs = 2000;

/// Entering Focus by the cover hides them with the entry motion.
const int focusEnterIdleMs = 1;

/// Whether the controls may step away at all. [keepsLyrics]: this layout shows the lines in Focus.
bool focusIdleEligible({
  required bool immersive,
  required bool playing,
  required bool selecting,
  required bool hasSyncedLyrics,
  required bool keepsLyrics,
}) => immersive && playing && !selecting && (keepsLyrics || !hasSyncedLyrics);

/// The idle count behind the controls' leaving. A touch anywhere calls [onInteraction] (cheap: it may
/// come with every pointer move); [track] starts a fresh count.
///
/// [idle] is where the controls are heading; [hidden] is whether they are gone. Tap routing reads
/// [hidden]: while any part of a key still shows, a tap on it is that key's.
class FocusIdleCount extends ChangeNotifier {
  FocusIdleCount({int Function()? clock}) : _clock = clock ?? testClock ?? _monotonicMs;

  /// A widget test's own time.
  @visibleForTesting
  static int Function()? testClock;

  static final Stopwatch _watch = Stopwatch()..start();
  static int _monotonicMs() => _watch.elapsedMilliseconds;

  final int Function() _clock;

  /// How much of the controls shows; null (nothing attached): they are gone as soon as [idle].
  double Function()? shownAlpha;

  bool _idle = false;
  bool _tracking = false;
  bool _held = false;
  int _idleMs = focusIdleMs;
  int _lastMs = 0;
  double _share = 1;
  int _sharedAtMs = 0;
  Timer? _timer;

  bool get idle => _idle;
  bool get hidden => _idle && (shownAlpha?.call() ?? 0) <= 0;

  /// Counts [idleMs] without a touch while [eligible]; the very first count is [firstIdleMs]. [idleMs]
  /// null: never (a screen reader explores by touch, and nothing would bring the controls back).
  void track({required bool eligible, int? idleMs = focusIdleMs, int? firstIdleMs}) {
    _timer?.cancel();
    _timer = null;
    _tracking = eligible && idleMs != null;
    _setIdle(false);
    if (!eligible || idleMs == null) return;
    _idleMs = idleMs;
    _lastMs = _clock() - (idleMs - (firstIdleMs ?? idleMs).clamp(0, idleMs));
    _share = 1;
    _schedule();
  }

  /// A touch, a scrub, a hover.
  void onInteraction() {
    final now = _clock();
    // (the tap that asked for a shorter count passes here too, as it lifts)
    if (_share < 1 && now - _sharedAtMs > _sameTapMs) _share = 1;
    _lastMs = now;
    _wake();
  }

  /// The controls come up for [share] (0..1) of the usual count: a tap that was for something else.
  void onPassingTap([double share = focusLyricTapIdleMs / focusIdleMs]) {
    _share = share.clamp(0.0, 1.0);
    _sharedAtMs = _lastMs = _clock();
    _setIdle(false);
    if (_tracking) _schedule();
  }

  /// A key holds input focus: keep the controls while it does.
  void holdAwake(bool held) {
    if (held == _held) return;
    _held = held;
    onInteraction();
  }

  void _wake() {
    if (!_idle) return;
    _setIdle(false);
    if (_tracking) _schedule();
  }

  void _schedule() {
    _timer?.cancel();
    final left = (_idleMs * _share).toInt() - (_clock() - _lastMs);
    _timer = Timer(Duration(milliseconds: math.max(left, 0)), _check);
  }

  void _check() {
    if (_held) _lastMs = _clock();
    if (_clock() - _lastMs >= (_idleMs * _share).toInt()) {
      _setIdle(true);
    } else {
      _schedule();
    }
  }

  void _setIdle(bool value) {
    if (_idle == value) return;
    _idle = value;
    notifyListeners();
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  /// Within this long of [onPassingTap], a touch is that same tap lifting.
  static const int _sameTapMs = 100;
}

/// The first count for Focus at ease: [focusEnterIdleMs] when it starts because Focus was just entered,
/// else [focusIdleMs] (a pause and resume inside Focus, lyrics arriving).
class FocusEntryIdle {
  /// [inFocus]: Focus is open already, and was not just entered.
  FocusEntryIdle({bool inFocus = false}) : _in = inFocus;

  int? _enteredAtMs;
  bool _in;

  void focusChanged(bool inFocus, int nowMs) {
    if (inFocus && !_in) _enteredAtMs = nowMs;
    _in = inFocus;
  }

  int firstIdleMs(int nowMs) {
    final at = _enteredAtMs;
    return at != null && nowMs >= at && nowMs - at <= _windowMs ? focusEnterIdleMs : focusIdleMs;
  }

  static const int _windowMs = 1500;
}

/// A down where the controls stood is swallowed (it only brings them back) while they are gone and it
/// lands in the bottom [band] they left. In Focus the cover is exempt ([onCover]): it always takes its
/// own taps.
bool focusWakeTapSwallowed({
  required bool hidden,
  required double downY,
  required double height,
  required double band,
  bool onCover = false,
}) => hidden && !onCover && band > 0 && downY >= height - band && downY <= height;

/// The idle share as the controls take it: they come back with the cover on the way out ([pose], the
/// stage's progress), and a back preview never wakes them.
double focusIdleAmount(double idle, double pose) => math.min(idle, pose).clamp(0.0, 1.0);

/// How much of the keys shows with the transport this far [away]: they come in once the lyrics have
/// begun to make room, and are gone before those take it back.
double focusKeysAlpha(double away) => ((1 - away - _keysAfter) / (1 - _keysAfter)).clamp(0.0, 1.0);

const double _keysAfter = 0.3;

/// Focus with or without lyrics: 1 lays it out around its lyrics, 0 is the layout without them. Lines
/// decide at once. Loading holds the [last] layout for [focusLyricsLoadingHoldMs], then counts as none.
double focusLyricsLaidTarget({
  required bool hasLines,
  required bool loading,
  required bool loadingHeld,
  required double last,
}) {
  if (hasLines) return 1;
  return !loading || loadingHeld ? 0 : last;
}

/// How long a fetch may take before Focus lays out the centred composition instead.
const int focusLyricsLoadingHoldMs = 1200;

/// [focusLyricsLaidTarget] with its clock. The caller springs its own value to [target] on the stage's
/// settle spring, so the layout shifts between the two and never pops.
class FocusLyricsLaid extends ChangeNotifier {
  double? _target;
  String? _songId;
  bool _hasLines = false;
  bool _loading = false;
  Timer? _hold;

  double get target => _target ?? 0;

  void update({required String? songId, required bool hasLines, required bool loading}) {
    if (_target != null && songId == _songId && hasLines == _hasLines && loading == _loading) return;
    _songId = songId;
    _hasLines = hasLines;
    _loading = loading;
    _hold?.cancel();
    _set(held: false);
    if (!hasLines && loading) {
      _hold = Timer(const Duration(milliseconds: focusLyricsLoadingHoldMs), () => _set(held: true));
    }
  }

  void _set({required bool held}) {
    final next = focusLyricsLaidTarget(
      hasLines: _hasLines,
      loading: _loading,
      loadingHeld: held,
      last: _target ?? (_hasLines || _loading ? 1 : 0),
    );
    if (next == _target) return;
    _target = next;
    notifyListeners();
  }

  @override
  void dispose() {
    _hold?.cancel();
    super.dispose();
  }
}

/// How far a column's cover is set down, as a share of the window's height, for [linePresence] 0..1.
double focusPortraitInset(double linePresence) =>
    focusPortraitInsetFraction + (focusTimedPortraitInsetFraction - focusPortraitInsetFraction) * linePresence;

/// The top bar's retreat into Focus at [progress] (0 here, 1 gone): its alpha, how far it lifts, and
/// whether it still takes taps.
({double alpha, double lift, bool takesTaps}) focusRetreat(double progress) {
  final p = progress.clamp(0.0, 1.0);
  final fade = math.min(p * 1.4, 1.0);
  return (alpha: 1 - fade * fade * (3 - 2 * fade), lift: 10 * p, takesTaps: progress <= 0.5);
}
