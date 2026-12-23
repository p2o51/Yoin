import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../settings/account_identity.dart' show monogramOf;
import '../../theme/theme.dart' show gsfVariations;
import '../../theme/tokens.dart';

/// The letter cover's colours (Android LetterCover.kt LetterCoverColors): the [face], the letter's [ink], and the
/// container a playlist's Ghostish shape behind the cover takes ([backdrop]; BackdropCover).
@immutable
final class LetterCoverColors {
  const LetterCoverColors(this.face, this.ink, this.backdrop);

  /// The colours of the cover whose letter is [letter] ('' = no letter: the empty name's cover).
  factory LetterCoverColors.of(String letter, ColorScheme scheme) => switch (LetterCoverTokens.tone(letter)) {
    0 => LetterCoverColors(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondaryContainer),
    1 => LetterCoverColors(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.tertiaryContainer),
    2 => LetterCoverColors(scheme.tertiaryContainer, scheme.onTertiaryContainer, scheme.secondaryContainer),
    _ => LetterCoverColors(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.primaryContainer),
  };

  final Color face;
  final Color ink;
  final Color backdrop;
}

/// The cover of a playlist with no artwork (Android LetterCover.kt): the first letter or digit of [name]
/// ([monogramOf], the account avatars' rule) on a face in one of the theme's containers, picked by that letter
/// ([LetterCoverTokens.tone]), so a name always wears the same cover. A name with no letter shows [glyph].
///
/// Fills its bounds; the caller clips it to the cover's shape. Drawn, not laid out, so a grid of them adds no text
/// layout passes, and a screen reader hears the item's name, not the letter.
class LetterCover extends StatelessWidget {
  const LetterCover(this.name, {super.key, this.glyph = YoinSymbols.playlist});

  final String name;
  final IconData glyph;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final letter = monogramOf(name);
    final colors = LetterCoverColors.of(letter, theme.colorScheme);
    return CustomPaint(
      painter: LetterCoverPainter(
        letter: letter,
        face: colors.face,
        ink: colors.ink,
        glyph: glyph,
        style: theme.textTheme.displayLarge!,
      ),
      child: const SizedBox.expand(),
    );
  }
}

/// Paints [LetterCover]: [letter] centred at [LetterCoverTokens.letterFraction] of the side, or [glyph] when there
/// is no letter.
class LetterCoverPainter extends CustomPainter {
  const LetterCoverPainter({
    required this.letter,
    required this.face,
    required this.ink,
    required this.glyph,
    required this.style,
  });

  final String letter;
  final Color face;
  final Color ink;
  final IconData glyph;

  /// The letter's type role; its size, weight and colour are the cover's.
  final TextStyle style;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.drawRect(Offset.zero & size, Paint()..color = face);
    final side = size.shortestSide;
    if (side <= 0) return;
    final text = TextPainter(
      textDirection: TextDirection.ltr,
      maxLines: 1,
      text: letter.isEmpty
          ? TextSpan(
              text: String.fromCharCode(glyph.codePoint),
              style: TextStyle(
                fontFamily: glyph.fontFamily,
                package: glyph.fontPackage,
                fontSize: side * LetterCoverTokens.glyphFraction,
                height: 1,
                color: ink,
              ),
            )
          : TextSpan(
              text: letter,
              style: style.copyWith(
                fontSize: side * LetterCoverTokens.letterFraction,
                height: 1,
                letterSpacing: 0,
                fontWeight: FontWeight.w500,
                fontVariations: gsfVariations(TypeTokens.displayLarge.size, weight: 500, display: true),
                color: ink,
              ),
            ),
    )..layout();
    text.paint(canvas, Offset((size.width - text.width) / 2, (size.height - text.height) / 2));
    text.dispose();
  }

  @override
  bool shouldRepaint(LetterCoverPainter old) =>
      old.letter != letter || old.face != face || old.ink != ink || old.glyph != glyph || old.style != style;
}
