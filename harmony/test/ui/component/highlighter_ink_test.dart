import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_color_utilities/hct/hct.dart';
import 'package:yoin/theme/color_scheme.dart';
import 'package:yoin/ui/component/highlighter_ink.dart';

// HighlighterInkTest.kt, ported: the light theme's marker as it was, a dark tone of it in dark.

// Yoin's violet, a dark violet room, a blue cover, a red cover, a grey-ish seed.
const _seeds = [Color(0xFF6750A4), Color(0xFF3B2F7A), Color(0xFF1E88E5), Color(0xFFC62828), Color(0xFF7A7A70)];

double _contrast(Color a, Color b) {
  final la = a.computeLuminance();
  final lb = b.computeLuminance();
  return (math.max(la, lb) + 0.05) / (math.min(la, lb) + 0.05);
}

double _hueDistance(double a, double b) {
  final d = (a - b).abs();
  return math.min(d, 360 - d);
}

void main() {
  test('should_keepTertiaryContainer_when_themeIsLight', () {
    for (final seed in _seeds) {
      final scheme = yoinExpressiveScheme(seed, Brightness.light);
      expect(searchHighlighterInk(scheme), scheme.tertiaryContainer);
    }
  });

  test('should_useDarkToneOfTheContainerReadableUnderOnSurface_when_themeIsDark', () {
    for (final seed in _seeds) {
      final scheme = yoinExpressiveScheme(seed, Brightness.dark);
      final ink = searchHighlighterInk(scheme);
      final inkHct = Hct.fromInt(ink.toARGB32());
      final containerHct = Hct.fromInt(scheme.tertiaryContainer.toARGB32());
      // A dark marker, not the bright container the dark scheme carries.
      expect(inkHct.tone, closeTo(darkHighlighterTone, 1));
      expect(ink.computeLuminance(), lessThan(scheme.tertiaryContainer.computeLuminance()), reason: '$seed');
      // Same hue as the light marker (achromatic seeds have no hue to keep).
      if (containerHct.chroma > 8) expect(_hueDistance(inkHct.hue, containerHct.hue), lessThan(12), reason: '$seed');
      // The hit's own text (on-surface, and the muted subtitle ink) stays readable on it.
      expect(_contrast(scheme.onSurface, ink), greaterThanOrEqualTo(4.5), reason: '$seed');
      expect(_contrast(scheme.onSurfaceVariant, ink), greaterThanOrEqualTo(3.0), reason: '$seed');
      expect(
        _contrast(scheme.onSurface, ink),
        greaterThan(_contrast(scheme.onSurface, scheme.tertiaryContainer)),
        reason: '$seed',
      );
    }
  });
}
