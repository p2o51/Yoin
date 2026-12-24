import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_ink.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';
import 'package:yoin/nowplaying/focus_ink/key_inks.dart';

/// Android FocusKeyInksTest: the keys read on the pool's ink, their glyphs read on them, and they stay in order.
void main() {
  Rgb seen(Rgb c) => argbToRgb(rgbToArgb(c));
  final palettes = <(String, FocusInkPalette)>[];

  setUpAll(() {
    void add(String name, int Function(int x, int y) pixel) {
      final data = Uint32List.fromList([for (var i = 0; i < 1600; i++) 0xFF000000 | pixel(i % 40, i ~/ 40)]);
      palettes.add((name, focusCoverInk(FocusInkSource.from(data, 40, 40)!)));
    }

    const steps = [0, 40, 90, 128, 170, 215, 255];
    for (final r in steps) {
      for (final g in steps) {
        for (final b in steps) {
          add('flat $r $g $b', (_, _) => (r << 16) | (g << 8) | b);
        }
      }
    }
    const inks = [0x0b0b10, 0xf5efe0, 0xd9502a, 0x2b3a7a, 0x3f8f5a, 0xe7c04a, 0x8a4a8f, 0x7f7f7f];
    for (final a in inks) {
      for (final b in inks) {
        if (a == b) continue;
        final name = '${a.toRadixString(16)} ${b.toRadixString(16)}';
        add('over $name', (x, y) => (x - 20) * (x - 20) + (y - 18) * (y - 18) < 150 ? a : b);
        add('to $name', (_, y) => y < 20 ? a : b);
      }
    }
  });

  test('every glyph reads on its key, and every key on the paper', () {
    for (final (name, p) in palettes) {
      final keys = focusKeyInks(p);
      for (final key in [keys.strong, keys.middle, keys.quiet]) {
        expect(contrastRatio(seen(key.glyph), seen(key.fill)), greaterThanOrEqualTo(4.5), reason: name);
        expect(contrastRatio(seen(key.fill), seen(p.paper)), greaterThanOrEqualTo(1.45), reason: name);
      }
    }
  });

  test('they are one family, pause the strongest', () {
    for (final (name, p) in palettes) {
      final keys = focusKeyInks(p);
      final [strong, middle, quiet] = [
        for (final k in [keys.strong, keys.middle, keys.quiet]) contrastRatio(k.fill, p.paper),
      ];
      expect(strong > middle * 1.4 && middle > quiet * 1.2, isTrue, reason: '$name: $strong, $middle, $quiet');
      expect(strong, greaterThanOrEqualTo(3.0), reason: name);
    }
  });

  test('pause stands clear of every ink in the pool', () {
    for (final (name, p) in palettes) {
      final strong = focusKeyInks(p).strong.fill;
      for (final ink in p.area) {
        expect(contrastRatio(strong, labToRgb(ink)), greaterThanOrEqualTo(2.5), reason: name);
      }
    }
  });

  test('a level in the quiet pill shows how far it goes, and its glyphs read', () {
    for (final (name, p) in palettes) {
      final keys = focusKeyInks(p);
      final track = seen(focusKeyTrack(keys));
      expect(contrastRatio(seen(keys.quiet.glyph), track), greaterThanOrEqualTo(3.0), reason: name);
      expect(contrastRatio(track, seen(keys.quiet.fill)), greaterThanOrEqualTo(1.05), reason: name);
      expect(contrastRatio(seen(keys.strong.fill), track), greaterThanOrEqualTo(1.3), reason: name);
    }
  });
}
