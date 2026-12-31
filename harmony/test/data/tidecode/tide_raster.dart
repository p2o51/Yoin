/// A tiny supersampled rasteriser for the tide code tests (Android :shared TideRaster).
library;

import 'dart:math' as math;
import 'dart:typed_data';

import 'package:yoin/data/tidecode/tide_code.dart';
import 'package:yoin/data/tidecode/tide_mark.dart';

/// [layout] drawn [height] px tall, turned by [angle] (rad), with half its height of paper round it.
TideGray renderTide(TideCodeLayout layout, double height, double angle, {required int paper, required int ink}) {
  final s = height / layout.height;
  final margin = 0.5 * height;
  final c = math.cos(angle);
  final sn = math.sin(angle);
  final w = ((c.abs() * layout.width + sn.abs() * layout.height) * s + 2 * margin).toInt() + 1;
  final h = ((sn.abs() * layout.width + c.abs() * layout.height) * s + 2 * margin).toInt() + 1;
  final out = Uint8List(w * h);
  const ss = 3;
  for (var py = 0; py < h; py++) {
    for (var px = 0; px < w; px++) {
      var hits = 0;
      for (var sy = 0; sy < ss; sy++) {
        for (var sx = 0; sx < ss; sx++) {
          final ix = px + (sx + 0.5) / ss - w / 2;
          final iy = py + (sy + 0.5) / ss - h / 2;
          // image → design (inverse rotation about the code's centre)
          final dx = (c * ix + sn * iy) / s + layout.width / 2;
          final dy = (-sn * ix + c * iy) / s + layout.height / 2;
          if (_inked(layout, dx, dy)) hits++;
        }
      }
      out[py * w + px] = (paper + (ink - paper) * hits / (ss * ss)).toInt();
    }
  }
  return TideGray(w, h, out);
}

bool _inked(TideCodeLayout layout, double x, double y) {
  double far(double cx, double cy) => math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy));
  final m = layout.mark;
  if (m != null) {
    final k = TideCode.markSize / m.size;
    if (TideMark.contains((x - m.x) * k, (y - m.y) * k)) return true;
  }
  for (final d in layout.dots) {
    if (far(d.x, d.y) <= d.diameter / 2) return true;
  }
  for (final r in layout.rings) {
    final dist = far(r.x, r.y);
    if (dist <= r.dotDiameter / 2) return true;
    if (dist <= r.outerDiameter / 2 && dist >= r.outerDiameter / 2 - r.stroke) return true;
  }
  return false;
}
