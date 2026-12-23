/// What Focus reads off one cover, and the inks it makes of it (Android FocusInkPalette.kt and FocusCoverInk.kt).
///
/// The live pool uses [focusCoverInk]: the paper and its washes, from the colour the cover's edges are printed on.
/// The still picture without a shader keeps [focusInkPalette], the prototype's k-means palette. Both are read once
/// per cover, off the UI isolate. Pure Dart.
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'package:flutter/foundation.dart';

import 'ink_color.dart';

/// The prototype's knobs these colours depend on (FocusInkParams.Acc, .DarkL).
const double _acc = 0.85;
const double _darkL = 0.36;

@immutable
final class FocusInkSource {
  const FocusInkSource(this.sample40, this.small32, this.topLuminance);

  static const int sampleSize = 40;
  static const int smallSize = 32;

  /// 40×40 ARGB, row-major: the cover sampled bilinearly at each cell's centre.
  final Uint32List sample40;

  /// 32×32 ARGB: the cover at 36² with 2 px cut off each side, Gaussian-blurred (σ 1.2 px).
  final Uint32List small32;

  /// Mean relative luminance of the cover's top 8% (the status bar's scrim and icons).
  final double topLuminance;

  /// A song without a picture: plain grey.
  static FocusInkSource plain() => FocusInkSource(
    Uint32List(sampleSize * sampleSize)..fillRange(0, sampleSize * sampleSize, 0xFF808080),
    Uint32List(smallSize * smallSize)..fillRange(0, smallSize * smallSize, 0xFF808080),
    0.2,
  );

  /// Reads [pixels] (ARGB, [width] by [height]). Null when there is nothing to read.
  static FocusInkSource? from(Uint32List pixels, int width, int height) {
    if (width <= 0 || height <= 0 || pixels.length < width * height) return null;
    // A bilinear sample at each cell's centre, not an average: the palette depends on that.
    final w = width.toDouble();
    final h = height.toDouble();
    final sample = bilinearResample(pixels, width, height, 0, 0, w, h, sampleSize, sampleSize);
    final s36 = bilinearResample(pixels, width, height, 0, 0, w, h, 36, 36);
    final blurred = gaussianBlur(s36, 36, 36, 1.2);
    final small = Uint32List(smallSize * smallSize);
    for (var i = 0; i < small.length; i++) {
      small[i] = blurred[(i ~/ smallSize + 2) * 36 + (i % smallSize + 2)];
    }
    final strip = math.max(1, (height * 0.08).toInt());
    final top = bilinearResample(pixels, width, height, 0, 0, w, strip.toDouble(), 16, 2);
    var sum = 0.0;
    for (final p in top) {
      sum += relativeLuminance(argbToRgb(p));
    }
    return FocusInkSource(sample, small, sum / top.length);
  }
}

/// One palette per artwork. In the live pool, [dark] is the paper's polarity, whatever the app's theme.
@immutable
final class FocusInkPalette {
  const FocusInkPalette({
    required this.dark,
    required this.mono,
    required this.primaryHue,
    required this.primaryChroma,
    required this.area,
    required this.cum,
    required this.accent,
    required this.base,
    required this.paper,
    required this.lyricActive,
    required this.lyricRest,
    required this.title,
    required this.dim,
    required this.pigment,
    required this.pigmentRim,
    required this.small,
    required this.band,
    this.solid = 0,
  });

  final bool dark;

  /// No colour worth the name.
  final bool mono;
  final double primaryHue;
  final double primaryChroma;

  /// The pool's four inks in OKLab, biggest share first.
  final List<List<double>> area;

  /// Cumulative shares of the first three inks (the pool's band edges).
  final List<double> cum;

  /// The accent ink, OKLab.
  final List<double> accent;
  final Rgb base;
  final Rgb paper;
  final Rgb lyricActive;
  final Rgb lyricRest;
  final Rgb title;
  final Rgb dim;
  final Rgb pigment;
  final Rgb pigmentRim;

  /// 32×32 ARGB: the blurred cover ([FocusInkSource.small32]) and the same blurred on (still palette: pressed into
  /// its band).
  final Uint32List small;
  final Uint32List band;

  /// Confidence that the cover's edges are a uniform paper colour.
  final double solid;

  /// The paper the words turn to over deep ink.
  Rgb get inverse => dark ? base : paper;

  /// The still picture's mean lightness on light paper (whiter under a black-and-white cover's black ink).
  double get lightMean => 0.872 + (mono ? 0.06 * math.min(1, _acc * 2) : 0);

  /// The same on dark paper.
  double get darkMean => _darkL - (mono ? 0.12 * math.min(1, _acc * 2) : 0);

  /// The pool's colour over a cover that is under water (a track change).
  Rgb get water {
    final l = labToLinear(area[0][0], area[0][1], area[0][2]);
    return [linearToSrgb(l[0]), linearToSrgb(l[1]), linearToSrgb(l[2])];
  }
}

// ---- the live palette -------------------------------------------------------------------------------------------

/// The paper and two washes of the ink. A colour spread along several sides wins over a large object touching just
/// one side; [FocusInkPalette.solid] keeps continuous confidence for almost-solid photos.
FocusInkPalette focusCoverInk(FocusInkSource source) {
  const size = FocusInkSource.sampleSize;
  final pixels = [for (final p in source.sample40) argbToRgb(p)];
  final rim = List.generate(4, (_) => <Rgb>[]);
  for (var i = 0; i < size; i++) {
    for (final j in const [0, 2, 4]) {
      rim[0].add(pixels[j * size + i]);
      rim[1].add(pixels[i * size + size - 1 - j]);
      rim[2].add(pixels[(size - 1 - j) * size + i]);
      rim[3].add(pixels[i * size + j]);
    }
  }
  final border = [for (final side in rim) ...side];
  const weights = [1.18, 1.12, .85, .85];
  final seed = _maxBy([for (var i = 0; i < border.length; i += 7) border[i]], (c) {
    var sum = 0.0;
    for (var side = 0; side < 4; side++) {
      var support = 0.0;
      for (final p in rim[side]) {
        support += _smooth(1 - _distance2(p, c) / 5800);
      }
      sum += weights[side] * math.sqrt(support);
    }
    return sum;
  });
  Rgb center(Rgb key, double radius) {
    final sum = [0.0, 0.0, 0.0];
    var total = 0.0;
    for (final p in border) {
      final weight = _smooth(1 - _distance2(p, key) / (radius * radius));
      total += weight;
      for (var c = 0; c < 3; c++) {
        sum[c] += p[c] * weight;
      }
    }
    return total == 0 ? key : [for (final s in sum) s / total];
  }

  final key = center(center(seed, 76), 67);
  final matte = center(key, 28);
  final edgeFit = _share(border, (p) => _distance2(p, matte) < 900);
  final areaFit = _share(pixels, (p) => _distance2(p, matte) < 1024);
  final solid = _smooth((edgeFit - .61) / .27) * _smooth((areaFit - .20) / .24);
  final coloured = _share(pixels, (p) => _distance2(p, matte) > 4900 && _saturation(p) > 50);
  // A wordmark on green is not black pigment. Flowers on black, however, supply the ink.
  final simple = solid * math.max(_smooth((areaFit - .68) / .18), 1 - _smooth((coloured - .012) / .09));

  final groups = [for (final c in kmeans([for (final p in pixels) toLab(p)], 7)) labToRgb(c.lab)];
  final subject = _maxBy(groups, (c) => _saturation(c) * _distance2(c, key));
  // Extend the quieter colour of the open upper-right edge, even if the foreground shares its luminance (e.g. red
  // light against a violet sky).
  final open = _sortedDescending(
    [...rim[1], ...rim[1], ...rim[0]].where((c) => _distance2(c, key) < 69 * 69).toList(),
    (c) => _saturation(c) + .93 * _chromatic(c, subject) - .22 * math.sqrt(_distance2(c, key)),
  );
  final related = open.take(math.max(1, open.length * 16 ~/ 100)).toList();
  final Rgb sky;
  if (related.isEmpty) {
    sky = key;
  } else {
    final sum = [0.0, 0.0, 0.0];
    for (final p in related) {
      for (var c = 0; c < 3; c++) {
        sum[c] += p[c];
      }
    }
    sky = [for (final s in sum) s / related.length];
  }
  final paper = _mix(_boost(_mix(key, sky, .82), 1.18), matte, solid);
  final first = _maxBy(groups, (c) => math.sqrt(_distance2(c, paper)) * (.085 + _saturation(c) / 190));
  final second = _maxBy(groups, (c) => _saturation(c) * _chromatic(c, first));
  Rgb family(double dir) => [
    for (var c = 0; c < 3; c++) (paper[c] + dir * .135 * (paper[(c + 1) % 3] - paper[(c + 2) % 3])).clamp(0.0, 1.0),
  ];
  final richness = _smooth((_saturation(paper) - 14) / 64);
  final lighter = _mix(_mix(paper, _white, .25), family(1), .72 * richness);
  final deeper = _mix(_mix(paper, _black, .19), family(-1), .69 * richness);
  final accent = _mix(_boost(first, 1.23 + .15 * solid), lighter, simple);
  final sibling = _mix(_mix(_mix(paper, second, .32), _boost(second, 1.9), solid), deeper, simple);
  final wash = .22 + .28 * simple;
  final colours = [paper, _mix(paper, sibling, wash), _mix(paper, accent, .09), _mix(paper, accent, wash)];
  final dark = relativeLuminance(paper) < .18;
  final text = dark ? _mix(_white, paper, .045) : _mix(_black, paper, .085);
  final primary = labToLch(toLab(paper));
  return FocusInkPalette(
    dark: dark,
    mono: groups.every((c) => _saturation(c) < 14),
    primaryHue: primary[2],
    primaryChroma: primary[1],
    area: [for (final c in colours) toLab(c)],
    cum: const [.28, .53, .76],
    accent: toLab(accent),
    base: paper,
    paper: paper,
    lyricActive: text,
    lyricRest: _mix(text, paper, .12),
    title: text,
    dim: _mix(text, paper, .16),
    pigment: accent,
    pigmentRim: sibling,
    small: source.small32,
    band: gaussianBlur(source.small32, 32, 32, 3),
    solid: solid,
  );
}

const Rgb _white = [1.0, .99, .965];
const Rgb _black = [.025, .035, .055];

double _smooth(double x) {
  final t = x.clamp(0.0, 1.0);
  return t * t * (3 - 2 * t);
}

Rgb _mix(Rgb a, Rgb b, double t) => [for (var i = 0; i < 3; i++) a[i] + (b[i] - a[i]) * t];

double _saturation(Rgb a) => (math.max(a[0], math.max(a[1], a[2])) - math.min(a[0], math.min(a[1], a[2]))) * 255;

double _luma(Rgb a) => .28 * a[0] + .61 * a[1] + .11 * a[2];

Rgb _boost(Rgb a, double scale) {
  final l = _luma(a);
  return [for (final v in a) (l + (v - l) * scale).clamp(0.0, 1.0)];
}

double _distance2(Rgb a, Rgb b, [double bias = 0]) {
  final r = a[0] - b[0] - bias;
  final g = a[1] - b[1] - bias;
  final blue = a[2] - b[2] - bias;
  return (r * r + g * g + blue * blue) * 255 * 255;
}

double _chromatic(Rgb a, Rgb b) => math.sqrt(_distance2(a, b, _luma(a) - _luma(b)));

double _share(List<Rgb> of, bool Function(Rgb) test) {
  var n = 0;
  for (final p in of) {
    if (test(p)) n++;
  }
  return n / of.length;
}

/// The first of [items] with the largest [of] (Kotlin's maxBy). [items] is not empty.
T _maxBy<T>(List<T> items, double Function(T) of) {
  var best = items.first;
  var most = of(best);
  for (var i = 1; i < items.length; i++) {
    final v = of(items[i]);
    if (v > most) {
      most = v;
      best = items[i];
    }
  }
  return best;
}

/// [items] from the largest [of] down, equal ones in their own order (Dart's sort alone doesn't keep it).
List<T> _sortedDescending<T>(List<T> items, double Function(T) of) {
  final keyed = [for (final (i, item) in items.indexed) (i, of(item), item)]
    ..sort((a, b) {
      final c = b.$2.compareTo(a.$2);
      return c != 0 ? c : a.$1.compareTo(b.$1);
    });
  return [for (final e in keyed) e.$3];
}

// ---- the still palette ------------------------------------------------------------------------------------------

/// A k-means group: its centre in OKLab and OKLCH, and its share of the points.
@visibleForTesting
final class InkCluster {
  InkCluster(this.lab, this.n) : lch = labToLch(lab);
  final List<double> lab;
  final List<double> lch;
  final double n;
}

/// The prototype's k-means: farthest-point seeding from the middle pixel, 10 rounds, clusters over 1%.
@visibleForTesting
List<InkCluster> kmeans(List<List<double>> pts, int k) {
  double d2(List<double> p, List<double> c) {
    final x = p[0] - c[0];
    final y = p[1] - c[1];
    final z = p[2] - c[2];
    return x * x + y * y + z * z;
  }

  final centres = [
    [...pts[pts.length ~/ 2]],
  ];
  while (centres.length < k) {
    var best = pts.first;
    var bd = -1.0;
    for (final p in pts) {
      var d = double.infinity;
      for (final c in centres) {
        d = math.min(d, d2(p, c));
      }
      if (d > bd) {
        bd = d;
        best = p;
      }
    }
    centres.add([...best]);
  }
  final counts = List.filled(k, 0);
  for (var round = 0; round < 10; round++) {
    final s = List.generate(k, (_) => [0.0, 0.0, 0.0]);
    counts.fillRange(0, k, 0);
    for (final p in pts) {
      var bi = 0;
      var bd = double.infinity;
      for (var i = 0; i < k; i++) {
        final d = d2(p, centres[i]);
        if (d < bd) {
          bd = d;
          bi = i;
        }
      }
      for (var c = 0; c < 3; c++) {
        s[bi][c] += p[c];
      }
      counts[bi]++;
    }
    for (var i = 0; i < k; i++) {
      if (counts[i] == 0) continue;
      for (var c = 0; c < 3; c++) {
        centres[i][c] = s[i][c] / counts[i];
      }
    }
  }
  return [
    for (var i = 0; i < k; i++)
      if (counts[i] / pts.length > 0.01) InkCluster(centres[i], counts[i] / pts.length),
  ];
}

final class _Ink {
  _Ink(this.lch, this.n);
  final List<double> lch;
  final double n;
}

/// The still palette of [source] for the [dark] or light theme: k-means (7) in OKLab; the most chromatic big cluster
/// is the primary, three more inks are picked by share × chroma, at least 22° of hue (or 0.2 of lightness) apart;
/// their lightness order is kept and they are placed in a band words read on.
FocusInkPalette focusInkPalette(FocusInkSource source, {required bool dark}) {
  final cl = kmeans([for (final p in source.sample40) toLab(argbToRgb(p))], 7);
  var maxC = 0.0;
  for (final c in cl) {
    if (c.n > 0.02) maxC = math.max(maxC, c.lch[1]);
  }
  final mono = maxC < 0.04;
  final big = cl.where((c) => c.n > 0.04).toList();
  final prim = big.isEmpty ? cl.first : _maxBy(big, (c) => c.lch[1]);
  final inks = [_Ink(prim.lch, prim.n)];
  for (final q in _sortedDescending(cl, (c) => c.n * (0.25 + c.lch[1] * 6))) {
    if (inks.length >= 4) break;
    if (identical(q, prim)) continue;
    final ok = mono
        ? inks.every((i) => (i.lch[0] - q.lch[0]).abs() > 0.06)
        : inks.every((i) => hueDistance(i.lch[2], q.lch[2]) > 22 || (i.lch[0] - q.lch[0]).abs() > 0.2);
    if (ok) inks.add(_Ink(q.lch, q.n));
  }
  final ph = prim.lch[2];
  final pc = prim.lch[1];
  final fill = [(ph + 40, pc * 0.7), (ph - 35, pc * 0.6), (ph + 15, pc * 0.9)];
  while (inks.length < 4) {
    final f = fill[inks.length - 1];
    inks.add(_Ink([prim.lch[0], mono ? pc : f.$2, (f.$1 + 360) % 360], 0));
  }
  final byL = _sortedDescending(inks, (q) => -q.lch[0]);
  final slots = dark ? const [0.33, 0.39, 0.44, 0.50] : const [0.81, 0.85, 0.89, 0.93];
  final cMax = dark ? 0.13 : 0.10;
  final cMin = mono
      ? 0.0
      : dark
      ? 0.05
      : 0.04;
  final toned = [
    for (final (i, q) in byL.indexed) lch(slots[i], math.min(cMax, math.max(cMin, q.lch[1])), q.lch[2]),
  ];
  // The cover's edge colours pressed into the readable band.
  final band = Uint32List(source.small32.length);
  for (var i = 0; i < band.length; i++) {
    final l = labToLch(toLab(argbToRgb(source.small32[i])));
    final lb = dark ? math.min(0.46, math.max(0.28, l[0] * 0.55)) : math.min(0.92, math.max(0.80, 0.78 + l[0] * 0.14));
    band[i] = rgbToArgb(lch(lb, math.min(cMax * 0.8, l[1]), l[2]));
  }
  // Watercolour pigment: the most chromatic ink, yellow / olive held back (mud at mid lightness).
  final chromaticInks = inks.where((q) => q.lch[1] > 0.03).toList();
  final pg = chromaticInks.isEmpty
      ? null
      : _maxBy(
          chromaticInks,
          (q) => q.lch[1] * (q.lch[2] > 70 && q.lch[2] < 118 ? 0.35 : 1.0) * (0.4 + math.min(1.0, q.n * 4)),
        );
  final pgH = pg?.lch[2] ?? ph;
  final pgC = pg?.lch[1] ?? pc;
  // The toned inks by the share of the cover they cover (the pool keeps that balance).
  final byArea = _sortedDescending([
    for (final q in inks) (toned[byL.indexOf(q)], math.max(0.1, q.n)),
  ], (e) => e.$2);
  var total = 0.0;
  for (final e in byArea) {
    total += e.$2;
  }
  var acc = 0.0;
  final cum = [for (final e in byArea.take(3)) acc += e.$2 / total];
  bool yellow(double h) => h > 60 && h < 128;
  final accents = cl.where((c) => c.n > 0.03 && c.lch[1] > 0.04).toList();
  final candA = accents.isEmpty
      ? null
      : _maxBy(accents, (c) => c.lch[1] * (0.4 + math.min(1.0, c.n * 4)) * (yellow(c.lch[2]) ? 0.3 : 1.0));
  final aH = candA?.lch[2] ?? ph;
  final aC = candA?.lch[1] ?? pc;
  final accent = dark
      ? lch(mono ? 0.94 : 0.80, mono ? math.min(0.012, pc) : math.min(0.16, math.max(0.09, aC * 1.2)), aH)
      : lch(
          mono
              ? 0.20
              : yellow(aH)
              ? 0.66
              : 0.40,
          mono ? math.min(0.012, pc) : math.min(0.17, math.max(0.10, aC * 1.3)),
          aH,
        );
  Rgb tint(double l, double most, double share) => lch(l, math.min(most, pc * share), ph);
  return FocusInkPalette(
    dark: dark,
    mono: mono,
    primaryHue: ph,
    primaryChroma: pc,
    area: [for (final e in byArea) toLab(e.$1)],
    cum: cum,
    accent: toLab(accent),
    base: dark ? tint(0.16, 0.03, 0.3) : tint(0.965, 0.014, 0.15),
    paper: dark ? tint(0.15, 0.03, 0.3) : tint(0.972, 0.012, 0.1),
    lyricActive: dark ? tint(0.93, 0.10, 0.9) : tint(0.37, 0.15, 1.2),
    lyricRest: dark ? tint(0.95, 0.02, 0.2) : tint(0.35, 0.07, 0.5),
    title: dark ? tint(0.96, 0.03, 0.3) : tint(0.22, 0.05, 0.4),
    dim: dark ? tint(0.84, 0.03, 0.3) : tint(0.36, 0.04, 0.3),
    pigment: dark
        ? lch(0.72, math.min(0.15, math.max(0.07, pgC * 1.2)), pgH)
        : lch(0.66, math.min(0.16, math.max(0.08, pgC * 1.3)), pgH),
    pigmentRim: dark
        ? lch(0.84, math.min(0.12, math.max(0.06, pgC)), pgH)
        : lch(0.50, math.min(0.15, math.max(0.07, pgC * 1.2)), pgH),
    small: source.small32,
    band: band,
  );
}

// ---- pixels -----------------------------------------------------------------------------------------------------

/// Samples the [sw] by [sh] window at ([sx], [sy]) of [pixels] bilinearly at the centres of a [dw] by [dh] grid.
Uint32List bilinearResample(
  Uint32List pixels,
  int width,
  int height,
  double sx,
  double sy,
  double sw,
  double sh,
  int dw,
  int dh,
) {
  final out = Uint32List(dw * dh);
  int px(int x, int y) => pixels[y.clamp(0, height - 1) * width + x.clamp(0, width - 1)];
  for (var gy = 0; gy < dh; gy++) {
    final fy = sy + (gy + 0.5) * sh / dh - 0.5;
    final y0 = fy.floor();
    final ty = fy - y0;
    for (var gx = 0; gx < dw; gx++) {
      final fx = sx + (gx + 0.5) * sw / dw - 0.5;
      final x0 = fx.floor();
      final tx = fx - x0;
      final a = px(x0, y0);
      final b = px(x0 + 1, y0);
      final c = px(x0, y0 + 1);
      final d = px(x0 + 1, y0 + 1);
      int ch(int shift) {
        final top = ((a >> shift) & 0xFF) * (1 - tx) + ((b >> shift) & 0xFF) * tx;
        final bottom = ((c >> shift) & 0xFF) * (1 - tx) + ((d >> shift) & 0xFF) * tx;
        return (top * (1 - ty) + bottom * ty + 0.5).toInt().clamp(0, 255);
      }

      out[gy * dw + gx] = 0xFF000000 | (ch(16) << 16) | (ch(8) << 8) | ch(0);
    }
  }
  return out;
}

/// A separable Gaussian blur of [pixels] ([w] by [h] ARGB, opaque), edges clamped.
Uint32List gaussianBlur(Uint32List pixels, int w, int h, double sigma) {
  final r = (sigma * 3).ceil();
  final k = [for (var i = -r; i <= r; i++) math.exp(-(i * i) / (2 * sigma * sigma))];
  var ks = 0.0;
  for (final v in k) {
    ks += v;
  }
  int byte(double sum) => (sum / ks + 0.5).toInt().clamp(0, 255);
  Uint32List pass(Uint32List src, bool horizontal) {
    final out = Uint32List(w * h);
    for (var y = 0; y < h; y++) {
      for (var x = 0; x < w; x++) {
        var cr = 0.0;
        var cg = 0.0;
        var cb = 0.0;
        for (var j = -r; j <= r; j++) {
          final p = horizontal ? src[y * w + (x + j).clamp(0, w - 1)] : src[(y + j).clamp(0, h - 1) * w + x];
          final wt = k[j + r];
          cr += ((p >> 16) & 0xFF) * wt;
          cg += ((p >> 8) & 0xFF) * wt;
          cb += (p & 0xFF) * wt;
        }
        out[y * w + x] = 0xFF000000 | (byte(cr) << 16) | (byte(cg) << 8) | byte(cb);
      }
    }
    return out;
  }

  return pass(pass(pixels, true), false);
}

/// How much of the paper's tooth, grain and granulation shows: flat, strongly coloured paper keeps less of it.
double focusPaperTexture(double solid, Rgb paper) {
  final chroma = (_saturation(paper) / 255).clamp(0.0, 1.0);
  return 1 - solid * (0.48 + 0.38 * math.min(chroma / 0.72, 1));
}
