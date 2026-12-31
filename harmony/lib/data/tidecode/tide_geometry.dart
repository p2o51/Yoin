/// The tide code reader's plane maps (Android :shared TideGeometry.kt).
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'tide_code.dart';

/// A plane projective map design → image, h22 = 1 (an affine map has h20 = h21 = 0).
final class TideTransform {
  TideTransform(List<double> h)
    : _a = h[0],
      _b = h[1],
      _c = h[2],
      _d = h[3],
      _e = h[4],
      _f = h[5],
      _g = h[6],
      _h = h[7];

  final double _a, _b, _c, _d, _e, _f, _g, _h;

  double x(double dx, double dy) => (_a * dx + _b * dy + _c) / (_g * dx + _h * dy + 1.0);

  double y(double dx, double dy) => (_d * dx + _e * dy + _f) / (_g * dx + _h * dy + 1.0);

  /// Image pixels per design unit around (dx, dy).
  double scaleAt(double dx, double dy) {
    final x0 = x(dx, dy), y0 = y(dx, dy);
    final ax = x(dx + 1, dy) - x0;
    final ay = y(dx + 1, dy) - y0;
    final bx = x(dx, dy + 1) - x0;
    final by = y(dx, dy + 1) - y0;
    return math.sqrt((ax * by - ay * bx).abs());
  }

  /// False when the code box ([left]..[right] × 0..44) folds over or its far side goes behind the camera.
  bool isSane([double left = 0, double right = TideCode.width]) {
    final xs = [left, right, right, left];
    const ys = [0.0, 0.0, TideCode.height, TideCode.height];
    var sign = 0;
    for (var i = 0; i < 4; i++) {
      final w = _g * xs[i] + _h * ys[i] + 1.0;
      if (w <= 0.05) return false;
      final j = (i + 1) % 4;
      final k = (i + 2) % 4;
      final ux = x(xs[j], ys[j]) - x(xs[i], ys[i]);
      final uy = y(xs[j], ys[j]) - y(xs[i], ys[i]);
      final vx = x(xs[k], ys[k]) - x(xs[j], ys[j]);
      final vy = y(xs[k], ys[k]) - y(xs[j], ys[j]);
      final s = ux * vy - uy * vx > 0 ? 1 : -1;
      if (sign == 0) {
        sign = s;
      } else if (s != sign) {
        return false;
      }
    }
    return true;
  }

  /// The similarity taking design (a, b) to image (p, q).
  static TideTransform similarity(
    double ax,
    double ay,
    double bx,
    double by,
    double px,
    double py,
    double qx,
    double qy,
  ) {
    final dx = bx - ax;
    final dy = by - ay;
    final ex = qx - px;
    final ey = qy - py;
    final d2 = dx * dx + dy * dy;
    // complex s = e / d
    final sr = (ex * dx + ey * dy) / d2;
    final si = (ey * dx - ex * dy) / d2;
    final tx = px - (sr * ax - si * ay);
    final ty = py - (si * ax + sr * ay);
    return TideTransform([sr, -si, tx, si, sr, ty, 0, 0]);
  }

  /// Least-squares affine map from ≥ 3 point pairs (src design → dst image).
  static TideTransform? affine(List<(double, double)> src, List<(double, double)> dst) {
    if (src.length < 3) return null;
    final ata = _matrix(3);
    final atu = Float64List(3);
    final atv = Float64List(3);
    final row = Float64List(3)..[2] = 1;
    for (var i = 0; i < src.length; i++) {
      row[0] = src[i].$1;
      row[1] = src[i].$2;
      for (var r = 0; r < 3; r++) {
        for (var c = 0; c < 3; c++) {
          ata[r][c] += row[r] * row[c];
        }
        atu[r] += row[r] * dst[i].$1;
        atv[r] += row[r] * dst[i].$2;
      }
    }
    final a = _solve([for (final r in ata) Float64List.fromList(r)], atu);
    if (a == null) return null;
    final b = _solve(ata, atv);
    if (b == null) return null;
    return TideTransform([a[0], a[1], a[2], b[0], b[1], b[2], 0, 0]);
  }

  /// Least-squares homography (normalised DLT, h22 = 1) from ≥ 6 point pairs.
  static TideTransform? homography(List<(double, double)> src, List<(double, double)> dst) {
    final n = src.length;
    if (n < 6) return null;
    final (sx, sy, ss) = _normaliser(src);
    final (dx, dy, ds) = _normaliser(dst);
    final ata = _matrix(8);
    final atb = Float64List(8);
    final r1 = Float64List(8);
    final r2 = Float64List(8);
    for (var i = 0; i < n; i++) {
      final x = (src[i].$1 - sx) * ss;
      final y = (src[i].$2 - sy) * ss;
      final u = (dst[i].$1 - dx) * ds;
      final v = (dst[i].$2 - dy) * ds;
      r1[0] = r2[3] = x;
      r1[1] = r2[4] = y;
      r1[2] = r2[5] = 1;
      r1[6] = -x * u;
      r1[7] = -y * u;
      r2[6] = -x * v;
      r2[7] = -y * v;
      for (var r = 0; r < 8; r++) {
        final row = ata[r];
        for (var c = 0; c < 8; c++) {
          row[c] += r1[r] * r1[c] + r2[r] * r2[c];
        }
        atb[r] += r1[r] * u + r2[r] * v;
      }
    }
    final g = _solve(ata, atb);
    if (g == null) return null;
    // Undo the normalisation: H = Nd⁻¹ · G · Ns
    final m = _mul3([
      1 / ds,
      0,
      dx,
      0,
      1 / ds,
      dy,
      0,
      0,
      1,
    ], _mul3([...g, 1], [ss, 0, -ss * sx, 0, ss, -ss * sy, 0, 0, 1]));
    if (m[8].abs() < 1e-12) return null;
    return TideTransform([for (var i = 0; i < 8; i++) m[i] / m[8]]);
  }

  static List<Float64List> _matrix(int n) => List.generate(n, (_) => Float64List(n));

  /// (mean x, mean y, scale) so the points sit around 0 at mean distance √2.
  static (double, double, double) _normaliser(List<(double, double)> p) {
    var mx = 0.0, my = 0.0, d = 0.0;
    for (final (x, y) in p) {
      mx += x;
      my += y;
    }
    mx /= p.length;
    my /= p.length;
    for (final (x, y) in p) {
      d += math.sqrt((x - mx) * (x - mx) + (y - my) * (y - my));
    }
    d /= p.length;
    return (mx, my, d > 1e-9 ? math.sqrt(2.0) / d : 1.0);
  }

  static List<double> _mul3(List<double> a, List<double> b) => List.generate(9, (i) {
    final r = 3 * (i ~/ 3);
    final c = i % 3;
    return a[r] * b[c] + a[r + 1] * b[3 + c] + a[r + 2] * b[6 + c];
  });

  /// Gaussian elimination with partial pivoting; null when singular. Overwrites [a] and [rhs].
  static Float64List? _solve(List<Float64List> a, Float64List rhs) {
    final n = rhs.length;
    for (var col = 0; col < n; col++) {
      var p = col;
      for (var r = col + 1; r < n; r++) {
        if (a[r][col].abs() > a[p][col].abs()) p = r;
      }
      if (a[p][col].abs() < 1e-12) return null;
      if (p != col) {
        final t = a[p];
        a[p] = a[col];
        a[col] = t;
        final tb = rhs[p];
        rhs[p] = rhs[col];
        rhs[col] = tb;
      }
      for (var r = col + 1; r < n; r++) {
        final f = a[r][col] / a[col][col];
        if (f == 0) continue;
        for (var c = col; c < n; c++) {
          a[r][c] -= f * a[col][c];
        }
        rhs[r] -= f * rhs[col];
      }
    }
    final x = Float64List(n);
    for (var r = n - 1; r >= 0; r--) {
      var s = rhs[r];
      for (var c = r + 1; c < n; c++) {
        s -= a[r][c] * x[c];
      }
      x[r] = s / a[r][r];
    }
    return x;
  }
}
