import 'dart:math' as math;

/// The quality ladder, the frame rates on it, and the governor that steps it down.

/// One rung: the pool's px per dp and render rate, whether the paper is granulated and the blots use
/// both blur levels, and the composite's rate while only the pool moves.
class FocusInkLevel {
  const FocusInkLevel(this.poolPx, this.poolHz, this.quality, this.quietHz);

  final double poolPx;
  final double poolHz;
  final double quality;
  final double quietHz;
}

/// The ladder, best first. A session starts on its tier's rung and steps down (never back up) when
/// frames keep missing their vsync.
const List<FocusInkLevel> focusInkLevels = [
  FocusInkLevel(0.5, 30, 1, 60),
  FocusInkLevel(0.35, 20, 1, 30),
  FocusInkLevel(0.3, 15, 1, 30),
  FocusInkLevel(0.25, 12, 0, 30),
  FocusInkLevel(0.25, 10, 0, 20),
];

/// Where a session starts on [focusInkLevels]: high is debug only, low is power saver / low RAM.
enum FocusInkTier {
  high(0),
  normal(1),
  low(3);

  const FocusInkTier(this.startLevel);

  final int startLevel;
}

/// The pool's texture resolution, capped for very large windows (about 420 k px at 1 px per dp).
double focusPoolPx(double widthDp, double heightDp, double poolPxPerDp) =>
    math.min(poolPxPerDp, math.sqrt(420000 / (widthDp * heightDp)) * poolPxPerDp);

/// The pool renders and is composited proportionally less often while paused: [flowK] is the pool's
/// flow rate now.
double focusInkPace(double flowK) => flowK.clamp(_pausedPaceMin, 1.0);

const double _pausedPaceMin = 0.4;

/// From one pool render to the next.
int focusPoolPeriodNs(FocusInkLevel level, double pace) => 1e9 ~/ (level.poolHz * pace);

/// The least time between two draws of the lines: none while anything glides (the stage, a line, the
/// controls over them), else the rung's own quiet rate. The background keeps its own clock.
int focusDrawGapNs(FocusInkLevel level, double pace, {required bool moving}) =>
    moving ? 0 : 1e9 ~/ (level.quietHz * pace) - 2000000;

/// A frame-loop gap longer than 1.6 vsyncs, the vsync never taken shorter than 60 Hz: an adaptive
/// panel runs at 120 Hz while something moves and drops to 60 Hz while Focus only drifts, and that is
/// no miss. [shortestNs] null: no gap seen yet.
bool focusVsyncMissed(int gapNs, int? shortestNs) =>
    shortestNs != null && gapNs > math.max(shortestNs, focusGovernorVsyncFloorNs) * 16 ~/ 10;

const int focusGovernorVsyncFloorNs = 16666667;

/// Frames that keep missing their vsync step the ladder down: windows of 2 s, more than 8 % missed.
class FocusInkGovernor {
  FocusInkGovernor(FocusInkTier tier) : _level = tier.startLevel;

  int _level;
  int _lastVsync = 0;
  int? _shortest;
  int _windowStart = 0;
  int _frames = 0;
  int _missed = 0;

  int get levelIndex => _level;
  FocusInkLevel get level => focusInkLevels[_level];

  /// The frame at [nowNs]; [active]: the stage draws. True when the ladder stepped down.
  bool step(int nowNs, {required bool active}) {
    if (!active) {
      _lastVsync = 0;
      return false;
    }
    if (_lastVsync != 0) {
      final gap = nowNs - _lastVsync;
      if (gap >= 1 && gap < (_shortest ?? gap + 1)) _shortest = gap;
      _frames++;
      if (focusVsyncMissed(gap, _shortest)) _missed++;
    }
    _lastVsync = nowNs;
    if (_windowStart == 0) _windowStart = nowNs;
    if (nowNs - _windowStart < 2000000000) return false;
    final down = _frames > 30 && _missed * 100 > _frames * 8 && _level < focusInkLevels.length - 1;
    if (down) _level++;
    _windowStart = nowNs;
    _frames = 0;
    _missed = 0;
    return down;
  }

  /// The stage chose not to run for a while: a skipped vsync is not a missed one, measure from here.
  void skippedTo(int nowNs) {
    if (_lastVsync != 0) _lastVsync = nowNs;
  }
}
