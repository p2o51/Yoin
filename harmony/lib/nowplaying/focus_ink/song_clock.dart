import 'dart:math' as math;

import 'ink_motion.dart';
import 'ink_params.dart';

/// The song's time for the lyrics: the player's reported position, run on smoothly between its
/// ticks, plus what a tapped line and a pause do to it.
class FocusStageClock {
  double _songSec = 0;
  int? _lastReportedMs;
  double _motionSec = double.nan;
  double _seekTarget = double.nan;
  double _seekHoldUntil = double.negativeInfinity;
  bool _jumped = false;
  double _fresh = 0;

  /// The song's time as last stepped.
  double get songSec => _songSec;

  /// The last [step] skipped (a seek from elsewhere): the stack is to be carried there.
  bool get jumped => _jumped;

  /// Another song's lines are up: the next report is taken as it is. (So is one that skips just after: the song may
  /// be known a frame before its playhead is, and the last song's time is no place to glide from.)
  void newSong() {
    _lastReportedMs = null;
    _fresh = _freshSec;
    // (a line tapped in the last song has nothing to wait for any more)
    _seekTarget = double.nan;
    _seekHoldUntil = double.negativeInfinity;
  }

  /// One frame. [nowSec] is a monotonic clock, for the hold after a tapped line. [scrubbing]: the
  /// time under the finger, frame for frame. [lyrics]: the lines playing, which the estimate never
  /// runs ahead of.
  double step({
    required double dt,
    required int reportedMs,
    required bool playing,
    required double nowSec,
    FocusSongClock? lyrics,
    bool scrubbing = false,
  }) {
    _jumped = false;
    _fresh = math.max(_fresh - dt, 0);
    final reported = reportedMs / 1000;
    if (scrubbing) {
      _songSec = reported;
      _lastReportedMs = reportedMs;
      _seekHoldUntil = double.negativeInfinity;
      return _songSec;
    }
    final holding = nowSec < _seekHoldUntil;
    if (reportedMs != _lastReportedMs) {
      // a tapped line jumps the clock at once; the player's stale reports are ignored until it gets there
      if (holding && !_seekTarget.isNaN && (reported - _seekTarget).abs() > _jumpSec) {
        _lastReportedMs = reportedMs;
        if (playing) _songSec += dt;
        return _songSec;
      }
      final first = _lastReportedMs == null || (_fresh > 0 && (reported - _songSec).abs() > _jumpSec);
      _jumped = !first && (reported - _songSec).abs() > _jumpSec;
      _songSec = first || _jumped || !playing ? reported : _songSec + (reported - _songSec) * 0.25;
      _lastReportedMs = reportedMs;
    } else if (playing) {
      final estimate = _songSec + dt;
      _songSec = holding || lyrics == null ? estimate : lyrics.interpolatedTime(reported, estimate);
    }
    return _songSec;
  }

  /// The lines' own time for [raw] song time. Paused, it runs on only until the current line's motion
  /// has settled, then holds; on play the song catches up with it. [carried]: a drag or a seek has the
  /// stack, and the lines go where the song is, back as well as on.
  double motion(FocusSongClock lyrics, double raw, double dt, {required bool playing, required bool carried}) {
    if (carried) return _motionSec = raw;
    if (_motionSec.isNaN || (_motionSec - raw).abs() > 3 || raw > _motionSec) _motionSec = raw;
    if (!playing && lyrics.lineCount > 0) {
      final i = math.max(lyrics.lineAt(_motionSec), 0);
      final next = i + 1 < lyrics.lineCount ? lyrics.startSec(i + 1) : double.maxFinite;
      const hold = 2.4 > FocusInkParams.exitDur + 0.2 ? 2.4 : FocusInkParams.exitDur + 0.2;
      final cap = math.min(next - 0.05, lyrics.startSec(i) + hold);
      if (_motionSec < cap) _motionSec = math.min(cap, _motionSec + dt);
    }
    return _motionSec;
  }

  /// A tapped line: the song's clock is at its start [startSec] at once (a hair on: the player may
  /// land just short of the line).
  void seekTo(double startSec, double nowSec) {
    final target = startSec + 1e-3;
    _songSec = target;
    _motionSec = target;
    _seekTarget = target;
    _seekHoldUntil = nowSec + focusSeekHoldSec;
  }

  static const double _jumpSec = 0.35;
  static const double _freshSec = 0.5;
}

/// How long the player's stale reports are ignored after a tapped line.
const double focusSeekHoldSec = 1.5;
