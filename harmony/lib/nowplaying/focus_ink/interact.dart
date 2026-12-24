import 'dart:math' as math;
import 'dart:ui' show Rect;

import 'ink_math.dart';
import 'ink_motion.dart';
import 'ink_params.dart';
import 'ink_text.dart';
import 'stage_geometry.dart';

/// Touch in Focus: what a tap means, and what it does to the pool and the lines.

/// The interaction layer's knobs.
abstract final class FocusInteractParams {
  /// A lyric tap: how far the ink goes with the lyrics, the eddy's size (x 118 dp).
  static const double seekStir = 1;
  static const double seekBand = 1;

  /// How long stirred ink takes to go back into the pool.
  static const double relax = 1.6;

  /// Play / pause, a ripple: its swing, speed, wavelength, decay and density.
  static const double ripAmp = 7;
  static const double ripSpeed = 240;
  static const double ripLen = 46;
  static const double ripDamp = 1;
  static const double ripInk = 0.55;

  /// Next / previous, a sweep: how far its front carries the ink, and its speed (x the ripple's).
  static const double sweep = 48;
  static const double sweepSpeed = 2.2;

  /// A tap that brings the controls: how far the ink parts from the finger.
  static const double summon = 24;

  /// The pool's flow rate while paused, and how long it takes to slow down or come back.
  static const double pauseFlow = 0.25;
  static const double pauseEase = 1.2;

  /// The seek's glide.
  static const double seekPerLine = 0.07;
  static const double seekMaxSec = 1.45;

  /// Reduced motion: a seek is a cut, the lyrics fading in over this.
  static const double reducedFade = 0.35;

  /// At most this many impulses at once (the pool's uniform arrays).
  static const int maxImpulses = 6;
}

/// The transport keys a ring starts from.
enum FocusRipple { play, pause, next, previous }

enum _Kind { seek, ripple, push }

class _Impulse {
  _Impulse.seek({
    required this.x,
    required this.y,
    required this.seed,
    required this.life,
    required this.a,
    required this.b,
    required this.dist,
    required this.th,
    required this.period,
    required this.pushAt,
  }) : kind = _Kind.seek;

  _Impulse.ripple({
    required this.x,
    required this.y,
    required this.seed,
    required this.life,
    required this.c,
    required this.swing,
    required this.damp,
    required this.net,
    required this.carryX,
  }) : kind = _Kind.ripple;

  _Impulse.push({
    required this.x,
    required this.y,
    required this.seed,
    required this.life,
    required this.sg,
    required this.total,
    required this.period,
  }) : kind = _Kind.push;

  final _Kind kind;
  final double x;
  final double y;
  final double seed;
  final double life;
  double t = 0;

  // seek
  double a = 0;
  double b = 0;
  double dist = 0;
  double th = 0;
  double period = 1;
  double pushAt = 0;

  // ripple
  double c = 0;
  double swing = 0;
  double damp = 1;
  double net = 0;
  double carryX = 0;

  // push
  double sg = 0;
  double total = 0;
}

/// A tap on lyric line [line] at ([xDp], [yDp]) in the stage: the song goes to [startSec].
class FocusLyricTap {
  const FocusLyricTap({
    required this.line,
    required this.startSec,
    required this.xDp,
    required this.yDp,
    required this.onText,
  });

  final int line;
  final double startSec;
  final double xDp;
  final double yDp;

  /// On the words themselves, not only in the line's row.
  final bool onText;

  int get startMs => (startSec * 1000).round();
}

/// Below this a line is as good as gone, and a tap there isn't meant for it.
const double _tapSeen = 0.35;

/// A tap this far above the first line in sight or under the last one still means that line.
const double _tapReach = 24;

/// The lyric column's own margin on both sides.
const double focusLyricMargin = 12;

/// The lyric line a tap at ([x], [y]) (stage dp) means, from the lines as they are drawn this frame: the
/// whole width of the column, every row, and the gaps between lines. Null where no line shows.
FocusLyricTap? focusLyricTap(
  List<FocusLineState> lines,
  List<FocusLineMetric> metrics,
  FocusLyricFrame frame,
  double x,
  double y,
  FocusSongClock clock,
) {
  if (x < frame.lyricX - focusLyricMargin || x > frame.lyricX + frame.lyricWidth + focusLyricMargin) return null;
  double bottom(FocusLineState l) => l.y + metrics[l.index].heightDp * l.scale;
  double gap(FocusLineState l) => math.max(math.max(l.y - y, y - bottom(l)), 0);
  double shown(FocusLineState l) => l.shown * (1 - l.soak) * focusLyricCut(y.clamp(l.y, bottom(l)), frame);
  FocusLineState? nearest;
  var overGone = false;
  for (final l in lines) {
    if (l.set != 0 || l.index < 0 || l.index >= metrics.length) continue;
    if (shown(l) < _tapSeen) {
      overGone |= gap(l) == 0;
    } else if (nearest == null || gap(l) < gap(nearest)) {
      nearest = l;
    }
  }
  if (nearest == null || gap(nearest) > (overGone ? 0 : _tapReach)) return null;
  return FocusLyricTap(
    line: nearest.index,
    startSec: clock.startSec(nearest.index),
    xDp: x,
    yDp: y,
    onText:
        gap(nearest) == 0 && x >= frame.lyricX && x <= frame.lyricX + metrics[nearest.index].widthDp * nearest.scale,
  );
}

/// The controls' tap priority in Focus: while they show (or fade), their rect and a [margin] round it.
bool focusTapOnControls(
  double x,
  double y,
  Rect? controls, {
  required double shown,
  double margin = focusControlsTapMargin,
}) {
  if (controls == null || shown <= 0.01) return false;
  return x >= controls.left - margin &&
      x <= controls.right + margin &&
      y >= controls.top - margin &&
      y <= controls.bottom + margin;
}

/// Round the transport, while it shows, a tap is the controls'.
const double focusControlsTapMargin = 16;

/// What a finished tap in Focus does.
enum FocusTapAction {
  /// Not the stage's: Focus is not settled, or the tap is on the controls or on the cover (whose own
  /// single tap leaves and double tap likes).
  pass,

  /// The song goes to the line, and the controls come up for a short while.
  seek,

  /// The hidden controls come back, and the ink parts from the finger.
  summon,

  /// The controls already show: the ink stirs a little.
  stir,

  /// Nothing (beside the lyrics with the controls showing).
  none,
}

/// The tap's meaning. [stageProgress]: the stage's; [onControls] at the down or the lift; [line] the line
/// under the finger; [onColumn]: inside the lyric area. Only for a tap: a drag or a long press goes
/// through untouched.
FocusTapAction focusTapAction({
  required double stageProgress,
  required bool poolActive,
  required bool onControls,
  required bool onCover,
  required bool onColumn,
  required double controlsShown,
  FocusLyricTap? line,
}) {
  if (!poolActive || stageProgress < 0.999 || onControls) return FocusTapAction.pass;
  if (onCover && !(line?.onText ?? false)) return FocusTapAction.pass;
  if (line != null) return FocusTapAction.seek;
  if (controlsShown < 0.5) return FocusTapAction.summon;
  return onColumn ? FocusTapAction.stir : FocusTapAction.none;
}

/// What a seek did to the lyric lines: where they were, how far they go, and its own clock.
class FocusSeekGlide {
  FocusSeekGlide({required this.from, required this.dist, required this.period, required this.ghosts});

  final Map<int, double> from;
  final double dist;
  final double period;
  final List<FocusLineState> ghosts;
  double t = 0;

  bool get done => t >= period + 0.05;
}

/// Every interaction is a short-lived velocity field in the pool; the pool as drawn last frame is
/// carried along it and let go back into its own flow. Plus the pool's pace while paused, and the seek's
/// glide.
class FocusInkInteractions {
  final List<_Impulse> _impulses = [];
  final math.Random _random = math.Random(7);
  double _flowK = 1;
  FocusSeekGlide? _seek;
  double _reducedFade = 1;

  /// The pool's flow rate: 1 playing, [FocusInteractParams.pauseFlow] paused, eased between.
  double get flowK => _flowK;
  FocusSeekGlide? get seek => _seek;

  /// Reduced motion: the lyrics' fade-in after a seek (1 = shown).
  double get reducedFade => _reducedFade;
  bool get active => _impulses.isNotEmpty;
  int get count => _impulses.length;

  void _add(_Impulse impulse) {
    _impulses.add(impulse);
    while (_impulses.length > FocusInteractParams.maxImpulses) {
      _impulses.removeAt(0);
    }
  }

  double _seed() => _random.nextDouble() * 50;

  void clear() {
    _impulses.clear();
    _seek = null;
  }

  /// The song goes elsewhere (a drag on the progress bar): the tapped line's glide gives way to it.
  void dropSeek() {
    _seek = null;
    _reducedFade = 1;
  }

  /// A ring from a transport key: play pushes outward, pause draws in a little, next / previous sweep the
  /// ink right / left on a faster front.
  void ripple(double x, double y, FocusRipple kind) {
    final sweep = kind == FocusRipple.next || kind == FocusRipple.previous;
    final pause = kind == FocusRipple.pause;
    final d = FocusInteractParams.ripAmp * (pause ? 0.8 : 1);
    final damp = FocusInteractParams.ripDamp * (sweep ? 1.5 : 1);
    _add(
      _Impulse.ripple(
        x: x,
        y: y,
        seed: _seed(),
        life: damp * 4 + 3 * FocusInteractParams.relax,
        c: FocusInteractParams.ripSpeed * (sweep ? FocusInteractParams.sweepSpeed : (pause ? 0.8 : 1)),
        swing: d,
        damp: damp,
        net: switch (kind) {
          FocusRipple.play => 1.4 * d,
          FocusRipple.pause => -1.1 * d,
          _ => 0.6 * d,
        },
        carryX: sweep ? (kind == FocusRipple.previous ? -1 : 1) * FocusInteractParams.sweep : 0,
      ),
    );
  }

  /// Ink parted from a point over [period] s ([total] dp; negative gathers it in).
  void push(double x, double y, {required double total, required double sg, required double period}) {
    if (total == 0) return;
    _add(
      _Impulse.push(
        x: x,
        y: y,
        seed: _seed(),
        life: period + 4 * FocusInteractParams.relax,
        sg: sg,
        total: total,
        period: period,
      ),
    );
  }

  /// A tap on the lyrics, or on the line being sung (whose tap restarts it: the stack is held, not glided):
  /// the ink gives a little.
  void stir(double x, double y) => push(x, y, total: FocusInteractParams.summon * 0.5, sg: 40, period: 0.45);

  /// A tap that brings the controls: the ink parts from the finger, and a little under the controls.
  void summon(double x, double y, FocusLyricFrame frame) {
    push(x, y, total: FocusInteractParams.summon, sg: 70, period: 0.6);
    push(
      frame.lyricX + frame.lyricWidth * 0.35,
      frame.row1 + 28,
      total: FocusInteractParams.summon * 0.6,
      sg: 120,
      period: 0.7,
    );
  }

  /// A lyric tap seeks from line [fromIdx] to [toIdx]: the lines glide from where they are ([lines], this
  /// frame) to their new places, and the ink between is dragged with them. [settledY] gives line i's top
  /// once [toIdx] is current ([focusSeekSettled]).
  void seekLine(
    List<FocusLineState> lines,
    List<FocusLineMetric> metrics,
    FocusLyricFrame frame, {
    required int fromIdx,
    required int toIdx,
    required double? Function(int line) settledY,
    required bool reduced,
  }) {
    final n = (toIdx - fromIdx).abs();
    if (n == 0) return;
    if (reduced) {
      _reducedFade = 0;
      _seek = null;
      return;
    }
    final period = math.min(
      FocusInteractParams.seekMaxSec,
      FocusInkParams.scrollSec + FocusInteractParams.seekPerLine * math.max(0, n - 1),
    );
    final from = {for (final l in lines) l.index: l.y};
    const sR = FocusInkParams.fsRest / FocusInkParams.fsActive;
    final y1 = settledY(toIdx) ?? frame.winTop;
    final y0 = from[toIdx] ?? (y1 + 220.0 * (toIdx - fromIdx).sign);
    _seek = FocusSeekGlide(
      from: from,
      dist: y1 - y0,
      period: period,
      ghosts: [
        for (final l in lines)
          if (settledY(l.index) == null && !l.exitOn) l,
      ],
    );
    final metric = toIdx < metrics.length ? metrics[toIdx] : null;
    final h = metric?.heightDp ?? 38;
    final ycF = y0 + h * sR / 2;
    final ycT = y1 + h / 2;
    final d = ycT - ycF;
    _add(
      _Impulse.seek(
        x: frame.lyricX + math.min(frame.lyricWidth, metric?.widthDp ?? frame.lyricWidth) / 2,
        y: (ycF + ycT) / 2,
        seed: _seed(),
        life: period + 0.55 + 4.5 * FocusInteractParams.relax,
        a: 118 * FocusInteractParams.seekBand,
        b: math.max(34, d.abs() / 2 + 16) * (0.7 + 0.3 * FocusInteractParams.seekBand),
        dist: d,
        th: (d < 0 ? 1 : -1) * FocusInteractParams.seekStir * math.min(2.6, math.max(0.4, d.abs() / 90)),
        period: period,
        pushAt: period + 0.55,
      ),
    );
  }

  void step(double dt, {required bool playing}) {
    final target = playing ? 1.0 : FocusInteractParams.pauseFlow;
    _flowK += (target - _flowK) * (1 - math.exp(-dt * 3 / FocusInteractParams.pauseEase));
    if ((_flowK - target).abs() < 1e-4) _flowK = target;
    for (final m in _impulses) {
      m.t += dt;
    }
    _impulses.removeWhere((m) => m.t >= m.life);
    final glide = _seek;
    if (glide != null) {
      glide.t += dt;
      if (glide.done) _seek = null;
    }
    if (_reducedFade < 1) _reducedFade = math.min(1, _reducedFade + dt / FocusInteractParams.reducedFade);
  }

  /// The impulses' uniforms, four floats each: [a] origin x, y, size a, size b (dp); [b] type (1 seek,
  /// 2 ripple, 3 push) and this instant's speeds; [c] carry x, y (dp/s), relax rate (1/s), seed. Each list
  /// holds 4 x [FocusInteractParams.maxImpulses].
  void fill(List<double> a, List<double> b, List<double> c) {
    for (final list in [a, b, c]) {
      list.fillRange(0, list.length, 0);
    }
    const relax = FocusInteractParams.relax;
    for (final (j, m) in _impulses.indexed) {
      void put(List<double> list, double x, double y, double z, double w) =>
          list.setRange(j * 4, j * 4 + 4, [x, y, z, w]);
      final t = m.t;
      switch (m.kind) {
        case _Kind.seek:
          // the jet follows the lyrics' own ease (cubic out), the eddy turns a little longer
          final u = t / m.period;
          final te = m.period + 0.6;
          final ue = t / te;
          final jet = u < 1 ? m.dist * FocusInteractParams.seekStir * 3 * (1 - u) * (1 - u) / m.period : 0.0;
          final eddy = ue < 1 ? m.th * 2 * (1 - ue) / te : 0.0;
          final churn = FocusInteractParams.seekStir * m.dist.abs() * 0.9 / m.period * math.exp(-t / (m.period * 0.8));
          final rate = t < m.pushAt ? 0.0 : sstep(m.pushAt, m.pushAt + 0.35, t) / relax;
          put(a, m.x, m.y, m.a, m.b);
          put(b, 1, jet, eddy, churn);
          put(c, 0, 0, rate, m.seed);
        case _Kind.ripple:
          const lam = FocusInteractParams.ripLen;
          final dec = math.exp(-t / m.damp);
          final amp = m.swing * 2 * math.pi / lam * m.c * dec;
          final net = m.net * m.c / (lam * math.sqrt(math.pi)) * dec;
          final cv = m.c / (lam * 1.3 * math.sqrt(math.pi)) * math.sqrt(dec);
          put(a, m.x, m.y, m.c * t, lam);
          put(b, 2, amp, net, m.c);
          put(c, m.carryX * cv, 0, 1 / relax, m.seed);
        case _Kind.push:
          final u = t / m.period;
          final v = u < 1 ? m.total * 2 * (1 - u) / m.period : 0.0;
          final dn = m.total / m.sg * 1.5 * (u < 1 ? 1 - (1 - u) * (1 - u) : math.exp(-(t - m.period) / relax));
          put(a, m.x, m.y, m.sg, 0);
          put(b, 3, v, dn, 0);
          put(c, 0, 0, t < m.period ? 0 : 1 / relax, m.seed);
      }
    }
  }
}

/// Where every line's top rests once [line] is the current one: what
/// [FocusInkInteractions.seekLine] glides to.
Map<int, double> focusSeekSettled(
  FocusSongClock clock,
  List<FocusLineMetric> metrics,
  FocusLyricFrame frame,
  int line, {
  required double controlsShown,
}) => {
  for (final l in focusLineStates(
    clock,
    metrics,
    frame,
    clock.startSec(line) + FocusInkParams.scrollSec + 0.05,
    reducedMotion: true,
    controlsShown: controlsShown,
  ))
    l.index: l.y,
};

/// The seek's glide over the lines of this frame: each line goes from where it was at the tap to its new
/// place on the scroll's ease; a line that wasn't there comes in from the side the lyrics come from,
/// gathering out of the ink; lines the seek pushed out of the window go with the lyrics, fading.
List<FocusLineState> focusSeekLines(
  List<FocusLineState> lines,
  FocusSeekGlide? glide, {
  double enDur = FocusInkParams.enDur,
}) {
  if (glide == null) return lines;
  final u = (glide.t / glide.period).clamp(0.0, 1.0);
  final eS = 1 - (1 - u) * (1 - u) * (1 - u);
  final present = {for (final l in lines) l.index};
  FocusLineState gliding(FocusLineState l) {
    final y0 = glide.from[l.index];
    if (y0 != null) {
      final y = y0 + (l.y - y0) * eS;
      return l.copyWith(y: y, yCenter: y + (l.yCenter - l.y), moving: true);
    }
    final y = l.y - glide.dist * (1 - eS);
    final a = glide.t / enDur;
    return l.copyWith(
      y: y,
      yCenter: y + (l.yCenter - l.y),
      entry: math.max(l.entry, math.pow(1 - sstep(0, 1, a), 1.3).toDouble()),
      opacityIn: math.min(l.opacityIn, sstep(0, 0.25, a)),
      moving: true,
    );
  }

  final fade = 1 - u;
  FocusLineState going(FocusLineState g) {
    final y = g.y + glide.dist * eS;
    // (no longer the line being sung: it has no room of its own, and no ground)
    return g.copyWith(
      rel: g.rel == 0 ? -1 : g.rel,
      cur: g.cur * fade,
      y: y,
      yCenter: y + (g.yCenter - g.y),
      entryOp: g.entryOp * fade,
      moving: true,
    );
  }

  return [
    for (final l in lines) gliding(l),
    for (final g in glide.ghosts)
      if (!present.contains(g.index)) going(g),
  ];
}

/// A double tap on the Focus cover only ever likes: a liked song stays liked, and a second double tap
/// can't reach the toggle before the first like has landed in the state.
class FocusLikeGate {
  FocusLikeGate({this.holdMs = focusLikeHoldMs});

  final int holdMs;
  String? _pendingSong;
  int _pendingAt = 0;

  /// Whether this double tap calls the like.
  bool shouldLike(String songId, {required bool starred, required int nowMs}) {
    if (starred) return false;
    if (_pendingSong == songId && nowMs - _pendingAt < holdMs) return false;
    _pendingSong = songId;
    _pendingAt = nowMs;
    return true;
  }
}

/// How long a like on its way holds back another.
const int focusLikeHoldMs = 3000;

/// How long the heart and its ring take: bloom, hold, dissolve; reduced motion's still fade.
const double focusLikeSec = 3.8;
const double focusLikeStillSec = 1.5;
