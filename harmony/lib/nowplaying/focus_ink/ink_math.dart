import 'dart:math' as math;

import 'ink_params.dart';

/// The small maths every part of the ink stage shares. Pure values.

/// Cubic ease-out on 0..1 (the prototype's `ease`).
double focusEase(double x) => x <= 0 ? 0 : (x >= 1 ? 1 : 1 - math.pow(1 - x, 3).toDouble());

/// Smoothstep from [a] to [b].
double sstep(double a, double b, double x) {
  final t = ((x - a) / (b - a)).clamp(0.0, 1.0);
  return t * t * (3 - 2 * t);
}

/// Quintic smootherstep.
double smoother(double x) => x * x * x * (x * (x * 6 - 15) + 10);

/// Exponential chase toward a target over [tau] seconds: the share of what is left to take in [dt].
double chase(double dt, double tau) => 1 - math.exp(-dt / tau);

/// Rounds halves up, as Kotlin's `roundToInt` does.
int roundHalfUp(double x) => (x + 0.5).floor();

/// [a] eased toward [b] by [t] (dp rects: x, y, w, h).
List<double> lerpRect(List<double> a, List<double> b, double t) {
  final k = t.clamp(0.0, 1.0);
  return [for (var i = 0; i < 4; i++) a[i] + (b[i] - a[i]) * k];
}

/// The prototype's seeded LCG.
class FocusRandom {
  FocusRandom(int seed) : _s = seed & 0xFFFFFFFF;

  int _s;

  double next() {
    _s = (_s * 1664525 + 1013904223) & 0xFFFFFFFF;
    return _s / 4294967296.0;
  }
}

/// FNV-1a over code points, as a signed 32-bit number.
int focusHash(String s) {
  var h = 2166136261;
  for (final cp in s.runes) {
    h = ((h ^ cp) * 16777619) & 0xFFFFFFFF;
  }
  return h.toSigned(32);
}

/// The cover edge's own shape for one track, already folded with [FocusInkParams.edgeVar].
class FocusEdgeShape {
  const FocusEdgeShape({
    required this.seedX,
    required this.seedY,
    required this.undulation,
    required this.tendrils,
    required this.depth,
  });

  factory FocusEdgeShape.of(String trackKey) {
    final r = FocusRandom(focusHash('$trackKey:edge:0'));
    final sx = r.next() * 900;
    final sy = r.next() * 900;
    final und = 0.55 + r.next() * 1.1;
    final ten = 0.5 + r.next() * 1.1;
    final depth = 0.8 + r.next() * 0.45;
    const v = FocusInkParams.edgeVar;
    return FocusEdgeShape(
      seedX: sx,
      seedY: sy,
      undulation: und * v + (1 - v),
      tendrils: (ten * v + (1 - v)) * FocusInkParams.edgeTen,
      depth: depth * v + (1 - v),
    );
  }

  final double seedX;
  final double seedY;
  final double undulation;
  final double tendrils;
  final double depth;

  @override
  bool operator ==(Object other) =>
      other is FocusEdgeShape &&
      seedX == other.seedX &&
      seedY == other.seedY &&
      undulation == other.undulation &&
      tendrils == other.tendrils &&
      depth == other.depth;

  @override
  int get hashCode => Object.hash(seedX, seedY, undulation, tendrils, depth);
}

/// The pool's own seed: stable across track changes in one focus session.
(double, double) focusPoolSeed(String trackKey) {
  final r = FocusRandom(focusHash('$trackKey:0'));
  return (r.next() * 40, r.next() * 40);
}

/// The six layers' turn so far, wrapped to 2 pi: first warp, second warp, bands, lightness.
List<double> focusNaturalAngles(double fieldTimeSec, double spin, double dir) {
  final th = ((2 * math.pi / FocusInkParams.natRev) * fieldTimeSec + spin) * dir;
  const d = FocusInkParams.natDiff;
  double w(double x) => x.remainder(2 * math.pi);
  return [w(th * (1 - 0.45 * d)), w(th * (1 + 0.35 * d)), w(th), w(th * (1 - 0.25 * d))];
}
