// The paper's static texture, baked once instead of hashed per pixel per frame (Android FocusInkTiles.kt).
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';

import 'ink_images.dart';

/// Size of the grain tile in device pixels (sampled 1:1, repeated by the shaders).
const int inkGrainTileSize = 128;

/// Size of the granulation tile in texels; it covers [inkGranTileDp] dp and repeats.
const int inkGranTileSize = 256;

/// 72 dp = 30 cells of the 2.4 dp lattice and 80 of the 0.9 dp one: both repeat inside it.
const double inkGranTileDp = 72;

double _fract(double x) => x - x.floorToDouble();

double _hash12(double x, double y) {
  final a = _fract(x * .1031);
  final b = _fract(y * .1031);
  final d = a * (b + 33.33) + b * (a + 33.33) + a * (a + 33.33);
  return _fract((a + b + 2 * d) * (a + d));
}

/// Value noise on a lattice that repeats every [period] cells.
double _vnPeriodic(double x, double y, int period) {
  final ix = x.floor();
  final iy = y.floor();
  final fx = x - ix;
  final fy = y - iy;
  final ux = fx * fx * (3 - 2 * fx);
  final uy = fy * fy * (3 - 2 * fy);
  double h(int i, int j) => _hash12((i % period).toDouble(), (j % period).toDouble());
  final a = h(ix, iy);
  final b = h(ix + 1, iy);
  final c = h(ix, iy + 1);
  final d = h(ix + 1, iy + 1);
  final top = a + (b - a) * ux;
  return top + ((c + (d - c) * ux) - top) * uy;
}

Uint8List _grey(int size, double Function(int x, int y) value) {
  final out = Uint8List(size * size * 4);
  for (var y = 0, o = 0; y < size; y++) {
    for (var x = 0; x < size; x++, o += 4) {
      out[o] = out[o + 1] = out[o + 2] = (value(x, y) * 255 + .5).floor().clamp(0, 255);
      out[o + 3] = 255;
    }
  }
  return out;
}

/// Per-pixel paper grain: triangular noise g in -1..1, stored as (g + 1) / 2 (opaque RGBA).
Uint8List inkGrainTile() => _grey(inkGrainTileSize, (x, y) {
      return (_hash12(x.toDouble(), y.toDouble()) + _hash12(x + 71.7, y + 71.7)) / 2;
    });

/// The granulation pattern T (the paper's valleys) over [inkGranTileDp] dp: vn(d / 2.4) x .55 +
/// vn(d / .9 + 7) x .45 - .5, stored as T + .5 (opaque RGBA).
Uint8List inkGranTile() => _grey(inkGranTileSize, (x, y) {
      final dx = (x + .5) / inkGranTileSize * inkGranTileDp;
      final dy = (y + .5) / inkGranTileSize * inkGranTileDp;
      return _vnPeriodic(dx / 2.4, dy / 2.4, 30) * .55 + _vnPeriodic(dx / .9 + 7, dy / .9 + 7, 80) * .45;
    });

(Uint8List, Uint8List) _bake(void _) => (inkGrainTile(), inkGranTile());

/// The two tiles as images: the same for every song, made once for the process (0.3 MB) and never disposed.
class InkTiles {
  const InkTiles(this.grain, this.granulation);
  final ui.Image grain;
  final ui.Image granulation;

  static Future<InkTiles>? _shared;

  static Future<InkTiles> load() => _shared ??= () async {
        final (grain, granulation) = await compute(_bake, null);
        return InkTiles(
          await inkImageOf(grain, inkGrainTileSize, inkGrainTileSize),
          await inkImageOf(granulation, inkGranTileSize, inkGranTileSize),
        );
      }();
}
