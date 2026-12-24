/// OKLab / OKLCH for Focus's ink (Android FocusInkColor.kt): the same matrices as the shaders, so a colour picked
/// here lands in the pool unchanged. Pure Dart, safe on any isolate.
library;

import 'dart:math' as math;

/// An sRGB colour, 0..1 each: `[r, g, b]`.
typedef Rgb = List<double>;

double srgbToLinear(double c) => c <= 0.04045 ? c / 12.92 : math.pow((c + 0.055) / 1.055, 2.4).toDouble();

double linearToSrgb(double c) {
  final v = c.clamp(0.0, 1.0);
  return v <= 0.0031308 ? 12.92 * v : 1.055 * math.pow(v, 1 / 2.4) - 0.055;
}

double _cbrt(double x) {
  if (x == 0) return 0;
  final a = x.abs();
  final y = math.pow(a, 1 / 3).toDouble();
  // One Newton step takes pow's 1/3 (which is not a third) to a true cube root.
  final z = y - (y * y * y - a) / (3 * y * y);
  return x < 0 ? -z : z;
}

double _cube(double x) => x * x * x;

/// sRGB 0..1 to OKLab (L, a, b).
List<double> rgbToLab(double r, double g, double b) {
  final lr = srgbToLinear(r);
  final lg = srgbToLinear(g);
  final lb = srgbToLinear(b);
  final l = _cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb);
  final m = _cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb);
  final s = _cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb);
  return [
    0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
    1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
    0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
  ];
}

List<double> toLab(Rgb c) => rgbToLab(c[0], c[1], c[2]);

/// OKLab to linear sRGB (may fall outside 0..1).
List<double> labToLinear(double L, double a, double b) {
  final l = _cube(L + 0.3963377774 * a + 0.2158037573 * b);
  final m = _cube(L - 0.1055613458 * a - 0.0638541728 * b);
  final s = _cube(L - 0.0894841775 * a - 1.2914855480 * b);
  return [
    4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
    -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
    -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
  ];
}

/// OKLab to OKLCH (L, C, h in degrees 0..360).
List<double> labToLch(List<double> lab) => [
  lab[0],
  math.sqrt(lab[1] * lab[1] + lab[2] * lab[2]),
  (math.atan2(lab[2], lab[1]) * 180 / math.pi + 360) % 360,
];

Rgb _encode(List<double> linear) => [linearToSrgb(linear[0]), linearToSrgb(linear[1]), linearToSrgb(linear[2])];

/// The colour at that lightness and hue, its chroma bisected down until it fits sRGB.
// ignore: non_constant_identifier_names
Rgb lch(double L, double C, double h) {
  final hr = h * math.pi / 180;
  final ca = math.cos(hr);
  final sa = math.sin(hr);
  bool inGamut(double c) => labToLinear(L, c * ca, c * sa).every((v) => v >= -0.0005 && v <= 1.0005);
  var chroma = C;
  if (!inGamut(chroma)) {
    var lo = 0.0;
    var hi = chroma;
    for (var i = 0; i < 18; i++) {
      final mid = (lo + hi) / 2;
      if (inGamut(mid)) {
        lo = mid;
      } else {
        hi = mid;
      }
    }
    chroma = lo;
  }
  return _encode(labToLinear(L, chroma * ca, chroma * sa));
}

/// OKLab to sRGB, keeping L and giving up chroma until it fits (the shader's lab2srgb).
Rgb labToRgb(List<double> lab) {
  var a = lab[1];
  var b = lab[2];
  var c = labToLinear(lab[0], a, b);
  for (var i = 0; i < 7; i++) {
    if (c.every((v) => v >= -0.003 && v <= 1.003)) break;
    a *= 0.8;
    b *= 0.8;
    c = labToLinear(lab[0], a, b);
  }
  return _encode(c);
}

double hueDistance(double a, double b) {
  final d = (a - b).abs() % 360;
  return d > 180 ? 360 - d : d;
}

double relativeLuminance(Rgb c) =>
    0.2126 * srgbToLinear(c[0]) + 0.7152 * srgbToLinear(c[1]) + 0.0722 * srgbToLinear(c[2]);

/// WCAG contrast between two sRGB colours.
double contrastRatio(Rgb a, Rgb b) {
  final x = relativeLuminance(a);
  final y = relativeLuminance(b);
  return (math.max(x, y) + 0.05) / (math.min(x, y) + 0.05);
}

/// [c] as opaque ARGB.
int rgbToArgb(Rgb c) {
  int ch(double v) => (v.clamp(0.0, 1.0) * 255 + 0.5).toInt();
  return 0xFF000000 | (ch(c[0]) << 16) | (ch(c[1]) << 8) | ch(c[2]);
}

Rgb argbToRgb(int c) => [((c >> 16) & 0xFF) / 255, ((c >> 8) & 0xFF) / 255, (c & 0xFF) / 255];
