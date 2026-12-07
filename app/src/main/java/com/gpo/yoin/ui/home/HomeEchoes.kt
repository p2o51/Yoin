package com.gpo.yoin.ui.home

import com.gpo.yoin.ui.detail.DetailPageKind
import com.gpo.yoin.ui.navigation.zoom.DetailZoomKey
import com.gpo.yoin.ui.navigation.zoom.DetailZoomSurface
import com.gpo.yoin.ui.navigation.zoom.LocalDetailZoom
import com.gpo.yoin.ui.navigation.zoom.tapThen
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.shared.echoes.EchoesHomeMode
import com.gpo.yoin.shared.release.CoverBandItem
import com.gpo.yoin.shared.release.YoinReleaseMarks
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.ScoreEmblem
import com.gpo.yoin.ui.component.bandLabelInk
import com.gpo.yoin.ui.component.releaseLabelStyle
import com.gpo.yoin.ui.component.releaseLabelText
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.ScoreEmblemSurface
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.ignoreParentHorizontalPadding
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.component.rememberScoreEmblemColors
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.toScoreEmblemScore
import com.gpo.yoin.ui.echoes.EchoCard
import com.gpo.yoin.ui.echoes.HomeEchoes
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.shared.home.homeGridCoverDp
import com.gpo.yoin.ui.home.edit.LocalHomeEditCardScope
import com.gpo.yoin.ui.home.edit.homeEditCard
import com.gpo.yoin.ui.home.edit.homeEditInteractive
import com.gpo.yoin.ui.home.edit.homeEditShelfClip
import com.gpo.yoin.ui.memories.MemoryScoreKind
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/*
 * Home's 回响 / Echoes (owner 2026-11-29; redesigned 2026-11-30 as direction A; docs/design.md › 回响). It holds
 * Rediscover's slot (id "rediscover": every saved layout keeps its place and switch) and takes one of four
 * layouts a day (:shared YoinEchoes.home):
 *  - Cards: each note or review written on this day in past years is a big card, the Activities card's language
 *    (the cover-tinted container, the cover standing on its shape — a Bun for an album, a Circle for a song), its
 *    eyebrow ("A year ago today · you wrote"), the title, the words as a pull quote, a footer ("Note · 2025") and
 *    「打开专辑」. Several make a pager with page dots (no swiping while Home is edited). The rest of the day is a
 *    row under them.
 *  - Row: nothing written on this day: the row alone (anniversaries, listened days, scores).
 *  - Fallback: nothing on this day at all: Rediscover's picks (rated or written about, unplayed for 90 days) in
 *    the row, under 回响's title.
 *  - Hidden: not even those.
 * Every tile stands on its cover-tinted shape with its label on the shape's band above the cover ("Turns 2",
 * "2 years ago") in the release kind's plain style; a score is a ScoreEmblem on the band's end, never on the art.
 *
 * Widths (docs/design.md › 首页区段的宽度): full width on a phone and a tablet in portrait; one column (half) in
 * the two-column Home. The big card stacks (cover and title over the words) under [EchoesSideBySideMin] and puts
 * the cover on the left of everything else from it. In two columns the section is 1 or 2 grid units: one unit is
 * the big card alone (its compact form, a unit tall); two is the card over one unit of the row. Without a card,
 * the row is a unit's row of tiles, two at 2 units.
 */

/** The column width from which the big card puts its cover on the left and every line on the right. */
internal val EchoesSideBySideMin = 480.dp

/** The layout Home's 回响 takes: :shared's rule, with [fallbackCount] Rediscover picks to fall back on. */
internal fun homeEchoesMode(echoes: HomeEchoes?, fallbackCount: Int): EchoesHomeMode =
    echoes?.copy?.mode(fallbackCount) ?: if (fallbackCount > 0) EchoesHomeMode.Fallback else EchoesHomeMode.Hidden

/** Whether the section has anything to show today (Hidden leaves it out of the feed). */
internal fun homeEchoesHasContent(echoes: HomeEchoes?, fallbackCount: Int): Boolean =
    homeEchoesMode(echoes, fallbackCount) != EchoesHomeMode.Hidden

/** One tile of the row: an echo, or one of Rediscover's picks on an empty day. */
@Immutable
internal data class EchoTileModel(
    val key: String,
    val title: String,
    val subtitle: String,
    val band: String,
    val coverUrl: String?,
    val song: Boolean,
    val score: Float?,
    val scoreKind: ScoreEmblemKind,
    // The album the tile opens (its page zooms out of the tile: ui/navigation/zoom); null = none.
    val zoomAlbumId: String? = null,
)

@Composable
internal fun EchoesSection(
    echoes: HomeEchoes?,
    fallback: List<HomeRediscoverItem>,
    nowMillis: Long,
    extractBackdropColors: Boolean,
    // An echo tapped (a big card, its 「打开专辑」 or a tile).
    onCardClick: (EchoCard) -> Unit,
    // One of Rediscover's picks tapped (the fallback row).
    onFallbackClick: (HomeRediscoverItem) -> Unit,
    frame: HomeFeedFrame,
    modifier: Modifier = Modifier,
    scrollEnabled: Boolean = true,
) {
    val mode = homeEchoesMode(echoes, fallback.size)
    val resources = LocalContext.current.resources
    val title = stringResource(R.string.echoes_name)
    val date = echoes?.copy?.today?.let { today ->
        val pattern = stringResource(R.string.echoes_title_date_pattern)
        val locale = LocalConfiguration.current.locales[0]
        remember(today, pattern, locale) {
            LocalDate.of(today.year, today.month, today.day).format(DateTimeFormatter.ofPattern(pattern, locale))
        }
    }
    when (mode) {
        EchoesHomeMode.Hidden -> Unit
        EchoesHomeMode.Cards -> EchoesCardsLayout(
            echoes = requireNotNull(echoes),
            title = title,
            date = date,
            extractBackdropColors = extractBackdropColors,
            onCardClick = onCardClick,
            frame = frame,
            scrollEnabled = scrollEnabled,
            modifier = modifier,
        )
        EchoesHomeMode.Row -> {
            val day = requireNotNull(echoes)
            val tiles = remember(day) {
                day.copy.row.map {
                    it.tile(day.coverUrls[it.key]).copy(zoomAlbumId = it.openable(day.activeProfileId)?.toString())
                }
            }
            val byKey = remember(day) { day.copy.row.associateBy { it.key } }
            Column(modifier = modifier) {
                EchoesTitleRow(title = title, date = date)
                EchoesRow(
                    tiles = tiles,
                    rows = homeShelfRows(),
                    firstIndex = 0,
                    extractBackdropColors = extractBackdropColors,
                    onClick = { tile -> byKey[tile.key]?.let(onCardClick) },
                    frame = frame,
                    scrollEnabled = scrollEnabled,
                )
            }
        }
        EchoesHomeMode.Fallback -> {
            val tiles = remember(fallback, nowMillis, resources) {
                fallback.map { item ->
                    item.echoTile(nowMillis, resources).copy(zoomAlbumId = item.albumId.toString().takeIf { item.song == null })
                }
            }
            val byKey = remember(fallback) { fallback.associateBy { it.shelfKey } }
            Column(modifier = modifier) {
                EchoesTitleRow(title = title, date = null)
                EchoesRow(
                    tiles = tiles,
                    rows = homeShelfRows(),
                    firstIndex = 0,
                    extractBackdropColors = extractBackdropColors,
                    onClick = { tile -> byKey[tile.key]?.let(onFallbackClick) },
                    frame = frame,
                    scrollEnabled = scrollEnabled,
                )
            }
        }
    }
}

/** The big cards (a pager when several) and, room allowing, the row of the rest under them. */
@Composable
private fun EchoesCardsLayout(
    echoes: HomeEchoes,
    title: String,
    date: String?,
    extractBackdropColors: Boolean,
    onCardClick: (EchoCard) -> Unit,
    frame: HomeFeedFrame,
    scrollEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val cards = echoes.copy.cards
    val row = echoes.copy.row
    val grid = LocalHomeGridHeight.current
    val pager = rememberPagerState(pageCount = { cards.size })
    // Two columns: a unit for the card; the row needs the second.
    val showRow = row.isNotEmpty() && (grid == null || grid.units >= 2)
    val dots = cards.size > 1
    Column(modifier = modifier) {
        EchoesTitleRow(
            title = title,
            date = date,
            // On the grid the dots ride the title row (no room under the card); never while editing (the badges').
            trailing = if (dots && grid != null && scrollEnabled) {
                { EchoesPageDots(pager, cards.size) }
            } else {
                null
            },
        )
        EchoesPager(
            echoes = echoes,
            state = pager,
            compact = grid != null,
            extractBackdropColors = extractBackdropColors,
            onCardClick = onCardClick,
            frame = frame,
            scrollEnabled = scrollEnabled,
        )
        if (dots && grid == null) {
            Spacer(Modifier.height(12.dp))
            EchoesPageDots(pager, cards.size, Modifier.align(Alignment.CenterHorizontally))
        }
        if (showRow) {
            if (grid == null) {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.echoes_also_today),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.seamFade(),
                )
                Spacer(Modifier.height(10.dp))
            } else {
                Spacer(Modifier.height(HomeGridTokens.Gap))
            }
            val tiles = remember(echoes) {
                row.map {
                    it.tile(echoes.coverUrls[it.key]).copy(zoomAlbumId = it.openable(echoes.activeProfileId)?.toString())
                }
            }
            val byKey = remember(echoes) { row.associateBy { it.key } }
            EchoesRow(
                tiles = tiles,
                rows = 1,
                firstIndex = 1,
                extractBackdropColors = extractBackdropColors,
                onClick = { tile -> byKey[tile.key]?.let(onCardClick) },
                frame = frame,
                scrollEnabled = scrollEnabled,
            )
        }
    }
}

@Composable
private fun EchoesPageDots(state: PagerState, count: Int, modifier: Modifier = Modifier) {
    val current by remember(state) { derivedStateOf { state.currentPage } }
    LyricPageDots(count = count, current = current, modifier = modifier)
}

/** 回响's title with today's date beside it ("10 月 25 日"); on the grid, the shared 40dp title row. */
@Composable
private fun EchoesTitleRow(title: String, date: String?, trailing: (@Composable () -> Unit)? = null) {
    val grid = LocalHomeGridHeight.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (grid != null) Modifier.height(HomeGridTokens.TitleRow) else Modifier.padding(bottom = 12.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeSectionTitle(text = title)
        if (date != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = date,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.seamFade(),
            )
        }
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

// ── The big cards ───────────────────────────────────────────────────────────

private enum class EchoCardForm {
    /** A narrow column: the cover and the title side by side, the words under them across the card. */
    Stacked,

    /** A column from [EchoesSideBySideMin]: the cover on the left, every line on the right. */
    SideBySide,

    /** The two-column grid: side by side in exactly one unit, two lines of words. */
    Compact,
}

private object EchoCardTokens {
    val StackedPadding = 20.dp
    val StackedTile = 132.dp
    val SidePadding = 24.dp
    val SideTile = 172.dp
    val CompactPadding = 14.dp
    val Gap = 16.dp
    const val QuoteMaxLines = 4
    const val CompactQuoteLines = 2
}

@Composable
private fun quoteStyle(form: EchoCardForm): TextStyle = when (form) {
    EchoCardForm.Compact -> MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 19.sp)
    else -> MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 28.sp)
}

private fun quoteText(words: String): String = "“$words”"

@Composable
private fun EchoesPager(
    echoes: HomeEchoes,
    state: PagerState,
    compact: Boolean,
    extractBackdropColors: Boolean,
    onCardClick: (EchoCard) -> Unit,
    frame: HomeFeedFrame,
    scrollEnabled: Boolean,
) {
    val cards = echoes.copy.cards
    val half = LocalHomeColumn.current.half
    val editCardScope = LocalHomeEditCardScope.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        val form = when {
            compact -> EchoCardForm.Compact
            width >= EchoesSideBySideMin -> EchoCardForm.SideBySide
            else -> EchoCardForm.Stacked
        }
        // Every page as tall as the tallest: the words take the same lines on each (up to four).
        val measurer = rememberTextMeasurer()
        val style = quoteStyle(form)
        val density = LocalDensity.current
        val quoteWidth = when (form) {
            EchoCardForm.Stacked -> width - EchoCardTokens.StackedPadding * 2
            EchoCardForm.SideBySide -> width - EchoCardTokens.SidePadding * 2 - EchoCardTokens.SideTile - EchoCardTokens.Gap
            EchoCardForm.Compact -> width
        }
        val hasAnyWords = remember(cards) { cards.any { !it.words.isNullOrBlank() } }
        val lines = remember(cards, quoteWidth, style, density, hasAnyWords) {
            when {
                !hasAnyWords -> 0
                form == EchoCardForm.Compact -> EchoCardTokens.CompactQuoteLines
                else -> {
                    val px = with(density) { quoteWidth.roundToPx() }.coerceAtLeast(1)
                    cards.maxOf { card ->
                        val words = card.words ?: return@maxOf 1
                        measurer.measure(
                            text = quoteText(words),
                            style = style,
                            maxLines = EchoCardTokens.QuoteMaxLines,
                            constraints = Constraints(maxWidth = px),
                        ).lineCount
                    }.coerceIn(1, EchoCardTokens.QuoteMaxLines)
                }
            }
        }
        // A full-width row's pager bleeds to the screen's edges like the other shelves; a half column's stays in it.
        val bleed = !half && !compact
        // Mid-swipe the cards meet the tide on both clipped edges, as the half-column shelves' cards do (YOI-53).
        val tide = remember(state) { PagerTideSource(state) }
        ShelfTideEdges(tide) { tideEdges ->
            HorizontalPager(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (bleed) {
                            Modifier
                                .ignoreParentHorizontalPadding(start = { frame.start }, end = { frame.end })
                                .homeEditShelfClip(editCardScope, escapeStart = { frame.start }, escapeEnd = { frame.end })
                        } else {
                            Modifier.clipToBounds()
                        },
                    )
                    .then(tideEdges)
                    .homeEditCard(0),
                contentPadding = if (bleed) remember(frame) { FeedFrameSidePadding(frame) } else PaddingValues(),
                pageSpacing = 12.dp,
                beyondViewportPageCount = cards.size,
                verticalAlignment = Alignment.Top,
                userScrollEnabled = scrollEnabled && cards.size > 1,
                key = { index -> cards.getOrNull(index)?.key ?: index },
            ) { index ->
                val card = cards.getOrNull(index) ?: return@HorizontalPager
                EchoBigCard(
                    card = card,
                    coverUrl = echoes.coverUrls[card.key],
                    form = form,
                    quoteLines = lines,
                    openable = card.openable(echoes.activeProfileId) != null,
                    zoomAlbumId = card.openable(echoes.activeProfileId)?.toString(),
                    extractBackdropColors = extractBackdropColors,
                    onClick = { onCardClick(card) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (form == EchoCardForm.Compact) Modifier.height(HomeGridTokens.Unit) else Modifier),
                )
            }
        }
    }
}

/**
 * One written echo, as an Activities card: the cover-tinted container, the cover standing on its shape, the
 * eyebrow and title, the words as a pull quote, the footer and 「打开专辑」 (the card's own tap, as a button). A
 * card about another account's album has no button: its tap opens All Memories.
 */
@Composable
private fun EchoBigCard(
    card: EchoCard,
    coverUrl: String?,
    form: EchoCardForm,
    quoteLines: Int,
    openable: Boolean,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // The album the card opens: its page zooms out of the cover (ui/navigation/zoom).
    zoomAlbumId: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = rememberActivityCardColors(coverUrl, extractBackdropColors)
    val zoom = LocalDetailZoom.current
    val zoomKey = zoomAlbumId?.let { DetailZoomKey(DetailZoomSurface.HomeEchoes, DetailPageKind.Album, it) }
    val open = { zoom.tapThen(zoomKey, coverUrl, card.title, card.byline, onClick) }
    val kind = if (card.song) WidgetShapeKind.Song else WidgetShapeKind.Album
    val tile: @Composable (Dp) -> Unit = { size ->
        Box(Modifier.size(size)) {
            WidgetBackdropArtwork(
                model = coverUrl,
                kind = kind,
                contentDescription = card.title,
                extractBackdropColors = extractBackdropColors,
                interactionSource = interaction,
                modifier = Modifier.fillMaxSize(),
                zoomKey = zoomKey,
            )
            // A review's or note's score: the emblem on the shape's band, at its end (as on the row's tiles).
            card.score?.let { score ->
                EchoScoreEmblem(
                    score = score,
                    kind = ScoreEmblemKind.Album,
                    coverUrl = coverUrl,
                    size = (size * (1f - EchoCoverFraction) + 6.dp).coerceIn(36.dp, 46.dp),
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 8.dp),
                )
            }
        }
    }
    Surface(
        modifier = modifier
            .elasticPress(interaction)
            .seamDissolve(),
        shape = YoinContainerShapes.Card,
        color = colors.container,
        contentColor = colors.content,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        val clickable = Modifier.noRippleClickable(
            interactionSource = interaction,
            enabled = homeEditInteractive(),
            onClick = open,
        )
        val words = card.words?.takeIf { it.isNotBlank() }
        val showQuote = quoteLines > 0 && words != null
        when (form) {
            EchoCardForm.Stacked -> Column(
                modifier = clickable.padding(EchoCardTokens.StackedPadding),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    tile(EchoCardTokens.StackedTile)
                    Spacer(Modifier.width(EchoCardTokens.Gap))
                    EchoCardHeading(card, colors, big = true, modifier = Modifier.weight(1f))
                }
                if (showQuote) {
                    Spacer(Modifier.height(16.dp))
                    EchoQuote(words, quoteStyle(form), quoteLines, colors.content)
                }
                Spacer(Modifier.height(16.dp))
                EchoCardFooter(card, colors, openable, compact = false, onClick = open)
            }
            EchoCardForm.SideBySide -> Row(
                modifier = clickable.padding(EchoCardTokens.SidePadding),
                verticalAlignment = Alignment.Top,
            ) {
                tile(EchoCardTokens.SideTile)
                Spacer(Modifier.width(EchoCardTokens.Gap))
                Column(Modifier.weight(1f)) {
                    EchoCardHeading(card, colors, big = true)
                    if (showQuote) {
                        Spacer(Modifier.height(12.dp))
                        EchoQuote(words, quoteStyle(form), quoteLines, colors.content)
                    }
                    Spacer(Modifier.height(16.dp))
                    EchoCardFooter(card, colors, openable, compact = false, onClick = open)
                }
            }
            EchoCardForm.Compact -> Row(
                modifier = clickable.fillMaxSize().padding(EchoCardTokens.CompactPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tile(HomeGridTokens.Unit - EchoCardTokens.CompactPadding * 2)
                Spacer(Modifier.width(EchoCardTokens.Gap))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    EchoCardHeading(card, colors, big = false)
                    if (showQuote) {
                        EchoQuote(words, quoteStyle(form), EchoCardTokens.CompactQuoteLines, colors.content, exact = false)
                    }
                    EchoCardFooter(card, colors, openable, compact = true, onClick = open)
                }
            }
        }
    }
}

/** The eyebrow over the title and the byline under it ([big]); compact, the byline follows the title, muted. */
@Composable
private fun EchoCardHeading(
    card: EchoCard,
    colors: ActivityCardColors,
    big: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.seamFade()) {
        Text(
            text = card.eyebrow,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = colors.ink.readableOn(colors.container, colors.content),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (big) {
            Text(
                text = card.title,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (card.byline.isNotBlank()) {
                Text(
                    text = card.byline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Text(
                text = buildAnnotatedString {
                    append(card.title)
                    if (card.byline.isNotBlank()) {
                        withStyle(SpanStyle(color = colors.contentMuted, fontWeight = FontWeight.Normal, fontSize = 13.sp)) {
                            append("  ")
                            append(card.byline)
                        }
                    }
                },
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The words as a pull quote, full width; [exact]: every page takes [lines] lines, so the pager never jumps. */
@Composable
private fun EchoQuote(words: String, style: TextStyle, lines: Int, color: Color, exact: Boolean = true) {
    Text(
        text = quoteText(words),
        style = style,
        color = color,
        minLines = if (exact) lines else 1,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().seamFade(),
    )
}

/** "Note · 2025" and 「打开专辑」, the card's own tap as a button (the album's scrapbook; a song's note in view). */
@Composable
private fun EchoCardFooter(
    card: EchoCard,
    colors: ActivityCardColors,
    openable: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = card.footer,
            style = MaterialTheme.typography.labelLarge,
            color = colors.contentMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).seamFade(),
        )
        if (openable) EchoOpenButton(colors.ink, compact, onClick)
    }
}

/** A tonal pill in the cover's own tone (the JBI score rule's ink), an arrow after its label. */
@Composable
private fun EchoOpenButton(tone: Color, compact: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val ink = if (tone.luminance() > 0.45f) Color.Black.copy(alpha = 0.86f) else Color.White
    val label = stringResource(R.string.echoes_open_album)
    Surface(
        shape = YoinShapeTokens.Full,
        color = tone,
        contentColor = ink,
        modifier = Modifier
            .elasticPress(interaction)
            .noRippleClickable(interactionSource = interaction, enabled = homeEditInteractive(), onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = if (compact) 32.dp else 40.dp)
                .padding(start = if (compact) 14.dp else 18.dp, end = if (compact) 10.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                style = (if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall)
                    .copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
            Icon(
                imageVector = YoinSymbols.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(if (compact) 16.dp else 18.dp),
            )
        }
    }
}

/** [this] (the cover's tone) for words on [container]; [fallback] where the two are too close to read. */
private fun Color.readableOn(container: Color, fallback: Color): Color {
    val a = luminance() + 0.05f
    val b = container.luminance() + 0.05f
    val contrast = if (a > b) a / b else b / a
    return if (contrast >= 3f) this else fallback
}

/** A score as the album page's emblem, coloured from the cover (an album's rating: the filled label). */
@Composable
private fun EchoScoreEmblem(score: Float, kind: ScoreEmblemKind, coverUrl: String?, size: Dp, modifier: Modifier = Modifier) {
    ScoreEmblem(
        score = score.toScoreEmblemScore(),
        kind = kind,
        trackRated = emptyList(),
        colors = rememberScoreEmblemColors(coverUrl),
        size = size,
        modifier = modifier,
        surface = ScoreEmblemSurface.Page,
    )
}

// ── The row ────────────────────────────────────────────────────────────────

/** The row's tile edge off the grid: three to a phone's width, never past the grid's own cover. */
private fun echoesTileSize(width: Dp): Dp = ((width - 24.dp) / 3).coerceIn(96.dp, 128.dp)

/**
 * The row: Jump Back In's tiles in one line that scrolls sideways (full width: bleeding to the screen's edges
 * like every Home shelf; a half column: inside it). On the grid each tile is a unit tall, [rows] to a column.
 */
@Composable
private fun EchoesRow(
    tiles: List<EchoTileModel>,
    rows: Int,
    firstIndex: Int,
    extractBackdropColors: Boolean,
    onClick: (EchoTileModel) -> Unit,
    frame: HomeFeedFrame,
    scrollEnabled: Boolean,
) {
    val grid = LocalHomeGridHeight.current
    val half = LocalHomeColumn.current.half
    val editCardScope = LocalHomeEditCardScope.current
    val click by rememberUpdatedState(onClick)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val size = if (grid != null) homeGridCoverDp().dp else echoesTileSize(maxWidth)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (half) {
                        Modifier.clipToBounds()
                    } else {
                        Modifier
                            .ignoreParentHorizontalPadding(start = { frame.start }, end = { frame.end })
                            .homeEditShelfClip(editCardScope, escapeStart = { frame.start }, escapeEnd = { frame.end })
                    },
                ),
            contentPadding = if (half) PaddingValues() else remember(frame) { FeedFrameSidePadding(frame) },
            horizontalArrangement = Arrangement.spacedBy(if (grid != null) HomeGridTokens.ColumnGap else 12.dp),
            userScrollEnabled = scrollEnabled,
        ) {
            homeShelfCards(
                items = tiles,
                rows = rows,
                cellHeight = if (grid != null) HomeGridTokens.Unit else null,
                key = { it.key },
            ) { index, tile ->
                EchoTile(
                    tile = tile,
                    size = size,
                    extractBackdropColors = extractBackdropColors,
                    onClick = { click(tile) },
                    modifier = Modifier.homeEditCard(firstIndex + index),
                )
            }
        }
    }
}

@Composable
private fun EchoTile(
    tile: EchoTileModel,
    size: Dp,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    // The album the tile opens zooms out of its cover (ui/navigation/zoom).
    val zoom = LocalDetailZoom.current
    val zoomKey = tile.zoomAlbumId?.let { DetailZoomKey(DetailZoomSurface.HomeEchoes, DetailPageKind.Album, it) }
    // The same read the backdrop makes (cached): the shape's colour, which the band label is faded off.
    val backdrop = rememberExpressiveBackdropColors(
        model = tile.coverUrl,
        fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
        enabled = extractBackdropColors,
    )
    // As large as reads (the emblem's label needs ~38dp): from the band's top, at most a sliver over the cover's
    // corner, its end a little into the gap after the tile.
    val emblem = (size * (1f - EchoCoverFraction) + 4.dp).coerceIn(30.dp, 38.dp)
    Column(
        modifier = modifier
            .width(size)
            .noRippleClickable(
                interactionSource = interaction,
                enabled = homeEditInteractive(),
                onClick = { zoom.tapThen(zoomKey, tile.coverUrl, tile.title, tile.subtitle, onClick) },
            )
            .elasticPress(interaction),
    ) {
        Box(modifier = Modifier.size(size)) {
            WidgetBackdropArtwork(
                model = tile.coverUrl,
                kind = if (tile.song) WidgetShapeKind.Song else WidgetShapeKind.Album,
                contentDescription = tile.title,
                extractBackdropColors = extractBackdropColors,
                interactionSource = interaction,
                modifier = Modifier.fillMaxSize(),
                zoomKey = zoomKey,
            )
            EchoBandLabel(
                text = tile.band,
                shape = backdrop.baseColor,
                stickerRoom = if (tile.score != null) emblem else 0.dp,
                modifier = Modifier.fillMaxSize(),
            )
            tile.score?.let { score ->
                // On the shape's band, at its end: never over the cover art.
                EchoScoreEmblem(
                    score = score,
                    kind = tile.scoreKind,
                    coverUrl = tile.coverUrl,
                    size = emblem,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        val marqueeRunning = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced
        MarqueeText(
            text = tile.title,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            running = marqueeRunning,
            modifier = Modifier.seamFade(),
        )
        Text(
            text = tile.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.seamFade(),
        )
    }
}

/** The fraction of the tile the cover takes (WidgetBackdropArtwork's). */
private const val EchoCoverFraction = 0.72f

/**
 * [text] on the backdrop's band above the cover, placed by the release marks' own rule (:shared
 * YoinReleaseMarks.coverBand: start at the cover's start edge, slide toward the shape's top-start lobe only as
 * far as it needs, left out rather than cut; [stickerRoom] kept free at the end for a score) and set exactly as
 * the release kind's plain label (CoverBandBadges): its type and runs (CJK a size down, one baseline), its ink
 * off the shape's [shape] colour.
 */
@Composable
private fun EchoBandLabel(text: String, shape: Color, stickerRoom: Dp, modifier: Modifier = Modifier) {
    val ink = bandLabelInk(shape)
    val style = releaseLabelStyle()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Layout(
        modifier = modifier,
        content = {
            Text(
                text = releaseLabelText(text),
                style = style,
                color = ink,
                maxLines = 1,
                softWrap = false,
            )
        },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val m = measurables.single()
        val band = (h * (1f - EchoCoverFraction)).roundToInt()
        val natural = m.maxIntrinsicWidth(band)
        val rule = YoinReleaseMarks.coverBand(
            width = w,
            height = h,
            coverFraction = EchoCoverFraction,
            stickerRoom = stickerRoom.roundToPx(),
            gap = YoinReleaseMarks.bandGapDp.dp.roundToPx(),
            minTagWidth = YoinReleaseMarks.bandMinTagWidthDp.dp.roundToPx(),
            kind = CoverBandItem(natural, m.maxIntrinsicHeight(natural)),
            version = null,
            explicit = null,
        )
        val placed = rule.placed.firstOrNull()
        val placeable = placed?.let { m.measure(Constraints()) }
        // As the release kinds sit (CoverBandBadges): one baseline, the Latin capitals' middle on the band's.
        val baseline = (rule.band + style.fontSize.toPx() * YoinReleaseMarks.capHeightEm) / 2f
        layout(w, h) {
            if (placed != null && placeable != null) {
                val first = placeable[FirstBaseline]
                val y = if (first == AlignmentLine.Unspecified) {
                    (rule.band - placeable.height) / 2
                } else {
                    (baseline - first).roundToInt()
                }
                placeable.place(if (rtl) w - placed.x - placeable.width else placed.x, y)
            }
        }
    }
}

// ── Tiles from echoes and from Rediscover's picks ─────────────────────────

private fun EchoCard.tile(coverUrl: String?): EchoTileModel = EchoTileModel(
    key = key,
    title = title,
    subtitle = subtitle,
    band = band,
    coverUrl = coverUrl,
    song = song,
    score = score,
    scoreKind = ScoreEmblemKind.Album,
)

/**
 * One of Rediscover's picks as a tile on an empty day: how long it has been away on the band ("7 months away"),
 * or, for an album written about but never played in Yoin, what was kept ("3 notes"); its score as the emblem.
 */
internal fun HomeRediscoverItem.echoTile(nowMillis: Long, resources: android.content.res.Resources?): EchoTileModel =
    EchoTileModel(
        key = shelfKey,
        title = title,
        subtitle = artistName?.takeIf { it.isNotBlank() } ?: albumName,
        band = if (fromNotes) {
            rediscoverReason(this, resources) ?: rediscoverEyebrow(this, nowMillis, resources)
        } else {
            rediscoverEyebrow(this, nowMillis, resources)
        },
        coverUrl = coverArtUrl,
        song = song != null,
        score = score,
        scoreKind = if (scoreKind == MemoryScoreKind.AVERAGE_TRACK_RATING) ScoreEmblemKind.Average else ScoreEmblemKind.Album,
    )
