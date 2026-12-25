package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.shell.desktopClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.MacEchoes
import com.gpo.yoin.desktop.data.RediscoverItem
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.component.rememberBackdropColors
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.echoes_also_today
import com.gpo.yoin.desktop.res.echoes_name
import com.gpo.yoin.desktop.res.echoes_open_album
import com.gpo.yoin.desktop.res.mem_card_excerpt_quote
import com.gpo.yoin.desktop.res.bar_next
import com.gpo.yoin.desktop.res.bar_previous
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.itemMenu
import com.gpo.yoin.desktop.shell.lerpTo
import com.gpo.yoin.desktop.shell.menuLabels
import com.gpo.yoin.shared.echoes.EchoesHomeMode
import com.gpo.yoin.shared.release.CoverBandItem
import com.gpo.yoin.shared.release.LabelRunKind
import com.gpo.yoin.shared.release.YoinReleaseMarks
import com.gpo.yoin.symbols.YoinSymbols
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/*
 * Home's 回响 / Echoes on the Mac (Mac 0.8 WP13; Android ui/home/HomeEchoes.kt, direction A, owner 2026-11-30). It holds
 * Rediscover's slot (section id "rediscover": every saved and synced layout keeps its place and switch) and takes one of
 * :shared's four layouts a day (YoinEchoes.home):
 *  - Cards: each note written on this day in past years is a big card in the Activities card's language (the cover-tinted
 *    container, the cover standing on its shape — a Bun for an album, a Circle for a song), its eyebrow, the title, the
 *    words as a pull quote, a footer ("Note · 2025") and Open album. Several page sideways (dots and ‹ › keys by the
 *    title, or a horizontal scroll). The rest of the day is a row under them ("Also today").
 *  - Row: nothing written on this day: the row alone (anniversaries, listened days, scores).
 *  - Fallback: nothing on this day at all: Rediscover's picks in the row, under 回响's title.
 *  - Hidden: not even those: the section stays out of Home.
 * Every tile stands on its cover-tinted shape with its label on the shape's band above the cover ("Turns 2", "2 years
 * ago"), placed by :shared's release-band rule; a score is the score cookie on the band's end, never on the art.
 */

/** The column width from which the big card puts its cover on the left and every line on the right (Android's). */
private const val SIDE_BY_SIDE_MIN = 480f

/** The fraction of a tile the cover takes (BackdropArtwork's). */
private const val COVER_FRACTION = 0.72f

/** One tile of the row: an echo, or one of Rediscover's picks on an empty day. */
@Immutable
data class EchoTileModel(
    val key: String,
    val title: String,
    val subtitle: String,
    val band: String,
    val coverUrl: String?,
    val song: Boolean,
    val score: Float?,
)

/** Everything Home's 回响 shows today: the day as worded, its date, the covers, and Rediscover's picks to fall back on. */
class HomeEchoes(
    val copy: MacEchoes.Copy?,
    /** Today in the title ("December 5"), with the day's echoes; none over the fallback. */
    val date: String?,
    /** Card key → its cover (only the account in use's: another account's covers need its library). */
    val coverUrls: Map<String, String?>,
    val activeAccountId: String?,
    val fallback: List<RediscoverItem>,
    val fallbackTiles: List<EchoTileModel>,
) {
    /** :shared's rule, with [fallback] to fall back on (Android `homeEchoesMode`). */
    val mode: EchoesHomeMode
        get() = copy?.mode(fallback.size) ?: if (fallback.isNotEmpty()) EchoesHomeMode.Fallback else EchoesHomeMode.Hidden
}

object EchoesTags {
    const val SECTION = "home.echoes"
    const val PREV = "home.echoes.prev"
    const val NEXT = "home.echoes.next"
    fun card(i: Int) = "home.echoes.card.$i"
    fun tile(i: Int) = "home.echoes.tile.$i"
}

private fun MacEchoes.Card.tile(cover: String?) = EchoTileModel(key, title, subtitle, band, cover, song, score)

/**
 * An echo clicked (Android HomeEditorialContent's onCardClick): an album in the account in use opens — a writing on its
 * scrapbook, a song's note with the song in view; another account's writing opens All Memories (Mac 0.8 WP16, as the
 * phone: opening its album from there switches accounts with a confirmation).
 */
fun openEcho(app: YoinApp, card: MacEchoes.Card, activeAccountId: String?) {
    val album = card.openable(activeAccountId)
    if (album == null) {
        if (card.written) app.nav.go(Route.MemoryLedger)
        return
    }
    app.nav.go(
        Route.Album(
            album.albumId, album.source,
            focusTrackId = if (card.written) card.songId else null,
            scrapbook = card.written,
        ),
    )
}

/** One of Rediscover's picks clicked: a song plays (Android SongTarget), an album opens. */
fun openRediscover(app: YoinApp, item: RediscoverItem) {
    val song = item.song
    if (song != null) app.playSnapshot(song) else app.nav.go(Route.Album(item.albumId, item.source))
}

/** The album an echo's or pick's right-click menu and double-click act on (the account in use's only). */
private fun albumItem(app: YoinApp, ref: MacEchoes.AlbumRef?, title: String, subtitle: String?, cover: String?, activeAccountId: String?): LibraryItem? {
    if (ref == null || ref.accountId != activeAccountId || app.library.value?.source != ref.source) return null
    return LibraryItem(ref.albumId, ItemKind.ALBUM, ref.source, title, subtitle, cover)
}

@Composable
fun EchoesSection(app: YoinApp, echoes: HomeEchoes, width: Float, modifier: Modifier = Modifier) {
    val title = stringResource(Res.string.echoes_name)
    when (echoes.mode) {
        EchoesHomeMode.Hidden -> Unit
        EchoesHomeMode.Cards -> EchoesCards(app, echoes, title, width, modifier)
        EchoesHomeMode.Row -> {
            val copy = requireNotNull(echoes.copy)
            val tiles = remember(echoes) { copy.row.map { it.tile(echoes.coverUrls[it.key]) } }
            Column(modifier.testTag(EchoesTags.SECTION)) {
                EchoesTitleRow(title, echoes.date)
                EchoesRow(app, tiles, width, onClick = { i -> openEcho(app, copy.row[i], echoes.activeAccountId) }) { i ->
                    val c = copy.row[i]
                    albumItem(app, c.album, c.title, c.byline, echoes.coverUrls[c.key], echoes.activeAccountId)
                }
            }
        }
        EchoesHomeMode.Fallback -> Column(modifier.testTag(EchoesTags.SECTION)) {
            EchoesTitleRow(title, null)
            EchoesRow(app, echoes.fallbackTiles, width, onClick = { i -> openRediscover(app, echoes.fallback[i]) }) { i ->
                val f = echoes.fallback[i]
                if (f.song != null) null
                else albumItem(
                    app, MacEchoes.AlbumRef(f.accountId, f.source, f.albumId), f.albumName, f.artistName,
                    echoes.fallbackTiles[i].coverUrl, echoes.activeAccountId,
                )
            }
        }
    }
}

/** 回响's title with today's date beside it; [trailing] the pager's dots and keys. */
@Composable
private fun EchoesTitleRow(title: String, date: String?, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        // SectionTitle's type (it takes the whole row itself, so the date and the pager keys couldn't sit beside it).
        Text(
            title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
        )
        if (date != null) {
            Spacer(Modifier.width(10.dp))
            Text(date, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        // Clear of Home's Edit Home key, which sits at the top end when 回响 comes first.
        if (trailing != null) Box(Modifier.padding(end = 44.dp)) { trailing() }
    }
}

/** The big cards (a pager when several) and the row of the rest under them. */
@Composable
private fun EchoesCards(app: YoinApp, echoes: HomeEchoes, title: String, width: Float, modifier: Modifier) {
    val copy = requireNotNull(echoes.copy)
    val cards = copy.cards
    val pager = rememberPagerState(pageCount = { cards.size })
    val scope = rememberCoroutineScope()
    Column(modifier.testTag(EchoesTags.SECTION)) {
        EchoesTitleRow(
            title, echoes.date,
            trailing = if (cards.size > 1) {
                {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PageDots(pager, cards.size)
                        RoundKey(
                            YoinSymbols.ChevronLeft, stringResource(Res.string.bar_previous),
                            { scope.launch { pager.turnTo((pager.currentPage - 1).coerceAtLeast(0)) } },
                            Modifier.testTag(EchoesTags.PREV), enabled = pager.currentPage > 0, size = 32.dp, iconSize = 18.dp,
                        )
                        RoundKey(
                            YoinSymbols.ChevronRight, stringResource(Res.string.bar_next),
                            { scope.launch { pager.turnTo((pager.currentPage + 1).coerceAtMost(cards.size - 1)) } },
                            Modifier.testTag(EchoesTags.NEXT), enabled = pager.currentPage < cards.size - 1, size = 32.dp, iconSize = 18.dp,
                        )
                    }
                }
            } else {
                null
            },
        )
        Spacer(Modifier.height(8.dp))
        EchoesPager(app, echoes, pager, width)
        if (copy.row.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text(stringResource(Res.string.echoes_also_today), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            val tiles = remember(echoes) { copy.row.map { it.tile(echoes.coverUrls[it.key]) } }
            EchoesRow(app, tiles, width, onClick = { i -> openEcho(app, copy.row[i], echoes.activeAccountId) }) { i ->
                val c = copy.row[i]
                albumItem(app, c.album, c.title, c.byline, echoes.coverUrls[c.key], echoes.activeAccountId)
            }
        }
    }
}

/** ‹ / ›: the desktop's own movement; Reduce motion shows the page at once. */
private suspend fun PagerState.turnTo(page: Int) =
    if (YoinMotion.reduced) scrollToPage(page) else animateScrollToPage(page, animationSpec = YoinMotion.spatialSpring())

@Composable
private fun PageDots(state: PagerState, count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val on = i == state.currentPage
            Box(
                Modifier.size(if (on) 8.dp else 6.dp).clip(CircleShape)
                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

private object EchoCardTokens {
    val StackedPadding = 20.dp
    val StackedTile = 132.dp
    val SidePadding = 24.dp
    val SideTile = 172.dp
    val Gap = 16.dp
    const val QUOTE_MAX_LINES = 4
}

@Composable
private fun quoteStyle(): TextStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 28.sp)

@Composable
private fun EchoesPager(app: YoinApp, echoes: HomeEchoes, state: PagerState, width: Float) {
    val cards = requireNotNull(echoes.copy).cards
    val side = width >= SIDE_BY_SIDE_MIN
    // Every page as tall as the tallest: the words take the same lines on each (up to four), so paging never jumps.
    val measurer = rememberTextMeasurer()
    val style = quoteStyle()
    val density = LocalDensity.current
    val quoteFmt = stringResource(Res.string.mem_card_excerpt_quote, "%s")
    val quoteWidth = if (side) {
        width.dp - EchoCardTokens.SidePadding * 2 - EchoCardTokens.SideTile - EchoCardTokens.Gap
    } else {
        width.dp - EchoCardTokens.StackedPadding * 2
    }
    val lines = remember(cards, quoteWidth, style, density, quoteFmt) {
        if (cards.none { !it.words.isNullOrBlank() }) {
            0
        } else {
            val px = with(density) { quoteWidth.roundToPx() }.coerceAtLeast(1)
            cards.maxOf { card ->
                val words = card.words ?: return@maxOf 1
                measurer.measure(quoteFmt.replace("%s", words), style, maxLines = EchoCardTokens.QUOTE_MAX_LINES, constraints = Constraints(maxWidth = px)).lineCount
            }.coerceIn(1, EchoCardTokens.QUOTE_MAX_LINES)
        }
    }
    HorizontalPager(
        state = state,
        modifier = Modifier.fillMaxWidth().clipToBounds(),
        pageSpacing = 12.dp,
        beyondViewportPageCount = cards.size,
        verticalAlignment = Alignment.Top,
        userScrollEnabled = cards.size > 1,
        key = { cards.getOrNull(it)?.key ?: it },
    ) { index ->
        val card = cards.getOrNull(index) ?: return@HorizontalPager
        EchoBigCard(
            app, card, echoes.coverUrls[card.key], side, lines, card.openable(echoes.activeAccountId) != null,
            echoes.activeAccountId, Modifier.fillMaxWidth().testTag(EchoesTags.card(index)),
        )
    }
}

/**
 * One written echo, as an Activities card: the cover-tinted container, the cover standing on its shape (a score as the
 * cookie on the shape's band), the eyebrow and title, the words as a pull quote, the footer and Open album (the card's
 * own click, as a button). A card about another account's album has no button.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EchoBigCard(
    app: YoinApp,
    card: MacEchoes.Card,
    coverUrl: String?,
    side: Boolean,
    quoteLines: Int,
    openable: Boolean,
    activeAccountId: String?,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val backdrop = rememberBackdropColors(coverUrl)
    val container = lerpTo(MaterialTheme.colorScheme.surfaceContainerHigh, backdrop.baseColor, 0.32f)
    val content = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = backdrop.baseColor.readableOn(container, content)
    val scope = rememberCoroutineScope()
    val labels = menuLabels()
    val album = albumItem(app, card.album, card.title, card.byline, coverUrl, activeAccountId)
    val tile: @Composable (Dp) -> Unit = { size ->
        Box(Modifier.size(size)) {
            BackdropArtwork(coverUrl, if (card.song) ItemKind.SONG else ItemKind.ALBUM, Modifier.fillMaxSize(), size = size, interactionSource = interaction)
            card.score?.let { score ->
                ScoreCookie(score, Modifier.align(Alignment.TopEnd).offset(x = 8.dp), size = (size * (1f - COVER_FRACTION) + 6.dp).coerceIn(36.dp, 46.dp))
            }
        }
    }
    val words = card.words?.takeIf { it.isNotBlank() }
    val showQuote = quoteLines > 0 && words != null
    Box(
        modifier.clip(YoinContainerShapes.Card).background(container)
            .then(if (album != null) Modifier.contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, album, scope) } else Modifier)
            .then(
                if (openable || card.written) {
                    // YOI-61: opens on the press; no double-click to play (the menu's Play, the cover's hover morph stays).
                    Modifier.desktopClickable(interactionSource = interaction, indication = null) {
                        openEcho(app, card, activeAccountId)
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        if (side) {
            Row(Modifier.padding(EchoCardTokens.SidePadding), verticalAlignment = Alignment.Top) {
                tile(EchoCardTokens.SideTile)
                Spacer(Modifier.width(EchoCardTokens.Gap))
                Column(Modifier.weight(1f)) {
                    EchoCardHeading(card, ink, content, muted)
                    if (showQuote) {
                        Spacer(Modifier.height(12.dp))
                        EchoQuote(words!!, quoteLines, content)
                    }
                    Spacer(Modifier.height(16.dp))
                    EchoCardFooter(card, backdrop.baseColor, muted, openable) { openEcho(app, card, activeAccountId) }
                }
            }
        } else {
            Column(Modifier.padding(EchoCardTokens.StackedPadding)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    tile(EchoCardTokens.StackedTile)
                    Spacer(Modifier.width(EchoCardTokens.Gap))
                    EchoCardHeading(card, ink, content, muted, Modifier.weight(1f))
                }
                if (showQuote) {
                    Spacer(Modifier.height(16.dp))
                    EchoQuote(words!!, quoteLines, content)
                }
                Spacer(Modifier.height(16.dp))
                EchoCardFooter(card, backdrop.baseColor, muted, openable) { openEcho(app, card, activeAccountId) }
            }
        }
    }
}

@Composable
private fun EchoCardHeading(card: MacEchoes.Card, ink: Color, content: Color, muted: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(card.eyebrow, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            card.title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold), color = content,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
        )
        if (card.byline.isNotBlank()) {
            Text(card.byline, style = MaterialTheme.typography.bodyLarge, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The words as a pull quote: every page takes [lines] lines. */
@Composable
private fun EchoQuote(words: String, lines: Int, color: Color) {
    Text(stringResource(Res.string.mem_card_excerpt_quote, words), style = quoteStyle(), color = color, minLines = lines, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
}

/** "Note · 2025" and Open album, a tonal pill in the cover's own tone with an arrow after its label. */
@Composable
private fun EchoCardFooter(card: MacEchoes.Card, tone: Color, muted: Color, openable: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(card.footer, style = MaterialTheme.typography.labelLarge, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (openable) {
            val label = stringResource(Res.string.echoes_open_album)
            val ink = if (tone.luminance() > 0.45f) Color.Black.copy(alpha = 0.86f) else Color.White
            Surface(
                onClick = onClick, shape = CircleShape, color = tone, contentColor = ink,
                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).semantics { contentDescription = label; role = Role.Button },
            ) {
                Row(
                    Modifier.heightIn(min = 36.dp).padding(start = 16.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)
                    Icon(YoinSymbols.ChevronRight, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

/** [this] (the cover's tone) for words on [container]; [fallback] where the two are too close to read. */
private fun Color.readableOn(container: Color, fallback: Color): Color {
    val a = luminance() + 0.05f
    val b = container.luminance() + 0.05f
    return if ((if (a > b) a / b else b / a) >= 3f) this else fallback
}

/** The row's tile edge: three to a narrow column, never past Jump Back In's cover (Android `echoesTileSize`). */
private fun echoesTileSize(width: Float): Dp = ((width - 24f) / 3f).coerceIn(96f, 128f).dp

/**
 * The row: tiles in one line that scrolls sideways. Click opens (or plays a Rediscover song: a song has no page);
 * right-click is the album's menu, when it is the account in use's. No double-click to play (that is the left Library's).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EchoesRow(app: YoinApp, tiles: List<EchoTileModel>, width: Float, onClick: (Int) -> Unit, album: (Int) -> LibraryItem?) {
    val size = echoesTileSize(width)
    val scope = rememberCoroutineScope()
    val labels = menuLabels()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 12.dp)) {
        itemsIndexed(tiles, key = { _, t -> t.key }) { i, t ->
            val interaction = remember { MutableInteractionSource() }
            val item = album(i)
            EchoTile(
                t, size, interaction,
                Modifier.testTag(EchoesTags.tile(i))
                    .then(if (item != null) Modifier.contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, item, scope) } else Modifier)
                    .desktopClickable(interactionSource = interaction, indication = null) { onClick(i) },
            )
        }
    }
}

@Composable
private fun EchoTile(tile: EchoTileModel, size: Dp, interaction: MutableInteractionSource, modifier: Modifier) {
    val backdrop = rememberBackdropColors(tile.coverUrl)
    // As large as reads: from the band's top, at most a sliver over the cover's corner, its end a little into the gap.
    val emblem = (size * (1f - COVER_FRACTION) + 4.dp).coerceIn(30.dp, 38.dp)
    Column(modifier.width(size)) {
        Box(Modifier.size(size)) {
            BackdropArtwork(tile.coverUrl, if (tile.song) ItemKind.SONG else ItemKind.ALBUM, Modifier.fillMaxSize(), size = size, interactionSource = interaction)
            EchoBandLabel(tile.band, backdrop.baseColor, if (tile.score != null) emblem else 0.dp, Modifier.fillMaxSize())
            tile.score?.let { ScoreCookie(it, Modifier.align(Alignment.TopEnd).offset(x = 4.dp), size = emblem) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            tile.title, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            tile.subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * [text] on the backdrop's band above the cover (Android `EchoBandLabel`), placed by :shared's release-band rule (start
 * at the cover's start edge, slide toward the shape's top-start lobe only as far as it needs, left out rather than
 * cut; [stickerRoom] kept free at the end for a score), set as the release kind's plain label (CJK a size down on one
 * baseline, the "·" lifted), its ink off the shape's colour.
 */
@Composable
private fun EchoBandLabel(text: String, shape: Color, stickerRoom: Dp, modifier: Modifier = Modifier) {
    val ink = remember(shape) {
        val i = YoinReleaseMarks.bandLabelInk(shape.copy(alpha = 1f).let { c ->
            ((c.alpha * 255).roundToInt() shl 24) or ((c.red * 255).roundToInt() shl 16) or ((c.green * 255).roundToInt() shl 8) or (c.blue * 255).roundToInt()
        })
        (if (i.light) Color.White else Color.Black).copy(alpha = i.alpha)
    }
    val style = MaterialTheme.typography.labelSmall.copy(
        fontSize = YoinReleaseMarks.labelTextSp.sp, lineHeight = YoinReleaseMarks.labelLineHeightSp.sp,
        fontWeight = FontWeight.Medium, letterSpacing = 0.sp,
    )
    val runs = remember(text) {
        buildAnnotatedString {
            YoinReleaseMarks.labelRuns(text).forEach { run ->
                when (run.kind) {
                    LabelRunKind.Latin -> append(run.text)
                    LabelRunKind.Cjk -> withStyle(
                        SpanStyle(
                            fontSize = (YoinReleaseMarks.labelTextSp * YoinReleaseMarks.labelCjkScale).sp,
                            baselineShift = BaselineShift(YoinReleaseMarks.labelCjkRiseEm),
                        ),
                    ) { append(run.text) }
                    LabelRunKind.Dot -> withStyle(SpanStyle(baselineShift = BaselineShift(YoinReleaseMarks.labelDotRiseEm))) { append(run.text) }
                }
            }
        }
    }
    Layout(
        modifier = modifier,
        content = { Text(runs, style = style, color = ink, maxLines = 1, softWrap = false) },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val m = measurables.single()
        val band = (h * (1f - COVER_FRACTION)).roundToInt()
        val natural = m.maxIntrinsicWidth(band)
        val rule = YoinReleaseMarks.coverBand(
            width = w, height = h, coverFraction = COVER_FRACTION, stickerRoom = stickerRoom.roundToPx(),
            gap = YoinReleaseMarks.bandGapDp.dp.roundToPx(), minTagWidth = YoinReleaseMarks.bandMinTagWidthDp.dp.roundToPx(),
            kind = CoverBandItem(natural, m.maxIntrinsicHeight(natural)), version = null, explicit = null,
        )
        val placed = rule.placed.firstOrNull()
        val placeable = placed?.let { m.measure(Constraints()) }
        val baseline = (rule.band + style.fontSize.toPx() * YoinReleaseMarks.capHeightEm) / 2f
        layout(w, h) {
            if (placed != null && placeable != null) {
                val first = placeable[FirstBaseline]
                val y = if (first == AlignmentLine.Unspecified) (rule.band - placeable.height) / 2 else (baseline - first).roundToInt()
                placeable.place(placed.x, y)
            }
        }
    }
}
