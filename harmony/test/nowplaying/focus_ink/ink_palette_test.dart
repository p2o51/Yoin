import 'dart:io';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_ink.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';
import 'package:yoin/nowplaying/focus_ink/ink_math.dart';
import 'package:yoin/nowplaying/focus_ink/ink_params.dart';

/// Android FocusInkPaletteTest: the goldens are what the owner's prototype computed from the very same pixels.
final class _Golden {
  _Golden(this.key);
  final String key;
  late Uint32List sample;
  late Uint32List small;
  late List<double> edge;
  late List<double> seed;
  final Map<String, List<double>> values = {};
  FocusInkSource get source => FocusInkSource(sample, small, 0.5);
}

List<_Golden> _read() {
  final out = <_Golden>[];
  for (final line in File('test/nowplaying/focus_ink/fixtures/palette-golden.txt').readAsLinesSync()) {
    if (line.trim().isEmpty || line.startsWith('#')) continue;
    final parts = line.trim().split(' ');
    Uint32List colours() => Uint32List.fromList([for (final p in parts.skip(1)) 0xFF000000 | int.parse(p, radix: 16)]);
    List<double> numbers(int from) => [for (final p in parts.skip(from)) double.parse(p)];
    switch (parts[0]) {
      case 'cover':
        out.add(_Golden(parts[1]));
      case 'sample':
        out.last.sample = colours();
      case 'small':
        out.last.small = colours();
      case 'edge':
        out.last.edge = numbers(1);
      case 'seed':
        out.last.seed = numbers(1);
      default:
        out.last.values['${parts[0]} ${parts[1]}'] = numbers(2);
    }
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

  test("matches the prototype's palette on the same pixels", () {
    expect(goldens.length, greaterThanOrEqualTo(4));
    for (final g in goldens) {
      for (final theme in ['light', 'dark']) {
        final p = focusInkPalette(g.source, dark: theme == 'dark');
        final tag = '${g.key}/$theme';
        List<double> want(String name) => g.values['$theme $name']!;
        expect(p.mono, want('mono')[0] == 1, reason: tag);
        expect(p.primaryHue, closeTo(want('mono')[1], 1e-6), reason: tag);
        expect(p.primaryChroma, closeTo(want('mono')[2], 1e-9), reason: tag);
        _close('$tag area', want('area'), [for (final a in p.area) ...a], 1e-6);
        _close('$tag cum', want('cum'), p.cum, 1e-9);
        _close('$tag accent', want('acc'), p.accent, 1e-6);
        _close('$tag base', want('base'), p.base, 1e-6);
        _close('$tag paper', want('paper'), p.paper, 1e-6);
        _close('$tag lyrA', want('lyrA'), p.lyricActive, 1e-6);
        _close('$tag lyrR', want('lyrR'), p.lyricRest, 1e-6);
        _close('$tag title', want('title'), p.title, 1e-6);
        _close('$tag pig', want('pig'), p.pigment, 1e-6);
        _close('$tag pigRim', want('pigRim'), p.pigmentRim, 1e-6);
      }
    }
  });

  test('seeds the edge and the pool like the prototype', () {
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

  test("keeps the words readable over the pool's lightness floor", () {
    for (final g in goldens) {
      final light = focusInkPalette(g.source, dark: false);
      expect(contrastRatio(light.lyricActive, lch(0.835, 0, 0)), greaterThanOrEqualTo(4.5), reason: g.key);
      final dark = focusInkPalette(g.source, dark: true);
      final ceiling = lch(0.44 + (dark.darkMean - 0.30), 0, 0);
      expect(contrastRatio(dark.lyricActive, ceiling), greaterThanOrEqualTo(4.5), reason: g.key);
    }
  });

  test('reads a plain cover', () {
    final white = Uint32List(64 * 64)..fillRange(0, 64 * 64, 0xFFFFFFFF);
    final s = FocusInkSource.from(white, 64, 64)!;
    expect(s.sample40[0], 0xFFFFFFFF);
    expect(s.topLuminance, closeTo(1, 1e-4));
    final p = focusInkPalette(s, dark: false);
    expect(p.mono, isTrue);
    expect(p.area.length, 4);
    expect(FocusInkSource.from(white, 0, 64), isNull);
    expect(FocusInkSource.from(white, 65, 64), isNull);
  });

  test('round-trips OKLab', () {
    final back = labToRgb(toLab([0.2, 0.6, 0.9]));
    _close('rgb', [0.2, 0.6, 0.9], back, 1e-6);
  });
}
