/// A cover printed with white or black bars round its picture (a frame, a letterbox) (Android FocusCoverMatte.kt).
///
/// Dissolving in Focus, the bars bled into the pool as white smears, and white became one of its inks. Focus shows
/// the picture inside them. Read once per cover, off the UI isolate; the app's own cover keeps its bars, so the way in
/// and out eases them off and on again with the melt.
///
/// Bars are taken only where they are plain: near-uniform white or black from the edge, the same on the opposite
/// side, then a clear step into a picture that isn't that colour itself. A white-paper design, a solid cover, one
/// light side: left as they are.
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'package:flutter/foundation.dart';

/// The bars' depths as shares of the cover's width / height, up to where the picture is clean of them.
@immutable
final class FocusCoverMatte {
  const FocusCoverMatte(this.left, this.top, this.right, this.bottom);

  static const none = FocusCoverMatte(0, 0, 0, 0);

  final double left;
  final double top;
  final double right;
  final double bottom;

  bool get isNone => left <= 0 && top <= 0 && right <= 0 && bottom <= 0;

  /// Too wide to crop away: the cover's edges stand inside the bars instead.
  bool get wide => _deepest > focusThinMatte;

  double get _deepest => math.max(math.max(left, right), math.max(top, bottom));

  /// The picture inside the bars (uv: x, y, w, h).
  List<double> get picture => [left, top, 1 - left - right, 1 - top - bottom];

  /// What a settled Focus shows of the cover (uv: x, y, w, h): the picture; past thin bars its middle, undistorted.
  List<double> get window {
    final p = picture;
    if (wide) return p;
    final s = math.min(p[2], p[3]);
    return [p[0] + (p[2] - s) / 2, p[1] + (p[3] - s) / 2, s, s];
  }

  /// How far the cover's rect draws in on each side (left, top, right, bottom): wide bars only.
  List<double> get inset => wide ? [left, top, right, bottom] : const [0, 0, 0, 0];

  @override
  bool operator ==(Object other) =>
      other is FocusCoverMatte &&
      other.left == left &&
      other.top == top &&
      other.right == right &&
      other.bottom == bottom;

  @override
  int get hashCode => Object.hash(left, top, right, bottom);

  @override
  String toString() => 'FocusCoverMatte($left, $top, $right, $bottom)';
}

/// Bars up to this share of a side are cropped away, the picture filling the cover's own rect.
const double focusThinMatte = 0.06;

/// Deeper than this a side is no bar any more; a frame on all four sides is a design sooner.
const double _maxBar = 0.30;
const double _maxFrame = 0.20;

/// The wide bars' edges dissolve over this share of the picture's shorter side.
const double focusMatteFeather = 0.24;

/// An inset this deep has its edge dissolving in full.
const double _matteEdgeFull = 0.04;

bool _flat(List<double> inset) => inset.every((v) => v == 0);

/// [r] (dp: x, y, w, h) with [inset]'s share [k] of it taken off each side.
List<double> focusMatteRect(List<double> r, List<double> inset, double k) {
  if (k <= 0 || _flat(inset)) return r;
  return [
    r[0] + r[2] * inset[0] * k,
    r[1] + r[3] * inset[1] * k,
    r[2] * (1 - (inset[0] + inset[2]) * k),
    r[3] * (1 - (inset[1] + inset[3]) * k),
  ];
}

const List<double> _whole = [0, 0, 1, 1];

/// Where the cover pass samples the cover: uv → x + u·w, y + v·h ([0]..[3]), kept inside [4]..[7] (x0, y0, x1, y1).
/// [k] is how far the bars are off (the melt); [inset] what the shared rect gives up just now (its own cover's bars,
/// or on the way from the last one's), so a picture under a moving edge stays where it is.
List<double> focusMatteSampling(FocusCoverMatte matte, List<double> inset, double k) {
  final r = focusMatteRect(_whole, inset, k);
  if (matte.isNone || k <= 0) return [r[0], r[1], r[2], r[3], 0, 0, 1, 1];
  final w = matte.window;
  final x0 = w[0] * k;
  final y0 = w[1] * k;
  final x1 = 1 - (1 - w[0] - w[2]) * k;
  final y1 = 1 - (1 - w[1] - w[3]) * k;
  if (matte.wide) return [r[0], r[1], r[2], r[3], x0, y0, x1, y1];
  return [x0 + r[0] * (x1 - x0), y0 + r[1] * (y1 - y0), r[2] * (x1 - x0), r[3] * (y1 - y0), x0, y0, x1, y1];
}

/// A layout's dissolving [edges] and [far] sides (left, top, right, bottom) with those that drew in off wide bars
/// dissolving too, [share] of the layout's side depth (Kotlin's `FocusInkLayout.withMatte`). The same lists come back
/// when nothing drew in.
({List<double> edges, List<double> far}) focusMatteEdges(
  List<double> edges,
  List<double> far,
  List<double> inset,
  double k,
  double share,
) {
  if (k <= 0 || _flat(inset)) return (edges: edges, far: far);
  final on = [for (final v in inset) (v * k / _matteEdgeFull).clamp(0.0, 1.0)];
  return (
    edges: [for (var i = 0; i < 4; i++) math.max(edges[i], on[i] * share)],
    far: [for (var i = 0; i < 4; i++) far[i] * (1 - on[i])],
  );
}

/// Reads [argb] ([w] by [h]) for bars. [FocusCoverMatte.none] whenever it isn't plain.
FocusCoverMatte focusCoverMatte(Uint32List argb, int w, int h) {
  if (w < 32 || h < 32 || argb.length < w * h) return FocusCoverMatte.none;
  final px = _Pixels(argb, w, h);
  final bars = [for (final side in _Side.values) _readBar(px, side)];
  final steps = [
    for (var i = 0; i < 4; i++) bars[i] == null ? 0.0 : _step(px, _Side.values[i], bars[i]!, bars),
  ];
  final framed = bars.every((b) => b != null && _same(b, bars[0]!)) && steps.every((s) => s >= _stepWeak);
  bool pair(int a, int b) {
    final p = bars[a];
    final q = bars[b];
    if (p == null || q == null) return false;
    if (!_same(p, q) || math.max(steps[a], steps[b]) < _stepClear || math.min(steps[a], steps[b]) < _stepWeak) {
      return false;
    }
    final lo = math.min(p.depth, q.depth);
    final hi = math.max(p.depth, q.depth);
    // a frame may stand deeper at its foot (an instant print); two bars alone are a letterbox's, even
    return hi - lo <= 0.01 || lo >= hi * (framed ? 0.25 : 0.6);
  }

  final sides = pair(0, 2);
  final ends = pair(1, 3);
  if (!sides && !ends) return FocusCoverMatte.none;
  double at(int i, bool on) => on ? bars[i]!.clean : 0;
  final m = FocusCoverMatte(at(0, sides), at(1, ends), at(2, sides), at(3, ends));
  if (m._deepest > (sides && ends ? _maxFrame : _maxBar)) return FocusCoverMatte.none;
  return _goesOn(px, m, bars[sides ? 0 : 1]!) ? FocusCoverMatte.none : m;
}

enum _Side {
  left,
  top,
  right,
  bottom;

  bool get upright => this == left || this == right;
}

/// One side's bar: its colour, its depth, and the depth where the picture is clean of it (shares).
final class _Bar {
  const _Bar(this.light, this.rgb, this.depth, this.clean);
  final bool light;
  final List<int> rgb;
  final double depth;
  final double clean;
}

final class _Pixels {
  const _Pixels(this.argb, this.w, this.h);
  final Uint32List argb;
  final int w;
  final int h;

  int size(_Side side) => side.upright ? w : h;

  /// The pixel [d] in from [side], at [t] (0..1) along it.
  int at(_Side side, int d, double t) {
    final along = side.upright ? h : w;
    final i = (t * along).toInt().clamp(0, along - 1);
    return switch (side) {
      _Side.left => argb[i * w + d],
      _Side.right => argb[i * w + w - 1 - d],
      _Side.top => argb[d * w + i],
      _Side.bottom => argb[(h - 1 - d) * w + i],
    };
  }
}

// White takes more noise (and paper is rarely pure); black is quiet, and dark pictures stand close to it.
const int _lightTol = 20;
const int _darkTol = 12;
const int _lightStep = 36;
const int _darkStep = 24;

/// The share of the line inside the bar that must have left its colour: plainly on one side, at least partly on the
/// other.
const double _stepClear = 0.7;
const double _stepWeak = 0.35;

/// At most this share of the picture may be the bar's colour itself.
const double _pictureOwn = 0.4;

int _off(int p, List<int> rgb) => math.max(
  (((p >> 16) & 0xFF) - rgb[0]).abs(),
  math.max((((p >> 8) & 0xFF) - rgb[1]).abs(), ((p & 0xFF) - rgb[2]).abs()),
);

bool _same(_Bar a, _Bar b) {
  if (a.light != b.light) return false;
  for (var i = 0; i < 3; i++) {
    if ((a.rgb[i] - b.rgb[i]).abs() > 14) return false;
  }
  return true;
}

const int _along = 160;

double _shareAlong(bool Function(double t) hit, [double from = 0, double to = 1]) {
  var n = 0;
  for (var i = 0; i < _along; i++) {
    if (hit(from + (to - from) * (i + 0.5) / _along)) n++;
  }
  return n / _along;
}

_Bar? _readBar(_Pixels px, _Side side) {
  final size = px.size(side);
  final rim = [for (var i = 0; i < 3 * _along; i++) px.at(side, i ~/ _along, (i % _along + 0.5) / _along)];
  final rgb = [
    for (final shift in const [16, 8, 0]) ([for (final p in rim) (p >> shift) & 0xFF]..sort())[rim.length ~/ 2],
  ];
  final least = math.min(rgb[0], math.min(rgb[1], rgb[2]));
  final most = math.max(rgb[0], math.max(rgb[1], rgb[2]));
  final light = least >= 200 && most - least <= 28;
  if (!light && most > 44) return null;
  final tol = light ? _lightTol : _darkTol;
  final limit = (size * _maxBar).toInt() + 1;
  var d = 0;
  while (d <= limit && _shareAlong((t) => _off(px.at(side, d, t), rgb) <= tol) >= 0.97) {
    d++;
  }
  if (d < 2 || d > limit) return null;
  // The picture is clean once most of the line has left the bar's colour for good: past a soft edge, and past the
  // ringing a JPEG block leaves on both sides of it.
  final step = light ? _lightStep : _darkStep;
  final reach = d + math.max(8, (size * 0.015).toInt());
  var clean = d;
  while (clean < reach && _shareAlong((t) => _off(px.at(side, clean, t), rgb) > step) < _stepWeak) {
    clean++;
  }
  if (clean >= reach) return null;
  // A soft edge (a scaled cover's) carries the bar's colour a few pixels on, thinner and thinner: past those too.
  double far(int i) {
    var sum = 0;
    for (var j = 0; j < _along; j++) {
      sum += _off(px.at(side, i, (j + 0.5) / _along), rgb);
    }
    return sum / _along;
  }

  double farthest() {
    var m = 0.0;
    for (var i = 1; i <= 4; i++) {
      m = math.max(m, far(clean + i));
    }
    return m;
  }

  final soft = clean + math.max(6, size ~/ 100);
  while (clean < soft && far(clean) < 0.96 * farthest()) {
    clean++;
  }
  return _Bar(light, rgb, d / size, (clean + 2) / size);
}

/// How much of the line just inside [bar] has left its colour, and still has a little further in (0..1).
double _step(_Pixels px, _Side side, _Bar bar, List<_Bar?> bars) {
  final size = px.size(side);
  // along the picture only: the frame's other sides cross this line at its ends
  final first = side.upright ? _Side.top.index : _Side.left.index;
  final a = bars[first]?.clean ?? 0.0;
  final b = 1 - (bars[first + 2]?.clean ?? 0.0);
  final step = bar.light ? _lightStep : _darkStep;
  var least = 1.0;
  for (final further in const [0.0, 0.02, 0.05]) {
    final d = math.min(((bar.clean + further) * size).toInt(), size ~/ 2);
    least = math.min(least, _shareAlong((t) => _off(px.at(side, d, t), bar.rgb) > step, a, b));
  }
  return least;
}

/// The bars' colour goes on inside: paper, not a matte.
bool _goesOn(_Pixels px, FocusCoverMatte m, _Bar bar) {
  final p = m.picture;
  final tol = bar.light ? _lightTol : _darkTol;
  var own = 0;
  for (var i = 0; i < 48 * 48; i++) {
    final x = ((p[0] + p[2] * (i % 48 + 0.5) / 48) * px.w).toInt().clamp(0, px.w - 1);
    final y = ((p[1] + p[3] * (i ~/ 48 + 0.5) / 48) * px.h).toInt().clamp(0, px.h - 1);
    if (_off(px.argb[y * px.w + x], bar.rgb) <= tol) own++;
  }
  return own > _pictureOwn * 48 * 48;
}

/// [argb] with the bars painted over by the picture's nearest pixels: its blurred copies then hold none of them.
Uint32List focusMatteFilled(Uint32List argb, int w, int h, FocusCoverMatte matte) {
  final x0 = (matte.left * w).toInt();
  final x1 = w - 1 - (matte.right * w).toInt();
  final y0 = (matte.top * h).toInt();
  final y1 = h - 1 - (matte.bottom * h).toInt();
  final out = Uint32List(w * h);
  for (var y = 0; y < h; y++) {
    final row = y.clamp(y0, y1) * w;
    for (var x = 0; x < w; x++) {
      out[y * w + x] = argb[row + x.clamp(x0, x1)];
    }
  }
  return out;
}
