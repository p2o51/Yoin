import 'package:flutter/material.dart';

import '../data/model/model.dart';
import '../data/share/yoin_share_cards.dart';
import '../data/source/music_source.dart';
import '../theme/theme.dart';
import '../theme/tokens.dart';
import '../ui/component/artwork_image.dart';
import 'nowplaying_strings.dart';
import 'share_brand.dart';

/// The share images' geometry (Android LyricsShareCard.kt / ShareCards.kt,
/// prototypes design/hifi/src/components/share.js; the sizes the rules own
/// are [YoinShareCards]'). Not in tokens.dart: the image is a fixed artwork
/// laid out at its logical size, not app chrome.
abstract final class ShareCardMetrics {
  /// The card's logical width; exported at [YoinShareCards.cardExportWidthPx].
  static const double cardWidth = 360;

  /// The story's logical size; exported at 1080 × 1920.
  static const Size storySize = Size(360, 640);
  static const double cardPadding = 24;
  static const double posterPadding = 28;
  static const double cover = 44;
  static const double coverGap = 12;
  static const double headerToLines = 20;
  static const double linesToMark = 24;
  static const double lineGap = 6;
  static const double passageGap = 20;
  static const double translationGap = 2;
  static const double translationAlpha = 0.76;

  /// The translation's footnote / bottom line: low contrast.
  static const double quietAlpha = 0.55;
  static const double posterCardMinHeight = 400;
  static const double verticalCardMinHeight = 470;

  /// Covers decode at one size for every slot, so the sheet's precache serves them all.
  static const int coverDecodePx = 512;
}

/// One tone's colours: the card, its text, its secondary text, the story's backdrop.
@immutable
final class ShareCardColors {
  const ShareCardColors({
    required this.card,
    required this.content,
    required this.secondary,
    required this.backdrop,
    required this.onBackdrop,
  });

  final Color card;
  final Color content;
  final Color secondary;
  final Color backdrop;

  /// The brand row's ink on [backdrop].
  final Color onBackdrop;
}

/// Paper's card: white, whatever the theme.
const Color sharePaperCard = Color(0xFFFFFFFF);

/// [tone]'s colours for [role] from [scheme] ([YoinShareCards.toneColors]):
/// the lyrics keep their four pairings, About draws from tertiary and a note
/// from primary, with Paper (a white card, the role re-toned to T40 as ink,
/// in dark mode too) in the fourth slot. The fourth slot follows the role, so
/// a swatch kept across tabs stays valid.
ShareCardColors shareToneColors(ShareTone tone, ShareRole role, ColorScheme scheme) {
  Color resolve(ShareInk ink) {
    final base = switch (ink.source) {
      ShareInkSource.primary => scheme.primary,
      ShareInkSource.onPrimary => scheme.onPrimary,
      ShareInkSource.primaryContainer => scheme.primaryContainer,
      ShareInkSource.onPrimaryContainer => scheme.onPrimaryContainer,
      ShareInkSource.tertiary => scheme.tertiary,
      ShareInkSource.onTertiary => scheme.onTertiary,
      ShareInkSource.tertiaryContainer => scheme.tertiaryContainer,
      ShareInkSource.onTertiaryContainer => scheme.onTertiaryContainer,
      ShareInkSource.white => sharePaperCard,
    };
    final t = ink.tone;
    return t == null ? base : Color(YoinShareCards.retone(base.toARGB32(), t));
  }

  final colors = YoinShareCards.toneColors(tone, role);
  final content = resolve(colors.content);
  return ShareCardColors(
    card: resolve(colors.card),
    content: content,
    secondary: content.withValues(alpha: YoinShareCards.secondaryAlpha),
    backdrop: resolve(colors.backdrop),
    onBackdrop: resolve(YoinShareCards.onBackdrop(tone, role)),
  );
}

/// The cover's url for an image (decoded at [ShareCardMetrics.coverDecodePx]): the tip pages' made-up covers as they
/// are, the rest through the account's source.
String? shareCoverUrl(MusicSource? source, CoverRef? cover) => switch (cover) {
  null => null,
  CoverUrl(:final url) when DemoArtwork.parse(url) != null => url,
  _ => source?.resolveCoverUrl(cover, size: ShareCardMetrics.coverDecodePx),
};

/// The image provider a share cover draws from (and the sheet precaches before it exports).
ImageProvider shareCoverImage(String url) => artworkImageProvider(url, cacheWidth: ShareCardMetrics.coverDecodePx);

/// The image's pixel ratio over its logical layout: a fixed width per format,
/// so the PNG doesn't depend on the phone's density (4 for a Card, 3 for a Story).
double sharePixelRatio(ShareFormat format) => switch (format) {
  ShareFormat.card => YoinShareCards.cardExportWidthPx / ShareCardMetrics.cardWidth,
  ShareFormat.story => YoinShareCards.storyExportWidthPx / ShareCardMetrics.storySize.width,
};

/// Gallery file name: `Yoin - <title> - <ms>.png` for every tab ([YoinShareCards.fileTitle]).
String shareFileName(String? songTitle, int nowMs, NowPlayingStrings strings) {
  final title = YoinShareCards.fileTitle(songTitle);
  return title.isEmpty ? strings.shareFileUntitled('$nowMs') : strings.shareFileNamed(title, '$nowMs');
}

/// [style] at [weight] on the variable font's `wght` axis, its size, height and tracking kept.
TextStyle shareWeight(TextStyle style, int weight) => style.merge(
  gsf(
    style.fontSize ?? 14,
    weight: weight,
    height: style.height,
    letterSpacing: style.letterSpacing ?? TypeTokens.letterSpacing,
  ),
);

/// GSF's rounded cut at SemiBold: the lyric line's (and a hero text's) face.
TextStyle shareHeroStyle(double size, [double height = 1.3, int weight = 600]) =>
    gsf(size, weight: weight, height: height, round: 100);

/// [shareHeroStyle] for a title (the Poster lead, About's song title): 24 and up at the display optical size
/// (D2, Android lyricHeroStyle → GoogleSansFlexRoundedDisplay).
TextStyle shareHeroTitleStyle(double size, [double height = 1.3]) =>
    gsf(size, weight: 600, height: height, round: 100, display: true);

/// A cover as the image draws it: the decoded cover once it is in memory (the
/// sheet precaches it, so an export never catches it loading); a quiet tile of
/// [tint] without one.
class ShareCover extends StatelessWidget {
  const ShareCover({
    super.key,
    required this.url,
    required this.size,
    required this.tint,
    this.radius = ShapeTokens.thumb,
  });

  final String? url;
  final double size;
  final Color tint;
  final double radius;

  @override
  Widget build(BuildContext context) {
    final tile = ColoredBox(color: tint.withValues(alpha: 0.16));
    final u = url;
    return SizedBox.square(
      dimension: size,
      child: ClipRRect(
        borderRadius: BorderRadius.circular(radius),
        child: u == null
            ? tile
            : Image(
                image: shareCoverImage(u),
                fit: BoxFit.cover,
                gaplessPlayback: true,
                frameBuilder: (context, child, frame, sync) => frame == null ? tile : child,
                errorBuilder: (context, error, stack) => tile,
              ),
      ),
    );
  }
}

/// The lyrics' Classic image (Android LyricsShareCard): the tone's container,
/// cover + title + artist, the picked lines in the rounded GSF cut the current
/// lyric line uses, and the brand ([ShareFoot]). [radius]: rounded where it sits
/// on a story's backdrop ([story]: the brand is there too); the Card format's
/// PNG takes it square.
class LyricsShareCard extends StatelessWidget {
  const LyricsShareCard({
    super.key,
    required this.lines,
    required this.passageStarts,
    required this.showTranslation,
    required this.songTitle,
    required this.artist,
    required this.coverUrl,
    required this.colors,
    this.radius = ShapeTokens.panel,
    this.story = false,
  });

  final List<ShareLyricLine> lines;

  /// Positions in [lines] that start a new passage.
  final Set<int> passageStarts;
  final bool showTranslation;
  final String songTitle;
  final String artist;
  final String? coverUrl;
  final ShareCardColors colors;
  final double radius;
  final bool story;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final lineStyle = shareHeroStyle(YoinShareCards.cardLineSizeSp([for (final l in lines) l.text]));
    final title = text.titleSmall!;
    final translation = text.bodyMedium!;
    return Container(
      key: const ValueKey('lyrics-share-card'),
      decoration: ShapeDecoration(
        color: colors.card,
        shape: radius == 0
            ? const RoundedRectangleBorder()
            : RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(radius)),
      ),
      padding: const EdgeInsets.all(ShareCardMetrics.cardPadding),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: [
          Row(
            children: [
              if (coverUrl != null) ...[
                ShareCover(url: coverUrl, size: ShareCardMetrics.cover, tint: colors.content),
                const SizedBox(width: ShareCardMetrics.coverGap),
              ],
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      songTitle,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: shareWeight(title, 600).copyWith(color: colors.content),
                    ),
                    if (artist.trim().isNotEmpty)
                      Text(
                        artist,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: text.bodySmall!.copyWith(color: colors.secondary),
                      ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: ShareCardMetrics.headerToLines),
          for (var i = 0; i < lines.length; i++)
            Padding(
              padding: EdgeInsets.only(
                top: i == 0 ? 0 : (passageStarts.contains(i) ? ShareCardMetrics.passageGap : ShareCardMetrics.lineGap),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(lines[i].text, style: lineStyle.copyWith(color: colors.content)),
                  if (showTranslation && (lines[i].translation?.trim().isNotEmpty ?? false))
                    Padding(
                      padding: const EdgeInsets.only(top: ShareCardMetrics.translationGap),
                      child: Text(
                        lines[i].translation!,
                        style: shareWeight(
                          translation,
                          500,
                        ).copyWith(color: colors.content.withValues(alpha: ShareCardMetrics.translationAlpha)),
                      ),
                    ),
                ],
              ),
            ),
          const SizedBox(height: ShareCardMetrics.linesToMark),
          ShareFoot(ink: colors.content, frame: story ? ShareFrame.storyCard : ShareFrame.card),
        ],
      ),
    );
  }
}
