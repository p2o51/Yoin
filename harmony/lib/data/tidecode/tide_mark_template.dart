/// The reader's picture of [TideMark] (Android :shared TideMarkTemplate.kt): its coverage on a fine raster, a coarse
/// and a fine grid of cell means for the search, and point templates for the exact fit (softened as an image of the
/// thin drawing is). All in the mark's box coordinates (design units, the box [TideCode.markSize] square).
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'tide_code.dart';
import 'tide_mark.dart';

/// The window sampled at points (box coordinates, relative to the mark's centre) and their values.
final class TideMarkPoints {
  const TideMarkPoints(this.x, this.y, this.v);
  final Float64List x;
  final Float64List y;
  final Float64List v;
}

abstract final class TideMarkTemplate {
  /// The window the search correlates: the drawing plus a little paper all round. On the right it stops just short
  /// of the first dots' edge (56.4).
  static const double winX0 = -4.8;
  static const double winX1 = TideCode.markSize + 3.4;
  static const double winY0 = 1.2;
  static const double winY1 = TideCode.markSize - winY0;
  static const double winW = winX1 - winX0;
  static const double winH = winY1 - winY0;

  /// The mark's centre in its box.
  static const double cx = TideCode.markSize / 2;
  static const double cy = TideCode.markSize / 2;

  static const double _res = 0.25;
  static final int _rw = winW ~/ _res;
  static final int _rh = winH ~/ _res;

  /// Coverage (0–1) of each raster cell over the window, scanline-filled 4 × 4 supersampled.
  static final Float32List _cover = _raster();

  static Float32List _raster() {
    const ss = 4;
    final acc = Float32List(_rw * _rh);
    final edges = <(double, double, double, double)>[
      for (final p in TideMark.outline)
        for (var i = 0; i < p.length; i += 2) (p[i], p[i + 1], p[(i + 2) % p.length], p[(i + 3) % p.length]),
    ];
    for (var row = 0; row < _rh * ss; row++) {
      final y = winY0 + (row + 0.5) / ss * _res;
      final cut = [
        for (final (ax, ay, bx, by) in edges)
          if ((ay <= y) != (by <= y)) ax + (y - ay) / (by - ay) * (bx - ax),
      ]..sort();
      for (var i = 0; i + 1 < cut.length; i += 2) {
        final a = (cut[i] - winX0) / _res * ss;
        final b = (cut[i + 1] - winX0) / _res * ss;
        for (var sx = math.max(0, a.toInt()); sx <= math.min(_rw * ss - 1, b.toInt()); sx++) {
          final c = sx + 0.5;
          if (c >= a && c < b) acc[(row ~/ ss) * _rw + sx ~/ ss] += 1 / (ss * ss);
        }
      }
    }
    return acc;
  }

  /// Mean coverage over the box-coordinate rectangle [x0, x1) × [y0, y1) of [raster] ([_cover] or a blur of it).
  static double _coverage(Float32List raster, double x0, double y0, double x1, double y1) {
    final i0 = (x0 - winX0) ~/ _res;
    final i1 = (x1 - winX0) ~/ _res;
    final j0 = (y0 - winY0) ~/ _res;
    final j1 = (y1 - winY0) ~/ _res;
    var s = 0.0;
    var n = 0;
    for (var j = j0; j < math.max(j0 + 1, j1); j++) {
      for (var i = i0; i < math.max(i0 + 1, i1); i++) {
        n++;
        if (i >= 0 && i < _rw && j >= 0 && j < _rh) s += raster[j * _rw + i];
      }
    }
    return s / n;
  }

  /// Coverage at a box-coordinate point, bilinear on the raster (0 outside the window).
  static double _coverageAt(double x, double y) {
    final fx = (x - winX0) / _res - 0.5;
    final fy = (y - winY0) / _res - 0.5;
    final i = fx.floor();
    final j = fy.floor();
    final ax = fx - i;
    final ay = fy - j;
    double c(int ii, int jj) => ii >= 0 && ii < _rw && jj >= 0 && jj < _rh ? _cover[jj * _rw + ii] : 0;
    return (c(i, j) * (1 - ax) + c(i + 1, j) * ax) * (1 - ay) + (c(i, j + 1) * (1 - ax) + c(i + 1, j + 1) * ax) * ay;
  }

  /// The search's grids: coarse and fine, the mark turned −[turnDeg], upright and +[turnDeg]; zero-mean, unit-norm
  /// values per cell, row-major.
  static const int coarseCols = 5;
  static const int coarseRows = 4;
  static const int fineCols = 10;
  static const int fineRows = 8;
  static const int turnDeg = 24;

  static final List<Float64List> coarse = [
    for (final deg in const [-turnDeg, 0, turnDeg]) _cells(coarseCols, coarseRows, deg),
  ];
  static final List<Float64List> fine = [
    for (final deg in const [-turnDeg, 0, turnDeg]) _cells(fineCols, fineRows, deg),
  ];

  static Float64List _cells(int cols, int rows, int angleDeg) {
    final a = angleDeg * math.pi / 180;
    final c = math.cos(a);
    final s = math.sin(a);
    final cw = winW / cols;
    final ch = winH / rows;
    const sub = 6;
    final v = Float64List(cols * rows);
    for (var k = 0; k < v.length; k++) {
      final i = k % cols;
      final j = k ~/ cols;
      var sum = 0.0;
      for (var sy = 0; sy < sub; sy++) {
        for (var sx = 0; sx < sub; sx++) {
          // A point of the upright window; the mark under it is the turned mark: sample it turned back.
          final x = winX0 + (i + (sx + 0.5) / sub) * cw - cx;
          final y = winY0 + (j + (sy + 0.5) / sub) * ch - cy;
          sum += _coverageAt(cx + c * x + s * y, cy - s * x + c * y);
        }
      }
      v[k] = sum / (sub * sub);
    }
    _normalise(v);
    return v;
  }

  /// Template steps: 0.4 units × 1.1^k (each table entry built once, on first use).
  static const int _steps = 40;
  static final List<TideMarkPoints?> _pointTable = List.filled(_steps, null);

  static double _pow11(int k) {
    var v = 1.0;
    for (var i = 0; i < k; i++) {
      v *= 1.1;
    }
    return v;
  }

  /// The window sampled about every [step] units (the nearest table step): each value its square's coverage, the
  /// coverage first blurred by [_blur] × the step. The mark is a thin line drawing (~1.5 units); an image of it is
  /// softened about as much as a pixel, and a template that is not softened alike correlates poorly with it.
  static TideMarkPoints points(double step) {
    var k = 0;
    while (k < _steps - 1 && 0.4 * _pow11(k) * 1.05 < step) {
      k++;
    }
    return _pointTable[k] ??= _buildPoints(0.4 * _pow11(k));
  }

  /// The point template's blur, × its step (a step is a pixel up to codes ~48 px tall).
  static const double _blur = 0.8;

  static TideMarkPoints _buildPoints(double st) {
    final blurred = _blurred(_blur * st);
    final xs = <double>[];
    final ys = <double>[];
    final vs = <double>[];
    for (var y = winY0 + st / 2; y < winY1; y += st) {
      for (var x = winX0 + st / 2; x < winX1; x += st) {
        xs.add(x - cx);
        ys.add(y - cy);
        vs.add(_coverage(blurred, x - st / 2, y - st / 2, x + st / 2, y + st / 2));
      }
    }
    final v = Float64List.fromList(vs);
    _normalise(v);
    return TideMarkPoints(Float64List.fromList(xs), Float64List.fromList(ys), v);
  }

  /// [_cover] blurred by a Gaussian of [sigma] design units (separable, edges as paper).
  static Float32List _blurred(double sigma) {
    final r = 3 * sigma ~/ _res;
    if (r < 1) return _cover;
    final k = Float64List(2 * r + 1);
    var sum = 0.0;
    for (var i = 0; i < k.length; i++) {
      final d = ((i - r) * _res) / sigma;
      sum += k[i] = math.exp(-d * d / 2);
    }
    for (var i = 0; i < k.length; i++) {
      k[i] /= sum;
    }
    final rows = Float32List(_rw * _rh);
    for (var j = 0; j < _rh; j++) {
      for (var i = 0; i < _rw; i++) {
        var a = 0.0;
        for (var t = math.max(-r, -i); t <= r && i + t < _rw; t++) {
          a += k[t + r] * _cover[j * _rw + i + t];
        }
        rows[j * _rw + i] = a;
      }
    }
    final out = Float32List(_rw * _rh);
    for (var j = 0; j < _rh; j++) {
      for (var i = 0; i < _rw; i++) {
        var a = 0.0;
        for (var t = math.max(-r, -j); t <= r && j + t < _rh; t++) {
          a += k[t + r] * rows[(j + t) * _rw + i];
        }
        out[j * _rw + i] = a;
      }
    }
    return out;
  }

  static void _normalise(Float64List v) {
    var m = 0.0;
    for (final x in v) {
      m += x;
    }
    m /= v.length;
    var nn = 0.0;
    for (var i = 0; i < v.length; i++) {
      v[i] -= m;
      nn += v[i] * v[i];
    }
    final norm = math.sqrt(nn);
    if (norm > 0) {
      for (var i = 0; i < v.length; i++) {
        v[i] /= norm;
      }
    }
  }
}
