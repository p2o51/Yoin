/// Home's 回响 / Echoes (Android ui/home/HomeEchoes.kt, iOS
/// Home/HomeEchoes.swift; docs/design.md › 回响). It holds Rediscover's slot
/// (id "rediscover": every saved and synced layout keeps its place and
/// switch) and takes one of four layouts a day ([YoinEchoes.home]):
///  - Cards: each note or review written on this day in past years is a big
///    card in the Activities card's language (the cover-tinted wash, the cover
///    on its shape, the eyebrow "A year ago today · you wrote", the title, the
///    words as a pull quote, the footer "Note · 2025" and 「打开专辑 ›」).
///    Several make a paged shelf with dots (still while Home is edited); the
///    rest of the day is the 「也是今天」 row under them.
///  - Row: nothing written on this day: the row alone (anniversaries, scores).
///  - Fallback: nothing on this day at all: Rediscover's picks under 回响's
///    title. HarmonyOS keeps its own Rediscover cards here (Android redraws
///    them as echo tiles).
///  - Hidden: not even those (the section stays out of the feed).
///
/// Widths: full width in one column (the big card stacks under
/// [echoesSideBySideMin] and puts the cover on the left from it); on the
/// two-column grid one unit is the compact big card, two are the card over
/// one unit of the row (the dots ride the title row). Without a card the row
/// is the grid's cover shelf.
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../data/echoes/echoes.dart';
import '../data/home/home_grid_rules.dart';
import '../data/model/model.dart';
import '../data/echoes/echoes_inputs.dart' show EchoAlbumRef;
import '../detail/detail_routes.dart';
import '../detail/scrapbook_focus.dart';
import '../memories/ledger/memory_ledger_screen.dart';
import '../theme/tokens.dart';
import '../ui/component/seam/seam_dissolve.dart' show SeamSurface;
import 'echoes_copy.dart';
import 'home_echoes_provider.dart';
import 'home_edit.dart';
import 'home_edit_wiggle.dart';
import 'home_feed_rows.dart';
import 'home_grid_sections.dart';
import 'home_header.dart';
import 'home_metrics.dart';
import 'home_selection.dart';
import 'home_shelves.dart' show ShelfCardTitle;
import 'home_strings.dart';
import 'home_ui_state.dart';
import 'lyric_highlight_section.dart' show LyricPageDots, LyricShelfPhysics;
import 'rediscover_section.dart';
import 'rediscover_selection.dart';
import 'widgets/cover_palette.dart';
import 'widgets/elastic_press.dart';
import 'widgets/home_artwork.dart';
import 'widgets/home_motion.dart';
import 'widgets/home_text.dart';
import 'widgets/seam.dart';

/// The column width from which the big card puts its cover on the left and every line on the right.
const double echoesSideBySideMin = 480;

/// The layout Home's 回响 takes: the shared rule, with [fallbackCount] Rediscover picks to fall back on.
EchoesHomeMode homeEchoesMode(HomeEchoes? echoes, int fallbackCount) => echoes?.day == null
    ? (fallbackCount > 0 ? EchoesHomeMode.fallback : EchoesHomeMode.hidden)
    : YoinEchoes.home(echoes!.day, YoinEchoes.homeMaxCards, fallbackCount).mode;

/// Whether the section has anything to show today (Hidden leaves it out of the feed).
bool homeEchoesHasContent(HomeEchoes? echoes, int fallbackCount) =>
    homeEchoesMode(echoes, fallbackCount) != EchoesHomeMode.hidden;

/// Numbers of 回响's cards and tiles (dp; Android EchoCardTokens).
abstract final class EchoesTokens {
  static const double stackedPadding = 20;
  static const double stackedTile = 132;
  static const double sidePadding = 24;
  static const double sideTile = 172;
  static const double compactPadding = 14;
  static const double gap = 16;
  static const double pageGap = 12;
  static const int quoteMaxLines = 4;
  static const int compactQuoteLines = 2;
  static const double footerHeight = 40;
  static const double compactFooterHeight = 32;
  static const double titleDateGap = 10;
  static const double alsoTodayTop = 20;
  static const double alsoTodayBottom = 10;
  static const double dotsTop = 12;
  static const double tileGap = 12;
  static const double tileCaptionGap = 6;
  static const double tileMin = 96;
  static const double tileMax = 128;
  static const double scoreHeight = 22;
}

/// The row's tile edge off the grid: three to a phone's width, never past the grid's own cover.
double echoesTileSize(double width) => ((width - 24) / 3).clamp(EchoesTokens.tileMin, EchoesTokens.tileMax);

/// What an echo opens (Android): a writing opens its album's scrapbook, a song's note or score bringing that
/// song into view ([scrapbookFocusRequestProvider]); an anniversary its album page; another account's writing
/// All Memories (its album isn't on the account in use).
void openEcho(BuildContext context, EchoCard card, String? activeProfileId) {
  final album = card.openable(activeProfileId);
  if (album != null) {
    if (card.kind == EchoPickKind.writing) {
      final song = EchoAlbumRef.parse(card.songKey);
      final focus = song != null && song.profileId == activeProfileId ? song.mediaId : album;
      ProviderScope.containerOf(context, listen: false).read(scrapbookFocusRequestProvider.notifier).request(focus);
    }
    DetailRoutes.openAlbum(context, album);
  } else if (card.kind == EchoPickKind.writing) {
    MemoryLedgerScreen.open(context);
  }
}

/// A card's cover, where it can be drawn: a URL anywhere; a server's cover id only on the account in use
/// (another account's would be asked of this one's server).
CoverRef? echoCover(EchoCard card, String? activeProfileId) {
  final cover = card.cover;
  if (cover == null || cover is CoverUrl) return cover;
  return card.album?.profileId == activeProfileId ? cover : null;
}

/// 回响 in one column.
class EchoesSection extends StatefulWidget {
  const EchoesSection({
    super.key,
    required this.echoes,
    required this.fallback,
    required this.frame,
    required this.nowMs,
    this.scrollEnabled = true,
  });

  final HomeEchoes? echoes;
  final List<HomeRediscoverItem> fallback;
  final HomeFeedFrame frame;
  final int nowMs;
  final bool scrollEnabled;

  @override
  State<EchoesSection> createState() => _EchoesSectionState();
}

class _EchoesSectionState extends State<EchoesSection> {
  final ValueNotifier<int> _page = ValueNotifier(0);

  @override
  void dispose() {
    _page.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final strings = HomeStrings.of(context);
    final echoes = widget.echoes;
    final frame = widget.frame;
    final mode = homeEchoesMode(echoes, widget.fallback.length);
    if (mode == EchoesHomeMode.hidden) return const SizedBox.shrink();
    if (mode == EchoesHomeMode.fallback) {
      return RediscoverSection(items: widget.fallback, frame: frame, nowMs: widget.nowMs, title: strings.echoesName);
    }
    final copy = EchoesCopy.of(echoes!.day, strings);
    final active = echoes.activeProfileId;
    final padding = EdgeInsetsDirectional.only(start: frame.start, end: frame.end);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: padding,
          child: EchoesTitleRow(
            title: strings.echoesName,
            date: strings.echoesTitleDate(copy.today.month, copy.today.day),
          ),
        ),
        const SizedBox(height: HomeSectionMetrics.shelfSpacing),
        if (mode == EchoesHomeMode.cards) ...[
          EchoesCardShelf(
            cards: copy.cards,
            activeProfileId: active,
            frame: frame,
            page: _page,
            compact: false,
            scrollEnabled: widget.scrollEnabled,
          ),
          if (copy.cards.length > 1) ...[
            const SizedBox(height: EchoesTokens.dotsTop),
            Center(
              child: ValueListenableBuilder<int>(
                valueListenable: _page,
                builder: (context, page, _) => LyricPageDots(count: copy.cards.length, current: page),
              ),
            ),
          ],
          if (copy.row.isNotEmpty) ...[
            const SizedBox(height: EchoesTokens.alsoTodayTop),
            Padding(
              padding: padding,
              child: SeamText(
                strings.echoesAlsoToday,
                style: Theme.of(
                  context,
                ).textTheme.titleSmall!.copyWith(color: Theme.of(context).colorScheme.onSurfaceVariant),
              ),
            ),
            const SizedBox(height: EchoesTokens.alsoTodayBottom),
            EchoesRow(cards: copy.row, activeProfileId: active, frame: frame, scrollEnabled: widget.scrollEnabled),
          ],
        ] else
          EchoesRow(cards: copy.row, activeProfileId: active, frame: frame, scrollEnabled: widget.scrollEnabled),
      ],
    );
  }
}

/// 回响 on the two-column grid: exactly its box ([homeGridHeightDp]) tall.
class GridEchoesSection extends StatefulWidget {
  const GridEchoesSection({
    super.key,
    required this.echoes,
    required this.fallback,
    required this.nowMs,
    required this.frame,
    required this.cell,
    required this.scrollable,
  });

  final HomeEchoes? echoes;
  final List<HomeRediscoverItem> fallback;
  final int nowMs;
  final HomeFeedFrame frame;
  final HomeColumnCell cell;
  final bool scrollable;

  @override
  State<GridEchoesSection> createState() => _GridEchoesSectionState();
}

class _GridEchoesSectionState extends State<GridEchoesSection> {
  final ValueNotifier<int> _page = ValueNotifier(0);

  @override
  void dispose() {
    _page.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final strings = HomeStrings.of(context);
    final echoes = widget.echoes;
    final frame = widget.frame;
    final cell = widget.cell;
    final mode = homeEchoesMode(echoes, widget.fallback.length);
    switch (mode) {
      case EchoesHomeMode.hidden:
        return const SizedBox.shrink();
      case EchoesHomeMode.fallback:
        return GridRediscoverSection(
          items: widget.fallback,
          nowMs: widget.nowMs,
          frame: frame,
          cell: cell,
          scrollable: widget.scrollable,
          title: strings.echoesName,
        );
      case EchoesHomeMode.row:
        final copy = EchoesCopy.of(echoes!.day, strings);
        return GridCoverShelf<EchoCard>(
          title: strings.echoesName,
          items: copy.row,
          frame: frame,
          cell: cell,
          scrollable: widget.scrollable,
          card: (card, size) =>
              EchoTile(key: ValueKey(card.key), card: card, activeProfileId: echoes.activeProfileId, size: size),
        );
      case EchoesHomeMode.cards:
        final copy = EchoesCopy.of(echoes!.day, strings);
        final showRow = copy.row.isNotEmpty && cell.units >= 2;
        final dots = copy.cards.length > 1 && widget.scrollable;
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            HomeGridTitleRow(
              title: strings.echoesName,
              frame: frame,
              // No room under the card: the dots ride the title row (never while editing).
              trailing: dots
                  ? ValueListenableBuilder<int>(
                      valueListenable: _page,
                      builder: (context, page, _) => LyricPageDots(count: copy.cards.length, current: page),
                    )
                  : null,
            ),
            SizedBox(
              height: HomeGridTokens.unit,
              child: EchoesCardShelf(
                cards: copy.cards,
                activeProfileId: echoes.activeProfileId,
                frame: frame,
                page: _page,
                compact: true,
                scrollEnabled: widget.scrollable,
              ),
            ),
            if (showRow) ...[
              const SizedBox(height: HomeGridTokens.gap),
              SizedBox(
                height: HomeGridTokens.unit,
                child: HomeUnitClip(
                  child: EchoesRow(
                    cards: copy.row,
                    activeProfileId: echoes.activeProfileId,
                    frame: frame,
                    scrollEnabled: widget.scrollable,
                    tileSize: homeGridCoverDp(),
                    firstIndex: 1,
                  ),
                ),
              ),
            ],
          ],
        );
    }
  }
}

/// 回响's title with today's date beside it ("10 月 25 日").
class EchoesTitleRow extends StatelessWidget {
  const EchoesTitleRow({super.key, required this.title, this.date});

  final String title;
  final String? date;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Row(
      crossAxisAlignment: CrossAxisAlignment.center,
      children: [
        Flexible(child: HomeSectionTitle(title)),
        if (date != null) ...[
          const SizedBox(width: EchoesTokens.titleDateGap),
          SeamText(date!, style: theme.textTheme.titleSmall!.copyWith(color: theme.colorScheme.onSurfaceVariant)),
        ],
      ],
    );
  }
}

enum EchoCardForm {
  /// A narrow column: the cover and the title side by side, the words under them across the card.
  stacked,

  /// A column from [echoesSideBySideMin]: the cover on the left, every line on the right.
  sideBySide,

  /// The two-column grid: side by side in exactly one unit, two lines of words.
  compact,
}

TextStyle _quoteStyle(BuildContext context, EchoCardForm form) {
  final text = Theme.of(context).textTheme;
  return form == EchoCardForm.compact
      ? text.bodyMedium!.copyWith(fontSize: 14, height: 19 / 14)
      : text.bodyLarge!.copyWith(fontSize: 19, height: 28 / 19);
}

String _quoted(BuildContext context, String words) =>
    Localizations.maybeLocaleOf(context)?.languageCode == 'zh' ? '「$words」' : '“$words”';

/// The big cards, a page each, snapping on the spatial spring (Lyric Cards' shelf); [page] follows the swipe.
class EchoesCardShelf extends StatefulWidget {
  const EchoesCardShelf({
    super.key,
    required this.cards,
    required this.activeProfileId,
    required this.frame,
    required this.page,
    required this.compact,
    required this.scrollEnabled,
  });

  final List<EchoCard> cards;
  final String? activeProfileId;
  final HomeFeedFrame frame;
  final ValueNotifier<int> page;
  final bool compact;
  final bool scrollEnabled;

  @override
  State<EchoesCardShelf> createState() => _EchoesCardShelfState();
}

class _EchoesCardShelfState extends State<EchoesCardShelf> {
  final ScrollController _scroll = ScrollController();
  double _pitch = 1;

  @override
  void initState() {
    super.initState();
    _scroll.addListener(_onScroll);
  }

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  void _onScroll() {
    if (!_scroll.hasClients || _pitch <= 0) return;
    final page = math.min((_scroll.offset / _pitch).round(), widget.cards.length - 1).clamp(0, 1 << 20).toInt();
    if (page != widget.page.value) widget.page.value = page;
  }

  /// Every page the same height: the words take as many lines as the longest needs (up to four).
  int _quoteLines(BuildContext context, EchoCardForm form, double width) {
    final words = [for (final c in widget.cards) ?c.words];
    if (words.isEmpty) return 0;
    if (form == EchoCardForm.compact) return EchoesTokens.compactQuoteLines;
    final style = _quoteStyle(context, form);
    var lines = 1;
    for (final w in words) {
      final painter = TextPainter(
        text: TextSpan(text: _quoted(context, w), style: style),
        textDirection: Directionality.of(context),
        textScaler: MediaQuery.textScalerOf(context),
        maxLines: EchoesTokens.quoteMaxLines,
      )..layout(maxWidth: math.max(width, 1));
      lines = math.max(lines, painter.computeLineMetrics().length);
      painter.dispose();
    }
    return math.min(lines, EchoesTokens.quoteMaxLines);
  }

  @override
  Widget build(BuildContext context) {
    final frame = widget.frame;
    final cards = widget.cards;
    final width = frame.content;
    final form = widget.compact
        ? EchoCardForm.compact
        : width >= echoesSideBySideMin
        ? EchoCardForm.sideBySide
        : EchoCardForm.stacked;
    final quoteWidth = switch (form) {
      EchoCardForm.stacked => width - EchoesTokens.stackedPadding * 2,
      EchoCardForm.sideBySide => width - EchoesTokens.sidePadding * 2 - EchoesTokens.sideTile - EchoesTokens.gap,
      EchoCardForm.compact => width,
    };
    final lines = _quoteLines(context, form, quoteWidth);
    _pitch = width + EchoesTokens.pageGap;
    final single = cards.length <= 1;
    final shelf = SingleChildScrollView(
      controller: _scroll,
      scrollDirection: Axis.horizontal,
      padding: EdgeInsetsDirectional.only(start: frame.start, end: frame.end),
      physics: widget.scrollEnabled && !single
          ? LyricShelfPhysics(pitchOf: () => _pitch)
          : const NeverScrollableScrollPhysics(),
      clipBehavior: Clip.none,
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          for (final (i, card) in cards.indexed) ...[
            if (i > 0) const SizedBox(width: EchoesTokens.pageGap),
            SizedBox(
              key: ValueKey(card.key),
              width: width,
              height: form == EchoCardForm.compact ? HomeGridTokens.unit : null,
              child: HomeEditCard(
                index: i,
                kickKey: card.key,
                child: EchoBigCard(card: card, form: form, quoteLines: lines, activeProfileId: widget.activeProfileId),
              ),
            ),
          ],
        ],
      ),
    );
    // Edit mode: the bleeding shelf is cut back to its plate.
    return HomeEditShelfClip(escapeStart: frame.start, escapeEnd: frame.end, child: shelf);
  }
}

/// One written echo, as an Activities card: the cover-tinted wash, the cover on its shape, the eyebrow and
/// title, the words as a pull quote, the footer and 「打开专辑」 (the card's own tap, as a button). A card about
/// another account's album has no button: its tap opens All Memories.
class EchoBigCard extends ConsumerWidget {
  const EchoBigCard({
    super.key,
    required this.card,
    required this.form,
    required this.quoteLines,
    required this.activeProfileId,
  });

  final EchoCard card;
  final EchoCardForm form;
  final int quoteLines;
  final String? activeProfileId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final dark = theme.brightness == Brightness.dark;
    final tileSide = switch (form) {
      EchoCardForm.stacked => EchoesTokens.stackedTile,
      EchoCardForm.sideBySide => EchoesTokens.sideTile,
      EchoCardForm.compact => HomeGridTokens.unit - EchoesTokens.compactPadding * 2,
    };
    final cover = echoCover(card, activeProfileId);
    final image = resolveHomeCover(
      ref,
      context,
      cover,
      requestSize: HomeCoverRequest.standard,
      side: tileSide * HomeBackdropMetrics.artworkFraction,
    );
    final openable = card.openable(activeProfileId) != null;
    final shape = RoundedSuperellipseBorder(borderRadius: BorderRadius.circular(ShapeTokens.card));
    return Semantics(
      label: '${card.label}, ${card.title}',
      button: true,
      child: ElasticPress(
        onTap: () => openEcho(context, card, activeProfileId),
        child: BackdropColorBuilder(
          cacheKey: image?.url,
          image: image?.image,
          fallback: colors.secondaryContainer,
          builder: (context, base, child) => SeamSurface(
            color: Color.lerp(colors.surfaceContainerLow, base, HomeTokens.cardWashFraction)!,
            shape: shape,
            clipBehavior: Clip.antiAlias,
            child: child!,
          ),
          child: BackdropColorBuilder(
            cacheKey: image?.url,
            image: image?.image,
            fallback: dark ? colors.tertiary : colors.secondary,
            accent: dark,
            builder: (context, ink, _) {
              final tile = SizedBox.square(
                dimension: tileSide,
                child: Stack(
                  clipBehavior: Clip.none,
                  children: [
                    BackdropCover(
                      cover: cover,
                      kind: card.song ? HomeCardKind.song : HomeCardKind.album,
                      size: tileSide,
                    ),
                    if (card.score != null)
                      PositionedDirectional(
                        top: 0,
                        end: 0,
                        child: EchoScoreBadge(score: card.score!, ink: ink),
                      ),
                  ],
                ),
              );
              final heading = _EchoHeading(card: card, ink: ink, big: form != EchoCardForm.compact);
              final quote = _EchoQuote(
                words: card.words,
                lines: form == EchoCardForm.compact ? EchoesTokens.compactQuoteLines : quoteLines,
                style: _quoteStyle(context, form),
                exact: form != EchoCardForm.compact,
              );
              final footer = _EchoFooter(
                card: card,
                ink: ink,
                openable: openable,
                compact: form == EchoCardForm.compact,
              );
              return switch (form) {
                EchoCardForm.stacked => Padding(
                  padding: const EdgeInsets.all(EchoesTokens.stackedPadding),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Row(
                        children: [
                          tile,
                          const SizedBox(width: EchoesTokens.gap),
                          Expanded(child: heading),
                        ],
                      ),
                      if (quoteLines > 0) ...[const SizedBox(height: 16), quote],
                      const SizedBox(height: 16),
                      footer,
                    ],
                  ),
                ),
                EchoCardForm.sideBySide => Padding(
                  padding: const EdgeInsets.all(EchoesTokens.sidePadding),
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      tile,
                      const SizedBox(width: EchoesTokens.gap),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            heading,
                            if (quoteLines > 0) ...[const SizedBox(height: 12), quote],
                            const SizedBox(height: 16),
                            footer,
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
                EchoCardForm.compact => Padding(
                  padding: const EdgeInsets.all(EchoesTokens.compactPadding),
                  child: Row(
                    children: [
                      tile,
                      const SizedBox(width: EchoesTokens.gap),
                      Expanded(
                        child: ClipRect(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            mainAxisAlignment: MainAxisAlignment.spaceBetween,
                            children: [
                              heading,
                              if (card.words != null) Flexible(child: quote),
                              footer,
                            ],
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
              };
            },
          ),
        ),
      ),
    );
  }
}

/// The eyebrow over the title and the byline under it ([big]); compact, the byline follows the title, muted.
class _EchoHeading extends StatelessWidget {
  const _EchoHeading({required this.card, required this.ink, required this.big});

  final EchoCard card;
  final Color ink;
  final bool big;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final colors = Theme.of(context).colorScheme;
    final eyebrow = SeamText(
      card.eyebrow,
      style: text.labelLarge!.copyWith(fontWeight: FontWeight.w500, color: ink),
    );
    if (!big) {
      final title = text.titleMedium!.copyWith(fontWeight: FontWeight.w600, color: colors.onSurface);
      return Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          eyebrow,
          Text.rich(
            TextSpan(
              text: card.title,
              children: [
                if (card.byline.trim().isNotEmpty)
                  TextSpan(
                    text: '  ${card.byline}',
                    style: TextStyle(color: colors.onSurfaceVariant, fontWeight: FontWeight.w400, fontSize: 13),
                  ),
              ],
            ),
            style: title,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
        ],
      );
    }
    final title = text.headlineSmall!.copyWith(fontWeight: FontWeight.w600, color: colors.onSurface);
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        eyebrow,
        Padding(
          padding: const EdgeInsets.only(top: 2),
          // The card's subject scrolls rather than ending in "…" (YOI-71).
          child: SeamFade(
            fontSize: title.fontSize!,
            child: MarqueeText(card.title, style: title),
          ),
        ),
        // Always a line, so every page is as tall as the next.
        SeamText(card.byline, style: text.bodyLarge!.copyWith(color: colors.onSurfaceVariant)),
      ],
    );
  }
}

/// The words as a pull quote, full width; [exact]: every page takes [lines] lines, so the shelf never jumps.
class _EchoQuote extends StatelessWidget {
  const _EchoQuote({required this.words, required this.lines, required this.style, required this.exact});

  final String? words;
  final int lines;
  final TextStyle style;
  final bool exact;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final shown = math.max(lines, 1);
    final quote = SeamFade(
      fontSize: style.fontSize!,
      child: Text(
        words == null ? '' : _quoted(context, words!),
        style: style.copyWith(color: colors.onSurface),
        strutStyle: StrutStyle.fromTextStyle(style, forceStrutHeight: true),
        maxLines: shown,
        overflow: TextOverflow.ellipsis,
      ),
    );
    if (!exact) return quote;
    // Exactly [lines] lines tall (the strut fixes each line's height).
    final line = MediaQuery.textScalerOf(context).scale(style.fontSize!) * (style.height ?? 1);
    return SizedBox(
      height: line * shown,
      child: Align(alignment: AlignmentDirectional.topStart, child: quote),
    );
  }
}

/// "Note · 2025" and 「打开专辑」, the card's own tap as a button.
class _EchoFooter extends StatelessWidget {
  const _EchoFooter({required this.card, required this.ink, required this.openable, required this.compact});

  final EchoCard card;
  final Color ink;
  final bool openable;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final colors = Theme.of(context).colorScheme;
    return SizedBox(
      height: compact ? EchoesTokens.compactFooterHeight : EchoesTokens.footerHeight,
      child: Row(
        children: [
          Expanded(
            child: SeamText(card.footer, style: text.labelLarge!.copyWith(color: colors.onSurfaceVariant)),
          ),
          if (openable) _EchoOpenButton(tone: ink, compact: compact),
        ],
      ),
    );
  }
}

/// A tonal pill in the cover's own tone, an arrow after its label. The card's tap is the button's.
class _EchoOpenButton extends StatelessWidget {
  const _EchoOpenButton({required this.tone, required this.compact});

  final Color tone;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    final label = HomeStrings.of(context).echoesOpenAlbum;
    final ink = tone.computeLuminance() > 0.45 ? Colors.black.withValues(alpha: 0.86) : Colors.white;
    final text = Theme.of(context).textTheme;
    return ExcludeSemantics(
      child: SeamSurface(
        color: tone,
        shape: const StadiumBorder(),
        child: Padding(
          padding: EdgeInsetsDirectional.only(start: compact ? 14 : 18, end: compact ? 10 : 14),
          child: SizedBox(
            height: compact ? 32 : 40,
            child: Row(
              mainAxisSize: MainAxisSize.min,
              spacing: 6,
              children: [
                Text(
                  label,
                  maxLines: 1,
                  style: (compact ? text.labelLarge : text.titleSmall)!.copyWith(
                    fontWeight: FontWeight.w600,
                    color: ink,
                  ),
                ),
                Icon(YoinSymbols.chevronRight, size: compact ? 16 : 18, color: ink),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// A score as a sticker at the cover shape's top end, in the Memories seal's grammar (a solid ink pill).
class EchoScoreBadge extends StatelessWidget {
  const EchoScoreBadge({super.key, required this.score, required this.ink});

  final double score;
  final Color ink;

  @override
  Widget build(BuildContext context) {
    final wash = Theme.of(context).colorScheme.surfaceContainerLow;
    return ExcludeSemantics(
      child: SeamSurface(
        color: ink,
        shape: const StadiumBorder(),
        child: Container(
          height: EchoesTokens.scoreHeight,
          padding: const EdgeInsets.symmetric(horizontal: 7),
          alignment: Alignment.center,
          child: Text(
            echoScoreText(score),
            maxLines: 1,
            style: Theme.of(context).textTheme.labelMedium!.copyWith(
              fontWeight: FontWeight.w700,
              color: wash,
              fontFeatures: const [FontFeature.tabularFigures()],
            ),
          ),
        ),
      ),
    );
  }
}

/// The row: one line of tiles that scrolls sideways (bleeding to the feed's edges like every Home shelf).
class EchoesRow extends StatelessWidget {
  const EchoesRow({
    super.key,
    required this.cards,
    required this.activeProfileId,
    required this.frame,
    required this.scrollEnabled,
    this.tileSize,
    this.firstIndex = 0,
  });

  final List<EchoCard> cards;
  final String? activeProfileId;
  final HomeFeedFrame frame;
  final bool scrollEnabled;

  /// The tile's edge; null = three to the column ([echoesTileSize]).
  final double? tileSize;

  /// The first tile's place among the section's cards (edit mode's wiggle).
  final int firstIndex;

  @override
  Widget build(BuildContext context) {
    final size = tileSize ?? echoesTileSize(frame.content);
    final scale = MediaQuery.textScalerOf(context).scale(1).clamp(1.0, double.infinity);
    return HomeEditShelfClip(
      escapeStart: frame.start,
      escapeEnd: frame.end,
      child: HomeShelf(
        height: size + EchoesTokens.tileCaptionGap + 40 * scale,
        padding: EdgeInsetsDirectional.only(start: frame.start, end: frame.end),
        gap: EchoesTokens.tileGap,
        scrollable: scrollEnabled,
        itemCount: cards.length,
        itemBuilder: (context, i) => HomeEditCard(
          index: firstIndex + i,
          kickKey: cards[i].key,
          child: EchoTile(key: ValueKey(cards[i].key), card: cards[i], activeProfileId: activeProfileId, size: size),
        ),
      ),
    );
  }
}

/// One tile: the cover on its shape (a circle for a song), its label on the shape's band above the cover
/// ("Turns 2", "2 years ago"), a score at the band's end, the title and one line under it.
class EchoTile extends StatelessWidget {
  const EchoTile({super.key, required this.card, required this.activeProfileId, required this.size});

  final EchoCard card;
  final String? activeProfileId;
  final double size;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Semantics(
      label: '${card.label}, ${card.title}',
      button: true,
      excludeSemantics: true,
      child: SizedBox(
        width: size,
        child: ElasticPress(
          onTap: () => openEcho(context, card, activeProfileId),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              SizedBox.square(
                dimension: size,
                child: Stack(
                  clipBehavior: Clip.none,
                  children: [
                    BackdropCover(
                      cover: echoCover(card, activeProfileId),
                      kind: card.song ? HomeCardKind.song : HomeCardKind.album,
                      size: size,
                      kindTag: card.band,
                    ),
                    if (card.score != null)
                      PositionedDirectional(
                        top: 0,
                        end: 0,
                        child: EchoScoreBadge(score: card.score!, ink: theme.colorScheme.tertiary),
                      ),
                  ],
                ),
              ),
              const SizedBox(height: EchoesTokens.tileCaptionGap),
              ShelfCardTitle(card.title),
              SeamText(
                card.subtitle,
                style: theme.textTheme.labelSmall!.copyWith(color: theme.colorScheme.onSurfaceVariant),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
