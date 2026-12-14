/// The marker pen behind a search hit (Android ui/component/HighlighterInk.kt).
library;

import 'package:flutter/material.dart';
import 'package:material_color_utilities/hct/hct.dart';

/// The marker behind a search hit (Library search's tiles, the scrapbook's mention clippings), drawn under
/// text in the page's own on-surface colour.
///
/// Light: the tertiary container, a pale marker under dark text. Dark (owner 2026-12-03,
/// 「深色模式荧光笔没有改」): SPEC_2025's dark tertiary container is a bright tone, so the light text on it
/// washed out. The ink keeps that container's hue and chroma at [darkHighlighterTone], a dark marker the
/// light text reads on.
Color searchHighlighterInk(ColorScheme scheme) {
  if (scheme.surface.computeLuminance() >= 0.5) return scheme.tertiaryContainer;
  final container = Hct.fromInt(scheme.tertiaryContainer.toARGB32());
  return Color(Hct.from(container.hue, container.chroma, darkHighlighterTone).toInt());
}

/// The dark marker's HCT tone: M3's classic dark container tone, well under on-surface (~T90).
const double darkHighlighterTone = 30;
