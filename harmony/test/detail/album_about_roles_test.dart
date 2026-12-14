import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_color_utilities/hct/hct.dart';
import 'package:yoin/detail/album_about_roles.dart';
import 'package:yoin/detail/album_scrapbook_page.dart' show ScrapbookColors;
import 'package:yoin/theme/color_scheme.dart';
import 'package:yoin/ui/component/highlighter_ink.dart';

// AlbumCreditsTest.kt (albumAboutRoles), ported: the generated papers in the dark theme.

double _contrast(Color a, Color b) {
  final la = a.computeLuminance();
  final lb = b.computeLuminance();
  return (math.max(la, lb) + 0.05) / (math.min(la, lb) + 0.05);
}

void main() {
  const hues = [0.0, 30.0, 60.0, 120.0, 200.0, 240.0, 280.0, 330.0];

  test('should_inkTheAboutPaper_withAtLeastAA_contrast_inEveryScheme', () {
    for (final hue in hues) {
      for (final brightness in Brightness.values) {
        final scheme = yoinExpressiveScheme(Color(Hct.from(hue, 48, 50).toInt()), brightness);
        final about = albumAboutRoles(scheme);
        expect(_contrast(about.content, about.container), greaterThanOrEqualTo(4.5), reason: 'text $hue $brightness');
        if (brightness == Brightness.dark) {
          expect(about.container.computeLuminance(), lessThan(0.25), reason: 'dark container subdued ($hue)');
          expect(_contrast(about.mark, about.container), greaterThanOrEqualTo(4.5), reason: 'dark mark ($hue)');
        }
      }
    }
  });

  test('should_holdTheContainerAtT26_when_darkTertiaryContainerIsBright', () {
    var held = 0;
    for (final hue in hues) {
      final scheme = yoinExpressiveScheme(Color(Hct.from(hue, 48, 50).toInt()), Brightness.dark);
      final tone = Hct.fromInt(scheme.tertiaryContainer.toARGB32()).tone;
      final about = albumAboutRoles(scheme);
      if (tone > 45) {
        held++;
        final c = Hct.fromInt(about.container.toARGB32());
        expect(c.tone, closeTo(26, 1), reason: '$hue');
        expect(c.chroma, lessThanOrEqualTo(30.5), reason: '$hue');
        expect(Hct.fromInt(about.content.toARGB32()).tone, closeTo(90, 1), reason: '$hue');
        expect(Hct.fromInt(about.mark.toARGB32()).tone, closeTo(82, 1), reason: '$hue');
      } else {
        expect(about.container, scheme.tertiaryContainer, reason: '$hue');
      }
    }
    // SPEC_2025's dark tertiary container runs bright for most seeds: the rule is not a dead branch.
    expect(held, greaterThan(0));
  });

  test('should_keepTheSchemesTertiary_when_themeIsLight', () {
    for (final hue in hues) {
      final scheme = yoinExpressiveScheme(Color(Hct.from(hue, 48, 50).toInt()), Brightness.light);
      final about = albumAboutRoles(scheme);
      expect(about.container, scheme.tertiaryContainer);
      expect(about.content, scheme.onTertiaryContainer);
      expect(about.mark, scheme.tertiary);
    }
  });

  test('should_shareTheAboutRolesAndMarker_acrossTheScrapbooksGeneratedPapers', () {
    for (final brightness in Brightness.values) {
      final scheme = yoinExpressiveScheme(const Color(0xFF6750A4), brightness);
      final roles = albumAboutRoles(scheme);
      final colors = ScrapbookColors.of(scheme);
      for (final c in [colors.ask, colors.tag, colors.about]) {
        expect(c, roles.container);
      }
      for (final c in [colors.onAsk, colors.onTag, colors.onAbout]) {
        expect(c, roles.content);
      }
      expect(colors.askMark, roles.mark);
      expect(colors.aboutMark, roles.mark);
      // The mention clippings' marker: half-strength container over light paper, the search marker over dark.
      expect(
        colors.marker,
        brightness == Brightness.dark
            ? searchHighlighterInk(scheme)
            : scheme.tertiaryContainer.withValues(alpha: 0.55),
      );
    }
  });
}
