import 'dart:math' as math;

import '../../theme/tokens.dart';
import 'ink_math.dart';
import 'ink_motion.dart';
import 'ink_params.dart';

/// Into Focus and out of it: one progress value drives the cover, the ink, the chrome and the lines.

/// The phases for one progress. [tau] is the reference time the artwork reads, independent of the
/// duration of the transition.
class FocusEntry {
  const FocusEntry({
    required this.e,
    required this.tau,
    required this.reduced,
    required this.chrome,
    required this.oldLyrics,
    required this.sink,
    required this.fray,
    required this.melt,
    required this.damp,
    required this.geo,
    required this.soak,
    required this.ink,
    required this.spin,
    required this.stir,
    this.outward = false,
  });

  final double e;
  final double tau;
  final bool reduced;
  final double chrome;
  final double oldLyrics;
  final double sink;
  final double fray;
  final double melt;
  final double damp;
  final double geo;
  final double soak;
  final double ink;
  final double spin;
  final double stir;

  /// Leaving Focus: its own curve, with no press, fray or soak.
  final bool outward;

  /// Under way (the settled Focus and the app at rest draw nothing of it).
  bool get on => e < 0.9999;

  /// How far line [rank] (|rel|) has condensed: the current one first, then its neighbours.
  double lyr(int rank) => sstep(0.18 + 0.06 * rank, 0.66 + 0.06 * rank, e);

  /// Leaving, the lyrics go home with the cover from the first frame, and are there before the list
  /// takes over.
  double get lyricReturnProgress => !outward || reduced ? 0 : 1 - sstep(0.40, 1, e);
}

/// The script's own time scale: [FocusEntry.tau] is e x this, whatever the playback speed.
const double focusEntryRefSec = 0.9;

/// Entry / reduced-motion durations; the exit runs on a spring ([FocusInkHandoff]).
const double focusEntrySec = 0.52;
const double focusReducedSec = 0.35;

/// The cover starts home at the exit's own speed and eases to a stop on the resting card.
double focusExitPose(double x) => x * x * (2 - x);

/// The phases for progress [e]: each has a single ease placed on e and overlapping its neighbours.
FocusEntry focusEntry(double e, {bool reduced = false, bool outward = false}) {
  final x = e.clamp(0.0, 1.0);
  double s(double a, double b) => sstep(a, b, x);
  return FocusEntry(
    e: x,
    tau: x * focusEntryRefSec,
    reduced: reduced,
    chrome: s(0, 0.33),
    oldLyrics: s(0.12, 0.50),
    sink: outward ? 0 : s(0, 0.12) * (1 - s(0.14, 0.45)),
    fray: outward ? 0 : s(0.02, 0.35),
    melt: s(0.03, 0.55),
    damp: s(0.03, 0.75),
    geo: outward ? focusExitPose(x) : s(0.08, 0.82),
    soak: outward ? 0 : math.sin(math.pi * s(0.10, 0.60)),
    ink: s(0.10, 0.92),
    spin: 0.22 * (s(0.15, 0.95) - 1),
    stir: math.sin(math.pi * s(0.20, 0.95)),
    outward: outward,
  );
}

/// The cover's rect now: the card, pressed in a little, then sinking to [full].
List<double> focusEntryRect(List<double> rest, List<double> full, FocusEntry en) {
  final g = en.reduced ? 1.0 : en.geo;
  // (the ends exactly: the card at rest and the settled cover are compared with the app's own)
  double l(int i) => g >= 1 ? full[i] : rest[i] + (full[i] - rest[i]) * g;
  var x = l(0);
  var y = l(1);
  var w = l(2);
  var h = l(3);
  if (!en.reduced) {
    // touching the water: it yields inward and down, and never scales up first
    final k = 1 - 0.018 * en.sink;
    x += w * (1 - k) / 2;
    y += h * (1 - k) / 2 + 3.5 * en.sink;
    w *= k;
    h *= k;
  }
  return [x, y, w, h];
}

/// The two fronts (dp from the cover's rect): `[the damp one, the colour ink behind it]`, each going as
/// far as the farthest screen corner. [poolIn] holds the ink back while the pool's first texture is
/// still on its way.
List<double> focusEntryFronts(
  FocusEntry en,
  List<double> coverNow,
  double widthDp,
  double heightDp, {
  double poolIn = 1,
}) {
  final [x, y, w, h] = coverNow;
  final cx = x + w / 2;
  final cy = y + h / 2;
  var dMax = 0.0;
  for (final (px, py) in [(0.0, 0.0), (widthDp, 0.0), (0.0, heightDp), (widthDp, heightDp)]) {
    final dx = math.max(math.max(x - px, 0.0), px - x - w);
    final dy = math.max(math.max(y - py, 0.0), py - y - h);
    final qRect = _hypot(dx, dy);
    final qRound = _hypot(px - cx, py - cy) - 0.5 * math.max(w, h);
    dMax = math.max(dMax, qRect + (math.max(qRect, qRound) - qRect) * 0.65);
  }
  // past the farthest corner by the front's own feather and its lobes' widest swing
  dMax += 120 + 190;
  return [-40 + en.damp * dMax, -80 + en.ink * poolIn * (dMax + 40)];
}

double _hypot(double a, double b) => math.sqrt(a * a + b * b);

/// Entering Focus, the lines each condense out of the ink, the current one first; lines already
/// leaving at the top come in late. Nothing surfaces before the colour ink has reached it ([inkFront],
/// dp below the cover's foot). Reduced motion: all of them with e.
List<FocusLineState> focusEntryLines(
  List<FocusLineState> lines,
  FocusEntry en,
  List<double> coverNow, {
  required double inkFront,
  required double dir,
}) {
  // Leaving must not run the staggered reveal in reverse.
  if (!en.on || en.outward) return lines;
  final foot = coverNow[1] + coverNow[3];
  FocusLineState entering(FocusLineState l) {
    if (en.reduced) return l.copyWith(entryOp: en.e);
    if (l.exitOn) return l.copyWith(entryOp: sstep(0.55, 0.9, en.e));
    final g = en.lyr(l.rel.abs());
    final gather = math.pow(1 - g, 1.2).toDouble();
    final dl = math.max(0.0, l.yCenter - foot);
    // the front delays a line only a little: past e .25 to .42 it comes up wherever it is
    final reached = math.max(sstep(dl - 90, dl + 40, inkFront), sstep(0.25, 0.42, en.e));
    final op = sstep(0, 0.3, g) * reached;
    if (gather <= l.entry) return l.copyWith(entryOp: op);
    return l.copyWith(
      entry: gather,
      advX: dir * FocusInkParams.enDrift * gather,
      advY: 16 * gather,
      trackEntry: true,
      moving: true,
      entryOp: op,
    );
  }

  return [for (final l in lines) entering(l)];
}

/// One stir at the cover's dissolving edge (the third slot) while Focus comes in, unless a track change
/// is stirring there.
List<FocusStir> focusEntryStirs(List<FocusStir> base, FocusEntry en, List<double> cover, {required bool trackOn}) {
  if (trackOn || !en.on || en.reduced || en.stir <= 0.001) return base;
  return [
    ...base.take(2),
    FocusStir(
      cx: cover[0] + cover[2] / 2,
      cy: cover[1] + cover[3] * 0.97,
      rx: cover[2] * 0.45,
      ry: 74,
      amp: 1.2 * en.stir,
      soak: sstep(0.35, 1.40, en.tau),
      seed: 7.7,
    ),
  ];
}

/// The stage's progress. It keeps the same path when interrupted, including a second reversal during a
/// spring return, and only changes between the entry and exit paths at their common endpoints.
class FocusInkHandoff {
  double _e = 0;
  double _v = 0;
  double _target = 0;
  double _lastApp = 0;
  bool _exitPath = false;
  List<double>? _restCover;
  double _focusLyricsTop = double.nan;

  double get e => _e;

  FocusEntry entry({required bool reduced}) => focusEntry(_e, reduced: reduced, outward: _exitPath);

  /// The app cover's rect at rest, the stage's start and end.
  List<double>? get restCover => _restCover;

  /// The app list's top in Focus, where the ink lyrics hand off.
  double get focusLyricsTop => _focusLyricsTop;

  /// The window changed under the stage: its latched places are the old window's. The progress goes on.
  void relayout() {
    _restCover = null;
    _focusLyricsTop = double.nan;
  }

  bool get active => _e > 0.001 || _target > 0;

  /// Heading into Focus (or staying there).
  bool get inward => _target >= 1;

  /// One frame: [appFocus] the app's focus progress; returns the stage's. In over [focusEntrySec]; out
  /// on the spring the player's other stages settle on, whatever asked for it. A back gesture's preview
  /// is not here: it moves the finished picture.
  double step(
    double appFocus,
    double dt, {
    required bool reduced,
    List<double>? appCover,
    double appLyricsTop = double.nan,
  }) {
    final a = appFocus.clamp(0.0, 1.0);
    if (_e == 1) _exitPath = true;
    if (_e == 0) _exitPath = false;
    if (a >= 0.999) {
      _target = 1;
    } else if (a <= 0.001) {
      _target = 0;
    } else if (a > _lastApp + 1e-4) {
      _target = 1;
    } else if (a < _lastApp - 1e-4) {
      _target = 0;
    }
    _lastApp = a;
    // latched only where the app's own layout is settled
    if (a <= 0.001 && _e <= 0 && appCover != null) _restCover = List.of(appCover);
    if (a >= 0.999 && _e >= 1 && !appLyricsTop.isNaN) _focusLyricsTop = appLyricsTop;
    // Keep the ink and type on the same clock, carrying velocity across a reversal.
    final h = dt.clamp(0.0, 0.05);
    if (_target <= 0 && !reduced) {
      _leave(h);
    } else {
      final rate = (_target - _e).sign / (reduced ? focusReducedSec : focusEntrySec);
      _v += (rate - _v) * (1 - math.exp(-h / 0.04));
      _e += _v * h;
    }
    if (_e >= 1 && _target >= 1) {
      _e = 1;
      _v = 0;
    } else if (_e <= _exitRest && _target <= 0) {
      // home; the stage lets go once the app's own cover has arrived under it
      _e = a > _appHome && !reduced ? _holdAtRest : 0;
      _v = 0;
    }
    return _e = _e.clamp(0.0, 1.0);
  }

  /// The exit's spring over [dt], from the speed it has (an entry caught half-way turns round).
  void _leave(double dt) {
    final stiffness = MotionTokens.stageSettle.stiffness;
    final damp = 2 * MotionTokens.stageSettle.damping * math.sqrt(stiffness);
    var left = dt;
    while (left > 1e-6) {
      final h = math.min(left, 0.001);
      _v += (-stiffness * _e - damp * _v) * h;
      _e += _v * h;
      left -= h;
    }
  }

  /// Closer to rest than this, the app's own player has taken over.
  static const double _exitRest = 0.004;

  /// The app's focus progress at which its cover stands still.
  static const double _appHome = 0.004;
  static const double _holdAtRest = 1e-4;
}

/// Each line lands on its row in the list, whose centre for line `rel` is [center] (NaN: no row there).
/// A line the list has no row for goes with its neighbour toward the current one.
List<FocusLineState> focusReturnLines(List<FocusLineState> lines, double progress, double Function(int rel) center) {
  if (progress <= 0 || !lines.any((l) => l.rel == 0) || !center(0).isFinite) return lines;
  final moves = {for (final l in lines) l.rel: center(l.rel) - l.yCenter};
  FocusLineState returning(FocusLineState line) {
    var rel = line.rel;
    while (rel != 0 && !(moves[rel]?.isFinite ?? false)) {
      rel += rel > 0 ? -1 : 1;
    }
    final dy = moves[rel]! * progress;
    return line.copyWith(y: line.y + dy, yCenter: line.yCenter + dy, moving: true);
  }

  return [for (final l in lines) returning(l)];
}

/// Leaving a single column, the lines go up with the transport under them, by [rise].
List<FocusLineState> focusRisenLines(List<FocusLineState> lines, double rise) =>
    rise <= 0 ? lines : [for (final l in lines) l.copyWith(y: l.y - rise, yCenter: l.yCenter - rise, moving: true)];

/// The ink's share of the lyrics on the way out: the list takes them only once the lines have landed on
/// its rows.
double focusReturnInkShare(double e) => sstep(0.15, 0.40, e);

/// Who draws what on one frame: the stage, or the app's own cover and lyric list.
class FocusHandover {
  const FocusHandover({
    required this.drawing,
    required this.coverOwned,
    required this.lyricsOwned,
    required this.poolActive,
  });

  final bool drawing;
  final double coverOwned;
  final double lyricsOwned;
  final bool poolActive;
}

/// The hand-over for stage progress [e]: from the first frame the stage moves it draws, and owns the
/// cover (if its art is ready) and the lyric list; at rest the app draws its own.
FocusHandover focusHandover(
  double e, {
  required bool artReady,
  required bool hasLyrics,
  required bool glyphsFailed,
  required bool poolReady,
  bool reduced = false,
  bool outward = false,
}) {
  final drawing = e > 1e-5 && artReady;
  final double ink;
  if (outward) {
    ink = focusReturnInkShare(e);
  } else {
    ink = reduced ? e.clamp(0.0, 1.0) : focusEntry(e).oldLyrics;
  }
  return FocusHandover(
    drawing: drawing,
    coverOwned: drawing ? 1 : 0,
    lyricsOwned: drawing && hasLyrics && !glyphsFailed ? ink : 0,
    poolActive: drawing && poolReady,
  );
}

/// The entry the lines follow: the stage's own while it runs; once Focus is open, lyrics that turn up
/// late replay the lines' part of it over [focusEntrySec].
class FocusEntryArrival {
  FocusTrackLyrics? _for;
  double _t = double.nan;

  /// Late lines are gathering now.
  bool get running => !_t.isNaN;

  /// One frame; [ready]: the glyphs of [lyrics] are there. [plain]: reduced motion, or a track change
  /// under way (its own crossing brings the new lines). [en] the stage's own entry.
  FocusEntry step(FocusTrackLyrics? lyrics, FocusEntry en, double dt, {required bool ready, required bool plain}) {
    if (lyrics == null || lyrics.lineCount == 0 || !ready) return en;
    final last = _for;
    if (!identical(lyrics, last)) {
      // a re-lay of the same lines (the column moved) isn't an arrival
      final relaid = last != null && last.lineCount == lyrics.lineCount && last.key == lyrics.key;
      _for = lyrics;
      // (arriving late in the entry too: past its lines' own gather they would pop in)
      _t = !plain && !relaid && (en.e >= 0.999 || (en.e > 0.35 && !en.outward)) ? 0 : double.nan;
    }
    if (_t.isNaN) return en;
    if (en.on && en.outward) {
      _t = double.nan;
      return en;
    }
    _t += dt;
    final k = _t / focusEntrySec;
    if (k >= 1) {
      _t = double.nan;
      return en;
    }
    return focusEntry(en.on ? math.min(k, en.e) : k);
  }
}

/// The app's chrome round a single-column stage: out within a tenth of a second on the way in, back only
/// over the last stretch of the way home.
double focusChromeStep(double now, double dt, {required double e, required bool inward, required bool reduced}) {
  final target = reduced ? e : (inward || e > 0.6 ? 1.0 : 0.0);
  final next = now + (target - now) * chase(dt, inward ? 0.1 : 0.05);
  return (next - target).abs() < 1e-3 ? target : next;
}

/// How far the app's own text and keys over the pool have taken its ink at stage progress [e] (0 while the
/// pool is not up).
double focusTextShown(double e) => sstep(0.25, 0.75, e);

/// The title band's share of the ink's type at progress [e].
double focusBandIn(double e, {required bool reduced}) => reduced ? e : sstep(0.42, 0.75, e);

/// What a request for Focus does while the player itself is coming up or going away.
enum FocusEntryDecision { now, afterRise, drop }

/// Focus is never entered mid-rise: the tap is held and Focus starts once the player has settled; a tap
/// while the player is leaving is dropped.
FocusEntryDecision focusEntryDecision({required bool risen, required bool leaving}) {
  if (leaving) return FocusEntryDecision.drop;
  return risen ? FocusEntryDecision.now : FocusEntryDecision.afterRise;
}

/// The share of what is left that a cut, a matte or the cover's give takes in [dt] on its glide.
double focusCutGlide(double dt) => chase(dt, 0.35);
