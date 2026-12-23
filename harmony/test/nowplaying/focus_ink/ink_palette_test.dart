import 'dart:io';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_ink.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';
import 'package:yoin/nowplaying/focus_ink/ink_math.dart';
import 'package:yoin/nowplaying/focus_ink/ink_params.dart';

/// Android FocusInkPaletteTest: the seeds are what the owner's prototype computed from the very same covers.
typedef _Golden = ({String key, List<double> edge, List<double> seed});

List<_Golden> _read() {
  final out = <_Golden>[];
  for (final line in File('test/nowplaying/focus_ink/fixtures/palette-golden.txt').readAsLinesSync()) {
    if (line.trim().isEmpty || line.startsWith('#')) continue;
    final [key, ...numbers] = line.trim().split(' ');
    final n = [for (final v in numbers) double.parse(v)];
    out.add((key: key, edge: n.sublist(0, 5), seed: n.sublist(5)));
  }
  return out;
}

void _close(String what, List<double> want, List<double> got, double tol) {
  expect(got.length, want.length, reason: what);
  for (var i = 0; i < want.length; i++) {
    expect(got[i], closeTo(want[i], tol), reason: '$what[$i]');
  }
}

void main() {
  final goldens = _read();

  test('seeds the edge and the pool like the prototype', () {
    expect(goldens.length, greaterThanOrEqualTo(4));
    for (final g in goldens) {
      final e = FocusEdgeShape.of(g.key);
      const v = FocusInkParams.edgeVar;
      expect(e.seedX, closeTo(g.edge[0], 1e-3));
      expect(e.seedY, closeTo(g.edge[1], 1e-3));
      expect(e.undulation, closeTo(g.edge[2] * v + (1 - v), 1e-5));
      expect(e.tendrils, closeTo((g.edge[3] * v + (1 - v)) * FocusInkParams.edgeTen, 1e-5));
      expect(e.depth, closeTo(g.edge[4] * v + (1 - v), 1e-5));
      final s = focusPoolSeed(g.key);
      expect(s.$1, closeTo(g.seed[0], 1e-4));
      expect(s.$2, closeTo(g.seed[1], 1e-4));
    }
  });

  test('reads a plain cover', () {
    final white = Uint32List(64 * 64)..fillRange(0, 64 * 64, 0xFFFFFFFF);
    final s = FocusInkSource.from(white, 64, 64)!;
    expect(s.sample40[0], 0xFFFFFFFF);
    expect(s.topLuminance, closeTo(1, 1e-4));
    expect(FocusInkSource.from(white, 0, 64), isNull);
    expect(FocusInkSource.from(white, 65, 64), isNull);
  });

  test('round-trips OKLab', () {
    final back = labToRgb(toLab([0.2, 0.6, 0.9]));
    _close('rgb', [0.2, 0.6, 0.9], back, 1e-6);
  });
}
