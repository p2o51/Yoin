import 'dart:math' as math;
import 'dart:typed_data';

/// [argb] (opaque, [w] by [h]) as it comes back from a baseline JPEG at [quality]: YCbCr with halved chroma, 8×8 DCT
/// blocks through the standard tables, scaled as Java's ImageIO scales them (the encoder the Android tests use). No
/// entropy coding: that loses nothing.
Uint32List throughJpeg(Uint32List argb, int w, int h, double quality) {
  final scale = quality < 0.5 ? 0.5 / quality : 2 - 2 * quality;
  List<int> table(List<int> t) => [for (final v in t) (v * scale + 0.5).toInt().clamp(1, 255)];
  final luma = Float64List(w * h);
  final cw = (w + 1) ~/ 2;
  final ch = (h + 1) ~/ 2;
  final cb = Float64List(cw * ch);
  final cr = Float64List(cw * ch);
  final n = Float64List(cw * ch);
  for (var y = 0; y < h; y++) {
    for (var x = 0; x < w; x++) {
      final p = argb[y * w + x];
      final r = (p >> 16) & 0xFF;
      final g = (p >> 8) & 0xFF;
      final b = p & 0xFF;
      luma[y * w + x] = 0.299 * r + 0.587 * g + 0.114 * b;
      final c = (y ~/ 2) * cw + x ~/ 2;
      cb[c] += 128 - 0.168736 * r - 0.331264 * g + 0.5 * b;
      cr[c] += 128 + 0.5 * r - 0.418688 * g - 0.081312 * b;
      n[c]++;
    }
  }
  for (var i = 0; i < n.length; i++) {
    cb[i] /= n[i];
    cr[i] /= n[i];
  }
  _blocks(luma, w, h, table(_lumaTable));
  _blocks(cb, cw, ch, table(_chromaTable));
  _blocks(cr, cw, ch, table(_chromaTable));
  final out = Uint32List(w * h);
  for (var y = 0; y < h; y++) {
    for (var x = 0; x < w; x++) {
      final l = luma[y * w + x];
      final u = _between(cb, cw, ch, x, y) - 128;
      final v = _between(cr, cw, ch, x, y) - 128;
      int byte(double d) => d.round().clamp(0, 255);
      out[y * w + x] =
          0xFF000000 |
          (byte(l + 1.402 * v) << 16) |
          (byte(l - 0.344136 * u - 0.714136 * v) << 8) |
          byte(l + 1.772 * u);
    }
  }
  return out;
}

/// The halved [plane] at full-size ([x], [y]): three parts its own cell, one the neighbour's, each way (what libjpeg's
/// decoder does by default).
double _between(Float64List plane, int w, int h, int x, int y) {
  final cx = x ~/ 2;
  final cy = y ~/ 2;
  final nx = (cx + (x.isEven ? -1 : 1)).clamp(0, w - 1);
  final ny = (cy + (y.isEven ? -1 : 1)).clamp(0, h - 1);
  return (9 * plane[cy * w + cx] + 3 * plane[cy * w + nx] + 3 * plane[ny * w + cx] + plane[ny * w + nx]) / 16;
}

final List<double> _cos = [
  for (var u = 0; u < 8; u++)
    for (var x = 0; x < 8; x++) (u == 0 ? math.sqrt(1 / 8) : 0.5) * math.cos((2 * x + 1) * u * math.pi / 16),
];

void _blocks(Float64List plane, int w, int h, List<int> q) {
  final block = Float64List(64);
  final half = Float64List(64);
  void turn(bool forward) {
    // rows, then columns
    for (var pass = 0; pass < 2; pass++) {
      for (var row = 0; row < 8; row++) {
        for (var k = 0; k < 8; k++) {
          var s = 0.0;
          for (var x = 0; x < 8; x++) {
            s += block[row * 8 + x] * (forward ? _cos[k * 8 + x] : _cos[x * 8 + k]);
          }
          half[k * 8 + row] = s;
        }
      }
      block.setAll(0, half);
    }
  }

  for (var by = 0; by < h; by += 8) {
    for (var bx = 0; bx < w; bx += 8) {
      for (var i = 0; i < 64; i++) {
        block[i] = plane[math.min(by + i ~/ 8, h - 1) * w + math.min(bx + i % 8, w - 1)] - 128;
      }
      turn(true);
      for (var i = 0; i < 64; i++) {
        block[i] = (block[i] / q[i]).roundToDouble() * q[i];
      }
      turn(false);
      for (var i = 0; i < 64; i++) {
        final y = by + i ~/ 8;
        final x = bx + i % 8;
        if (y < h && x < w) plane[y * w + x] = (block[i] + 128).roundToDouble().clamp(0, 255);
      }
    }
  }
}

const _lumaTable = [
  16, 11, 10, 16, 24, 40, 51, 61, //
  12, 12, 14, 19, 26, 58, 60, 55,
  14, 13, 16, 24, 40, 57, 69, 56,
  14, 17, 22, 29, 51, 87, 80, 62,
  18, 22, 37, 56, 68, 109, 103, 77,
  24, 35, 55, 64, 81, 104, 113, 92,
  49, 64, 78, 87, 103, 121, 120, 101,
  72, 92, 95, 98, 112, 100, 103, 99,
];

const _chromaTable = [
  17, 18, 24, 47, 99, 99, 99, 99, //
  18, 21, 26, 66, 99, 99, 99, 99,
  24, 26, 56, 99, 99, 99, 99, 99,
  47, 66, 99, 99, 99, 99, 99, 99,
  99, 99, 99, 99, 99, 99, 99, 99,
  99, 99, 99, 99, 99, 99, 99, 99,
  99, 99, 99, 99, 99, 99, 99, 99,
  99, 99, 99, 99, 99, 99, 99, 99,
];
