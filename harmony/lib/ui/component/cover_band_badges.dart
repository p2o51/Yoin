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
///
/// Owner 2026-11-30: 「感觉间隔符两边的字体不一样大也不在一条线上」. Google Sans Flex has no Han, so the CJK falls
/// back to HarmonyOS Sans SC, whose ideographs fill ~0.9 em against GSF's 0.716 em capitals, and each piece was
/// centred in its own line box. Every label is now one line on one baseline ([ReleaseLabel]: :shared's
/// [ReleaseMarks.labelRuns], CJK a size down and raised a touch, the "·" lifted to the capitals' middle), and it
/// is placed by its capitals' middle: on the band at the band's middle, in a row at the E's.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../../data/release/release_marks.dart';
import '../../theme/theme.dart';
import '../../theme/tokens.dart';
import 'explicit_badge.dart';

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

/// The labels' Latin cap height (GSF) at the reader's text scale: what a label is centred by.
double _labelCapHeight(TextScaler scaler) => scaler.scale(ReleaseMarks.labelTextSp) * ReleaseMarks.capHeightEm;

/// [y] snapped to the device's pixel grid, as Android places a label on a whole pixel.
double _snap(BuildContext context, double y) {
  final ratio = MediaQuery.maybeDevicePixelRatioOf(context) ?? 1;
  return (y * ratio).roundToDouble() / ratio;
}

/// One run of a release label as it is set: its text, its style and how far it sits above the shared baseline.
typedef _SetRun = ({String text, TextStyle style, double rise});

/// A release label measured as [ReleaseLabel] sets it: [width] and [height] (whole logical px, rounded up) and
/// the shared baseline's distance from the top ([baseline]).
typedef ReleaseLabelMetrics = ({int width, int height, double baseline});

/// [text] set as one line on one baseline (owner 2026-11-30, Android releaseLabelText): :shared's runs
/// ([ReleaseMarks.labelRuns]), the Latin at [style]'s size, the CJK at [ReleaseMarks.labelCjkScale] of it raised
/// [ReleaseMarks.labelCjkRiseEm] of its own size, the "·" raised [ReleaseMarks.labelDotRiseEm] of the label's
/// size. Each run is a [Text] of its own, set side by side on the alphabetic baseline; a rise moves the ink only,
/// so the line box and the baseline stay the Latin's. Past [maxWidth] the run that crosses it is cut to an
/// ellipsis and the rest left out. [measure] answers the same layout.
class ReleaseLabel extends StatelessWidget {
  const ReleaseLabel(this.text, {super.key, required this.style, this.maxWidth = double.infinity});

  final String text;

  /// The Latin's style (size, weight, ink); the CJK and the dot follow it.
  final TextStyle style;
  final double maxWidth;

  static List<_SetRun> _runs(String text, TextStyle style, TextScaler scaler) {
    final size = style.fontSize ?? ReleaseMarks.labelTextSp;
    final cjkSize = size * ReleaseMarks.labelCjkScale;
    // The CJK keeps the Latin's line height, so a label is as tall whatever its script.
    final lineHeight = (style.height ?? ReleaseMarks.labelLineHeightSp / ReleaseMarks.labelTextSp) * size;
    final cjk = style.copyWith(fontSize: cjkSize, height: lineHeight / cjkSize);
    return [
      for (final run in ReleaseMarks.labelRuns(text))
        switch (run.kind) {
          LabelRunKind.latin => (text: run.text, style: style, rise: 0.0),
          LabelRunKind.cjk => (text: run.text, style: cjk, rise: scaler.scale(cjkSize) * ReleaseMarks.labelCjkRiseEm),
          LabelRunKind.dot => (text: run.text, style: style, rise: scaler.scale(size) * ReleaseMarks.labelDotRiseEm),
        },
    ];
  }

  static TextPainter _painter(BuildContext context, _SetRun run) => TextPainter(
    text: TextSpan(text: run.text, style: run.style),
    textDirection: Directionality.of(context),
    textScaler: MediaQuery.textScalerOf(context),
    locale: Localizations.maybeLocaleOf(context),
    maxLines: 1,
  )..layout();

  /// Each run's width, ascent (to the alphabetic baseline) and descent, as its [Text] lays it out.
  static List<(double, double, double)> _extents(BuildContext context, List<_SetRun> runs) => [
    for (final run in runs)
      () {
        final p = _painter(context, run);
        final ascent = p.computeDistanceToActualBaseline(TextBaseline.alphabetic);
        final extent = (p.width, ascent, p.height - ascent);
        p.dispose();
        return extent;
      }(),
  ];

  /// [text] in [style] as a [ReleaseLabel] sets it, uncut.
  static ReleaseLabelMetrics measure(BuildContext context, String text, TextStyle style) {
    final extents = _extents(context, _runs(text, style, MediaQuery.textScalerOf(context)));
    if (extents.isEmpty) return (width: 0, height: 0, baseline: 0);
    final ascent = extents.map((e) => e.$2).reduce(math.max);
    final descent = extents.map((e) => e.$3).reduce(math.max);
    final width = extents.fold<double>(0, (w, e) => w + e.$1);
    return (width: width.ceil(), height: (ascent + descent).ceil(), baseline: ascent);
  }

  @override
  Widget build(BuildContext context) {
    final runs = _runs(text, style, MediaQuery.textScalerOf(context));
    final extents = _extents(context, runs);
    final children = <Widget>[];
    var x = 0.0;
    for (var i = 0; i < runs.length; i++) {
      final run = runs[i];
      final (width, ascent, _) = extents[i];
      final cut = x + width > maxWidth + 0.01;
      // The run that crosses the edge is cut to an ellipsis in the room left; the rest is left out.
      Widget child = Text(
        run.text,
        style: run.style,
        maxLines: 1,
        softWrap: false,
        overflow: cut ? TextOverflow.ellipsis : TextOverflow.clip,
      );
      if (cut) child = SizedBox(width: math.max(maxWidth - x, 0), child: child);
      // The paragraph draws its glyphs on its baseline rounded to a whole logical pixel, not on the fractional
      // one it reports (and the row aligns): put the ink back on the shared baseline, then raise it.
      final dy = ascent - ascent.roundToDouble() - run.rise;
      children.add(dy == 0 ? child : Transform.translate(offset: Offset(0, dy), child: child));
      if (cut) break;
      x += width;
    }
    return Semantics(
      label: text,
      excludeSemantics: true,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.baseline,
        textBaseline: TextBaseline.alphabetic,
        children: children,
      ),
    );
  }
}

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

    ReleaseLabelMetrics measure(String text) => ReleaseLabel.measure(context, text, labelStyle);

    final gap = ReleaseMarks.bandGapDp.round();
    final kindSize = kind == null ? null : measure(kind!);
    final tagSize = shownTag == null ? null : measure(shownTag);
    // The dot and the gap after it travel with the version: "EP · 全景声" is the kind, then "· 全景声", the
    // gap on both sides of the dot.
    final dotRoom = kind != null && shownTag != null ? measure(ReleaseMarks.labelDot).width + gap : 0;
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
            kind: kindSize == null ? null : CoverBandItem(kindSize.width, kindSize.height),
            version: tagSize == null ? null : CoverBandItem(tagSize.width + dotRoom, tagSize.height),
            explicit: explicit ? CoverBandItem(side, side) : null,
          );
          final kindPlaced = rule.placed.any((p) => p.role == CoverBandRole.kind);
          final rtl = direction == TextDirection.rtl;

          double left(int x, int width) => (rtl ? w - x - width : x).toDouble();

          // The E, centred in the band.
          Widget at(int x, int width, int height, Widget child) => Positioned(
            // Mirrored by hand: the cover sits bottom-end, so in RTL the band starts at the right.
            left: left(x, width),
            top: ((rule.band - height) ~/ 2).toDouble(),
            width: width.toDouble(),
            height: height.toDouble(),
            child: child,
          );

          // The words share one baseline, set so the capitals' middle is the band's middle (where the E's is):
          // each centred in its own line box, a CJK word sat lower than a Latin one (owner 2026-11-30).
          final baseline = _snap(context, (rule.band + _labelCapHeight(scaler)) / 2);
          Widget label(int x, int width, String text) => Positioned(
            left: left(x, width),
            top: 0,
            width: width.toDouble(),
            height: rule.band.toDouble(),
            child: Baseline(
              baseline: baseline,
              baselineType: TextBaseline.alphabetic,
              child: ReleaseLabel(text, style: labelStyle, maxWidth: width.toDouble()),
            ),
          );

          return Stack(
            clipBehavior: Clip.none,
            children: [
              for (final p in rule.placed)
                ...switch (p.role) {
                  CoverBandRole.kind => [label(p.x, p.width, kind!)],
                  // After a kind: the "·", then the version (cut by the rule's width when it is short). With
                  // the kind dropped on a short band: the version alone, no leading dot.
                  CoverBandRole.version when dotRoom > 0 && kindPlaced => [
                    label(p.x, dotRoom - gap, ReleaseMarks.labelDot),
                    label(p.x + dotRoom, (p.width - dotRoom).clamp(0, p.width), shownTag!),
                  ],
                  CoverBandRole.version => [label(p.x, p.width, shownTag!)],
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
    final badgeStyle = theme.textTheme.labelSmall!.copyWith(fontSize: ReleaseMarks.bandBadgeTextSp);
    final badge = explicit ? ExplicitBadge(textStyle: badgeStyle) : null;
    if (label == null) return badge!;
    final style = releaseLabelStyle(
      context,
    ).copyWith(color: theme.colorScheme.onSurfaceVariant.withValues(alpha: ReleaseMarks.rowLabelAlpha));
    final metrics = ReleaseLabel.measure(context, label, style);
    final side = explicit ? ReleaseMarks.badgeSide(explicitTitleFontSize(context, badgeStyle)) : 0.0;
    // The label's capitals and the E share one middle (the row's), as on the band; the E stays centred.
    final height = math.max(metrics.height.toDouble(), side);
    final text = SizedBox(
      height: height,
      child: Baseline(
        baseline: _snap(context, (height + _labelCapHeight(MediaQuery.textScalerOf(context))) / 2),
        baselineType: TextBaseline.alphabetic,
        child: ReleaseLabel(label, style: style, maxWidth: CoverBandTokens.rowLabelMax),
      ),
    );
    if (badge == null) return text;
    return Row(mainAxisSize: MainAxisSize.min, spacing: ReleaseMarks.bandGapDp, children: [text, badge]);
  }
}
