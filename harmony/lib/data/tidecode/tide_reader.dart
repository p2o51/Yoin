/// Reads one image, v2 then v1, for dark ink then light ink: the Dart port of Android :shared TideReader.kt, step for
/// step, so both read the same pictures (docs/tidecode-prototype.md has the comparison). Change one, change both.
///
/// v2 (the mark is the anchor):
///  a. the mark is searched once for both polarities: at every scale a 5 × 4 grid of cell means is correlated with the
///     mark's (upright and turned ±24°) through an integral image; places that pass are scored again on a 10 × 8 grid;
///  b. per candidate, ink spots only in the region the code can reach from it;
///  c. the code's direction: the angle whose field box (where the slots would be) holds the most spots;
///  d. the mark's pose by hill-climbing its correlation with the mark's point template;
///  e. the fit grows outwards from the mark's centre over the slots (similarity, affine, then homography), from three
///     scales × five turns about the pose; then the gates: the whole code inside the image, enough dots on slots, the
///     mark still there, the gaps paper; then RS with a tighter budget than v1.
///
/// v1 (rings), with a small and a large threshold window: ink components and the paper they enclose give ring
/// candidates; each plausible pair gives a similarity, the fit grows leftwards from it; the same kind of gates; RS.
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'package:flutter/foundation.dart' show mergeSort, visibleForTesting;

import 'tide_code.dart';
import 'tide_geometry.dart';
import 'tide_mark_template.dart';
import 'tide_rs.dart';

/// How hard [TideReader] looks. The default is for a still picture (shared, pasted or a screenshot): every place,
/// codes from 14 px tall, both formats, the 12 likeliest mark candidates per polarity.
final class TideReadOptions {
  const TideReadOptions({
    this.minCodePx = 14,
    this.v1 = true,
    this.v2 = true,
    this.maxMarks = 12,
    this.coarseStride = 0.12,
  });

  final double minCodePx;
  final bool v1;
  final bool v2;
  final int maxMarks;
  final double coarseStride;
}

/// A connected region of pixels.
final class _Comp {
  int area = 0;
  int minX = 1 << 30;
  int minY = 1 << 30;
  int maxX = -1;
  int maxY = -1;
  int sumX = 0;
  int sumY = 0;

  double get cx => sumX / area + 0.5;
  double get cy => sumY / area + 0.5;

  void add(int x, int y) {
    area++;
    if (x < minX) minX = x;
    if (y < minY) minY = y;
    if (x > maxX) maxX = x;
    if (y > maxY) maxY = y;
    sumX += x;
    sumY += y;
  }

  bool contains(_Comp o, int margin) =>
      minX + margin <= o.minX && minY + margin <= o.minY && maxX - margin >= o.maxX && maxY - margin >= o.maxY;
}

final class _Ring {
  const _Ring(this.x, this.y, this.diameter, this.score);
  final double x;
  final double y;
  final double diameter;
  final double score;
}

/// A spot where a dot may be: an ink component's centroid, or (area 0) a local darkness peak of the smoothed image.
/// Small codes' dots run together into one component; their peaks stay apart.
final class _Spot {
  const _Spot(this.x, this.y, this.area);
  final double x;
  final double y;
  final int area;
}

/// Each slot's dot or paper, how sure, and the two classes' levels.
final class _Bits {
  const _Bits(this.on, this.conf, this.ink, this.paper);
  final List<bool> on;
  final Float64List conf;
  final double ink;
  final double paper;
}

/// A place that looks like the mark: its centre (image px), px per design unit, ink polarity, angle (rad), score.
final class _MarkCand {
  const _MarkCand(this.x, this.y, this.s, this.angle, this.score, {required this.light});
  final double x;
  final double y;
  final double s;
  final bool light;
  final double angle;
  final double score;
}

/// The mark's pose: centre (image px), px per design unit, angle (rad), and its correlation there.
final class _Pose {
  const _Pose(this.x, this.y, this.s, this.a, this.score);
  final double x;
  final double y;
  final double s;
  final double a;
  final double score;
}

/// A fit grown from a mark pose: the transform and how many slots matched a dot.
final class _FitV2 {
  const _FitV2(this.t, this.matched);
  final TideTransform t;
  final int matched;
}

double _hypot(double x, double y) => math.sqrt(x * x + y * y);

/// Kotlin's Double.toInt: truncated, not-a-number 0, the far ends held (a wild fit's points can be anywhere).
int _toInt(double v) => v.isNaN ? 0 : v.clamp(-2147483648.0, 2147483647.0).toInt();

int _coerce(int v, int lo, int hi) => v < lo ? lo : (v > hi ? hi : v);

/// Kotlin's roundToInt for the positive sizes it is used on.
int _round(double v) => (v + 0.5).floor();

double _discArea(double diameter, double s) => math.pi * (diameter / 2 * s) * (diameter / 2 * s);

/// Spots bucketed on a coarse grid, so each hypothesis looks only at the spots near it.
final class _SpotIndex {
  _SpotIndex(List<_Spot> spots, int w, int h) : _cols = (w + _cell - 1) ~/ _cell, _rows = (h + _cell - 1) ~/ _cell {
    _cells = List.filled(_cols * _rows, null);
    for (final sp in spots) {
      final cx = _coerce(_toInt(sp.x / _cell), 0, _cols - 1);
      final cy = _coerce(_toInt(sp.y / _cell), 0, _rows - 1);
      (_cells[cy * _cols + cx] ??= []).add(sp);
    }
  }

  static const int _cell = 32;

  final int _cols;
  final int _rows;
  late final List<List<_Spot>?> _cells;

  /// The spots in the box, those of at most [maxArea].
  List<_Spot> within(double minX, double maxX, double minY, double maxY, double maxArea) {
    final out = <_Spot>[];
    final x0 = _coerce(_toInt(minX / _cell), 0, _cols - 1);
    final x1 = _coerce(_toInt(maxX / _cell), 0, _cols - 1);
    final y0 = _coerce(_toInt(minY / _cell), 0, _rows - 1);
    final y1 = _coerce(_toInt(maxY / _cell), 0, _rows - 1);
    for (var cy = y0; cy <= y1; cy++) {
      for (var cx = x0; cx <= x1; cx++) {
        final cell = _cells[cy * _cols + cx];
        if (cell == null) continue;
        for (final sp in cell) {
          if (sp.x >= minX && sp.x <= maxX && sp.y >= minY && sp.y <= maxY && sp.area <= maxArea) out.add(sp);
        }
      }
    }
    return out;
  }
}

/// One hypothesis's spots on a fine grid (about a slot spacing per cell): each slot looks at its own cells only.
final class _LocalSpots {
  _LocalSpots(this.all, this._x0, this._y0, double cellSize) : _cell = math.max(2, cellSize) {
    var mx = 0;
    var my = 0;
    for (final sp in all) {
      mx = math.max(mx, _toInt((sp.x - _x0) / _cell));
      my = math.max(my, _toInt((sp.y - _y0) / _cell));
    }
    _cols = mx + 1;
    _rows = my + 1;
    _cells = List.filled(_cols * _rows, null);
    for (final sp in all) {
      final k =
          _coerce(_toInt((sp.y - _y0) / _cell), 0, _rows - 1) * _cols +
          _coerce(_toInt((sp.x - _x0) / _cell), 0, _cols - 1);
      (_cells[k] ??= []).add(sp);
    }
  }

  final List<_Spot> all;
  final double _x0;
  final double _y0;
  final double _cell;
  late final int _cols;
  late final int _rows;
  late final List<List<_Spot>?> _cells;

  /// The nearest dot-sized spot (a dot there would cover [area]) less than [r] from (x, y).
  _Spot? nearest(double x, double y, double r, double area) {
    final cx0 = math.max(0, _toInt((x - r - _x0) / _cell));
    final cx1 = math.min(_cols - 1, _toInt((x + r - _x0) / _cell));
    final cy0 = math.max(0, _toInt((y - r - _y0) / _cell));
    final cy1 = math.min(_rows - 1, _toInt((y + r - _y0) / _cell));
    _Spot? best;
    var bestD = r;
    for (var cy = cy0; cy <= cy1; cy++) {
      for (var cx = cx0; cx <= cx1; cx++) {
        final cell = _cells[cy * _cols + cx];
        if (cell == null) continue;
        for (final c in cell) {
          if (c.area > 0 && (c.area < 0.25 * area || c.area > 2.5 * area + 3)) continue;
          final d = _hypot(c.x - x, c.y - y);
          if (d < bestD) {
            bestD = d;
            best = c;
          }
        }
      }
    }
    return best;
  }
}

final class TideReader {
  TideReader(this._image, [this._options = const TideReadOptions()])
    : _w = _image.width,
      _h = _image.height,
      _smooth = _blur121(_image) {
    // Sums modulo 2³²: a window's own sum always fits.
    final stride = _w + 1;
    _integral = Uint32List(stride * (_h + 1));
    for (var y = 0; y < _h; y++) {
      var row = 0;
      for (var x = 0; x < _w; x++) {
        row += _smooth[y * _w + x];
        _integral[(y + 1) * stride + x + 1] = _integral[y * stride + x + 1] + row;
      }
    }
  }

  final TideGray _image;
  final TideReadOptions _options;
  final int _w;
  final int _h;

  /// Luma after a [1 2 1]² blur: thresholding sees less noise.
  final Uint8List _smooth;
  late final Uint32List _integral;

  /// Test hook: the reader's steps, as text.
  @visibleForTesting
  static void Function(String line)? trace;

  static const int _delta = 10;
  static const int _smallRadius = 4;
  static const int _maxAdjacent = 16;
  static const int _maxPairs = 48;
  static const double _maxGapInk = 0.4;
  static const double _minDotPx = 1.3;
  static const double _minContrast = 10;
  static const double _anchorReach = 4;
  static const List<double> _growFrom = [130, 90, 50, -1];
  static const double _growReach = 0.42;
  static const List<double> _tighten = [0.35, 0.28];
  static const int _minMatched = 12;
  static const double _slotSpacing = 8.4;
  static const double _levelSigma = 18;
  static const double _sampleRadius = 0.3;
  static const double _prior = 0.5;
  static const List<int> _dx4 = [1, -1, 0, 0];
  static const List<int> _dy4 = [0, 0, 1, -1];

  static final double _ringDistance = _hypot(
    TideCode.ringLowerX - TideCode.ringUpperX,
    TideCode.ringLowerY - TideCode.ringUpperY,
  );
  static const double _ringInner = TideCode.ringOuterDiameter - 2 * TideCode.ringStroke;

  // v2 (the mark): the search, then the fit and its gates.
  static const double _scaleStep = 1.12;
  static const double _minCellSd = 4;
  static const double _coarseMin = 0.5;
  static const double _fineMin = 0.45;
  static const double _markMin = 0.4;
  static const double _verifyMin = 0.35;
  static const double _fieldFrom = 34;
  static const double _fieldTo = 189;
  static const List<double> _v2Scales = [1, 1.05, 0.95];

  /// Turns (degrees) tried about the mark's pose; the fits that match the most dots are read.
  static const List<double> _v2Turns = [0, -4, 4, -8, 8];

  /// v2's code box in v1's coordinates (the slots' frame): the mark's box first.
  static const double _v2Left = -TideCode.v2Shift;
  static const double _v2Right = TideCode.v2Width - TideCode.v2Shift;

  /// The mark's centre in the slots' frame.
  static const double _markX = TideMarkTemplate.cx - TideCode.v2Shift;
  static const double _markY = TideCode.markTop + TideMarkTemplate.cy;

  /// Slots within these distances of the mark's centre (design units) join the fit stage by stage.
  static const List<double> _growV2 = [44, 64, 89, 119, 154, -1];

  /// v2's RS budget, 2·errors + erasures ≤ 3 (v1: 4): a mark candidate is any blob of the mark's shape, so v2 hands RS
  /// more garbage per image than v1's ring pairs; each try must be much less likely to pass by chance.
  static const int v2Budget = 3;

  TideCodeReading? read() {
    // A mostly dark picture more likely carries light ink: try that first (only the order changes).
    var sum = 0;
    for (final v in _smooth) {
      sum += v;
    }
    final darkPicture = sum / _smooth.length < 80;
    final marks = _options.v2 ? _markCandidates() : const <_MarkCand>[];
    for (final light in [darkPicture, !darkPicture]) {
      for (final (rank, c) in marks.where((m) => m.light == light).indexed) {
        final reading = _readMark(c, light);
        if (reading != null) {
          trace?.call('found mark rank=$rank');
          return reading;
        }
      }
      if (!_options.v1) continue;
      for (final radius in [_smallRadius, _coerce(math.max(_w, _h) ~/ 50, 8, 24)]) {
        final reading = _readPolarity(light, radius);
        if (reading != null) return reading;
      }
    }
    return null;
  }

  // ── Ink ────────────────────────────────────────────────────────────────────────────────────────────────

  /// The sum of [_smooth] over [x0, x1) × [y0, y1).
  int _sum(int x0, int y0, int x1, int y1) {
    final a = y0 * (_w + 1);
    final b = y1 * (_w + 1);
    return (_integral[b + x1] - _integral[a + x1] - _integral[b + x0] + _integral[a + x0]) & 0xFFFFFFFF;
  }

  /// Ink (1) or not inside [x0, x1) × [y0, y1): the local mean over [radius] minus [_delta].
  Uint8List _ink(bool light, int radius, int x0, int y0, int x1, int y1) {
    final rw = x1 - x0;
    final ink = Uint8List(rw * (y1 - y0));
    for (var y = y0; y < y1; y++) {
      final ya = math.max(0, y - radius);
      final yb = math.min(_h, y + radius + 1);
      for (var x = x0; x < x1; x++) {
        final xa = math.max(0, x - radius);
        final xb = math.min(_w, x + radius + 1);
        final mean = _sum(xa, ya, xb, yb) / ((xb - xa) * (yb - ya));
        final v = _smooth[y * _w + x];
        if (light ? v > mean + _delta : v < mean - _delta) ink[(y - y0) * rw + (x - x0)] = 1;
      }
    }
    return ink;
  }

  /// The darkness peaks of the ink inside the region [ink] covers (its top-left (x0, y0), [rw] × [rh]).
  void _peaks(Uint8List ink, bool light, int x0, int y0, int rw, int rh, List<_Spot> out) {
    final w = _w;
    final flip = light ? 255 : 0;
    int v(int i) => _smooth[i] ^ flip;
    for (var y = math.max(1, y0); y < math.min(_h - 1, y0 + rh); y++) {
      for (var x = math.max(1, x0); x < math.min(w - 1, x0 + rw); x++) {
        if (ink[(y - y0) * rw + (x - x0)] == 0) continue;
        final i = y * w + x;
        final c = v(i);
        // strict against later neighbours, non-strict against earlier ones: one peak per plateau
        if (v(i - w - 1) < c || v(i - w) < c || v(i - w + 1) < c || v(i - 1) < c) continue;
        if (v(i + 1) <= c || v(i + w - 1) <= c || v(i + w) <= c || v(i + w + 1) <= c) continue;
        final l = v(i - 1), r = v(i + 1), u = v(i - w), d = v(i + w);
        final ox = l + r - 2 * c > 0 ? 0.5 * (l - r) / (l + r - 2 * c) : 0.0;
        final oy = u + d - 2 * c > 0 ? 0.5 * (u - d) / (u + d - 2 * c) : 0.0;
        out.add(_Spot(x + 0.5 + ox.clamp(-0.5, 0.5), y + 0.5 + oy.clamp(-0.5, 0.5), 0));
      }
    }
  }

  // ── v1, 1–2: components and ring candidates ────────────────────────────────────────────────────────────

  TideCodeReading? _readPolarity(bool light, int radius) {
    final w = _w, h = _h, n = _w * _h;
    final ink = _ink(light, radius, 0, 0, w, h);
    final label = Int32List(n)..fillRange(0, n, -1);
    final comps = <_Comp>[];
    final stack = Int32List(n);
    for (var start = 0; start < n; start++) {
      if (ink[start] == 0 || label[start] >= 0) continue;
      final c = _Comp();
      final id = comps.length;
      comps.add(c);
      var sp = 0;
      stack[sp++] = start;
      label[start] = id;
      while (sp > 0) {
        final p = stack[--sp];
        final px = p % w;
        final py = p ~/ w;
        c.add(px, py);
        for (var qy = math.max(0, py - 1); qy <= math.min(h - 1, py + 1); qy++) {
          for (var qx = math.max(0, px - 1); qx <= math.min(w - 1, px + 1); qx++) {
            final q = qy * w + qx;
            if (ink[q] != 0 && label[q] < 0) {
              label[q] = id;
              stack[sp++] = q;
            }
          }
        }
      }
    }

    final rings = <_Ring>[];
    final seen = Uint8List(n);
    for (var start = 0; start < n; start++) {
      if (ink[start] != 0 || seen[start] != 0) continue;
      final hole = _Comp();
      var border = false;
      final adjacent = <int>[];
      var sp = 0;
      stack[sp++] = start;
      seen[start] = 1;
      while (sp > 0) {
        final p = stack[--sp];
        final px = p % w;
        final py = p ~/ w;
        hole.add(px, py);
        if (px == 0 || py == 0 || px == w - 1 || py == h - 1) border = true;
        for (var k = 0; k < 4; k++) {
          final qx = px + _dx4[k];
          final qy = py + _dy4[k];
          if (qx < 0 || qy < 0 || qx >= w || qy >= h) continue;
          final q = qy * w + qx;
          if (ink[q] != 0) {
            final l = label[q];
            if (adjacent.length < _maxAdjacent && !adjacent.contains(l)) adjacent.add(l);
          } else if (seen[q] == 0) {
            seen[q] = 1;
            stack[sp++] = q;
          }
        }
      }
      if (border) continue;
      final ring = _ringOf(hole, [for (final l in adjacent) comps[l]]);
      if (ring != null) rings.add(ring);
    }
    trace?.call('light=$light radius=$radius rings=${rings.length}');
    if (rings.length < 2) return null;
    final spots = [for (final c in comps) _Spot(c.cx, c.cy, c.area)];
    _peaks(ink, light, 0, 0, w, h, spots);
    return _tryPairs(rings, _SpotIndex(spots, w, h), light);
  }

  _Ring? _ringOf(_Comp hole, List<_Comp> adjacent) {
    final bw = hole.maxX - hole.minX + 1;
    final bh = hole.maxY - hole.minY + 1;
    final long = math.max(bw, bh);
    if (hole.area < 3 || bw < 2 || bh < 2) return null;
    if (long > math.max(_w, _h) ~/ 3) return null;
    if (long / math.min(bw, bh) > 2.5) return null;
    if (hole.area / (bw * bh) < 0.3) return null;
    _Comp? outer;
    var dot = false;
    final bx = (hole.minX + hole.maxX + 1) / 2;
    final by = (hole.minY + hole.maxY + 1) / 2;
    // The filled hole (paper + anything inside it, e.g. the centre dot): its centroid is the ring's centre.
    var area = hole.area.toDouble();
    var sumX = hole.sumX + 0.5 * hole.area;
    var sumY = hole.sumY + 0.5 * hole.area;
    for (final c in adjacent) {
      if (c.contains(hole, 1)) {
        if (outer == null || c.area < outer.area) outer = c;
      } else if (hole.contains(c, 0)) {
        area += c.area;
        sumX += c.sumX + 0.5 * c.area;
        sumY += c.sumY + 0.5 * c.area;
        if (_hypot(c.cx - bx, c.cy - by) < 0.15 * (bw + bh)) dot = true;
      }
    }
    if (outer == null) return null;
    var cx = sumX / area;
    var cy = sumY / area;
    var score = dot ? 2.0 : 1.0;
    final ow = (outer.maxX - outer.minX + 1) / bw;
    final oh = (outer.maxY - outer.minY + 1) / bh;
    if (ow >= 1.2 && ow <= 2.4 && oh >= 1.2 && oh <= 2.4) {
      // An isolated ring: its stroke's centroid is more precise still (many more pixels).
      score += 1;
      cx = (cx + outer.cx) / 2;
      cy = (cy + outer.cy) / 2;
    }
    return _Ring(cx, cy, 2 * math.sqrt(area / math.pi), score);
  }

  // ── v1, 3–6: hypotheses ────────────────────────────────────────────────────────────────────────────────

  TideCodeReading? _tryPairs(List<_Ring> rings, _SpotIndex spots, bool light) {
    final designQ = _ringDistance / _ringInner;
    final pairs = <(_Ring, _Ring, double)>[];
    for (var i = 0; i < rings.length; i++) {
      for (var j = i + 1; j < rings.length; j++) {
        final a = rings[i];
        final b = rings[j];
        if (math.max(a.diameter, b.diameter) / math.min(a.diameter, b.diameter) > 1.8) continue;
        final q = _hypot(a.x - b.x, a.y - b.y) / ((a.diameter + b.diameter) / 2);
        if (q < designQ * 0.6 || q > designQ * 1.8) continue;
        pairs.add((a, b, a.score + b.score - 2 * math.log(q / designQ).abs()));
      }
    }
    mergeSort(pairs, compare: (a, b) => b.$3.compareTo(a.$3));
    for (final (rank, (a, b, _)) in pairs.take(_maxPairs).indexed) {
      final reading = _readAt(a, b, spots, light) ?? _readAt(b, a, spots, light);
      if (reading != null) {
        trace?.call('found pair rank=$rank');
        return reading;
      }
    }
    return null;
  }

  /// The spots a code placed by [t] (px per unit [s]) could use as dots: those in its box, with room for tilt.
  _LocalSpots _near(_SpotIndex spots, TideTransform t, double s, double left, double right, double width) {
    final xs = [t.x(left, 0), t.x(right, 0), t.x(right, TideCode.height), t.x(left, TideCode.height)];
    final ys = [t.y(left, 0), t.y(right, 0), t.y(right, TideCode.height), t.y(left, TideCode.height)];
    final pad = 0.25 * width * s;
    final minX = xs.reduce(math.min) - pad;
    final maxX = xs.reduce(math.max) + pad;
    final minY = ys.reduce(math.min) - pad;
    final maxY = ys.reduce(math.max) + pad;
    final maxArea = 6 * _discArea(TideCode.dotDiameter, s) + 4;
    return _LocalSpots(spots.within(minX, maxX, minY, maxY, maxArea), minX, minY, _slotSpacing * s);
  }

  TideCodeReading? _readAt(_Ring upper, _Ring lower, _SpotIndex spots, bool light) {
    final t0 = TideTransform.similarity(
      TideCode.ringUpperX,
      TideCode.ringUpperY,
      TideCode.ringLowerX,
      TideCode.ringLowerY,
      upper.x,
      upper.y,
      lower.x,
      lower.y,
    );
    final s = _hypot(upper.x - lower.x, upper.y - lower.y) / _ringDistance;
    if (s * TideCode.dotDiameter < _minDotPx) return null;
    final local = _near(spots, t0, s, 0, TideCode.width, TideCode.width);

    final src = [(TideCode.ringUpperX, TideCode.ringUpperY), (TideCode.ringLowerX, TideCode.ringLowerY)];
    final dst = [(upper.x, upper.y), (lower.x, lower.y)];

    // Grow the fit leftwards from the rings: the similarity is right near the rings, so match the slots there first,
    // refit, and reach further each stage. This follows a tilt's shear and perspective.
    var t = t0;
    var matched = 0;
    for (final (stage, from) in _growFrom.indexed) {
      final m = _matches(t, local, _growReach, (x, y) => x >= from);
      t = _fit(src, dst, m, homography: stage >= 2) ?? t;
      matched = m.length;
    }
    for (final reach in _tighten) {
      final m = _matches(t, local, reach);
      t = _fit(src, dst, m, homography: true) ?? t;
      matched = m.length;
    }
    // The lead dot is always printed: none where the fit puts it, no code.
    final ax = t.x(TideCode.anchorX, TideCode.anchorY);
    final ay = t.y(TideCode.anchorX, TideCode.anchorY);
    final sa = t.scaleAt(TideCode.anchorX, TideCode.anchorY);
    final anchorArea = _discArea(TideCode.anchorDiameter, sa);
    _Spot? anchor;
    var anchorD = _anchorReach * sa;
    for (final c in local.all) {
      if (c.area != 0 && (c.area < 0.3 * anchorArea || c.area > 4 * anchorArea + 4)) continue;
      final d = _hypot(c.x - ax, c.y - ay);
      if (d < anchorD) {
        anchorD = d;
        anchor = c;
      }
    }
    if (anchor == null) return null;
    src.add((TideCode.anchorX, TideCode.anchorY));
    dst.add((anchor.x, anchor.y));
    t = _fit(src, dst, _matches(t, local, _tighten.last), homography: true) ?? t;

    // Gates before RS, so background clutter rarely reaches the check.
    if (!_inside(t, 0, TideCode.width) || matched < _minMatched) return null;
    final bits = _sampleClear(t, light, _gapPoints);
    if (bits == null) return null;
    // Errors only (≤ 2): erasures never made a read on the real-image bench but are the likeliest to pass garbage.
    final decoded = TideRs.decode(TideCode.bitsToSymbols(bits.on, TideFormat.v1));
    if (decoded == null) return null;
    return _reading(decoded, t, light, TideFormat.v1, 0, TideCode.width);
  }

  TideCodeReading _reading(
    TideRsDecoded decoded,
    TideTransform t,
    bool light,
    TideFormat format,
    double left,
    double right,
  ) => TideCodeReading(
    id: TideCode.idOf(decoded.codeword),
    lightInk: light,
    correctedSymbols: decoded.errors,
    erasedSymbols: decoded.erasures,
    corners: [
      for (final (x, y) in [(left, 0.0), (right, 0.0), (right, TideCode.height), (left, TideCode.height)]) ...[
        t.x(x, y),
        t.y(x, y),
      ],
    ],
    format: format,
  );

  /// The fixed points ([src] → [dst]) plus [matched] slot dots → homography or affine, the code box
  /// ([left]..[right]) still a box; null when neither is.
  TideTransform? _fit(
    List<(double, double)> src,
    List<(double, double)> dst,
    List<(int, _Spot)> matched, {
    required bool homography,
    double left = 0,
    double right = TideCode.width,
  }) {
    final s = [...src, for (final (i, _) in matched) (TideCode.slotX(i), TideCode.slotY(i))];
    final d = [...dst, for (final (_, spot) in matched) (spot.x, spot.y)];
    if (homography && s.length >= 12) {
      final t = TideTransform.homography(s, d);
      if (t != null && t.isSane(left, right)) return t;
    }
    final t = TideTransform.affine(s, d);
    return t != null && t.isSane(left, right) ? t : null;
  }

  bool _inside(TideTransform t, double left, double right) {
    for (final (x, y) in [(left, 0.0), (right, 0.0), (right, TideCode.height), (left, TideCode.height)]) {
      final px = t.x(x, y);
      final py = t.y(x, y);
      if (px < 0 || py < 0 || px > _w || py > _h) return false;
    }
    return true;
  }

  /// Slots (those [wanted]) with a dot-sized blob within [reach] (× slot spacing) of where [t] puts them.
  List<(int, _Spot)> _matches(
    TideTransform t,
    _LocalSpots local,
    double reach, [
    bool Function(double x, double y)? wanted,
  ]) {
    final out = <(int, _Spot)>[];
    for (var i = 0; i < TideCode.slotCount; i++) {
      final sx = TideCode.slotX(i);
      final sy = TideCode.slotY(i);
      if (wanted != null && !wanted(sx, sy)) continue;
      final si = t.scaleAt(sx, sy);
      final area = _discArea(TideCode.dotDiameter, si);
      final best = local.nearest(t.x(sx, sy), t.y(sx, sy), reach * _slotSpacing * si, area);
      if (best != null) out.add((i, best));
    }
    return out;
  }

  /// [_sample], when the gaps between the slots ([gaps]) are paper.
  _Bits? _sampleClear(TideTransform t, bool light, Float64List gaps) {
    final bits = _sample(t, light);
    if (bits == null) return null;
    final gapInk = _gapInk(t, light, bits, gaps);
    trace?.call('gapInk=$gapInk');
    if (gapInk > _maxGapInk) return null;
    trace?.call('bits');
    return bits;
  }

  /// Each slot's darkness against its neighbourhood's light (paper) and dark (ink) levels.
  _Bits? _sample(TideTransform t, bool light) {
    const count = TideCode.slotCount;
    final v = Float64List(count);
    for (var i = 0; i < count; i++) {
      final sx = TideCode.slotX(i);
      final sy = TideCode.slotY(i);
      final px = t.x(sx, sy);
      final py = t.y(sx, sy);
      final r = _sampleRadius * TideCode.dotDiameter * t.scaleAt(sx, sy);
      var sum = _bilinear(_image.luma, px, py);
      for (var k = 0; k < 6; k++) {
        final a = k * math.pi / 3;
        sum += _bilinear(_image.luma, px + r * math.cos(a), py + r * math.sin(a));
      }
      final value = sum / 7;
      v[i] = light ? 255 - value : value;
    }
    // Two classes (dot / paper), each with its own level that may drift across the code (gradients, a busy cover):
    // start from one global split, then judge each slot against the nearby slots' class means.
    final split = _otsu(Float64List.fromList(v)..sort());
    var on = [for (final x in v) x < split];
    final conf = Float64List(count);
    final spans = Float64List(count);
    var inkAll = 0.0;
    var paperAll = 0.0;
    for (var round = 0; round < 3; round++) {
      final inkMean = _mean(v, on, true);
      final paperMean = _mean(v, on, false);
      if (inkMean == null || paperMean == null) return null;
      inkAll = inkMean;
      paperAll = paperMean;
      final next = List.filled(count, false);
      for (var i = 0; i < count; i++) {
        var ink = 0.0, inkW = 0.0, paper = 0.0, paperW = 0.0;
        for (var j = 0; j < count; j++) {
          final dx = TideCode.slotX(j) - TideCode.slotX(i);
          final dy = TideCode.slotY(j) - TideCode.slotY(i);
          final wt = math.exp(-(dx * dx + dy * dy) / (2 * _levelSigma * _levelSigma));
          if (on[j]) {
            ink += wt * v[j];
            inkW += wt;
          } else {
            paper += wt * v[j];
            paperW += wt;
          }
        }
        // A class with little weight nearby leans on its global mean.
        final lo = (ink + inkAll * _prior) / (inkW + _prior);
        final hi = (paper + paperAll * _prior) / (paperW + _prior);
        spans[i] = hi - lo;
        final z = hi - lo < 4 ? 0.5 : (v[i] - lo) / (hi - lo);
        next[i] = z < 0.5;
        conf[i] = (z - 0.5).abs();
      }
      on = next;
    }
    spans.sort();
    if (spans[count ~/ 2] < _minContrast) return null;
    return _Bits(on, conf, inkAll, paperAll);
  }

  /// The share of the code's gaps ([points]) that look like ink. A real code's gaps are paper; a hypothesis that
  /// landed on text or a picture has ink between its "slots".
  double _gapInk(TideTransform t, bool light, _Bits bits, Float64List points) {
    final span = bits.paper - bits.ink;
    if (span <= 0) return 1;
    var inked = 0;
    for (var k = 0; k < points.length; k += 2) {
      final x = points[k], y = points[k + 1];
      final raw = _bilinear(_image.luma, t.x(x, y), t.y(x, y));
      if (((light ? 255 - raw : raw) - bits.ink) / span < 0.5) inked++;
    }
    return inked / (points.length ~/ 2);
  }

  // ── v2: the mark is the anchor ─────────────────────────────────────────────────────────────────────────

  /// (a) The mark searched at every scale on cell means; the best [TideReadOptions.maxMarks] per polarity, apart.
  /// Scales stop where the whole code could no longer lie inside the image at any angle.
  List<_MarkCand> _markCandidates() {
    final raw = <_MarkCand>[];
    final sMax = math.min(
      math.min(_w / TideMarkTemplate.winW, _h / TideMarkTemplate.winH),
      _hypot(_w.toDouble(), _h.toDouble()) / TideCode.v2Width,
    );
    for (var s = _options.minCodePx / TideCode.height; s <= sMax; s *= _scaleStep) {
      _scanScale(s, raw);
    }
    mergeSort(raw, compare: (a, b) => b.score.compareTo(a.score));
    final kept = <_MarkCand>[];
    var dark = 0;
    var lit = 0;
    for (final c in raw) {
      if ((c.light ? lit : dark) >= _options.maxMarks) continue;
      bool close(_MarkCand k) =>
          k.light == c.light && _hypot(k.x - c.x, k.y - c.y) < 0.5 * TideCode.markSize * math.min(k.s, c.s);
      if (kept.any(close)) continue;
      kept.add(c);
      c.light ? lit++ : dark++;
    }
    return kept;
  }

  static Int32List _edges(int cells, double size) =>
      Int32List.fromList([for (var i = 0; i <= cells; i++) _round(i * size / cells)]);

  void _scanScale(double s, List<_MarkCand> out) {
    final w = _w, h = _h;
    final winW = TideMarkTemplate.winW * s;
    final winH = TideMarkTemplate.winH * s;
    final bw = _round(winW);
    final bh = _round(winH);
    if (bw + 2 >= w || bh + 2 >= h) return;
    final coarse = TideMarkTemplate.coarse;
    final fine = TideMarkTemplate.fine;
    final ccx = _edges(TideMarkTemplate.coarseCols, winW);
    final ccy = _edges(TideMarkTemplate.coarseRows, winH);
    final fcx = _edges(TideMarkTemplate.fineCols, winW);
    final fcy = _edges(TideMarkTemplate.fineRows, winH);
    final cv = Float64List(TideMarkTemplate.coarseCols * TideMarkTemplate.coarseRows);
    final fv = Float64List(TideMarkTemplate.fineCols * TideMarkTemplate.fineRows);
    final stride = math.max(2, _round(_options.coarseStride * winW));
    final half = math.max(1, stride ~/ 2);
    for (var by = 0; by + bh < h; by += stride) {
      for (var bx = 0; bx + bw < w; bx += stride) {
        final sd = _cellMeans(bx, by, ccx, ccy, cv);
        if (sd < _minCellSd) continue;
        var best = 0.0;
        var bestTurn = -1;
        for (var k = 0; k < coarse.length; k++) {
          final c = _corr(cv, coarse[k], sd);
          if (c.abs() > best.abs()) {
            best = c;
            bestTurn = k;
          }
        }
        if (best.abs() < _coarseMin) continue;
        // Fine: the best turn, at this place and half a stride around it.
        var fBest = 0.0;
        var fx = bx;
        var fy = by;
        for (var y = by - half; y <= by + half; y += half) {
          for (var x = bx - half; x <= bx + half; x += half) {
            if (x < 0 || y < 0 || x + bw >= w || y + bh >= h) continue;
            final fsd = _cellMeans(x, y, fcx, fcy, fv);
            if (fsd < _minCellSd) continue;
            final c = _corr(fv, fine[bestTurn], fsd);
            if (c * best > 0 && c.abs() > fBest.abs()) {
              fBest = c;
              fx = x;
              fy = y;
            }
          }
        }
        if (fBest.abs() < _fineMin) continue;
        out.add(
          _MarkCand(
            fx + (TideMarkTemplate.cx - TideMarkTemplate.winX0) * s,
            fy + (TideMarkTemplate.cy - TideMarkTemplate.winY0) * s,
            s,
            (bestTurn - 1) * TideMarkTemplate.turnDeg * math.pi / 180,
            fBest.abs(),
            light: fBest > 0,
          ),
        );
      }
    }
  }

  /// Fills [out] with the mean of each cell (edges [cx] × [cy] from (x0, y0)); returns the cell means' spread.
  double _cellMeans(int x0, int y0, Int32List cx, Int32List cy, Float64List out) {
    final cols = cx.length - 1;
    final rows = cy.length - 1;
    var sum = 0.0;
    var sumSq = 0.0;
    var k = 0;
    for (var j = 0; j < rows; j++) {
      final ya = y0 + cy[j];
      final yb = y0 + cy[j + 1];
      for (var i = 0; i < cols; i++) {
        final xa = x0 + cx[i];
        final xb = x0 + cx[i + 1];
        final area = (xb - xa) * (yb - ya);
        final double v = area <= 0
            ? _smooth[math.min(_h - 1, ya) * _w + math.min(_w - 1, xa)].toDouble()
            : _sum(xa, ya, xb, yb) / area;
        out[k++] = v;
        sum += v;
        sumSq += v * v;
      }
    }
    final variance = (sumSq - sum * sum / k) / k;
    return variance > 0 ? math.sqrt(variance) : 0;
  }

  /// Correlation of cell means [v] (spread [sd]) with a zero-mean unit-norm template [t]: + for light ink.
  static double _corr(Float64List v, Float64List t, double sd) {
    var dot = 0.0;
    for (var k = 0; k < v.length; k++) {
      dot += v[k] * t[k];
    }
    return dot / (sd * math.sqrt(v.length));
  }

  TideCodeReading? _readMark(_MarkCand c, bool light) {
    final s = c.s;
    if (s * TideCode.dotDiameter < _minDotPx) return null;
    // (b) The region the code can reach from this mark (tilted up to ±45°).
    final x0 = math.max(0, (c.x - 40 * s).toInt());
    final x1 = math.min(_w, (c.x + 210 * s).toInt());
    final y0 = math.max(0, (c.y - 150 * s).toInt());
    final y1 = math.min(_h, (c.y + 150 * s).toInt());
    if (x1 - x0 < 8 || y1 - y0 < 8) return null;
    _Pose? pose;
    for (final radius in {_coerce(_round(1.5 * TideCode.dotDiameter * s), _smallRadius, 24), _smallRadius}) {
      final spots = _roiSpots(light, radius, x0, y0, x1, y1);
      if (pose == null) {
        // (c) the direction the dots run; (d) the mark's pose from there (and from the search's own angle).
        final field = _fieldAngle(c, spots);
        for (final a in [if (field != null && (field - c.angle).abs() >= 0.05) field, c.angle]) {
          final p = _refine(c.x, c.y, s, a, light);
          if (pose == null || p.score > pose.score) pose = p;
        }
        trace?.call('mark (${c.x},${c.y}) pose score=${pose!.score}');
        if (pose!.score < _markMin) return null;
      }
      // (e) The fit grown from a few scales and turns about the pose; only those that matched the most dots are read.
      final index = _SpotIndex(spots, _w, _h);
      final fits = [
        for (final f in _v2Scales)
          for (final turn in _v2Turns)
            _grow(_Pose(pose.x, pose.y, pose.s * f, pose.a + turn * math.pi / 180, pose.score), index),
      ];
      mergeSort(fits, compare: (a, b) => b.matched.compareTo(a.matched));
      for (final fit in fits.take(_v2Scales.length)) {
        final reading = _readFitV2(fit, light);
        if (reading != null) return reading;
      }
    }
    return null;
  }

  /// (c) The angle (±48°) whose field box, where the slots would lie, holds the most dot-like spots; null: too few.
  double? _fieldAngle(_MarkCand c, List<_Spot> spots) {
    final s = c.s;
    final dotArea = _discArea(TideCode.dotDiameter, s);
    final near = <(double, double)>[];
    for (final sp in spots) {
      if (sp.area != 0 && (sp.area < 0.25 * dotArea || sp.area > 2.5 * dotArea + 3)) continue;
      final dx = sp.x - c.x, dy = sp.y - c.y;
      final d = _hypot(dx, dy);
      if (d >= _fieldFrom * s && d <= _fieldTo * s) near.add((dx, dy));
    }
    if (near.length < 10) return null;
    var bestA = 0.0;
    var bestN = -1;
    for (var deg = -48; deg <= 48; deg += 2) {
      final a = deg * math.pi / 180;
      final ca = math.cos(a);
      final sa = math.sin(a);
      var n = 0;
      for (final (dx, dy) in near) {
        final u = (ca * dx + sa * dy) / s;
        final v = (-sa * dx + ca * dy) / s;
        if (u >= _fieldFrom && u <= _fieldTo && v.abs() <= 22) n++;
      }
      if (n > bestN) {
        bestN = n;
        bestA = a;
      }
    }
    if (bestN < 10) return null;
    // Finer: the spots in the best box, their mean offset across it turns the angle a little.
    final ca = math.cos(bestA);
    final sa = math.sin(bestA);
    var num = 0.0;
    var den = 0.0;
    for (final (dx, dy) in near) {
      final u = (ca * dx + sa * dy) / s;
      final v = (-sa * dx + ca * dy) / s;
      if (u >= _fieldFrom && u <= _fieldTo && v.abs() <= 22) {
        num += v * u;
        den += u * u;
      }
    }
    return den > 0 ? bestA + math.atan(num / den) : bestA;
  }

  /// (d) Hill-climbs the pose on the mark's correlation: position, scale, angle, halving the steps.
  _Pose _refine(double x, double y, double s, double a, bool light) {
    var best = _poseScore(x, y, s, a, light);
    var stepPx = math.max(1.0, s * 2);
    var stepS = 0.04;
    var stepA = 3.0 * math.pi / 180;
    for (var round = 0; round < 4; round++) {
      var improved = true;
      for (var guard = 0; improved && guard < 12; guard++) {
        improved = false;
        for (var k = 0; k < 8; k++) {
          final sign = k.isEven ? -1 : 1;
          var nx = x, ny = y, ns = s, na = a;
          switch (k ~/ 2) {
            case 0:
              nx += sign * stepPx;
            case 1:
              ny += sign * stepPx;
            case 2:
              ns *= 1 + sign * stepS;
            default:
              na += sign * stepA;
          }
          final score = _poseScore(nx, ny, ns, na, light);
          if (score > best) {
            best = score;
            x = nx;
            y = ny;
            s = ns;
            a = na;
            improved = true;
          }
        }
      }
      stepPx /= 2;
      stepS /= 2;
      stepA /= 2;
    }
    return _Pose(x, y, s, a, best);
  }

  /// Correlation of the mark's point template with the image, the mark at this pose (+: it is there in this ink).
  double _poseScore(double x, double y, double s, double a, bool light) {
    final ca = math.cos(a) * s;
    final sa = math.sin(a) * s;
    final tpl = _template(s);
    final m = tpl.v.length;
    var si = 0.0, sii = 0.0, sti = 0.0;
    for (var k = 0; k < m; k++) {
      final u = tpl.x[k], v = tpl.y[k];
      final px = x + ca * u - sa * v;
      final py = y + sa * u + ca * v;
      if (px < 0 || py < 0 || px >= _w || py >= _h) return -1;
      final value = _bilinear(_smooth, px, py);
      si += value;
      sii += value * value;
      sti += tpl.v[k] * value;
    }
    return _correlation(si, sii, sti, m, light);
  }

  /// As [_poseScore], the mark where the code's fit [t] puts it.
  double _fitScore(TideTransform t, bool light) {
    final tpl = _template(t.scaleAt(_markX, _markY));
    final m = tpl.v.length;
    var si = 0.0, sii = 0.0, sti = 0.0;
    for (var k = 0; k < m; k++) {
      final u = _markX + tpl.x[k], v = _markY + tpl.y[k];
      final px = t.x(u, v);
      final py = t.y(u, v);
      if (px < 0 || py < 0 || px >= _w || py >= _h) return -1;
      final value = _bilinear(_smooth, px, py);
      si += value;
      sii += value * value;
      sti += tpl.v[k] * value;
    }
    return _correlation(si, sii, sti, m, light);
  }

  static TideMarkPoints _template(double s) => TideMarkTemplate.points(math.max(1 / s, TideMarkTemplate.winW / 56));

  static double _correlation(double si, double sii, double sti, int m, bool light) {
    final varI = sii - si * si / m;
    if (varI <= 1e-6) return -1;
    final c = sti / math.sqrt(varI);
    return light ? c : -c;
  }

  /// (e) From one mark pose: the fit grown outwards from the mark's centre over the slots.
  _FitV2 _grow(_Pose pose, _SpotIndex spots) {
    final s = pose.s;
    final ca = math.cos(pose.a) * s;
    final sa = math.sin(pose.a) * s;
    var t = TideTransform([
      ca,
      -sa,
      pose.x - (ca * _markX - sa * _markY),
      sa,
      ca,
      pose.y - (sa * _markX + ca * _markY),
      0,
      0,
    ]);
    final local = _near(spots, t, s, _v2Left, _v2Right, TideCode.v2Width);
    var matched = 0;
    for (final (stage, within) in _growV2.indexed) {
      final m = _matches(t, local, _growReach, within < 0 ? null : (x, y) => _hypot(x - _markX, y - _markY) <= within);
      t =
          _fit(
            const [(_markX, _markY)],
            [(pose.x, pose.y)],
            m,
            homography: stage >= 2,
            left: _v2Left,
            right: _v2Right,
          ) ??
          t;
      matched = m.length;
    }
    for (final reach in _tighten) {
      final m = _matches(t, local, reach);
      t = _fit(const [], const [], m, homography: true, left: _v2Left, right: _v2Right) ?? t;
      matched = m.length;
    }
    return _FitV2(t, matched);
  }

  /// (e) A grown fit → a reading, or null: the gates, then RS.
  TideCodeReading? _readFitV2(_FitV2 fit, bool light) {
    final t = fit.t;
    if (!_inside(t, _v2Left, _v2Right) || fit.matched < _minMatched) return null;
    if (_fitScore(t, light) < _verifyMin) return null;
    final bits = _sampleClear(t, light, _gapPointsV2);
    if (bits == null) return null;
    final word = TideCode.bitsToSymbols(bits.on, TideFormat.v2);
    final sure = [for (var s = 0; s < TideRs.n; s++) bits.conf.sublist(5 * s, 5 * s + 5).reduce(math.min)];
    final order = List.generate(TideRs.n, (i) => i);
    mergeSort(order, compare: (a, b) => sure[a].compareTo(sure[b]));
    final decoded =
        TideRs.decode(word, budget: v2Budget) ??
        TideRs.decode(word, erasures: order.take(2).toList(), budget: v2Budget);
    if (decoded == null) return null;
    return _reading(decoded, t, light, TideFormat.v2, _v2Left, _v2Right);
  }

  /// (b) Ink components and darkness peaks inside [x0, x1) × [y0, y1) only (the threshold as v1's).
  List<_Spot> _roiSpots(bool light, int radius, int x0, int y0, int x1, int y1) {
    final rw = x1 - x0;
    final rh = y1 - y0;
    final ink = _ink(light, radius, x0, y0, x1, y1);
    final out = <_Spot>[];
    final seen = Uint8List(rw * rh);
    final stack = Int32List(rw * rh);
    for (var start = 0; start < rw * rh; start++) {
      if (ink[start] == 0 || seen[start] != 0) continue;
      var area = 0, sx = 0, sy = 0, sp = 0;
      stack[sp++] = start;
      seen[start] = 1;
      while (sp > 0) {
        final p = stack[--sp];
        final px = p % rw;
        final py = p ~/ rw;
        area++;
        sx += px;
        sy += py;
        for (var qy = math.max(0, py - 1); qy <= math.min(rh - 1, py + 1); qy++) {
          for (var qx = math.max(0, px - 1); qx <= math.min(rw - 1, px + 1); qx++) {
            final q = qy * rw + qx;
            if (ink[q] != 0 && seen[q] == 0) {
              seen[q] = 1;
              stack[sp++] = q;
            }
          }
        }
      }
      out.add(_Spot(x0 + sx / area + 0.5, y0 + sy / area + 0.5, area));
    }
    _peaks(ink, light, x0, y0, rw, rh, out);
    return out;
  }

  // ── Pixels and numbers ─────────────────────────────────────────────────────────────────────────────────

  /// [px] (the image's luma or its blur) at an image point, bilinear, the edge held.
  double _bilinear(Uint8List px, double x, double y) {
    final fx = math.min(math.max(x - 0.5, 0.0), _w - 1.0);
    final fy = math.min(math.max(y - 0.5, 0.0), _h - 1.0);
    if (fx.isNaN || fy.isNaN) return double.nan;
    final x0 = math.max(0, math.min(fx.toInt(), _w - 2));
    final y0 = math.max(0, math.min(fy.toInt(), _h - 2));
    final ax = fx - x0;
    final ay = fy - y0;
    final x1 = math.min(x0 + 1, _w - 1);
    final y1 = math.min(y0 + 1, _h - 1);
    final top = px[y0 * _w + x0] * (1 - ax) + px[y0 * _w + x1] * ax;
    final bottom = px[y1 * _w + x0] * (1 - ax) + px[y1 * _w + x1] * ax;
    return top * (1 - ay) + bottom * ay;
  }

  static double? _mean(Float64List v, List<bool> on, bool cls) {
    var sum = 0.0;
    var k = 0;
    for (var i = 0; i < v.length; i++) {
      if (on[i] == cls) {
        sum += v[i];
        k++;
      }
    }
    return k == 0 ? null : sum / k;
  }

  /// Otsu's split of sorted values: the threshold that best separates them into two groups.
  static double _otsu(Float64List sorted) {
    var total = 0.0;
    for (final v in sorted) {
      total += v;
    }
    var left = 0.0;
    var best = -1.0;
    var split = sorted[sorted.length ~/ 2];
    for (var k = 1; k < sorted.length; k++) {
      left += sorted[k - 1];
      final rest = sorted.length - k;
      final m0 = left / k;
      final m1 = (total - left) / rest;
      final between = k.toDouble() * rest * (m0 - m1) * (m0 - m1);
      if (between > best) {
        best = between;
        split = (sorted[k - 1] + sorted[k]) / 2;
      }
    }
    return split;
  }

  /// Gap points (x, y pairs, design units): local maxima of the clearance from all ink (≥ 1.5 units), ≥ 3 apart,
  /// inside the dot field. v2's are from the slots alone (no rings, no lead dot), clear of the mark (x ≥ 17).
  static final Float64List _gapPoints = _findGapPoints(v2: false);
  static final Float64List _gapPointsV2 = _findGapPoints(v2: true);

  static double _clearance(double x, double y, {required bool v2}) {
    var c = double.maxFinite;
    if (!v2) {
      const ring = TideCode.ringOuterDiameter / 2;
      c = _hypot(x - TideCode.anchorX, y - TideCode.anchorY) - TideCode.anchorDiameter / 2;
      c = math.min(c, _hypot(x - TideCode.ringUpperX, y - TideCode.ringUpperY) - ring);
      c = math.min(c, _hypot(x - TideCode.ringLowerX, y - TideCode.ringLowerY) - ring);
    }
    for (var i = 0; i < TideCode.slotCount; i++) {
      c = math.min(c, _hypot(x - TideCode.slotX(i), y - TideCode.slotY(i)) - TideCode.dotDiameter / 2);
    }
    return c;
  }

  static Float64List _findGapPoints({required bool v2}) {
    const step = 0.5;
    final x0 = v2 ? 17.0 : 14.0;
    final x1 = v2 ? 172.0 : 170.0;
    final nx = (x1 - x0) ~/ step + 1;
    const ny = (43 - 1) * 2 + 1;
    final d = [
      for (var j = 0; j < ny; j++) [for (var i = 0; i < nx; i++) _clearance(x0 + i * step, 1.0 + j * step, v2: v2)],
    ];
    final found = <(double, double, double)>[];
    for (var j = 1; j < ny - 1; j++) {
      for (var i = 1; i < nx - 1; i++) {
        final c = d[j][i];
        if (c < 1.5) continue;
        var peak = true;
        for (var dj = -1; dj <= 1; dj++) {
          for (var di = -1; di <= 1; di++) {
            if (d[j + dj][i + di] > c) peak = false;
          }
        }
        if (!peak) continue;
        final x = x0 + i * step;
        final y = 1.0 + j * step;
        // Inside the dot field: at least 3 slots around it.
        var near = 0;
        for (var k = 0; k < TideCode.slotCount; k++) {
          if (_hypot(x - TideCode.slotX(k), y - TideCode.slotY(k)) < 9.5) near++;
        }
        if (near >= 3) found.add((x, y, c));
      }
    }
    mergeSort(found, compare: (a, b) => b.$3.compareTo(a.$3));
    final kept = <(double, double)>[];
    for (final (x, y, _) in found) {
      if (!kept.any((k) => _hypot(k.$1 - x, k.$2 - y) < 3)) kept.add((x, y));
    }
    return Float64List.fromList([
      for (final (x, y) in kept) ...[x, y],
    ]);
  }

  static Uint8List _blur121(TideGray img) {
    final w = img.width, h = img.height, px = img.luma;
    final tmp = Uint16List(w * h);
    for (var y = 0; y < h; y++) {
      final row = y * w;
      for (var x = 0; x < w; x++) {
        tmp[row + x] = px[row + math.max(0, x - 1)] + 2 * px[row + x] + px[row + math.min(w - 1, x + 1)];
      }
    }
    final out = Uint8List(w * h);
    for (var y = 0; y < h; y++) {
      final up = math.max(0, y - 1) * w;
      final at = y * w;
      final dn = math.min(h - 1, y + 1) * w;
      for (var x = 0; x < w; x++) {
        out[at + x] = (tmp[up + x] + 2 * tmp[at + x] + tmp[dn + x] + 8) ~/ 16;
      }
    }
    return out;
  }
}
