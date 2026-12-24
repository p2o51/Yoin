/// Focus's keys in the pool's own ink (Android FocusKeyInks.kt).
library;

import 'dart:math' as math;

import 'package:flutter/foundation.dart';

import 'cover_ink.dart';
import 'ink_color.dart';

/// A key's fill and the glyph on it.
@immutable
final class FocusKeyInk {
  const FocusKeyInk(this.fill, this.glyph);
  final Rgb fill;
  final Rgb glyph;
}

/// One hue, told apart by how far each has soaked into the paper. Pause and a lit play mode are the title's ink
/// itself ([strong]), next and previous half of it ([middle]), a resting play mode a mere tint ([quiet]). The
/// progress line is the strongest one's fill.
@immutable
final class FocusKeyInks {
  const FocusKeyInks({required this.strong, required this.middle, required this.quiet});
  final FocusKeyInk strong;
  final FocusKeyInk middle;
  final FocusKeyInk quiet;
}

/// The least contrast of a glyph on its key (4.5 : 1, with room for rounding to 8 bits).
const double focusKeyGlyphContrast = 4.6;

/// The least contrast of a key against the paper it stands on.
const double focusKeyPaperContrast = 1.5;

FocusKeyInks focusKeyInks(FocusInkPalette palette) {
  final paper = palette.paper;
  final ink = palette.title;
  final reach = contrastRatio(ink, paper);
  final middle = _steeped(paper, ink, math.max(math.pow(reach, 0.5).toDouble(), 2.0));
  final quiet = _steeped(paper, ink, math.max(math.pow(reach, 0.2).toDouble(), focusKeyPaperContrast));
  return FocusKeyInks(
    strong: FocusKeyInk(ink, _legible(ink, paper, ink)),
    middle: FocusKeyInk(middle, _legible(middle, paper, ink)),
    quiet: FocusKeyInk(quiet, _legible(quiet, paper, ink)),
  );
}

/// [from] taken [k] of the way to [to], and the whole of it once the rest can't be seen.
FocusKeyInks focusKeysToward(FocusKeyInks from, FocusKeyInks to, double k) {
  if (identical(from, to)) return to;
  var left = 0.0;
  Rgb mix(Rgb a, Rgb b) {
    final c = _toward(a, b, k);
    for (var i = 0; i < 3; i++) {
      left = math.max(left, (b[i] - c[i]).abs());
    }
    return c;
  }

  FocusKeyInk key(FocusKeyInk a, FocusKeyInk b) => FocusKeyInk(mix(a.fill, b.fill), mix(a.glyph, b.glyph));
  final next = FocusKeyInks(
    strong: key(from.strong, to.strong),
    middle: key(from.middle, to.middle),
    quiet: key(from.quiet, to.quiet),
  );
  return left < 1 / 512 ? to : next;
}

const Rgb _white = [1.0, 1.0, 1.0];
const Rgb _black = [0.0, 0.0, 0.0];

Rgb _toward(Rgb a, Rgb b, double t) => [for (var i = 0; i < 3; i++) a[i] + (b[i] - a[i]) * t];

/// [from] taken toward [to] until it stands out from [from] by [contrast] (or all the way).
Rgb _steeped(Rgb from, Rgb to, double contrast) => _firstOf(from, to, (c) => contrastRatio(c, from) >= contrast);

/// The better of the two inks on [fill], taken on toward its own end of the scale until it reads.
Rgb _legible(Rgb fill, Rgb a, Rgb b) {
  final best = contrastRatio(a, fill) >= contrastRatio(b, fill) ? a : b;
  bool reads(Rgb c) => contrastRatio(c, fill) >= focusKeyGlyphContrast;
  if (reads(best)) return best;
  final far = contrastRatio(_white, fill) > contrastRatio(_black, fill) ? _white : _black;
  final near = relativeLuminance(best) > relativeLuminance(fill) ? _white : _black;
  return _firstOf(best, reads(near) ? near : far, reads);
}

/// The first colour on the way from [from] to [to] that [holds] (its far end if none does).
Rgb _firstOf(Rgb from, Rgb to, bool Function(Rgb) holds) {
  var low = 0.0;
  var high = 1.0;
  for (var i = 0; i < 16; i++) {
    final mid = (low + high) / 2;
    if (holds(_toward(from, to, mid))) {
      high = mid;
    } else {
      low = mid;
    }
  }
  return _toward(from, to, high);
}

/// The empty part of a level that lies in a [FocusKeyInks.quiet] pill: a step toward the pill's glyphs, which still read
/// on it.
Rgb focusKeyTrack(FocusKeyInks keys) => [
  for (var i = 0; i < 3; i++) keys.quiet.fill[i] + (keys.quiet.glyph[i] - keys.quiet.fill[i]) * 0.12,
];
