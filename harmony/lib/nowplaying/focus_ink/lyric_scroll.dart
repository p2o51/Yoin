import 'dart:math' as math;

import '../../theme/tokens.dart';
import 'ink_motion.dart';

/// The lyric stack while the song's clock does not simply run: a finger on the progress bar, a seek.
/// The stack is carried on the list's own spring toward the line under the finger
/// ([focusLineStates]' `scroll`, in lines), keeping its speed as that line changes, and hands back to
/// the clock once it rests there: the same pose, so nothing moves.
///
/// It only goes where the glyphs are. A long sweep outruns their drawing: the stack then keeps sliding
/// and takes up the new lines a whole number of rows on, instead of leaving the column empty.
class FocusLyricScroll {
  /// The stack's place (lines) while it is carried.
  double get at => _at;
  double get speed => _speed;
  bool get on => _on;

  /// Lines that started before this take no more part in the ink: the stack was carried past them.
  double get calmBefore => _calmBefore;

  double _at = double.nan;
  double _speed = 0;
  bool _on = false;
  double _calmBefore = double.negativeInfinity;
  double _pose = double.nan;

  /// Another song: nothing of the last one's place.
  void reset() {
    _on = false;
    _at = double.nan;
    _speed = 0;
    _pose = double.nan;
    _calmBefore = double.negativeInfinity;
  }

  /// A tapped line plays from its start (the seek's glide moves the lines): the clock's again from
  /// [startSec].
  void release(double startSec) {
    _on = false;
    _speed = 0;
    _calmBefore = startSec;
  }

  /// Take the stack where it stands.
  void hold() {
    if (_on || _pose.isNaN) return;
    _on = true;
    _at = _pose;
    _speed = 0;
  }

  /// One frame: the place to draw the stack at, or NaN while the clock carries it. [scrubbing]: a
  /// finger is on the progress bar; [jumped]: the song's time just skipped. [held]: the lines whose
  /// glyphs are drawn (null: all), with [above] and [below] the lines a current one needs round it.
  double step(
    double dt,
    FocusSongClock clock,
    double nowSec, {
    required bool scrubbing,
    required bool jumped,
    bool reduced = false,
    FocusLineRange? held,
    int above = 0,
    int below = 0,
  }) {
    final n = clock.lineCount;
    if (n == 0) {
      reset();
      return double.nan;
    }
    if (scrubbing || jumped) hold();
    if (!_on) {
      _pose = reduced ? clock.lineAt(nowSec).toDouble() : focusScrollPose(clock, nowSec, calmBefore: _calmBefore);
      return double.nan;
    }
    final target = clock.lineAt(nowSec).toDouble();
    var lo = -1.0;
    var hi = n - 1.0;
    if (held != null && !held.isEmpty) {
      final first = held.first <= 0 ? -1.0 : (held.first + above).toDouble();
      final last = held.last >= n - 1 ? n - 1.0 : (held.last - below).toDouble();
      if (first <= last) {
        lo = first;
        hi = last;
      }
    }
    final aim = target.clamp(lo, hi);
    if (reduced) {
      _at = aim;
      _speed = 0;
    } else {
      _skip(aim, lo, hi);
      _pull(dt, aim);
    }
    if (!scrubbing && aim == target && (_at - target).abs() < _restAt && _speed.abs() < _restSpeed) {
      _on = false;
      _at = target;
      _speed = 0;
      _pose = target;
      _calmBefore = nowSec;
      return double.nan;
    }
    return _at;
  }

  /// Whole rows only: the lines change, their rows' places don't.
  void _skip(double aim, double lo, double hi) {
    final lag = _at - aim;
    if (lag.abs() > _maxLag) _at -= lag.sign * (lag.abs() - _maxLag).ceilToDouble();
    if (_at < lo - 1e-3) _at += (lo - _at).ceilToDouble();
    if (_at > hi + 1e-3) _at -= (_at - hi).ceilToDouble();
    if (_at < lo - 1e-3) _at = lo;
  }

  void _pull(double dt, double aim) {
    var left = dt.clamp(0.0, 0.1);
    // (critically damped: the list never swings past the line)
    final damp = 2 * math.sqrt(_stiffness);
    while (left > 1e-6) {
      final h = math.min(left, 0.002);
      _speed += (_stiffness * (aim - _at) - damp * _speed) * h;
      _at += _speed * h;
      left -= h;
    }
  }

  static final double _stiffness = MotionTokens.standardDefaultSpatial.stiffness.toDouble();

  /// The stack is never further behind the finger than this (lines): past it, it skips whole rows.
  static const double _maxLag = 5;
  static const double _restAt = 0.002;
  static const double _restSpeed = 0.02;
}
