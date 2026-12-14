/// The colours of the scrapbook's generated papers (Android ui/detail/AlbumAboutCard.kt `albumAboutRoles`).
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:material_color_utilities/hct/hct.dart';

/// A paper's container, its text, and its marks.
@immutable
final class AlbumAboutRoles {
  const AlbumAboutRoles({required this.container, required this.content, required this.mark});

  final Color container;
  final Color content;
  final Color mark;
}

/// The About card, the Ask cards and a track's fact tags: tertiary, the colour of what is objective or
/// generated. In the dark theme SPEC_2025 can make the tertiary container a bright tone (owner's 12-01
/// notes): above T45 the container drops to T26 of the same hue (chroma at most 30), its text to T90
/// (chroma at most 20) and its marks to T82 (chroma at most 32).
AlbumAboutRoles albumAboutRoles(ColorScheme scheme) {
  if (scheme.surface.computeLuminance() < 0.5) {
    final hct = Hct.fromInt(scheme.tertiaryContainer.toARGB32());
    if (hct.tone > _darkMaxContainerTone) {
      Color at(double maxChroma, double tone) => Color(Hct.from(hct.hue, math.min(hct.chroma, maxChroma), tone).toInt());
      return AlbumAboutRoles(
        container: at(_darkMaxChroma, _darkContainerTone),
        content: at(_darkInkMaxChroma, _darkInkTone),
        mark: at(_darkMarkMaxChroma, _darkMarkTone),
      );
    }
  }
  return AlbumAboutRoles(container: scheme.tertiaryContainer, content: scheme.onTertiaryContainer, mark: scheme.tertiary);
}

const double _darkMaxContainerTone = 45;
const double _darkContainerTone = 26;
const double _darkMaxChroma = 30;
const double _darkInkTone = 90;
const double _darkInkMaxChroma = 20;
const double _darkMarkTone = 82;
const double _darkMarkMaxChroma = 32;
