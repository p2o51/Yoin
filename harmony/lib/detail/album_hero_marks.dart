import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../data/model/model.dart';
import '../memories/album_score.dart';
import '../memories/emblem/groove_geometry.dart' show GrooveScoreKind;
import '../memories/memory_rate_sheet.dart';
import '../memories/palette/memory_palette.dart';
import '../notes/note_markup_text.dart';
import '../theme/motion.dart';
import '../theme/tokens.dart';
import '../ui/component/artwork_image.dart';
import '../ui/component/rating_bloom.dart';
import '../ui/component/spring_cross_fade.dart';
import 'album_keep_key.dart';
import 'detail_listening.dart';
import 'detail_palette.dart';
import 'dot_dissolve.dart';
import 'detail_strings.dart';

/// Album hero numbers (Android AlbumDetailScreen AlbumHeroDetails /
/// AlbumSpectrumBar / AlbumDetailComponents). Detail-local until the shared
/// tokens take them (report: YoinTokens.kt has no counterpart yet).
abstract final class AlbumHeroTokens {
  /// The written review: at most three lines, the day it was written 4 under it.
  static const int reviewMaxLines = 3;
  static const double reviewDateGap = 4;

  /// Under the emblem row, before the track-count line (the row itself sits
  /// in the hero column's existing 8dp top padding).
  static const double metaBottom = 28;

  /// Emblem → "X/N rated" (AlbumScoreEmblem spacedBy).
  static const double coverageGap = 10;

  /// AlbumPageEmblemSize.
  static const double emblem = 64;

  /// Between the meta blocks (AlbumHeroMetaBlocks spacedBy).
  static const double blockGap = 14;

  /// Last Play: caption → day, day → time.
  static const double lastPlayCaptionGap = 4;

  /// Key ↔ emblem on the row beside Last Play, and in Short's narrow column.
  static const double keyGap = 16;
  static const double keyGapStacked = 8;

  /// "X/N rated" under the emblem (Short's column).
  static const double coverageBelowGap = 4;

  /// Compact butterfly pose (CompactArrowScale / OffsetYFraction / SquashX).
  static const double butterflyScale = 1.8;
  static const double butterflyOffsetYFraction = -0.1;
  static const double butterflySquashX = 1.35;

  /// The arms' centre line: the page surface at this alpha (drawButterfly).
  static const double butterflyLineAlpha = 0.65;
}

// ---------------------------------------------------------------------------
// Butterfly: the Yoin mark's two lower arms behind the cover.
// ---------------------------------------------------------------------------

/// The album "family" backdrop (Android DetailBackdrops / drawButterfly,
/// Compact): the mark's first and third arms scaled up about the hero band
/// and squashed wide so they bleed off the page's sides. Arm 0 wears the
/// cover scheme's primary, arm 2 its secondary; the centre lines are the page
/// surface at 0.65. [leaving] (0 = whole, 1 = gone) follows the pull-up: the
/// blocks stay where they are and break up into fine dots (DotDissolve);
/// reduced motion fades them instead.
///
/// [hugging]: the whole mark hugging a side cover instead (huggingPose: a
/// landscape hero, a page in the detail column whose sides are not screen
/// edges) — the caller sizes it to [albumHuggingMark]'s box.
class AlbumButterfly extends StatelessWidget {
  const AlbumButterfly({super.key, required this.leaving, this.hugging = false});

  final double leaving;
  final bool hugging;

  @override
  Widget build(BuildContext context) {
    final surface = Theme.of(context).colorScheme.surface;
    final reduce = MediaQuery.disableAnimationsOf(context);
    final shown = (1 - leaving).clamp(0.0, 1.0);
    if (shown <= 0) return const SizedBox.shrink();
    return DetailColorsBuilder(
      builder: (context, page) => DotDissolve(
        progress: () => reduce ? 0 : leaving,
        child: Opacity(
          opacity: reduce ? shown : 1,
          child: CustomPaint(
            painter: AlbumButterflyPainter(
              blockA: page.accent,
              blockB: page.secondary,
              line: surface.withValues(alpha: AlbumHeroTokens.butterflyLineAlpha),
              scale: hugging ? 1 : AlbumHeroTokens.butterflyScale,
              offsetYFraction: hugging ? 0 : AlbumHeroTokens.butterflyOffsetYFraction,
              squashX: hugging ? 1 : AlbumHeroTokens.butterflySquashX,
            ),
            size: Size.infinite,
          ),
        ),
      ),
    );
  }
}

/// Paints the butterfly into a box as wide as the page and as tall as the
/// hero band (cover side + 56). It runs past the box; the hero layer clips it
/// at the header's bottom edge.
///
/// [scale] / [offsetYFraction] / [squashX] are the MarkPose (the Compact
/// pose by default; 1 / 0 / 1 for the hugging one, drawn into a mark-sized box).
class AlbumButterflyPainter extends CustomPainter {
  AlbumButterflyPainter({
    required this.blockA,
    required this.blockB,
    required this.line,
    this.scale = AlbumHeroTokens.butterflyScale,
    this.offsetYFraction = AlbumHeroTokens.butterflyOffsetYFraction,
    this.squashX = AlbumHeroTokens.butterflySquashX,
  });

  final Color blockA;
  final Color blockB;
  final Color line;
  final double scale;
  final double offsetYFraction;
  final double squashX;

  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width;
    final h = size.height;
    if (w <= 0 || h <= 0) return;
    final m = YoinMarkArms.instance;
    final s = math.min(w, h) / YoinMarkArms.viewBox;
    canvas.save();
    // MarkPose(left 0, top 0, width w, height band) in Compose's withTransform order.
    canvas.translate(0, offsetYFraction * h);
    canvas.translate(w / 2, h / 2);
    canvas.scale(scale);
    canvas.translate(-w / 2, -h / 2);
    canvas.translate((w - YoinMarkArms.viewBox * s) / 2, (h - YoinMarkArms.viewBox * s) / 2);
    canvas.scale(s);
    final hub = YoinMarkArms.hub;
    canvas.translate(hub.dx, hub.dy);
    canvas.scale(squashX, 1);
    canvas.translate(-hub.dx, -hub.dy);
    m.drawArm(canvas, 0, blockA, line);
    m.drawArm(canvas, 2, blockB, line);
    canvas.restore();
  }

  @override
  bool shouldRepaint(AlbumButterflyPainter old) =>
      old.blockA != blockA ||
      old.blockB != blockB ||
      old.line != line ||
      old.scale != scale ||
      old.offsetYFraction != offsetYFraction ||
      old.squashX != squashX;
}

/// The two Yoin mark arms the album backdrop uses, parsed once (Android
/// YoinMark.kt ARM_DEFS, the 1024 × 1024 view box; brand artwork, not a
/// symbol). Only arms 0 and 2 are kept: nothing in Harmony draws arm 1 yet.
final class YoinMarkArms {
  YoinMarkArms._()
    : _fills = {0: parseSvgPathData(_arm0Fill), 2: parseSvgPathData(_arm2Fill)},
      _lines = {0: parseSvgPathData(_arm0Line), 2: parseSvgPathData(_arm2Line)};

  static final YoinMarkArms instance = YoinMarkArms._();

  static const double viewBox = 1024;

  /// Where the three arms meet (YoinMark PIVOT).
  static const Offset hub = Offset(512, 500);

  static const Map<int, double> _lineWidths = {0: 8, 2: 5};

  final Map<int, Path> _fills;
  final Map<int, Path> _lines;

  void drawArm(Canvas canvas, int arm, Color fill, Color line) {
    canvas.drawPath(_fills[arm]!, Paint()..color = fill);
    canvas.drawPath(
      _lines[arm]!,
      Paint()
        ..color = line
        ..style = PaintingStyle.stroke
        ..strokeWidth = _lineWidths[arm]!
        ..strokeCap = StrokeCap.round,
    );
  }

  static const _arm0Fill =
      'M172.678 401.921C149.97 396.319 99.5819 390.37 66.6847 432.804C32.9531 476.314 41.3602 538.563 85.4627 571.842C106.711 587.875 134.238 598.446 151.945 604.775C173.271 612.397 197.656 619.65 221.53 626.142C228.147 627.941 256.803 632.768 263.5 634.5C258.128 687.726 249.508 750.719 310.209 800.246C352.996 835.156 416.368 829.236 451.753 787.025C486.19 745.944 506.216 688.882 466.5 653.5C466.5 653.5 448.817 634.685 456.166 622.084C459.88 615.715 482.277 584.668 503.523 555.516C522.775 529.098 509.29 491.515 477.595 483.515L431.67 471.924L172.678 401.921Z';
  static const _arm0Line =
      'M87 437C131.456 476.373 325.523 529.493 417 551.132C380.523 608.976 329.456 678.162 417 762';
  static const _arm2Fill =
      'M767.435 383.407C788.087 343.579 835.72 324.591 878.753 340.771C925.194 358.234 948.689 410.045 931.23 456.494C914.712 500.436 877.296 527.369 853.146 542.122C825.327 559.116 792.803 573.003 761.852 584.176C739.154 592.37 715.544 599.723 692.517 606.16C694.132 611.89 695.648 617.706 697.044 623.59C708.757 672.964 715.743 742.622 684.615 806.496C662.876 851.103 609.099 869.638 564.499 847.896C519.9 826.154 501.368 772.368 523.106 727.761C527.415 718.919 530.182 698.615 522.225 665.077C514.774 633.667 501.025 604.12 491.764 588.484L475.768 561.478C451.638 520.739 475.49 468.426 522.07 459.928L552.934 454.296C591.446 447.27 650.468 433.336 700.854 415.148C726.258 405.977 746.213 396.875 759.491 388.764C763.261 386.461 765.811 384.655 767.435 383.407Z';
  static const _arm2Line =
      'M900 381C870.952 458.266 639.23 518.528 527 539.001C562.367 598.701 621.217 742.48 573.684 840';
}

/// Absolute SVG path data with M, L, C and Z (a command's extra coordinate
/// sets repeat it; M's repeat as L) — all the mark's arms use.
Path parseSvgPathData(String d) {
  final tokens = RegExp(r'[A-Za-z]|-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?').allMatches(d).map((m) => m[0]!);
  final path = Path();
  String? command;
  final n = <double>[];
  void flush() {
    switch (command) {
      case 'M':
        for (var i = 0; i + 1 < n.length; i += 2) {
          i == 0 ? path.moveTo(n[i], n[i + 1]) : path.lineTo(n[i], n[i + 1]);
        }
      case 'L':
        for (var i = 0; i + 1 < n.length; i += 2) {
          path.lineTo(n[i], n[i + 1]);
        }
      case 'C':
        for (var i = 0; i + 5 < n.length; i += 6) {
          path.cubicTo(n[i], n[i + 1], n[i + 2], n[i + 3], n[i + 4], n[i + 5]);
        }
      case 'Z':
        path.close();
      case null:
        break;
      default:
        throw FormatException('Unsupported path command $command');
    }
    n.clear();
  }

  for (final t in tokens) {
    final value = double.tryParse(t);
    if (value != null) {
      n.add(value);
      continue;
    }
    flush();
    command = t;
    if (t == 'Z') {
      flush();
      command = null;
    }
  }
  flush();
  return path;
}

// ---------------------------------------------------------------------------
// The comment: the review as written.
// ---------------------------------------------------------------------------

/// The album's comment under the hero's other blocks (Android AlbumHeroComment): the user's own words, so no "Comment"
/// caption. Three lines at most, then the day it was written (owner 2026-10-05: "写了就留 comment，再加一个写的日期");
/// a tap edits it. Not written yet, it is nothing at all, its gap above included: the score opens it (YOI-253).
class AlbumHeroComment extends ConsumerWidget {
  const AlbumHeroComment({super.key, required this.albumId, this.onEdit, this.now});

  final MediaId albumId;

  /// Opens the rate sheet with the caret in the review; null: not interactive.
  final VoidCallback? onEdit;

  /// Today, for the date's "Today / Yesterday" (tests); null = the clock.
  final DateTime? now;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final words = albumReviewText(ref.watch(albumScoreProvider(albumId)), onEdit: onEdit, now: now);
    return SpringSizeReveal(
      visible: words != null,
      settle: RatingBloomTokens.settle,
      child: Padding(
        padding: const EdgeInsets.only(top: AlbumHeroTokens.blockGap),
        child: words,
      ),
    );
  }
}

/// [score]'s written review; null when there is none.
AlbumReviewText? albumReviewText(AlbumScore score, {VoidCallback? onEdit, DateTime? now}) {
  final review = score.review?.trim() ?? '';
  if (review.isEmpty) return null;
  return AlbumReviewText(review: review, writtenAt: score.reviewUpdatedAt, onTap: onEdit, now: now);
}

/// The written review (AlbumHeroComment's text branch): bodyMedium in
/// onSurface, three lines then an ellipsis; under it, 4 apart, the day it was
/// written in labelMedium / onSurfaceVariant (the Last Play day's words).
/// The whole block is one button: "Edit comment".
class AlbumReviewText extends StatelessWidget {
  const AlbumReviewText({super.key, required this.review, this.writtenAt, this.onTap, this.now});

  final String review;
  final int? writtenAt;
  final VoidCallback? onTap;
  final DateTime? now;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final strings = DetailStrings.of(context);
    final at = writtenAt;
    return Semantics(
      button: onTap != null,
      onTapHint: strings.albumCdEditComment,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: onTap,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: AlbumHeroTokens.reviewDateGap,
          children: [
            NoteMarkupText(
              review,
              maxLines: AlbumHeroTokens.reviewMaxLines,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.bodyMedium?.copyWith(color: colors.onSurface),
            ),
            if (at != null)
              Text(
                lastPlayLabels(at, strings, now: now).$1,
                maxLines: 1,
                style: theme.textTheme.labelMedium?.copyWith(color: colors.onSurfaceVariant),
              ),
          ],
        ),
      ),
    );
  }
}

/// The phone hero's row, the cover's width (Android AlbumScoreRow): the emblem, the album's key, the comment. The emblem
/// is the album's live score (ScoreEmblem: album score, else the track average, else the empty mould); it and the
/// comment open the rate and review sheet (AlbumRateSheet), the comment with the caret in the review.
class AlbumHeroMetaRow extends ConsumerWidget {
  const AlbumHeroMetaRow({
    super.key,
    required this.width,
    required this.albumId,
    required this.albumName,
    this.starred = false,
    this.coverUrl,
  });

  final double width;
  final MediaId albumId;
  final String albumName;

  /// The album's heart as the server had it.
  final bool starred;
  final String? coverUrl;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final url = coverUrl;
    final score = ref.watch(albumScoreProvider(albumId));
    return Center(
      child: SizedBox(
        width: width,
        child: MemoryPaletteBuilder(
          cacheKey: url,
          image: url == null ? null : artworkImageProvider(url, cacheWidth: 200, cacheHeight: 200),
          builder: (context, palette) {
            void open({bool review = false}) => showAlbumRateSheet(
              context,
              albumId: albumId,
              albumName: albumName,
              palette: palette,
              focusReview: review,
              coverUrl: url,
            );
            return AlbumScoreRow(
              emblem: _ScoreMark(albumId: albumId, palette: palette, onTap: open),
              keep: AlbumKeepKey(albumId: albumId, starred: starred),
              comment: albumReviewText(score, onEdit: () => open(review: true)),
              keyExpected: ref.watch(albumCanKeepProvider(albumId)),
            );
          },
        ),
      ),
    );
  }
}

/// The page's emblem and what its average stands on: beside it, or under it in a narrow column ([coverageBelow]), where
/// the words aren't cut and leave the key its room.
class _ScoreMark extends StatelessWidget {
  const _ScoreMark({required this.albumId, required this.palette, required this.onTap, this.coverageBelow = false});

  final MediaId albumId;
  final MemoryPalette palette;
  final VoidCallback onTap;
  final bool coverageBelow;

  @override
  Widget build(BuildContext context) => Flex(
    direction: coverageBelow ? Axis.vertical : Axis.horizontal,
    mainAxisSize: MainAxisSize.min,
    children: [
      Semantics(
        button: true,
        label: DetailStrings.of(context).albumCdRate,
        // "Score bloom": pops only when a rating COMMIT lands — the settle window inside keeps page-open resolves
        // silent.
        child: AlbumScoreBloom(
          albumId: albumId,
          child: AlbumScoreEmblem(albumId: albumId, palette: palette, onTap: onTap, size: AlbumHeroTokens.emblem),
        ),
      ),
      AlbumRatedCoverage(albumId: albumId, below: coverageBelow),
    ],
  );
}

/// The page emblem's score bloom (Android `.ratingBloom(spec.score)`):
/// [child] pops when the score the emblem shows — its kind (album / average /
/// none) and its number — changes after the page has settled.
class AlbumScoreBloom extends ConsumerWidget {
  const AlbumScoreBloom({super.key, required this.albumId, required this.child});

  final MediaId albumId;
  final Widget child;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final trigger = ref.watch(albumScoreProvider(albumId).select(albumScoreBloomTrigger));
    return RatingBloom(trigger: trigger, child: child);
  }
}

/// What a bloom compares (Android AlbumScore(kind, value)): the album's own
/// score, else the track average, else none (0).
(GrooveScoreKind, double) albumScoreBloomTrigger(AlbumScore score) {
  if (score.albumRating != null) return (GrooveScoreKind.album, score.albumRating!);
  if (score.average != null) return (GrooveScoreKind.average, score.average!);
  return (GrooveScoreKind.none, 0);
}

/// How many tracks a computed average stands on ("2/4 rated", Android
/// AlbumRatedCoverage) beside the emblem, or [below] it. Only for the average: a manual
/// album score stands alone, and "not rated" says nothing (owner 2026-10-05).
class AlbumRatedCoverage extends ConsumerWidget {
  const AlbumRatedCoverage({super.key, required this.albumId, this.below = false});

  final MediaId albumId;
  final bool below;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final score = ref.watch(albumScoreProvider(albumId));
    final text = albumRatedCoverageText(score, DetailStrings.of(context));
    final theme = Theme.of(context);
    return SpringCrossFade(
      childKey: text ?? const Object(),
      fit: StackFit.loose,
      child: text == null
          ? const SizedBox.shrink()
          : Padding(
              padding: below
                  ? const EdgeInsets.only(top: AlbumHeroTokens.coverageBelowGap)
                  : const EdgeInsetsDirectional.only(start: AlbumHeroTokens.coverageGap),
              // Its own node, the size of its words: left to merge upward it took the hero's whole
              // drag region as its bounds.
              child: Semantics(
                container: true,
                child: Text(
                  text,
                  maxLines: 1,
                  style: theme.textTheme.labelSmall?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                    fontFeatures: const [FontFeature.tabularFigures()],
                  ),
                ),
              ),
            ),
    );
  }
}

/// "X/N rated" when the emblem shows the track average, else null. N is the
/// loaded track count (the rated count is taken over the loaded tracks).
String? albumRatedCoverageText(AlbumScore score, DetailStrings strings) {
  if (score.albumRating != null || score.average == null || score.trackCount == 0) return null;
  return strings.albumRated(score.ratedCount, score.trackCount);
}

// ---------------------------------------------------------------------------
// The hero's meta blocks beside a side cover (Short, Landscape, Medium, Wide).
// ---------------------------------------------------------------------------

/// Last Play + score emblem + the album's key + comment (Android
/// AlbumHeroMetaBlocks), for the layouts that set the meta beside or under a
/// side cover. Row form: Last Play | key, emblem across, the comment under
/// them — the key before the emblem, which so stays at the row's end whether
/// there is a key or not; [stacked] (Short's narrow column beside the cover):
/// one block per line, Last Play a size smaller and without its caption.
/// 14 between blocks. [interactive] false while the
/// pulled-up list is the dominant layer (its taps go nowhere).
class AlbumHeroMetaBlocks extends StatelessWidget {
  const AlbumHeroMetaBlocks({
    super.key,
    required this.albumId,
    required this.albumName,
    this.starred = false,
    this.coverUrl,
    this.stacked = false,
    this.interactive = true,
    this.stack,
    this.arrange,
  });

  final MediaId albumId;
  final String albumName;

  /// The album's heart as the server had it.
  final bool starred;
  final String? coverUrl;
  final bool stacked;

  /// The desktop page moves between the two forms (0 = the row, 1 = [stacked]) and places the blocks itself.
  final Animation<double>? stack;
  final Widget Function(Widget lastPlay, Widget keep, Widget emblem, Widget comment)? arrange;
  final bool interactive;

  @override
  Widget build(BuildContext context) {
    final url = coverUrl;
    return IgnorePointer(
      ignoring: !interactive,
      child: MemoryPaletteBuilder(
        cacheKey: url,
        image: url == null ? null : artworkImageProvider(url, cacheWidth: 200, cacheHeight: 200),
        builder: (context, palette) {
          void open({bool review = false}) => showAlbumRateSheet(
            context,
            albumId: albumId,
            albumName: albumName,
            palette: palette,
            focusReview: review,
            coverUrl: url,
          );
          final stack = this.stack;
          final lastPlay = stack == null
              ? AlbumLastPlayBlock(albumId: albumId, compactness: stacked ? 1 : 0)
              : AnimatedBuilder(
                  animation: stack,
                  builder: (context, _) =>
                      AlbumLastPlayBlock(albumId: albumId, compactness: stack.value.clamp(0.0, 1.0)),
                );
          final keep = AlbumKeepKey(albumId: albumId, starred: starred);
          final emblem = _ScoreMark(albumId: albumId, palette: palette, onTap: open, coverageBelow: stacked);
          // Its gap above is its own.
          final comment = AlbumHeroComment(albumId: albumId, onEdit: () => open(review: true));
          if (arrange case final arrange?) return arrange(lastPlay, keep, emblem, comment);
          return Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (stacked) ...[
                lastPlay,
                const SizedBox(height: AlbumHeroTokens.blockGap),
                // 64 + 8 + 40: the narrowest column (DetailLayoutTokens.shortMetaMinWidth) holds just these two.
                Row(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: AlbumHeroTokens.keyGapStacked,
                  children: [
                    emblem,
                    SizedBox(
                      height: AlbumHeroTokens.emblem,
                      child: Center(widthFactor: 1, child: keep),
                    ),
                  ],
                ),
              ] else
                Row(
                  children: [
                    Expanded(
                      child: Align(alignment: AlignmentDirectional.centerStart, child: lastPlay),
                    ),
                    keep,
                    const SizedBox(width: AlbumHeroTokens.keyGap),
                    emblem,
                  ],
                ),
              comment,
            ],
          );
        },
      ),
    );
  }
}

/// Last Play (Android AlbumHeroMetaBlocks lastPlay): the underlined caption,
/// the day ("Yesterday", "Never" before the first play) and the 24-hour time
/// under it. The first play turns "Never" into a day: the word cross-fades
/// and the time row grows in on the spatial spring. [compactness] 1 (Short's
/// column beside the cover): no caption, a size smaller.
class AlbumLastPlayBlock extends ConsumerWidget {
  const AlbumLastPlayBlock({super.key, required this.albumId, this.compactness = 0, this.now});

  final MediaId albumId;
  final double compactness;

  /// Today, for "Today / Yesterday" (tests); null = the clock.
  final DateTime? now;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final strings = DetailStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final at = ref.watch(albumLastPlayedProvider(albumId));
    final labels = at == null ? null : lastPlayLabels(at, strings, now: now);
    final dayStyle = TextStyle.lerp(
      theme.textTheme.bodyLarge,
      theme.textTheme.bodyMedium,
      compactness,
    )?.copyWith(color: colors.onSurface);
    final timeStyle = TextStyle.lerp(
      theme.textTheme.bodyMedium,
      theme.textTheme.bodySmall,
      compactness,
    )?.copyWith(color: colors.onSurfaceVariant, fontFeatures: const [FontFeature.tabularFigures()]);
    final day = labels?.$1 ?? strings.albumNever;
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (compactness < 1)
          ClipRect(
            child: Align(
              alignment: AlignmentDirectional.topStart,
              heightFactor: 1 - compactness,
              child: Opacity(
                opacity: 1 - compactness,
                child: Padding(
                  padding: const EdgeInsets.only(bottom: AlbumHeroTokens.lastPlayCaptionGap),
                  child: Text(
                    strings.albumLastPlay,
                    style: theme.textTheme.labelLarge?.copyWith(
                      decoration: TextDecoration.underline,
                      decorationColor: colors.onSurface,
                      fontWeight: FontWeight.w500,
                      color: colors.onSurface,
                    ),
                  ),
                ),
              ),
            ),
          ),
        SpringCrossFade(
          childKey: day,
          fit: StackFit.loose,
          child: Text(day, key: ValueKey(day), style: dayStyle),
        ),
        SpringSizeReveal(
          visible: labels != null,
          child: Padding(
            padding: const EdgeInsets.only(top: AlbumHeroTokens.lastPlayCaptionGap),
            child: Text(labels?.$2 ?? '', style: timeStyle),
          ),
        ),
      ],
    );
  }
}

/// expandVertically + fade from the top on the spatial / effects springs
/// (AnimatedVisibility(expandVertically, fadeIn)); keeps its child while it
/// leaves. [axis] horizontal: expandHorizontally from the start edge.
///
/// A change within [settle] of being built lands at once: what a page reads just after it opens isn't news.
class SpringSizeReveal extends StatefulWidget {
  const SpringSizeReveal({
    super.key,
    required this.visible,
    required this.child,
    this.axis = Axis.vertical,
    this.settle = Duration.zero,
  });

  final bool visible;
  final Duration settle;
  final Widget child;
  final Axis axis;

  @override
  State<SpringSizeReveal> createState() => _SpringSizeRevealState();
}

class _SpringSizeRevealState extends State<SpringSizeReveal> with TickerProviderStateMixin {
  late final SpringValue _size = SpringValue(
    vsync: this,
    initial: widget.visible ? 1 : 0,
    spring: YoinSprings.defaultSpatial,
  );
  late final SpringValue _alpha = SpringValue(
    vsync: this,
    initial: widget.visible ? 1 : 0,
    spring: YoinSprings.defaultEffects,
  );
  late Widget _shown = widget.child;
  Timer? _settle;

  @override
  void initState() {
    super.initState();
    if (widget.settle > Duration.zero) _settle = Timer(widget.settle, () => _settle = null);
  }

  @override
  void didUpdateWidget(SpringSizeReveal old) {
    super.didUpdateWidget(old);
    if (widget.visible) _shown = widget.child;
    if (old.visible != widget.visible) {
      if (_settle != null || MediaQuery.disableAnimationsOf(context)) {
        _size.snapTo(widget.visible ? 1 : 0);
        _alpha.snapTo(widget.visible ? 1 : 0);
      } else {
        _size.animateTo(widget.visible ? 1 : 0);
        _alpha.animateTo(widget.visible ? 1 : 0);
      }
    }
  }

  @override
  void dispose() {
    _settle?.cancel();
    _size.dispose();
    _alpha.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AnimatedBuilder(
    animation: Listenable.merge([_size.animation, _alpha.animation]),
    child: _shown,
    builder: (context, child) {
      final f = _size.value.clamp(0.0, 1.2);
      if (f <= 0.001 && !widget.visible) return const SizedBox.shrink();
      final vertical = widget.axis == Axis.vertical;
      return ClipRect(
        child: Align(
          alignment: vertical ? AlignmentDirectional.topStart : AlignmentDirectional.centerStart,
          heightFactor: vertical ? f : null,
          widthFactor: vertical ? null : f,
          child: Opacity(opacity: _alpha.value.clamp(0.0, 1.0), child: child),
        ),
      );
    },
  );
}
