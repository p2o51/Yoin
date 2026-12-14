package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.shell.PageScrollbar
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.ConfirmSpec
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.memories.MacMemoryLedger
import com.gpo.yoin.desktop.data.memories.MemoryDates
import com.gpo.yoin.desktop.data.memories.MemoryExcerpt
import com.gpo.yoin.desktop.data.memories.MemoryGrid
import com.gpo.yoin.desktop.data.memories.MemoryGridCell
import com.gpo.yoin.desktop.data.memories.MemoryGridScale
import com.gpo.yoin.desktop.data.memories.MemoryLedgerItem
import com.gpo.yoin.desktop.data.memories.MemoryLedgerSort
import com.gpo.yoin.desktop.data.memories.MemoryLedgerView
import com.gpo.yoin.desktop.data.memories.MemoryProseLanguage
import com.gpo.yoin.desktop.data.memories.MemoryTimelineRow
import com.gpo.yoin.desktop.data.memories.buildMemoryGrid
import com.gpo.yoin.desktop.data.memories.memoryLedgerItems
import com.gpo.yoin.desktop.data.memories.memoryLedgerStats
import com.gpo.yoin.desktop.data.memories.memoryTimelineRows
import com.gpo.yoin.desktop.data.memories.sortedFor
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.image.rememberCoverSeed
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.component.backdropColorsFrom
import com.gpo.yoin.desktop.ported.component.hslToArgb
import com.gpo.yoin.desktop.ported.component.ratingLabel
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.mem_switch_body_album
import com.gpo.yoin.desktop.res.mem_switch_confirm_album
import com.gpo.yoin.desktop.res.mem_switch_title
import com.gpo.yoin.desktop.res.memory_ledger_album_score
import com.gpo.yoin.desktop.res.memory_ledger_clear_range
import com.gpo.yoin.desktop.res.memory_ledger_empty_title
import com.gpo.yoin.desktop.res.memory_ledger_from
import com.gpo.yoin.desktop.res.memory_ledger_kind_song_note
import com.gpo.yoin.desktop.res.memory_ledger_kind_track_rating
import com.gpo.yoin.desktop.res.memory_ledger_month_count
import com.gpo.yoin.desktop.res.memory_ledger_quiet_one
import com.gpo.yoin.desktop.res.memory_ledger_quiet_range
import com.gpo.yoin.desktop.res.memory_ledger_range_empty
import com.gpo.yoin.desktop.res.memory_ledger_since
import com.gpo.yoin.desktop.res.memory_ledger_sort_name
import com.gpo.yoin.desktop.res.memory_ledger_sort_recent
import com.gpo.yoin.desktop.res.memory_ledger_sort_score
import com.gpo.yoin.desktop.res.memory_ledger_stat_albums
import com.gpo.yoin.desktop.res.memory_ledger_stat_characters
import com.gpo.yoin.desktop.res.memory_ledger_stat_rated
import com.gpo.yoin.desktop.res.memory_ledger_stat_writings
import com.gpo.yoin.desktop.res.memory_ledger_title
import com.gpo.yoin.desktop.res.memory_ledger_unknown_album
import com.gpo.yoin.desktop.res.memory_ledger_unknown_song
import com.gpo.yoin.desktop.res.memory_ledger_view_cards
import com.gpo.yoin.desktop.res.memory_ledger_view_list
import com.gpo.yoin.desktop.res.memory_ledger_view_timeline
import com.gpo.yoin.desktop.res.nav_back
import com.gpo.yoin.desktop.shell.Chip
import com.gpo.yoin.desktop.shell.LoadingState
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.focusRing
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.symbols.YoinSymbols
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

object LedgerTags {
    const val PAGE = "ledger"
    const val WALL = "ledger.wall"
    const val CLEAR = "ledger.clear"
    fun cell(i: Int) = "ledger.cell.$i"
    fun view(v: MemoryLedgerView) = "ledger.view.${v.name}"
    fun item(key: String) = "ledger.item.$key"
}

/**
 * All Memories (Mac 0.8 WP16; Android `MemoryLedgerScreen`): every memory of every account on one page — the headline,
 * the four figures (albums, written, characters, songs scored), the wall (Android's calendar grid: a cell a month, a week
 * or a day as you write more; a click shows only that stretch), then Timeline (by month, quiet months folded), Cards or
 * List (sorted by Recent, Highest score or Name), and "Kept since …". An album opens its page (another account's after
 * the switch notice); a song note or score its album when known.
 */
@Composable
fun MemoryLedgerPage(app: YoinApp) {
    val store by app.store.data.collectAsState()
    val entries by produceState<List<MemoryLedgerEntry>?>(null, store) {
        value = withContext(Dispatchers.IO) { MacMemoryLedger.entries(store, app.echoAlbums()) }
    }
    val view = runCatching { MemoryLedgerView.valueOf(store.settings.memoryLedgerView) }.getOrDefault(MemoryLedgerView.Timeline)
    var sort by remember { mutableStateOf(MemoryLedgerSort.Recent) }
    var picked by remember { mutableStateOf<Int?>(null) }
    val today = MemoryDates.localDate(app.clock(), app.zone)
    val all = entries
    Column(Modifier.fillMaxSize().testTag(LedgerTags.PAGE)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 24.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundKey(YoinSymbols.Back, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "Esc", size = 44.dp)
        }
        if (all == null) {
            LoadingState()
            return@Column
        }
        val grid = remember(all, today) { buildMemoryGrid(all, today, app.zone, WeekFields.of(Locale.getDefault()).firstDayOfWeek) }
        val cell = picked?.let { grid.cells.getOrNull(it) }?.takeIf { !it.isEmpty }
        val shown = remember(all, cell) { if (cell == null) all else all.filter { e -> MemoryDates.localDate(e.at, app.zone).let { it >= cell.start && it <= cell.end } } }
        val accountsWithEntries = remember(all) { all.mapTo(HashSet()) { it.profileId }.size }
        val activeId = store.activeAccount?.id
        fun from(profileId: String): String? =
            if (accountsWithEntries < 2 || profileId == activeId) null else store.accounts.firstOrNull { it.id == profileId }?.label
        val pageList = androidx.compose.foundation.lazy.rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = pageList, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 32.dp, end = 32.dp, bottom = 40.dp)) {
            item(key = "head") {
                Text(
                    stringResource(Res.string.memory_ledger_title), color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                )
            }
            if (all.isEmpty()) {
                item(key = "empty") {
                    Text(stringResource(Res.string.memory_ledger_empty_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 48.dp))
                }
                return@LazyColumn
            }
            item(key = "stats") { LedgerStats(all) }
            item(key = "wall") { MemoryWall(app, grid, picked, Modifier.padding(top = 24.dp, bottom = 20.dp)) { i -> picked = if (picked == i) null else i } }
            item(key = "bar") {
                Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cell != null) {
                        Row(
                            Modifier.height(32.dp).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.secondaryContainer)
                                .testTag(LedgerTags.CLEAR).pointerHoverIcon(PointerIcon.Hand)
                                .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.memory_ledger_clear_range)) { picked = null }
                                .padding(start = 14.dp, end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(cellLabel(grid.scale, cell, today), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(6.dp))
                            Icon(YoinSymbols.Close, stringResource(Res.string.memory_ledger_clear_range), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (view == MemoryLedgerView.List) {
                        MemoryLedgerSort.entries.forEach { s ->
                            Chip(stringResource(when (s) { MemoryLedgerSort.Recent -> Res.string.memory_ledger_sort_recent; MemoryLedgerSort.Score -> Res.string.memory_ledger_sort_score; MemoryLedgerSort.Name -> Res.string.memory_ledger_sort_name }), sort == s) { sort = s }
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    MemoryLedgerView.entries.forEach { v ->
                        Box(Modifier.testTag(LedgerTags.view(v))) {
                            Chip(stringResource(when (v) { MemoryLedgerView.Timeline -> Res.string.memory_ledger_view_timeline; MemoryLedgerView.Cards -> Res.string.memory_ledger_view_cards; MemoryLedgerView.List -> Res.string.memory_ledger_view_list }), view == v) {
                                app.store.settings { it.copy(memoryLedgerView = v.name) }
                            }
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
                item(key = "range-empty") {
                    Text(stringResource(Res.string.memory_ledger_range_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
                }
            } else when (view) {
                MemoryLedgerView.Timeline -> {
                    val rows = memoryTimelineRows(shown, today, app.zone).let { r -> if (cell != null) r.filterNot { it is MemoryTimelineRow.Quiet } else r }
                    items(rows, key = { it.key }) { row -> TimelineRow(app, store, row, today, ::from) }
                }
                MemoryLedgerView.Cards -> item(key = "cards") {
                    val items = remember(shown) { memoryLedgerItems(shown) }
                    LedgerCards(app, store, items, ::from)
                }
                MemoryLedgerView.List -> {
                    val collator = java.text.Collator.getInstance()
                    val items = memoryLedgerItems(shown).sortedFor(sort, collator)
                    items(items, key = { "list:" + it.key }) { LedgerRow(app, store, it, ::from) }
                }
            }
            all.minOfOrNull { it.at }?.let { first ->
                item(key = "since") {
                    Text(
                        stringResource(Res.string.memory_ledger_since, memoryDay(first, app)),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
            }
        }
        PageScrollbar(pageList)
        }
    }
}

@Composable
private fun LedgerStats(entries: List<MemoryLedgerEntry>) {
    val s = remember(entries) { memoryLedgerStats(entries) }
    Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        listOf(
            s.albums to Res.string.memory_ledger_stat_albums,
            s.writings to Res.string.memory_ledger_stat_writings,
            s.characters to Res.string.memory_ledger_stat_characters,
            s.ratedTracks to Res.string.memory_ledger_stat_rated,
        ).forEach { (n, label) ->
            Column {
                Text("%,d".format(n), style = MaterialTheme.typography.headlineMedium.withTabularFigures().copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** "October 2026" (Month), "Nov 3 – Nov 9" (Week), "Nov 8" (Day): the picked stretch's chip. */
private fun cellLabel(scale: MemoryGridScale, cell: MemoryGridCell, today: LocalDate): String {
    val zh = appProseLanguage() == MemoryProseLanguage.ZH
    fun day(d: LocalDate) = if (zh) MemoryDates.dayZh(d, today) else MemoryDates.day(d, today)
    return when (scale) {
        MemoryGridScale.Month -> monthTitle(YearMonth.from(cell.start), today, alwaysYear = true)
        MemoryGridScale.Week -> "${day(cell.start)} – ${day(cell.end)}"
        MemoryGridScale.Day -> day(cell.start)
    }
}

/** A month's name, with its year when it isn't this year's (or [alwaysYear]). */
fun monthTitle(month: YearMonth, today: LocalDate, alwaysYear: Boolean = false): String {
    val lang = appProseLanguage()
    val name = MemoryDates.monthName(month.monthValue, lang)
    val year = alwaysYear || month.year != today.year
    return when {
        !year -> name
        lang == MemoryProseLanguage.ZH -> "${month.year}年$name"
        else -> "$name ${month.year}"
    }
}

/** An album's two wall colours (Android's: its cover's base and accent; without a cover, from its key's hash). */
@Composable
private fun wallColors(app: YoinApp, album: MemoryLedgerAlbum): Pair<Color, Color> {
    val url = ledgerCover(app, album, 120)
    val seed = rememberCoverSeed(url)
    return remember(seed, album.key) {
        if (seed != null) backdropColorsFrom(seed).let { it.base to it.accent }
        else {
            val h = ((album.key.hashCode() % 360) + 360) % 360f
            Color(hslToArgb(floatArrayOf(h, 0.32f, 0.42f))) to Color(hslToArgb(floatArrayOf((h + 24f) % 360f, 0.42f, 0.66f)))
        }
    }
}

/** A ledger album's cover: the account in use's library builds it; another's only when it is already a URL. */
fun ledgerCover(app: YoinApp, album: MemoryLedgerAlbum?, sizePx: Int = 300): String? {
    val ref = album?.coverKey ?: return null
    val lib = app.library.value
    val mac = MacMemoryLedger.macAlbum(album) ?: return null
    return when {
        album.profileId == app.store.data.value.activeAccount?.id && lib?.source == mac.first -> lib.coverUrl(ref, sizePx)
        ref.startsWith("http") -> ref
        else -> null
    }
}

/**
 * The wall (Android `MemoryGridView`): months 6 to a row with their name and entries under each; weeks 13 × 2; days a
 * column a week. A cell is empty (a faint square), one album's colour (split on the diagonal with its accent when you
 * wrote about it), or two albums spliced on the diagonal (a month: up to four, 2 × 2). A click picks the stretch.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryWall(app: YoinApp, grid: MemoryGrid, picked: Int?, modifier: Modifier = Modifier, maxWidth: androidx.compose.ui.unit.Dp = 760.dp, onPick: ((Int) -> Unit)?) {
    val today = MemoryDates.localDate(app.clock(), app.zone)
    BoxWithConstraints(modifier.fillMaxWidth().testTag(LedgerTags.WALL)) {
        val w = minOf(this.maxWidth, maxWidth)
        when (grid.scale) {
            MemoryGridScale.Month -> {
                val perRow = 6
                val gap = 12.dp
                val side = (w - gap * (perRow - 1)) / perRow
                FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    grid.cells.forEachIndexed { i, c ->
                        Column(Modifier.width(side)) {
                            WallCell(app, c, grid.capacity, i, picked == i, Modifier.size(side), onPick)
                            Text(monthTitle(YearMonth.from(c.start), today).take(12), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
                            Text(if (c.isEmpty) "—" else pluralStringResource(Res.plurals.memory_ledger_month_count, c.entries, c.entries), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
            MemoryGridScale.Week, MemoryGridScale.Day -> {
                val cols = if (grid.scale == MemoryGridScale.Week) 13 else grid.cells.size / 7
                val rows = if (grid.scale == MemoryGridScale.Week) 2 else 7
                val gap = 4.dp
                val side = minOf((w - gap * (cols - 1)) / cols, 40.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (col in 0 until cols) {
                        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                            for (row in 0 until rows) {
                                // Weeks: oldest first along the rows (13 a row); days: a column a week, its days down.
                                val i = if (grid.scale == MemoryGridScale.Week) row * cols + col else col * 7 + row
                                val c = grid.cells.getOrNull(i)
                                if (c == null || c.future) Spacer(Modifier.size(side))
                                else WallCell(app, c, grid.capacity, i, picked == i, Modifier.size(side), onPick)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WallCell(app: YoinApp, c: MemoryGridCell, capacity: Int, index: Int, picked: Boolean, modifier: Modifier, onPick: ((Int) -> Unit)?) {
    val empty = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val colors = c.marks.map { wallColors(app, it.album) }
    val shape = RoundedCornerShape(18)
    Box(
        modifier.clip(shape).testTag(LedgerTags.cell(index))
            .then(if (picked) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .then(if (onPick != null && !c.isEmpty) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button) { onPick(index) } else Modifier),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            fun diagonal(topLeft: Offset, size: Size, a: Color, b: Color) {
                drawRect(a, topLeft, size)
                val p = Path().apply {
                    moveTo(topLeft.x + size.width, topLeft.y)
                    lineTo(topLeft.x + size.width, topLeft.y + size.height)
                    lineTo(topLeft.x, topLeft.y + size.height)
                    close()
                }
                drawPath(p, b)
            }
            when {
                c.marks.isEmpty() -> drawRect(empty)
                capacity == 4 -> {
                    // A month: its top albums 2 × 2 (one fills the cell; two split it; three or four take quarters).
                    val n = c.marks.size
                    val half = Size(size.width / 2, size.height / 2)
                    when (n) {
                        1 -> if (c.marks[0].wrote) diagonal(Offset.Zero, size, colors[0].first, colors[0].second) else drawRect(colors[0].first)
                        2 -> diagonal(Offset.Zero, size, colors[0].first, colors[1].first)
                        else -> {
                            drawRect(empty)
                            c.marks.take(4).forEachIndexed { k, m ->
                                val o = Offset(if (k % 2 == 1) half.width else 0f, if (k >= 2) half.height else 0f)
                                if (m.wrote) diagonal(o, half, colors[k].first, colors[k].second) else drawRect(colors[k].first, o, half)
                            }
                        }
                    }
                }
                c.marks.size >= 2 -> diagonal(Offset.Zero, size, colors[0].first, colors[1].first)
                c.marks[0].wrote -> diagonal(Offset.Zero, size, colors[0].first, colors[0].second)
                else -> drawRect(colors[0].first)
            }
        }
    }
}

/** Opens a ledger album: the account in use's at once, another account's after the switch notice. */
fun openLedgerAlbum(app: YoinApp, album: MemoryLedgerAlbum) {
    val (source, id) = MacMemoryLedger.macAlbum(album) ?: return
    val go = { app.nav.go(Route.Album(id, source)) }
    if (album.profileId == app.store.data.value.activeAccount?.id) return go()
    val account = app.store.data.value.accounts.firstOrNull { it.id == album.profileId } ?: return
    app.launch {
        app.dialog = ConfirmSpec(
            title = getString(Res.string.mem_switch_title, account.label),
            body = getString(Res.string.mem_switch_body_album, album.name),
            confirm = getString(Res.string.mem_switch_confirm_album),
            cancel = getString(Res.string.dialog_cancel),
            icon = YoinSymbols.Album,
            objectTitle = album.name,
            objectSubtitle = album.artist,
        ) {
            app.switchAccount(account.id)
            go()
        }
    }
}

private val serif = FontFamily.Serif

@Composable
private fun FromMark(text: String?) {
    text ?: return
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(YoinSymbols.Person, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        Text(stringResource(Res.string.memory_ledger_from, text), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The memory title an album shows in the ledger: the one given (its newest Title entry), else the phone's AI title. */
private fun ledgerTitle(store: StoreData, item: MemoryLedgerItem.Album): String? = item.title
    ?: store.memoryCopy(item.album.profileId, item.album.provider, com.gpo.yoin.desktop.data.MemoryCopyRecord.ALBUM, item.album.albumId)?.title?.takeIf(String::isNotBlank)

@Composable
private fun TimelineRow(app: YoinApp, store: StoreData, row: MemoryTimelineRow, today: LocalDate, from: (String) -> String?) {
    val c = MaterialTheme.colorScheme
    when (row) {
        is MemoryTimelineRow.Month -> Row(Modifier.padding(top = 28.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
            Text(monthTitle(row.month, today), style = TextStyle(fontFamily = serif, fontSize = 30.sp, fontWeight = FontWeight.SemiBold), color = c.onSurface)
            Spacer(Modifier.width(12.dp))
            Text(pluralStringResource(Res.plurals.memory_ledger_month_count, row.count, row.count), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
        }
        is MemoryTimelineRow.Quiet -> Text(
            if (row.from == row.to) stringResource(Res.string.memory_ledger_quiet_one, monthTitle(row.from, today))
            else stringResource(Res.string.memory_ledger_quiet_range, monthTitle(row.to, today), monthTitle(row.from, today)),
            style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.padding(vertical = 14.dp),
        )
        is MemoryTimelineRow.Album -> TimelineAlbum(app, store, row.item, row.end, from)
        is MemoryTimelineRow.Note -> TimelineNote(app, row.entry, from)
        is MemoryTimelineRow.Scores -> Column(Modifier.padding(vertical = 8.dp).widthIn(max = 640.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surfaceContainer).padding(18.dp)) {
            Text(stringResource(Res.string.memory_ledger_kind_track_rating), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            row.entries.forEach { e ->
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(e.trackTitle ?: stringResource(Res.string.memory_ledger_unknown_song), style = MaterialTheme.typography.bodyLarge, color = c.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(memoryDay(e.at, app), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
                    e.score?.let { ScoreCookie(it, size = 30.dp) }
                }
            }
        }
    }
}

@Composable
private fun TimelineAlbum(app: YoinApp, store: StoreData, item: MemoryLedgerItem.Album, end: Boolean, from: (String) -> String?) {
    val c = MaterialTheme.colorScheme
    val cover = @Composable {
        CoverImage(ledgerCover(app, item.album, 480), Modifier.size(200.dp).clip(YoinArtworkShapes.Cover).pointerHoverIcon(PointerIcon.Hand).clickable { openLedgerAlbum(app, item.album) }, YoinArtworkShapes.Cover, requestSize = 400.dp, fallbackIcon = YoinSymbols.Album)
    }
    Row(Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(vertical = 14.dp).testTag(LedgerTags.item(item.key)), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        if (!end) cover()
        Column(Modifier.weight(1f).widthIn(max = 560.dp)) {
            ledgerTitle(store, item)?.let { Text(it, style = TextStyle(fontFamily = serif, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold), color = c.onSurface) }
            Row(Modifier.padding(top = 4.dp)) {
                Text(item.album.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text("  ${item.album.artist}", style = MaterialTheme.typography.titleSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            item.score?.let { s ->
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Bottom) {
                    Text(ratingLabel(s).orEmpty(), style = MaterialTheme.typography.displaySmall.withTabularFigures().copy(fontSize = 34.sp, fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold), color = c.primary)
                    Text("  " + stringResource(Res.string.memory_ledger_album_score), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
            item.review?.let {
                Text(com.gpo.yoin.shared.notes.NoteMarkup.plainText(it), style = TextStyle(fontFamily = serif, fontSize = 17.sp, lineHeight = 27.sp), color = c.onSurface, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
            }
            if (item.songs.isNotEmpty()) {
                Column(Modifier.padding(top = 12.dp)) {
                    item.songs.take(8).forEach { s ->
                        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.title ?: stringResource(Res.string.memory_ledger_unknown_song), style = MaterialTheme.typography.bodyMedium, color = c.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(ratingLabel(s.score).orEmpty(), style = MaterialTheme.typography.labelLarge.withTabularFigures(), color = c.onSurfaceVariant)
                        }
                    }
                }
            }
            Text(memoryDay(item.at, app), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            FromMark(from(item.profileId))
        }
        if (end) cover()
    }
}

@Composable
private fun TimelineNote(app: YoinApp, e: MemoryLedgerEntry, from: (String) -> String?) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.padding(vertical = 8.dp).widthIn(max = 640.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.surfaceContainer)
            .then(if (e.album != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { openLedgerAlbum(app, e.album!!) } else Modifier)
            .padding(18.dp),
    ) {
        Row {
            Text(stringResource(Res.string.memory_ledger_kind_song_note), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(memoryDay(e.at, app), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        }
        Text(com.gpo.yoin.shared.notes.NoteMarkup.plainText(e.text.orEmpty()), style = TextStyle(fontFamily = serif, fontSize = 19.sp, lineHeight = 29.sp), color = c.onSurface, maxLines = 10, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(
            listOfNotNull(e.trackTitle, e.positionMs?.let(MemoryExcerpt::anchorTime)).joinToString("  "),
            style = MaterialTheme.typography.labelLarge, color = c.onSurface, modifier = Modifier.padding(top = 8.dp),
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverImage(ledgerCover(app, e.album, 80), Modifier.size(32.dp), YoinArtworkShapes.Thumb, requestSize = 64.dp, fallbackIcon = YoinSymbols.Album)
            Text(
                e.album?.let { "${it.name}  ${it.artist}" } ?: stringResource(Res.string.memory_ledger_unknown_album),
                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp),
            )
        }
        FromMark(from(e.profileId))
    }
}

/** Cards: every album and every noted song once (Android's two a row; as many as fit here). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LedgerCards(app: YoinApp, store: StoreData, items: List<MemoryLedgerItem>, from: (String) -> String?) {
    val c = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items.forEach { item ->
            Column(
                Modifier.width(220.dp).clip(RoundedCornerShape(24.dp)).background(c.surfaceContainer).testTag(LedgerTags.item(item.key))
                    .then(item.album?.let { a -> Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { openLedgerAlbum(app, a) } } ?: Modifier)
                    .padding(14.dp),
            ) {
                when (item) {
                    is MemoryLedgerItem.Album -> {
                        CoverImage(ledgerCover(app, item.album, 400), Modifier.fillMaxWidth().aspectRatio(1f), YoinArtworkShapes.Cover, requestSize = 400.dp, fallbackIcon = YoinSymbols.Album)
                        ledgerTitle(store, item)?.let { Text(it, style = TextStyle(fontFamily = serif, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold), color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
                        Text(item.album.name, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                        Text(item.album.artist, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    is MemoryLedgerItem.Song -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CoverImage(ledgerCover(app, item.album, 100), Modifier.size(44.dp), CircleShape, requestSize = 88.dp, fallbackIcon = YoinSymbols.MusicNote)
                            Column(Modifier.padding(start = 10.dp)) {
                                Text(item.title ?: stringResource(Res.string.memory_ledger_unknown_song), style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.album?.let { it.artist.ifBlank { it.name } } ?: stringResource(Res.string.memory_ledger_unknown_album), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        item.note?.text?.let { Text(com.gpo.yoin.shared.notes.NoteMarkup.plainText(it), style = TextStyle(fontFamily = serif, fontSize = 16.sp, lineHeight = 24.sp), color = c.onSurface, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
                    }
                }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(memoryDay(item.at, app), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    item.score?.let { Text(ratingLabel(it).orEmpty(), style = MaterialTheme.typography.titleMedium.withTabularFigures().copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), color = c.primary) }
                }
                FromMark(from(item.profileId))
            }
        }
    }
}

@Composable
private fun LedgerRow(app: YoinApp, store: StoreData, item: MemoryLedgerItem, from: (String) -> String?) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).testTag(LedgerTags.item(item.key))
            .then(item.album?.let { a -> Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { openLedgerAlbum(app, a) } } ?: Modifier)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val album = item is MemoryLedgerItem.Album
        CoverImage(ledgerCover(app, item.album, 120), Modifier.size(if (album) 56.dp else 40.dp), if (album) YoinArtworkShapes.Thumb else CircleShape, requestSize = 112.dp, fallbackIcon = if (album) YoinSymbols.Album else YoinSymbols.MusicNote)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(item.name.ifBlank { stringResource(Res.string.memory_ledger_unknown_song) }, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            when (item) {
                is MemoryLedgerItem.Album -> ledgerTitle(store, item)?.let { Text(it, style = TextStyle(fontFamily = serif, fontSize = 15.sp), color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                is MemoryLedgerItem.Song -> item.note?.text?.let { Text(com.gpo.yoin.shared.notes.NoteMarkup.plainText(it), style = TextStyle(fontFamily = serif, fontSize = 15.sp), color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Text(item.album?.artist.orEmpty(), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            from(item.profileId)?.let { Text(stringResource(Res.string.memory_ledger_from, it), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant) }
        }
        Text(memoryDay(item.at, app), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp))
        Text(item.score?.let(::ratingLabel) ?: "—", style = MaterialTheme.typography.titleMedium.withTabularFigures().copy(fontWeight = FontWeight.SemiBold), color = if (item.score != null) c.primary else c.onSurfaceVariant, modifier = Modifier.width(44.dp))
    }
}
