import 'dart:math' as math;

import 'ink_math.dart';
import 'ink_params.dart';
import 'ink_text.dart';
import 'stage_geometry.dart';

/// Where every lyric line sits and what it is doing at a song time, and what that stirs in the pool.
/// Pure values: nothing here keeps state between frames.

/// The song's clock for the lyrics: which line is current and when every line started.
abstract class FocusSongClock {
  const FocusSongClock();

  int get lineCount;

  /// Start of line [i] in seconds on the song clock (lines are sorted by start).
  double startSec(int i);

  /// Index of the line playing at [nowSec] (-1 before the first).
  int lineAt(double nowSec) {
    var lo = 0;
    var hi = lineCount - 1;
    var ans = -1;
    while (lo <= hi) {
      final mid = (lo + hi) ~/ 2;
      if (startSec(mid) <= nowSec) {
        ans = mid;
        lo = mid + 1;
      } else {
        hi = mid - 1;
      }
    }
    return ans;
  }

  /// Interpolate between player ticks, but never sing a new line on a stalled player.
  double interpolatedTime(double reported, double estimate) {
    final next = lineAt(reported) + 1;
    final limit = next < lineCount ? startSec(next) - 0.0001 : double.infinity;
    return math.min(math.min(estimate, reported + 0.35), limit);
  }

  /// From a line's start to the next one's; the last line has all the time there is.
  double _interval(int k) =>
      k >= 0 && k < lineCount - 1 ? math.max(startSec(k + 1) - startSec(k), 0.001) : double.infinity;

  /// Seconds since line [k] started at [nowSec]; one that started before [calmBefore] did long ago.
  double _since(int k, double nowSec, double calmBefore) {
    if (k < 0 || lineCount == 0) return nowSec + 1e3;
    final start = startSec(math.min(k, lineCount - 1));
    return start < calmBefore ? 1e3 : nowSec - start;
  }

  /// How far (0..1) the stack has scrolled on to the line playing at [nowSec].
  double _scrolled(double nowSec, double calmBefore) {
    final idx = lineAt(nowSec);
    final span = _interval(idx);
    final progress = (math.max(0.0, _since(idx, nowSec, calmBefore)) / math.min(span, FocusInkParams.scrollSec)).clamp(
      0.0,
      1.0,
    );
    // Finish each move before the next timestamp. Dense passages approach a continuous scroll.
    final cadence = sstep(0.45, 1.3, span);
    return progress + (focusEase(progress) - progress) * cadence;
  }
}

/// A [FocusSongClock] over the lines' own start times.
class FocusLineStarts extends FocusSongClock {
  const FocusLineStarts(this.starts);

  final List<double> starts;

  @override
  int get lineCount => starts.length;

  @override
  double startSec(int i) => starts[i];
}

/// One line's state for this frame: everything its drawing needs.
class FocusLineState {
  const FocusLineState({
    required this.index,
    required this.rel,
    required this.cur,
    required this.scale,
    required this.y,
    required this.yCenter,
    required this.soak,
    required this.start,
    required this.entry,
    required this.opacityIn,
    required this.advX,
    required this.advY,
    required this.exitOn,
    required this.trackEntry,
    required this.tone,
    required this.pos,
    this.moving = false,
    this.stirStrength = 1,
    this.arrival = 0,
    this.entryOp = 1,
    this.edge = 1,
    this.set = 0,
  });

  final int index;

  /// Lines from the current one (0 = the one being sung).
  final int rel;

  /// 0 rest .. 1 current (bold, size, colour).
  final double cur;

  /// Draw scale relative to the current size: fsRest/fsActive .. 1.
  final double scale;
  final double y;
  final double yCenter;
  final double soak;
  final double start;
  final double entry;
  final double opacityIn;
  final double advX;
  final double advY;
  final bool exitOn;
  final bool trackEntry;

  /// How far the ink takes the field's colour (distance hierarchy).
  final double tone;
  final double pos;

  /// The line is between two places: not snapped to device pixels.
  final bool moving;
  final double stirStrength;
  final double arrival;

  /// Entering Focus: how far this line has surfaced out of the ink (1 = settled).
  final double entryOp;

  /// Beside a cover: how far this line has faded toward the column's top or foot.
  final double edge;

  /// 0: the song's own lines; 1: the song before's, leaving in a track change.
  final int set;

  /// How much of the line shows, but for its drying ([soak]).
  double get shown => opacityIn * entryOp * edge;

  FocusLineState copyWith({
    int? index,
    int? rel,
    double? cur,
    double? y,
    double? yCenter,
    double? entry,
    double? opacityIn,
    double? advX,
    double? advY,
    double? soak,
    double? start,
    bool? exitOn,
    bool? trackEntry,
    bool? moving,
    double? stirStrength,
    double? arrival,
    double? entryOp,
    double? edge,
    double? tone,
    int? set,
  }) => FocusLineState(
    index: index ?? this.index,
    rel: rel ?? this.rel,
    cur: cur ?? this.cur,
    scale: scale,
    y: y ?? this.y,
    yCenter: yCenter ?? this.yCenter,
    soak: soak ?? this.soak,
    start: start ?? this.start,
    entry: entry ?? this.entry,
    opacityIn: opacityIn ?? this.opacityIn,
    advX: advX ?? this.advX,
    advY: advY ?? this.advY,
    exitOn: exitOn ?? this.exitOn,
    trackEntry: trackEntry ?? this.trackEntry,
    tone: tone ?? this.tone,
    pos: pos,
    moving: moving ?? this.moving,
    stirStrength: stirStrength ?? this.stirStrength,
    arrival: arrival ?? this.arrival,
    entryOp: entryOp ?? this.entryOp,
    edge: edge ?? this.edge,
    set: set ?? this.set,
  );

  List<Object> get _values => [
    index, rel, cur, scale, y, yCenter, soak, start, entry, opacityIn, advX, advY, //
    exitOn, trackEntry, tone, pos, moving, stirStrength, arrival, entryOp, edge, set,
  ];

  @override
  bool operator ==(Object other) {
    if (identical(this, other)) return true;
    if (other is! FocusLineState) return false;
    final a = _values;
    final b = other._values;
    for (var i = 0; i < a.length; i++) {
      if (a[i] != b[i]) return false;
    }
    return true;
  }

  @override
  int get hashCode => Object.hashAll(_values);

  @override
  String toString() => 'FocusLineState(index: $index, rel: $rel, cur: $cur, y: $y, shown: $shown, soak: $soak)';
}

/// The tone by distance [d] from the line after the current one, faded out as the line becomes
/// current ([cur]). [farFade]: the tall two-column window's far lines keep fading into the pool.
double focusTone(double d, double cur, [double farFade = 0]) {
  final double t;
  if (d <= 1) {
    t = 0.05;
  } else if (d <= 2) {
    t = 0.05 + (0.09 - 0.05) * (d - 1);
  } else if (d <= 3) {
    t = 0.09 + (0.30 - 0.09) * (d - 2);
  } else {
    t = 0.30 + (farTone - 0.30) * farFade * math.min((d - 3) / farToneSpan, 1);
  }
  return t * (1 - cur.clamp(0.0, 1.0));
}

/// Where [focusTone]'s far fade ends and over how many lines past the third it gets there.
const double farTone = 0.78;
const double farToneSpan = 4;

/// A leaving line's swell in the pool, in dp.
class FocusStir {
  const FocusStir({
    required this.cx,
    required this.cy,
    required this.rx,
    required this.ry,
    required this.amp,
    required this.soak,
    required this.seed,
  });

  final double cx;
  final double cy;
  final double rx;
  final double ry;
  final double amp;
  final double soak;
  final double seed;
}

/// What a track change contributes to the line pass.
class FocusTrackPhase {
  const FocusTrackPhase({this.old = false, this.incoming = false, this.m = 0});

  static const FocusTrackPhase none = FocusTrackPhase();

  final bool old;

  /// The Kotlin's `new`.
  final bool incoming;
  final double m;
}

/// Where the lines rest around each current line, memoised per current line.
class _LyricStack {
  _LyricStack(this.n, this.metrics, this.frame) : currentSlot = frame.history + 1, span = frame.history + 14;

  final int n;
  final List<FocusLineMetric> metrics;
  final FocusLyricFrame frame;

  static const double sR = FocusInkParams.fsRest / FocusInkParams.fsActive;
  static const double g = FocusInkParams.gap;

  /// Slot zero is the line dissolving above the window.
  final int currentSlot;
  final int span;

  final Map<int, List<double>> _memo = {};
  final Map<int, double> _shifts = {};

  double hdp(int i) => i >= 0 && i < n ? metrics[i].heightDp : frame.rowDp;

  /// Tops through c+12 when line [c] is current (NaN = not in the window).
  List<double> stackAt(int c) => _memo[c] ??= _build(c);

  double at(int c, int i) {
    final k = i - c + currentSlot;
    return k >= 0 && k < span ? stackAt(c)[k] : double.nan;
  }

  List<double> _build(int c) {
    final out = List.filled(span, double.nan);
    final y0 = frame.winTop;
    double h(int i) => hdp(i) * (i == c ? 1 : sR);
    var y = y0;
    // Let the first lines climb into the extra tablet slots as they are sung.
    for (var slot = 1; slot < currentSlot; slot++) {
      final previous = c + slot - currentSlot;
      if (previous < 0 && slot < frame.history) continue;
      out[slot] = y;
      y += h(previous) + g;
    }
    // Long wrapped history may extend into the top fade, never push the current line off screen.
    final overflow = math.min(math.max(y + h(c) + g - frame.winBottom, 0.0), y - y0);
    if (frame.edgeFade > 0 && overflow > 0) {
      for (var slot = 1; slot < currentSlot; slot++) {
        out[slot] -= overflow;
      }
      y -= overflow;
    }
    // (the current line and the next always have their places, however tall the ones before)
    for (var i = c; i <= c + 12 && (i <= c + 1 || y < frame.winBottom + 60); i++) {
      out[i - c + currentSlot] = y;
      y += h(i) + g;
    }
    out[0] = y0 - g - h(c - currentSlot);
    // The end of the song as Now Playing's list ends it: once the last line is in the window the lines
    // stop where it ends, and the sung line walks on down.
    final endK = n - 1 - c + currentSlot;
    if (endK >= currentSlot && endK < span && !out[endK].isNaN && !out[currentSlot].isNaN) {
      final [fadeEnd, fadeLength] = focusLyricFadeLine(frame);
      final aboveControls = frame.edgeFade > 0
          ? double.maxFinite
          : frame.row1 - (FocusInkParams.lyricCutGap + FocusInkParams.lyricCutFade);
      final winEnd = math.max(
        math.min(math.min(fadeEnd - fadeLength, frame.winBottom - focusEndTail), aboveControls),
        frame.winTop + frame.rowDp,
      );
      var shift = focusEndShift(frame.winTop, winEnd, out[currentSlot], out[endK] + h(n - 1));
      // and never lower than the song's first line sits at its start
      final firstK = currentSlot - c;
      if (firstK >= 0 && firstK < span && !out[firstK].isNaN) {
        final natural = frame.winTop + frame.rowDp * sR + g;
        shift = math.min(shift, math.max(natural - out[firstK], 0.0));
      }
      if (shift > 0) {
        for (var k = 0; k < span; k++) {
          out[k] += shift;
        }
      }
      _shifts[c] = math.max(shift, 0.0);
    }
    return out;
  }

  double shiftAt(int c) {
    stackAt(c);
    return _shifts[c] ?? 0;
  }

  FocusLineRoom room(int c, double controlsShown) {
    // (two columns: the controls sit beside the lyrics, and the window keeps its own overflow)
    if (frame.edgeFade > 0 || !frame.row1.isFinite) return FocusLineRoom.none;
    if (c < 0 || c >= n) return FocusLineRoom.none;
    final top = stackAt(c)[currentSlot];
    if (top.isNaN) return FocusLineRoom.none;
    final end = top + hdp(c);
    // as high as a line goes without running onto the cover
    final highest = frame.topGone.isFinite ? frame.topGone + focusLeaveFade : frame.winTop;
    final slack = math.max(frame.winTop - highest, 0.0);
    FocusLineRoom under(double limit) {
      final lift = end - limit;
      if (lift <= 0) return FocusLineRoom.none;
      return FocusLineRoom(
        lift: lift,
        drop: sstep(slack, slack + g, lift),
        coverGive: math.max(highest - (top - lift), 0.0),
      );
    }

    final cut = focusLyricCutLine(frame);
    final easeLimit = cut[0] - cut[2] * (1 - _cutReach);
    final ease = under(easeLimit);
    if (controlsShown <= 0) return ease;
    final gone = frame.row1 - FocusInkParams.lyricCutGap;
    final over = under(math.min(gone - focusDimFade, easeLimit));
    return ease.toward(over, focusRoomShare(controlsShown));
  }
}

/// The current line keeps this much clear of the shown controls' edge.
const double focusDimFade = 6;

/// The other lines step out whole as their foot comes this near to it.
const double _lineClear = 10;

/// The controls are only this far (share) in when the lines under them are gone.
const double _controlsGate = 0.2;

/// A current line may reach this far (share) into the fade toward the title and still read as whole.
const double _cutReach = 0.25;

/// How far the lines have made room for the controls showing by [shown]: ahead of them, so the
/// current one is clear early.
double focusRoomShare(double shown) => sstep(0, 0.6, shown);

/// [FocusLineRoom] for the line playing at [nowSec], with the controls showing by [controlsShown].
FocusLineRoom focusLineRoom(
  FocusSongClock clock,
  List<FocusLineMetric> metrics,
  FocusLyricFrame frame,
  double nowSec,
  double controlsShown,
) {
  final n = clock.lineCount;
  if (n == 0 || metrics.length < n) return FocusLineRoom.none;
  return _LyricStack(n, metrics, frame).room(clock.lineAt(nowSec), controlsShown);
}

/// Where the stack stands at [nowSec], in lines: i = line i rests as the current one, i - 0.4 = it
/// has 40 % of its scroll to go.
double focusScrollPose(FocusSongClock clock, double nowSec, {double calmBefore = double.negativeInfinity}) =>
    clock.lineAt(nowSec) - 1 + clock._scrolled(nowSec, calmBefore);

/// Where every lyric line sits and what it is doing at song time [nowSec]. [reducedMotion] = a
/// static frame; [controlsShown] 0..1 = how much the controls show over the column. A finite [scroll]
/// ([focusScrollPose]'s lines) carries the stack instead of the clock: it slides, lines come and go at
/// its ends by fading, and none of the ink's own entries and exits run. Lines that started before
/// [calmBefore] have finished theirs. [whole] false: the caller still moves the lines, and then runs
/// [focusWholeLines] itself.
List<FocusLineState> focusLineStates(
  FocusSongClock clock,
  List<FocusLineMetric> metrics,
  FocusLyricFrame frame,
  double nowSec, {
  bool reducedMotion = false,
  FocusTrackPhase track = FocusTrackPhase.none,
  double controlsShown = 0,
  double scroll = double.nan,
  double calmBefore = double.negativeInfinity,
  bool whole = true,
}) {
  final n = clock.lineCount;
  if (n == 0 || metrics.length < n) return const [];
  final carried = !scroll.isNaN;
  final stack = _LyricStack(n, metrics, frame);
  const sR = _LyricStack.sR;
  const g = _LyricStack.g;
  final currentSlot = stack.currentSlot;
  final hdp = stack.hdp;
  final idx = carried ? (scroll - 1e-4).ceil().clamp(-1, n - 1) : clock.lineAt(nowSec);
  double since(int k) => carried ? 1e3 : clock._since(k, nowSec, calmBefore);
  final into = math.max(0.0, since(idx));
  final span = clock._interval(idx);
  final glideSec = math.min(span, FocusInkParams.leaveGlideSec);
  final cadence = sstep(0.45, 1.3, span);
  final double e;
  if (carried) {
    e = (scroll - (idx - 1)).clamp(0.0, 1.0);
  } else {
    e = reducedMotion ? 1 : clock._scrolled(nowSec, calmBefore);
  }
  final ca = idx - 1;
  // the whole current line keeps its room, moving over with the scroll
  final room = stack.room(ca, controlsShown).toward(stack.room(idx, controlsShown), e);
  const xd = FocusInkParams.exitDur;
  final emerge = frame.emergeAt.isNaN ? frame.row1 + FocusInkParams.emerge : frame.emergeAt;
  final out = <FocusLineState>[];
  // the oldest line still soaking: the next line pushes it out of the history
  var first = idx - currentSlot;
  while (first - 1 >= 0 && since(first + currentSlot - 1) < xd && idx - first < 12) {
    first--;
  }
  for (var i = first; i <= idx + 12; i++) {
    if (i < 0 || i >= n) continue;
    final rel = i - idx;
    var ya = stack.at(ca, i);
    var yb = stack.at(idx, i);
    final tsince = rel <= -currentSlot ? since(i + currentSlot) : 0.0;
    // Keep the exit tied to its own start, even after another line becomes current.
    final exitDuration = rel <= -currentSlot ? math.min(xd, clock._interval(i + currentSlot) * 1.5) : xd;
    if (rel < -currentSlot) {
      if (tsince >= exitDuration) continue;
      // (above the window's lines as they sit: lower at the song's end, where they have stopped)
      final glide = reducedMotion ? 1.0 : sstep(0, 1, into / glideSec);
      final sh = stack.shiftAt(ca) + (stack.shiftAt(idx) - stack.shiftAt(ca)) * glide;
      ya = yb = frame.winTop + sh - g - hdp(i) * sR;
    }
    if (ya.isNaN && yb.isNaN) continue;
    final cur = rel == 0 ? e : (rel == -1 ? 1 - e : 0.0);
    final sc = sR + (1 - sR) * cur;
    double y;
    if (ya.isNaN) {
      y = yb + 30 * (1 - e);
    } else if (yb.isNaN) {
      y = ya - 30 * e;
    } else {
      y = ya + (yb - ya) * e;
    }
    if (rel == -currentSlot && !carried && !ya.isNaN && !yb.isNaN) {
      final x = reducedMotion ? 1.0 : math.min(1.0, into / glideSec);
      y = ya + (yb - ya) * (1 - (1 - x) * (1 - x));
    }
    var enP = 0.0;
    var opIn = 1.0;
    if (rel > frame.ahead) continue;
    if (rel >= 1) {
      final limit = frame.wholePhraseEntry ? emerge - hdp(i) * sR : emerge;
      final wasIn = ya < limit;
      if (!(yb < limit)) continue;
      var age = double.infinity;
      if (carried) {
        if (!wasIn) opIn = e;
      } else if (!wasIn) {
        age = into;
      } else {
        for (var m = 1; m <= 2; m++) {
          final sb = stack.at(idx - m, i);
          final sa = stack.at(idx - m - 1, i);
          if (sb < limit && !(sa < limit)) {
            age = since(idx - m);
            break;
          }
        }
      }
      if (!reducedMotion && age < FocusInkParams.enDur) {
        final x = age / FocusInkParams.enDur;
        enP = math.pow(1 - sstep(0, 1, x), 1.3).toDouble();
        opIn = sstep(0, 0.25, x);
      }
      if (frame.wholePhraseEntry) {
        // While scrolling, keep the entire incoming block together until it clears the title.
        opIn *= sstep(0, focusTitleRunOn, frame.winBottom - y - hdp(i) * sR);
      }
    } else if (rel == 0 && frame.ahead == 0 && idx >= 1 && !reducedMotion && into < FocusInkParams.enDur) {
      // no line waits below: the new current one gathers out of the pool as it becomes current
      final x = into / FocusInkParams.enDur;
      enP = math.pow(1 - sstep(0, 1, x), 1.3).toDouble();
      opIn = sstep(0, 0.25, x);
    } else if (rel == 0 && frame.wholePhraseEntry && !(ya < emerge - hdp(i) * sR)) {
      // A line too tall to wait above the title becomes the current one from out of sight: it shows as
      // it clears the title on its way up, never across it (and once it has come to rest).
      final clear = frame.winBottom - (y - room.lift) - hdp(i) * sc;
      opIn = math.max(sstep(0, focusTitleRunOn, clear), sstep(0.9, 1, e));
    }
    final leaves = rel <= -currentSlot && !carried;
    var soak = leaves ? (reducedMotion ? 1.0 : math.min(1.0, tsince / exitDuration)) : 0.0;
    var start = leaves ? (reducedMotion ? 1.0 : sstep(0, 0.16, tsince)) : 0.0;
    var exitOn = leaves;
    // carried, the topmost line fades as it goes: at the end of its slide it is as gone as an exit
    if (carried && rel == -currentSlot) opIn *= 1 - e;
    var trEn = false;
    final stg = ((rel + 1) * 0.09).clamp(0.0, 0.45);
    if (track.old && track.m > 0) {
      soak = math.max(soak, sstep(stg, stg + 0.55, track.m));
      start = math.max(start, sstep(0, 0.12, track.m));
      exitOn = true;
    } else if (track.incoming && rel >= -frame.history) {
      enP = math.max(enP, math.pow(sstep(0, 1 - stg, track.m), 1.2).toDouble());
      opIn = math.min(opIn, 1 - sstep(0.3, 1, track.m));
      trEn = true;
    }
    var advX = 0.0;
    var advY = 0.0;
    if (exitOn && !reducedMotion) {
      advX = frame.dir * FocusInkParams.exitDrift * (1 - (1 - soak) * (1 - soak));
      advY = 10 * soak;
    }
    if (enP > 0) {
      advX = frame.dir * FocusInkParams.enDrift * enP;
      advY = 16 * enP;
    }
    if (rel < 0) opIn *= 1 - stack.room(i + 1, controlsShown).drop * (rel == -1 ? e : 1);
    y -= room.lift;
    if (y > frame.winBottom + 10) continue;
    final pos = i - (idx - 1 + e);
    final moving = e < 1 || (rel == -currentSlot && into < glideSec) || enP > 0 || ya.isNaN != yb.isNaN;
    out.add(
      FocusLineState(
        index: i,
        rel: rel,
        cur: cur,
        scale: sc,
        y: y,
        yCenter: y + hdp(i) * sc / 2,
        soak: soak,
        start: start,
        entry: enP,
        opacityIn: opIn,
        advX: advX,
        advY: advY,
        exitOn: exitOn,
        trackEntry: trEn,
        tone: focusTone((pos - 1).abs(), cur, frame.edgeFade),
        pos: pos,
        moving: moving && !reducedMotion,
        stirStrength: exitOn ? sstep(0.5, 1.5, clock._interval(i + currentSlot)) : cadence,
        arrival: rel == 0 && !reducedMotion ? math.min(1, into / math.min(span, 1.65)) : 0,
      ),
    );
  }
  return whole ? focusWholeLines(out, metrics, frame.withRoom(room), controlsShown) : out;
}

/// The lines where they are drawn, after every move. In a single column a line that would cross the
/// shown controls' edge, or run up onto the cover, fades as a whole and is never sliced through its
/// glyphs. Beside a cover the column's own ends do the same.
List<FocusLineState> focusWholeLines(
  List<FocusLineState> lines,
  List<FocusLineMetric> metrics,
  FocusLyricFrame frame,
  double controlsShown,
) {
  FocusLineMetric? metricOf(FocusLineState l) => l.index >= 0 && l.index < metrics.length ? metrics[l.index] : null;
  if (frame.edgeFade > 0) {
    return [
      for (final l in lines)
        if (metricOf(l) case final m?) l.copyWith(edge: _columnEdge(l, m, frame)) else l,
    ];
  }
  final limit = frame.row1 - FocusInkParams.lyricCutGap;
  double gateTo(double end) => limit.isFinite ? sstep(0, end, controlsShown) : 0;
  final gate = gateTo(_controlsGate);
  // (the current line is on its way clear by then: it thins as it passes, and is never away)
  final sungGate = gateTo(0.7);
  final highest = frame.topGone.isFinite ? math.min(frame.winTop, frame.topGone + focusLeaveFade) : double.nan;
  FocusLineState wholeLine(FocusLineState l) {
    final m = metricOf(l);
    if (m == null) return l;
    var k = 1.0;
    if (gate > 0) {
      final spare = limit - (l.y + m.heightDp * l.scale);
      // the one sung comes up (or stays) as soon as it is off the keys, the others once well clear
      final sung = sstep(-FocusInkParams.lyricCutGap * 0.7, 0, spare);
      final other = sstep(0, _lineClear, spare);
      k = 1 - (gate + (sungGate - gate) * l.cur) * (1 - (other + (sung - other) * l.cur));
    }
    // (the current one has its room, the cover's foot gives way, not once its song is leaving; a
    // leaving line goes with its own first row)
    if ((l.rel != 0 || l.set == 1) && highest.isFinite) {
      final from = l.exitOn ? frame.topGone : highest - focusLeaveFade;
      final to = l.exitOn ? frame.winTop : highest;
      k *= sstep(from, to, l.y);
    }
    return k >= 1 ? l : l.copyWith(opacityIn: l.opacityIn * k);
  }

  return [for (final l in lines) wholeLine(l)];
}

/// How much of [line] the two-column window's ends leave: its long fade toward the foot, taken where
/// the last row stands and laid over the whole line; and at the top the same by the first row.
double _columnEdge(FocusLineState line, FocusLineMetric metric, FocusLyricFrame frame) {
  final height = metric.heightDp * line.scale;
  final foot = line.y + height;
  final inside = sstep(0, _edgeIn, frame.winBottom - foot);
  final [gone, length] = focusLyricFadeLine(frame);
  final lastRow = foot - math.min(height, frame.rowDp * line.scale) / 2;
  final down = 1 - sstep(gone - length, gone, lastRow);
  final top = math.max(frame.winTop - lyricTopFadeGap, 0.0);
  final up = sstep(top, math.min(top + lyricTopFade, frame.winTop), line.y);
  final other = down * inside * up;
  // (one taller than the window has nowhere to be whole: it stays)
  final double sung;
  if (metric.heightDp > frame.winBottom - frame.winTop) {
    sung = 1;
  } else {
    final wholeAt = math.max(frame.winTop - FocusInkParams.gap - 2, top + 1);
    sung = inside * sstep(top, wholeAt, line.y);
  }
  return other + (sung - other) * line.cur;
}

/// A line is wholly there this far inside the column's foot.
const double _edgeIn = 8;

/// The new line is the main disturbance. Older ink diffuses more gently above it.
List<FocusStir> focusStirs(
  List<FocusLineState> lines,
  List<FocusLineMetric> metrics,
  FocusLyricFrame frame, {
  required bool trackOn,
}) {
  const sR = _LyricStack.sR;
  const size = FocusInkParams.stirSize;
  final current = lines.where((l) => l.rel == 0).firstOrNull;
  // A wrapped block may reveal several phrases together. Give only the lowest one a swell.
  final incoming = lines.where((l) => l.rel > 0 && l.entry > 0 && !l.trackEntry && l.opacityIn > 0).lastOrNull;
  final budget = trackOn || (current != null && current.stirStrength < .5) ? 2 : 3;
  final stirs = <FocusStir>[];
  if (current != null && current.arrival > 0 && current.arrival < 1) {
    final metric = metrics[current.index];
    final width = math.max(metric.widthDp, 64.0);
    final phase = current.arrival;
    final envelope = sstep(0, .24, phase) * (1 - sstep(.24, 1, phase));
    // A stable origin per phrase, including when seeking back into the same line.
    final origin = (current.index * 0.618034 + 0.19) % 1;
    final drift = (0.5 - origin) * 0.6 * phase;
    final lift = math.sin(current.index * 2.17);
    stirs.add(
      FocusStir(
        cx: frame.lyricX + width * (0.08 + origin * .84 + drift),
        cy: current.yCenter + (lift * 32 - 18 * phase) * frame.dir,
        rx: width * (.55 + .14 * origin) + 32,
        ry: metric.heightDp * .6 + 58 + lift * 12,
        amp: envelope * (.34 + 1.4 * current.stirStrength),
        soak: phase,
        seed: (current.index % 97) * 3.7,
      ),
    );
  }
  if (incoming != null && incoming.stirStrength >= .5) {
    final metric = metrics[incoming.index];
    final progress = 1 - incoming.entry;
    final width = metric.widthDp * incoming.scale;
    final origin = (incoming.index * .381966 + .31) % 1;
    final envelope = incoming.opacityIn * 4 * progress * (1 - progress);
    stirs.add(
      FocusStir(
        cx: frame.lyricX + width * (.15 + .7 * origin) + incoming.advX * .35,
        cy: incoming.yCenter + 18 * incoming.entry,
        rx: width * .42 + 24,
        ry: metric.heightDp * incoming.scale * .45 + 32,
        amp: .68 * envelope * incoming.stirStrength,
        soak: progress,
        seed: (incoming.index % 97) * 3.7 + 1.8,
      ),
    );
  }
  final leaving = [
    for (final l in lines)
      if (l.exitOn && l.soak < 1) l,
  ];
  for (final l in leaving.skip(math.max(0, leaving.length - (budget - stirs.length)))) {
    final m = metrics[l.index];
    final hw = math.max(60.0, m.widthDp * sR / 2);
    stirs.add(
      FocusStir(
        cx: frame.lyricX + hw + l.advX * 0.6,
        cy: l.yCenter + l.advY,
        rx: (hw + 30) * size,
        ry: (m.heightDp * sR / 2 + 34) * size,
        amp: l.stirStrength * FocusInkParams.stir * .32 * sstep(0, 0.12, l.soak) * math.pow(1 - l.soak, 1.4),
        soak: l.soak,
        seed: (l.index % 97) * 3.7,
      ),
    );
  }
  return stirs;
}

/// A line's box `[x, y, w, h]` (dp, screen): the glyph block padded by [FocusInkParams.pad]. A line at
/// rest sits on whole device pixels; a moving one is not snapped, so it glides without one-pixel steps.
List<double> focusLineBox(FocusLineState line, FocusLineMetric metric, FocusLyricFrame frame, double density) {
  const pad = FocusInkParams.pad;
  final s = line.scale;
  final x = frame.lyricX - pad * s;
  final y = line.yCenter - metric.heightDp * s / 2 - pad * s;
  return [
    line.moving ? x : roundHalfUp(x * density) / density,
    line.moving ? y : roundHalfUp(y * density) / density,
    (frame.lyricWidth + 2 * pad) * s,
    (metric.heightDp + 2 * pad) * s,
  ];
}

/// The quad a line draws in. A wet line: its padded box grown on the side its loose ink drifts to. A
/// still line: just its text, with a few dp of margin.
List<double> focusLineQuad(List<double> box, FocusLineState line, {FocusLineMetric? metric, FocusLyricFrame? frame}) {
  if (!(line.exitOn || line.entry > 0)) {
    if (metric == null || frame == null) return box;
    final s = line.scale;
    final pad = FocusInkParams.pad * s;
    final w = (math.min(metric.widthDp, frame.lyricWidth) + 8) * s;
    return [box[0] + pad - 4 * s, box[1] + pad - 6 * s, w, metric.heightDp * s + 12 * s];
  }
  final advL = math.max(0.0, -line.advX) * 1.55 + (line.advX < 0 ? 48 : 0);
  final advR = math.max(0.0, line.advX) * 1.55;
  return [box[0] - 10 - advL, box[1] - 26, box[2] + 10 + advL + advR + 48, box[3] + 56];
}

/// Where the song's last line rests above the window's bottom: clear of the long fade's faintest part.
const double focusEndTail = 56;

/// How far down the window's lines go so the song's last row ends at [winEnd]: the current row's top
/// [rowTop] seated below [winTop], the last row's bottom at [endBottom]. 0 while the song runs on
/// below. Whole hundredths of a dp, as the list's own clamp takes whole pixels.
double focusEndShift(double winTop, double winEnd, double rowTop, double endBottom) {
  const k = 100;
  final seat = -roundHalfUp((rowTop - winTop) * k);
  final clamp = roundHalfUp((endBottom - rowTop) * k) - roundHalfUp((winEnd - winTop) * k);
  return (seat - math.min(seat, clamp)) / k;
}

/// How far a line is there to be read, for its ground: whole a little before the line is, gone as it
/// dries.
double _seen(FocusLineState l, [double? shown]) => math.min(2 * (shown ?? l.shown), 1) * (1 - sstep(0, 0.6, l.soak));

/// The bed's margin above the first line, its fade above that, and how deep it is.
const double focusBedMargin = 8;
const double focusBedFeather = 30;
const double focusBedDepth = 0.96;

/// How far the bed's edge wanders.
const double focusBedWander = 14;

/// The ink's bed under the lyrics: `[where it starts, where it is whole, how much of it there is]`. It
/// follows the lines as they move, and lets go of a leaving one as that dries. Null: no lines.
List<double>? focusInkBed(List<FocusLineState> lines, FocusLyricFrame frame) {
  var top = double.nan;
  var strength = 0.0;
  // from the lowest up: each line lifts the bed to itself as far as it is there to be read
  for (final l in lines.reversed) {
    // (a leaving line is gone within a few frames; the bed lets go of it at the pace it dries)
    final there = l.exitOn ? _seen(l, l.entryOp * l.edge) : _seen(l);
    if (there <= 0) continue;
    top = top.isNaN ? l.y : math.min(top, top + (l.y - top) * there);
    strength = math.max(strength, there);
  }
  if (top.isNaN) return null;
  // (a line gliding away takes no more of the cover along than the lines may stand on)
  if (frame.topGone.isFinite) top = math.max(top, math.min(frame.winTop, frame.topGone + focusLeaveFade));
  final whole = top - focusBedMargin;
  return [whole - focusBedFeather, whole, focusBedDepth * strength];
}

/// The line being sung: `[left, top, right, bottom, how much of it there is]`. Through a line change it
/// takes in both lines, each from its own middle outward. [old]: the leaving song's metrics. Null: none.
List<double>? focusSungBox(
  List<FocusLineState> lines,
  List<FocusLineMetric> metrics,
  List<FocusLineMetric> old,
  FocusLyricFrame frame,
) {
  double there(FocusLineState l) => l.cur * _seen(l);
  FocusLineMetric? metric(FocusLineState l) {
    final of = l.set == 1 ? old : metrics;
    return l.index >= 0 && l.index < of.length ? of[l.index] : null;
  }

  var sum = 0.0;
  var middle = 0.0;
  for (final l in lines) {
    if (metric(l) == null) continue;
    sum += there(l);
    middle += there(l) * l.yCenter;
  }
  if (sum <= 0.01) return null;
  middle /= sum;
  var top = middle;
  var bottom = middle;
  for (final l in lines) {
    final m = metric(l);
    if (m == null) continue;
    final share = math.min(there(l) * 2, 1.0);
    if (share <= 0) continue;
    final half = m.heightDp * l.scale / 2;
    top = math.min(top, middle + (l.yCenter - half - middle) * share);
    bottom = math.max(bottom, middle + (l.yCenter + half - middle) * share);
  }
  // a column's ground runs across the window; beside a cover it keeps to its side, and runs on past the
  // window's edge
  return [frame.edgeFade > 0 ? frame.lyricX : -1e4, top, 1e4, bottom, math.min(sum, 1)];
}

/// Lines [first]..[last], both included; empty where [last] < [first].
class FocusLineRange {
  const FocusLineRange(this.first, this.last);

  static const FocusLineRange empty = FocusLineRange(1, 0);

  final int first;
  final int last;

  bool get isEmpty => last < first;
  bool contains(int i) => i >= first && i <= last;

  /// Whether every line of [other] is in this range.
  bool holds(FocusLineRange other) => other.isEmpty || (contains(other.first) && contains(other.last));

  @override
  bool operator ==(Object other) =>
      other is FocusLineRange && ((isEmpty && other.isEmpty) || (first == other.first && last == other.last));

  @override
  int get hashCode => isEmpty ? 0 : Object.hash(first, last);

  @override
  String toString() => 'FocusLineRange($first..$last)';
}

/// The lines the glyphs must be there for: everything drawn, plus the next line.
FocusLineRange focusAtlasWindow(List<FocusLineState> lines, int lineCount) {
  if (lines.isEmpty || lineCount == 0) return FocusLineRange.empty;
  final lo = lines.map((l) => l.index).reduce(math.min);
  final hi = lines.map((l) => l.index).reduce(math.max) + 1;
  return FocusLineRange(math.max(lo, 0), math.min(hi, lineCount - 1));
}

/// The lines to have ready while the stack is carried to line [current].
FocusLineRange focusCarriedWindow(int current, {required int above, required int below, required int lineCount}) {
  final c = math.min(math.max(current, 0), math.max(0, lineCount - 1));
  return FocusLineRange(math.max(c - above - _carriedMargin, 0), math.min(c + below + _carriedMargin, lineCount - 1));
}

const int _carriedMargin = 2;

/// Lines that need the bold (current-size) glyphs: the current one, the one just sung, the next.
FocusLineRange focusBoldWindow(int current, int lineCount) =>
    FocusLineRange(math.max(current - 1, 0), math.min(current + 2, lineCount - 1));

/// One song's lines laid out at one column width: its clock and its rows. A re-lay of the same song
/// keeps the [key].
class FocusTrackLyrics extends FocusLineStarts {
  FocusTrackLyrics({
    required this.key,
    required List<double> starts,
    required this.layouts,
    this.columnWidthDp = double.nan,
  }) : metrics = [for (final l in layouts) l.metric],
       super(starts);

  /// [texts] laid out in a column [columnWidthDp] wide, at the type size [measure] measures at.
  factory FocusTrackLyrics.laidOut({
    required String key,
    required List<double> starts,
    required List<String> texts,
    required double columnWidthDp,
    required double activeSizeDp,
    required FocusTextMeasure measure,
  }) => FocusTrackLyrics(
    key: key,
    starts: starts,
    layouts: focusLayoutLines(texts, columnWidthDp, activeSizeDp, measure),
    columnWidthDp: columnWidthDp,
  );

  final String key;
  final List<FocusLineLayout> layouts;
  final double columnWidthDp;
  final List<FocusLineMetric> metrics;
}
