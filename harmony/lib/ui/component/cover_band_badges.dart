/// The marks on a cover's backdrop band (Android component/CoverBandBadges.kt, owner 2026-11-26, PR #343).
/// With the Expressive shape behind a cover (Home's tiles, Library's grid, search tiles) the cover sits in
/// the bottom-end `HomeBackdropMetrics.artworkFraction` of its square and the shape shows in a band above
/// it. The release's kind ("EP", "Single"), its version tag ("全景声") and its Explicit "E" sit in that
/// band, start-aligned with the cover's start edge and centred in the band: on the shape, never on the art,
/// and the title under the cover stays the name alone. The cover's top-end corner is the memory sticker's,
/// so the row stops short of it. Where they go and which are left out on a short band is :shared's rule
/// ([ReleaseMarks.coverBand]).
///
/// Owner 2026-11-29: the kind and the version are words, not tags — plain text with no chip, a size under
/// labelSmall with no letter-spacing, in a shade of the shape (white, or black on a bright shape, faded;
/// :shared's [ReleaseMarks.bandLabelInk] keeps it at 3 : 1 or more), joined "EP · 全景声". The E stays the
/// band's one solid block. The album page's header and the title-trailing version tag are unchanged.
library;

import 'package:flutter/material.dart';

import '../../data/release/release_marks.dart';
import '../../theme/theme.dart';
import '../../theme/tokens.dart';
import 'explicit_badge.dart';

/// Between two labels drawn apart on the band; a list row's single label spells " · " out itself.
const String _dot = '·';

/// The release labels' type (owner 2026-11-29): a size under labelSmall, Medium, no letter-spacing — a quiet
/// word, not a tag (Android releaseLabelStyle).
TextStyle releaseLabelStyle(BuildContext context) => Theme.of(context).textTheme.labelSmall!.copyWith(
  fontSize: ReleaseMarks.labelTextSp,
  height: ReleaseMarks.labelLineHeightSp / ReleaseMarks.labelTextSp,
  fontWeight: FontWeight.w500,
  letterSpacing: 0,
  // The variable font's axes follow the size and the weight (opsz 10, wght 500).
  fontVariations: gsf(ReleaseMarks.labelTextSp, weight: 500).fontVariations,
);

/// The band labels' ink over [band]: :shared's rule (white at 80 % where that keeps 3 : 1, else black at 64 %).
/// [band] springs with the shape's own colour as it hands off from the theme's fallback to the cover's, and
/// the ink follows it frame by frame.
Color bandLabelInk(Color band) {
  final ink = ReleaseMarks.bandLabelInk(band.toARGB32() & 0xFFFFFF);
  return (ink.light ? Colors.white : Colors.black).withValues(alpha: ink.alpha);
}

/// The band over a [coverFraction] cover, filling the box it is given (lay it over the backdrop square), on a
/// shape of [bandColor] (the cover's palette base, as the shape is painted). Nothing when there is no [kind],
/// [version] or [explicit].
class CoverBandBadges extends StatelessWidget {
  const CoverBandBadges({
    super.key,
    required this.coverFraction,
    required this.bandColor,
    this.kind,
    this.version,
    this.explicit = false,
    this.stickerRoom = false,
  });

  final double coverFraction;

  /// The shape's colour under the band: the labels' ink is read off it.
  final Color bandColor;
  final String? kind;
  final String? version;
  final bool explicit;

  /// The cover's top-end corner holds a memory sticker: the row stops short of it.
  final bool stickerRoom;

  @override
  Widget build(BuildContext context) {
    final tag = version?.trim();
    final shownTag = tag == null || tag.isEmpty ? null : tag;
    if (shownTag == null && kind == null && !explicit) return const SizedBox.shrink();
    final theme = Theme.of(context);
    final scaler = MediaQuery.textScalerOf(context);
    final direction = Directionality.of(context);
    final labelStyle = releaseLabelStyle(context).copyWith(color: bandLabelInk(bandColor));
    final badgeStyle = theme.textTheme.labelSmall!.copyWith(fontSize: ReleaseMarks.bandBadgeTextSp);

    (int, int) measure(String text) {
      final p = TextPainter(
        text: TextSpan(text: text, style: labelStyle),
        textDirection: direction,
        textScaler: scaler,
        maxLines: 1,
      )..layout();
      final size = (p.width.ceil(), p.height.ceil());
      p.dispose();
      return size;
    }

    final gap = ReleaseMarks.bandGapDp.round();
    final kindSize = kind == null ? null : measure(kind!);
    final tagSize = shownTag == null ? null : measure(shownTag);
    // The dot and the gap after it travel with the version: "EP · 全景声" is the kind, then "· 全景声".
    final dotRoom = kind != null && shownTag != null ? measure(_dot).$1 + gap : 0;
    final side = ReleaseMarks.badgeSide(explicitTitleFontSize(context, badgeStyle)).ceil();
    return ExcludeSemantics(
      child: LayoutBuilder(
        builder: (context, constraints) {
          final w = constraints.maxWidth.round();
          final h = constraints.maxHeight.round();
          final rule = ReleaseMarks.coverBand(
            width: w,
            height: h,
            coverFraction: coverFraction,
            stickerRoom: stickerRoom ? ReleaseMarks.bandStickerRoomDp.round() : 0,
            gap: gap,
            minTagWidth: ReleaseMarks.bandMinTagWidthDp.round(),
            kind: kindSize == null ? null : CoverBandItem(kindSize.$1, kindSize.$2),
            version: tagSize == null ? null : CoverBandItem(tagSize.$1 + dotRoom, tagSize.$2),
            explicit: explicit ? CoverBandItem(side, side) : null,
          );
          final kindPlaced = rule.placed.any((p) => p.role == CoverBandRole.kind);
          final rtl = direction == TextDirection.rtl;

          Widget at(int x, int width, int height, Widget child) => Positioned(
            // Mirrored by hand: the cover sits bottom-end, so in RTL the band starts at the right.
            left: (rtl ? w - x - width : x).toDouble(),
            top: ((rule.band - height) ~/ 2).toDouble(),
            width: width.toDouble(),
            height: height.toDouble(),
            child: child,
          );

          Widget label(String text) =>
              Text(text, style: labelStyle, maxLines: 1, softWrap: false, overflow: TextOverflow.ellipsis);

          return Stack(
            clipBehavior: Clip.none,
            children: [
              for (final p in rule.placed)
                ...switch (p.role) {
                  CoverBandRole.kind => [at(p.x, p.width, p.height, label(kind!))],
                  // After a kind: the "·", then the version (cut by the rule's width when it is short). With
                  // the kind dropped on a short band: the version alone, no leading dot.
                  CoverBandRole.version when dotRoom > 0 && kindPlaced => [
                    at(p.x, dotRoom - gap, p.height, label(_dot)),
                    at(p.x + dotRoom, (p.width - dotRoom).clamp(0, p.width), p.height, label(shownTag!)),
                  ],
                  CoverBandRole.version => [at(p.x, p.width, p.height, label(shownTag!))],
                  // In the page's surface colour, its E cut out to the shape's (the cover's) colour: on a
                  // palette-tinted shape the list's onSurfaceVariant square could sink into the tint. The one
                  // block on the band; the kind and the version are words beside it.
                  CoverBandRole.explicit => [
                    at(
                      p.x,
                      p.width,
                      p.height,
                      ExplicitBadge(textStyle: badgeStyle, color: theme.colorScheme.surface, describe: false),
                    ),
                  ],
                },
            ],
          );
        },
      ),
    );
  }
}

/// A list row's kind ("EP", "Single") and version as one plain label ("EP · 全景声"), then the "E", at the
/// row's end, vertically centred, so the title stays the name alone and the row keeps its height (Android
/// RowEndBadges). The label is onSurfaceVariant, faded ([ReleaseMarks.rowLabelAlpha]), and capped
/// ([CoverBandTokens.rowLabelMax]) so it never squeezes the title. Nothing when there is nothing to mark.
class RowEndBadges extends StatelessWidget {
  const RowEndBadges({super.key, this.kind, this.version, this.explicit = false});

  final String? kind;
  final String? version;
  final bool explicit;

  @override
  Widget build(BuildContext context) {
    final label = ReleaseMarks.joinLabels([kind, version]);
    if (label == null && !explicit) return const SizedBox.shrink();
    final theme = Theme.of(context);
    return Row(
      mainAxisSize: MainAxisSize.min,
      spacing: ReleaseMarks.bandGapDp,
      children: [
        if (label != null)
          ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: CoverBandTokens.rowLabelMax),
            child: Text(
              label,
              maxLines: 1,
              softWrap: false,
              overflow: TextOverflow.ellipsis,
              style: releaseLabelStyle(context).copyWith(
                color: theme.colorScheme.onSurfaceVariant.withValues(alpha: ReleaseMarks.rowLabelAlpha),
              ),
            ),
          ),
        if (explicit)
          ExplicitBadge(textStyle: theme.textTheme.labelSmall!.copyWith(fontSize: ReleaseMarks.bandBadgeTextSp)),
      ],
    );
  }
}
