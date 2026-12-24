import 'dart:math' as math;
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:yoin/nowplaying/focus_ink/cover_ink.dart';
import 'package:yoin/nowplaying/focus_ink/ink_color.dart';

/// Android FocusCoverInkTest.
void main() {
  FocusInkPalette palette(int Function(int x, int y) pixel) {
    final data = Uint32List.fromList([for (var i = 0; i < 1600; i++) pixel(i % 40, i ~/ 40)]);
    return focusCoverInk(FocusInkSource.from(data, 40, 40)!);
  }

  test('solid lime paper does not carry black lettering', () {
    final ink = palette((x, y) => x >= 10 && x <= 29 && y >= 14 && y <= 24 ? 0xff000000 : 0xff8ace00);
    expect(ink.solid, closeTo(1, .001));
    expect(ink.dark, isFalse);
    expect([...ink.area, ink.accent].every((c) => labToRgb(c)[1] > .65), isTrue);
    expect(contrastRatio(ink.lyricActive, ink.water), greaterThanOrEqualTo(4.5));
  });

  test('flat saturated paper keeps less grain than photos', () {
    final lime = palette((_, _) => 0xff8ace00);
    final neutral = palette((_, _) => 0xffcccccc);
    final texture = focusPaperTexture(lime.solid, lime.water);
    expect(texture, inInclusiveRange(0.1, 0.2));
    expect(texture, lessThan(focusPaperTexture(neutral.solid, neutral.water)));
    expect(focusPaperTexture(0, lime.water), closeTo(1, .001));
  });

  test('dark paper keeps chromatic details as ink', () {
    final ink = palette((x, y) {
      if (x < 6 || x > 33 || y < 6 || y > 33) return 0xff030303;
      return x % 3 == 0 ? 0xffffb038 : 0xffec3652;
    });
    expect(ink.dark, isTrue);
    expect(ink.solid, greaterThan(.9));
    expect(ink.water.reduce(math.max), lessThan(.03));
    expect(labToRgb(ink.accent)[0], greaterThan(.8));
    expect(contrastRatio(ink.lyricActive, ink.water), greaterThanOrEqualTo(4.5));
  });

  test('a blue sky continues past a larger red foreground', () {
    final ink = palette((x, y) => y < 9 || x > 34 ? 0xff414483 : 0xfffe4024);
    expect(ink.solid, lessThan(.1));
    expect(ink.water[2], greaterThan(ink.water[0]));
    expect(ink.pigment[0], greaterThan(ink.pigment[2]));
  });

  test('neutral covers do not invent saturated colours', () {
    for (final colour in [0xff000000, 0xff808080, 0xffffffff]) {
      final ink = palette((_, _) => colour);
      expect(ink.mono, isTrue);
      expect(ink.area.every((c) => c.every((v) => v.isFinite) && labToLch(c)[1] < .02), isTrue);
    }
  });
}
