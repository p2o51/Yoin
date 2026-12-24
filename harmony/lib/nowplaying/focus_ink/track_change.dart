import 'dart:math' as math;

import 'package:flutter/physics.dart';

import '../../theme/motion.dart';
import '../../theme/tokens.dart';
import 'ink_math.dart';
import 'ink_motion.dart';
import 'ink_params.dart';

/// Another song while Focus is open: the covers sink and rise, the inks spread, the lyrics change over.

/// A track change: nothing is a timeline, everything chases. The covers sink / rise over
/// [FocusInkParams.trDur]; the words and the inks change hands at [FocusInkParams.swapAt]; the old
/// cover's colours linger in the pool; the pool is stirred by a critically damped spin.
class FocusTrackChange {
  bool _on = false;
  double _m = 0;
  bool _swapped = false;
  double _linger = 0;
  bool _lingerOn = false;
  double _spin = 0;
  double _spinTarget = 0;
  double _spinV = 0;
  bool _queued = false;
  bool _slow = false;

  bool get on => _on;
  double get m => _m;
  bool get swapped => _swapped;

  /// Seconds since the inks changed hands (the old colours' linger clock).
  double get linger => _linger;
  bool get lingerOn => _lingerOn;
  double get spin => _spin;

  /// A change toward a new track was asked for ([dir] +1 next, -1 previous).
  void request(int dir) => _spinTarget += dir.clamp(-1, 1) * FocusInkParams.trSpin;

  /// The new track is ready: start (true), or hurry the running change and follow it (false). Reduced
  /// motion cuts.
  bool begin({required bool reducedMotion, bool slowly = false}) {
    if (_on) {
      _queued = true;
      return false;
    }
    _slow = slowly;
    _on = !reducedMotion;
    _m = 0;
    _swapped = false;
    return true;
  }

  /// Advances [dt] seconds; true on the frame the words and inks change hands.
  bool step(double dt) {
    var swappedNow = false;
    if (_lingerOn) {
      _linger += dt;
      if (_linger >= FocusInkParams.trLinger) _lingerOn = false;
    }
    if (_on) {
      _m += dt / (FocusInkParams.trDur * (_slow ? 2.4 : 1) * (_queued ? 0.35 : 1));
      if (!_swapped && _m >= FocusInkParams.swapAt) {
        _swapped = true;
        swappedNow = true;
        _linger = 0;
        _lingerOn = true;
      }
      if (_m >= 1) {
        _on = false;
        _m = 0;
        _swapped = false;
        _queued = false;
      }
    }
    const k = 12.0;
    _spinV += (k * (_spinTarget - _spin) - 2 * math.sqrt(k) * _spinV) * dt;
    _spin += _spinV * dt;
    return swappedNow;
  }

  /// Cut straight to the end (reduced motion, or leaving Focus).
  void settle() {
    _on = false;
    _m = 0;
    _swapped = false;
    _queued = false;
    _lingerOn = false;
  }

  /// The phase the line pass reads.
  FocusTrackPhase get phase {
    if (!_on) return FocusTrackPhase.none;
    if (!_swapped) return FocusTrackPhase(old: true, m: math.min(1, _m / FocusInkParams.swapAt));
    final rest = (_m - FocusInkParams.swapAt) / (1 - FocusInkParams.swapAt);
    return FocusTrackPhase(incoming: true, m: 1 - rest);
  }

  /// How far the new inks have spread through the pool: most of it in the first second or so, pockets
  /// of the old colours to the end; 2 = done.
  double get paletteSpread {
    if (!_lingerOn) return 2;
    final x = math.min(1.0, _linger / FocusInkParams.trLinger);
    return -0.15 + 1.3 * (x < 0.16 ? x / 0.16 * 0.66 : 0.66 + (x - 0.16) / 0.84 * 0.34);
  }

  /// How far the type has turned with the pool, where a dark paper follows a light one or the other way
  /// round: it stays the old song's until the new inks have come up under it (the lines a little before
  /// the title).
  double get typeTurn => _lingerOn ? sstep(0.45, 0.6, paletteSpread) : 1;
  double get lineTurn => _lingerOn ? sstep(0.3, 0.45, paletteSpread) : 1;

  /// The cover's sinking stir in the pool.
  double get waveAmp => _on ? FocusInkParams.trWave * math.sin(math.pi * _m) : 0;
}

/// A track change carries the lyrics as Now Playing's open lyrics do: the finished song's lines drift up
/// a quarter of the window and dissolve, the next song's rise in from a quarter below; reversed for a
/// step back in the queue. The old lines hold their last playhead.
class FocusLyricSwap {
  FocusTrackLyrics? _old;
  double _oldSec = 0;
  String? _inKey;
  int _dir = 1;
  double _t = double.nan;
  double _inT = double.nan;

  /// The song leaving, and where its playhead stopped.
  FocusTrackLyrics? get old => _old;
  double get oldSec => _oldSec;

  /// The song coming in (its lyrics' key), and the direction (+1 next, -1 back).
  String? get inKey => _inKey;
  int get dir => _dir;

  /// The old lines still show.
  bool get leaving => _old != null && !_t.isNaN && _t < _outSec;

  /// The new song's lines are still rising in (from when their glyphs were ready).
  bool entering(String? key) => key != null && key == _inKey && (_inT.isNaN || _inT < _inSec);

  /// A song change while lines show: [from] leaves (frozen at [fromSec]), the song [toKey] comes in.
  /// [fromReady] false: the leaving song has no glyphs, so there is nothing of it to draw.
  void start({
    required FocusTrackLyrics? from,
    required bool fromReady,
    required double fromSec,
    required String? toKey,
    required int direction,
  }) {
    _old = from != null && from.lineCount > 0 && fromReady ? from : null;
    _oldSec = fromSec;
    _inKey = toKey;
    _dir = direction < 0 ? -1 : 1;
    _t = 0;
    _inT = double.nan;
  }

  void clear() {
    _old = null;
    _inKey = null;
    _t = double.nan;
    _inT = double.nan;
  }

  /// One frame; [inReady]: the new song's glyphs are there. Its lines start rising once the old ones
  /// have mostly dissolved: never two legible songs in the same rows.
  void step(double dt, {required bool inReady}) {
    if (!_t.isNaN) _t += dt;
    if (_inKey != null) {
      if (!_inT.isNaN) {
        _inT += dt;
      } else if (inReady && (_old == null || _t.isNaN || _t >= inStartSec)) {
        _inT = 0;
      }
    }
    if (!_t.isNaN && _t >= _outSec) _old = null;
    if (!_inT.isNaN && _inT >= _inSec && _old == null) {
      _inKey = null;
      _t = double.nan;
      _inT = double.nan;
    }
  }

  /// The leaving lines: how far up (share of [travel] x [dir]) and their alpha.
  double get outLift => _t.isNaN ? 0 : _slide.at(_t);
  double get outAlpha => _t.isNaN ? 1 : 1 - _fadeOut.at(_t);

  /// The coming lines: how far below (share of [travel] x [dir], 1 to 0) and their alpha.
  double get inDrop => _inT.isNaN ? 1 : 1 - _slide.at(_inT);
  double get inAlpha => _inT.isNaN ? 0 : _fadeIn.at(_inT);

  /// The leaving song's lines as they go this frame. [windowDp]: the lyric window's height.
  List<FocusLineState> outLines(List<FocusLineState> lines, double windowDp) =>
      _shift(lines, -windowDp * travel * _dir * outLift, outAlpha, set: 1);

  /// The coming song's lines as they rise this frame.
  List<FocusLineState> inLines(List<FocusLineState> lines, double windowDp) =>
      _shift(lines, windowDp * travel * _dir * inDrop, inAlpha);

  static List<FocusLineState> _shift(List<FocusLineState> lines, double dy, double alpha, {int? set}) => [
    for (final l in lines)
      l.copyWith(y: l.y + dy, yCenter: l.yCenter + dy, entryOp: l.entryOp * alpha, moving: true, set: set),
  ];

  /// The share of the lyric window a song's lines travel.
  static const double travel = 0.25;

  /// The old lines' alpha below which the new ones begin.
  static const double inGate = 0.15;

  static final _Curve _slide = _Curve(MotionTokens.expressiveDefaultSpatial);
  static final _Curve _fadeOut = _Curve(MotionTokens.expressiveSlowEffects);
  static final _Curve _fadeIn = _Curve(MotionTokens.expressiveDefaultEffects);
  static final double _outSec = math.max(_slide.sec, _fadeOut.sec);
  static final double _inSec = math.max(_slide.sec, _fadeIn.sec);
  static double get totalSec => inStartSec + _inSec;

  /// When the old lines have faded to [inGate]: the new ones start rising then.
  static final double inStartSec = () {
    var lo = 0.0;
    var hi = _fadeOut.sec;
    for (var i = 0; i < 40; i++) {
      final mid = (lo + hi) / 2;
      if (1 - _fadeOut.at(mid) > inGate) {
        lo = mid;
      } else {
        hi = mid;
      }
    }
    return hi;
  }();
}

/// A spring from 0 to 1 as a curve of its own length: it ends, exactly on 1, where its swing has shrunk
/// below a hundredth (as Android's finite springs do).
class _Curve {
  _Curve(SpringToken token) : _spring = SpringSimulation(YoinSprings.of(token), 0, 1, 0), sec = _length(token);

  final SpringSimulation _spring;
  final double sec;

  double at(double t) => t >= sec ? 1 : _spring.x(t);

  static double _length(SpringToken token) {
    final w = math.sqrt(token.stiffness);
    final z = token.damping.toDouble();
    // how far the swing reaches at most from t on
    double envelope(double t) => z < 1 ? math.exp(-z * w * t) / math.sqrt(1 - z * z) : (1 + w * t) * math.exp(-w * t);
    var lo = 0.0;
    var hi = 5.0;
    for (var i = 0; i < 50; i++) {
      final mid = (lo + hi) / 2;
      if (envelope(mid) > 0.01) {
        lo = mid;
      } else {
        hi = mid;
      }
    }
    return hi;
  }
}

/// The lines one frame draws during a lyric track change, [max] at most: the coming song's only once
/// they show at all, the leaving song's first, and neither side taking every slot.
List<FocusLineState> focusSwapLines(List<FocusLineState> own, List<FocusLineState> leaving, int max) {
  final shown = own.where((l) => l.shown > 1e-4).toList();
  final gone = leaving.where((l) => l.shown > 1e-4).toList();
  if (gone.isEmpty) return shown.take(max).toList();
  final kept = gone.take(math.max(max ~/ 2, max - shown.length)).toList();
  return [...kept, ...shown.take(max - kept.length)];
}

/// The art of song [key] if the stage has it already, the wanted one ([pending]) or the one still
/// [shown]; null: load it. Skipped away and back before the covers changed hands, the shown one must be
/// wanted again.
A? focusHeldArt<A extends Object>(String key, A? pending, A? shown, String Function(A) keyOf) {
  if (pending != null && keyOf(pending) == key) return pending;
  return shown != null && keyOf(shown) == key ? shown : null;
}

/// A pool's inks: the four area inks (OKLab), their cumulative shares, the accent.
typedef FocusPoolInks = ({List<List<double>> area, List<double> shares, List<double> accent});

/// The inks in the pool while the new ones ([next]) have spread through it by [spread]
/// ([FocusTrackChange.paletteSpread]) from the [old]: a change that starts by then leaves these behind,
/// not the ones that had hardly come up.
FocusPoolInks focusInksInPool(FocusPoolInks old, FocusPoolInks next, double spread) {
  final by = spread.clamp(0.0, 1.0);
  List<double> mix(List<double> a, List<double> b) => [for (var i = 0; i < b.length; i++) a[i] + (b[i] - a[i]) * by];
  return (
    area: [for (var i = 0; i < next.area.length; i++) mix(old.area[i], next.area[i])],
    shares: mix(old.shares, next.shares),
    accent: mix(old.accent, next.accent),
  );
}
