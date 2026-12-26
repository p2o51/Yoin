package com.gpo.yoin.desktop.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.ArtworkUrls
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.pages.SearchFailedLine
import com.gpo.yoin.desktop.pages.localSearch
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.filter_albums
import com.gpo.yoin.desktop.res.filter_artists
import com.gpo.yoin.desktop.res.filter_songs
import com.gpo.yoin.desktop.res.mention_none
import com.gpo.yoin.desktop.res.mention_recent
import com.gpo.yoin.desktop.res.mention_searching
import com.gpo.yoin.desktop.shell.AnchoredSurface
import com.gpo.yoin.desktop.shell.KeyLayerEffect
import com.gpo.yoin.desktop.shell.PopAlign
import com.gpo.yoin.desktop.shell.PopSide
import com.gpo.yoin.desktop.shell.revealRow
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.notes.YoinMentionRankRow
import com.gpo.yoin.shared.notes.YoinMentionRanking
import com.gpo.yoin.shared.notes.YoinMentionRomanizer
import com.gpo.yoin.shared.notes.YoinMentionSource
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.jetbrains.compose.resources.stringResource

/*
 * The @ picker on the desktop (the phone's YOI-94 picker, as a caret popover rather than a sheet): typing `@` in any
 * note field opens it under the `@`; the words typed after it search the account in use (Library's lists at once,
 * then the service) and, with the account chips, any other account on this Mac (its plays, notes and kept albums).
 * ↑ ↓ move, ↩ or ⇥ mention, Esc closes and leaves the `@` as typed; a click mentions too. Rows are ordered by :shared
 * [YoinMentionRanking] (title prefix, initials, anywhere, artist), five of each kind, the best kind first.
 */

/** One @ picker open in a note field: under [anchor] (window px), for [query] (the words after the `@`). */
data class PickerSession(
    /** The field it belongs to (one picker at a time; a field closes only its own). */
    val owner: Any,
    val anchor: Rect,
    val query: String,
    val onPick: (NoteMention) -> Unit,
    val onDismiss: () -> Unit,
)

@Stable
class MentionPickerState {
    var session by mutableStateOf<PickerSession?>(null)
        private set

    fun show(s: PickerSession) {
        session = s
    }

    /** Closes [owner]'s picker (another field's stays). */
    fun hide(owner: Any) {
        if (session?.owner === owner) session = null
    }
}

object MentionPickerTags {
    const val SURFACE = "mention.picker"
    fun row(kind: MentionKind, macId: String) = "mention.row.${kind.name}.$macId"
    fun account(id: String) = "mention.account.$id"
}

/** One picker row: what it mentions (the Mac's ids) and how it shows. */
data class MentionRow(
    val kind: MentionKind,
    val source: DesktopSource,
    val macId: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val coverUrl: String? = null,
    val origin: YoinMentionSource = YoinMentionSource.Search,
)

/** The picker's rows by kind; [order] lists the kinds best match first (the top row is what ↩ picks). */
data class MentionRows(
    val tracks: List<MentionRow> = emptyList(),
    val albums: List<MentionRow> = emptyList(),
    val artists: List<MentionRow> = emptyList(),
    val order: List<MentionKind> = YoinMentionRanking.defaultOrder,
) {
    fun of(kind: MentionKind) = when (kind) {
        MentionKind.Track -> tracks
        MentionKind.Album -> albums
        MentionKind.Artist -> artists
    }

    val all: List<MentionRow> get() = order.flatMap(::of)
    val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()

    /** These rows and [other]'s, each item once (the first seen keeps its place). */
    fun merge(other: MentionRows) = MentionRows(
        (tracks + other.tracks).distinctBy { it.macId },
        (albums + other.albums).distinctBy { it.macId },
        (artists + other.artists).distinctBy { it.macId },
    )
}

/** No transliteration on the JVM without ICU's Han-Latin: Chinese names match by their own characters. */
private val NoRomanizer = YoinMentionRomanizer { null }

/** How many rows of each kind the picker lists (Android's five). */
const val MENTION_ROWS_PER_KIND = 5

/**
 * [rows] ordered for [query] by :shared [YoinMentionRanking]: a row the account already knew that doesn't match drops
 * out, a search result stays; five of each kind. A blank query keeps them as given.
 */
fun rankMentionRows(query: String, rows: MentionRows, perKind: Int = MENTION_ROWS_PER_KIND): MentionRows {
    fun List<MentionRow>.ranks() = map { YoinMentionRankRow(it.title, it.artist, it.origin) }
    val r = YoinMentionRanking.rank(query, rows.tracks.ranks(), rows.albums.ranks(), rows.artists.ranks(), NoRomanizer)
    return MentionRows(
        r.tracks.map(rows.tracks::get).take(perKind),
        r.albums.map(rows.albums::get).take(perKind),
        r.artists.map(rows.artists::get).take(perKind),
        r.order,
    )
}

/** Library search's hits as picker rows (songs, albums, artists; never playlists: a note can't name one). */
fun SearchHits.mentionRows(origin: YoinMentionSource = YoinMentionSource.Search) = MentionRows(
    songs.map { it.mentionRow(origin) },
    albums.filter { it.kind == ItemKind.ALBUM }.map { it.mentionRow(MentionKind.Album, origin) },
    artists.filter { it.kind == ItemKind.ARTIST }.map { it.mentionRow(MentionKind.Artist, origin) },
)

private fun TrackItem.mentionRow(origin: YoinMentionSource) =
    MentionRow(MentionKind.Track, track.source, track.id, track.title, track.artist, track.album, track.coverUrl, origin)

private fun LibraryItem.mentionRow(kind: MentionKind, origin: YoinMentionSource) =
    MentionRow(kind, source, id, title, subtitle.takeIf { kind != MentionKind.Artist }, null, coverUrl, origin)

/**
 * What [account] knows without asking its service: the song playing ([nowPlaying], the account in use only), this
 * Mac's plays of it (newest first: their songs, albums and the playing song's artist), its song notes, and the albums
 * Library kept for it ([keptAlbums]). [coverUrl] builds a play's cover (the account in use's library; others: only
 * covers that are already URLs).
 */
fun knownMentionRows(
    d: StoreData,
    account: Account,
    nowPlaying: TrackItem?,
    keptAlbums: List<LibraryItem>,
    coverUrl: (String?) -> String?,
): MentionRows {
    val source = account.kind.source()
    val tracks = ArrayList<MentionRow>()
    val albums = ArrayList<MentionRow>()
    val artists = ArrayList<MentionRow>()
    nowPlaying?.takeIf { it.track.source == source }?.let { t ->
        tracks += t.mentionRow(YoinMentionSource.Current)
        val albumId = t.albumId
        val album = t.track.album
        if (albumId != null && album != null) albums += MentionRow(MentionKind.Album, source, albumId, album, t.track.artist, coverUrl = t.track.coverUrl, origin = YoinMentionSource.Current)
        t.artistId?.let { artists += MentionRow(MentionKind.Artist, source, it, t.track.artist, origin = YoinMentionSource.Current) }
    }
    d.plays.asSequence().filter { (it.accountId == null || it.accountId == account.id) && it.track.source == source }.forEach { p ->
        val t = p.track
        val cover = coverUrl(t.coverRef) ?: ArtworkUrls.asUrl(t.coverRef, 120)
        tracks += MentionRow(MentionKind.Track, source, t.id, t.title, t.artist, t.album, cover, YoinMentionSource.Recent)
        if (t.albumId != null && t.album != null) albums += MentionRow(MentionKind.Album, source, t.albumId, t.album, t.artist, coverUrl = cover, origin = YoinMentionSource.Recent)
    }
    val prefix = source.name.lowercase() + ":"
    d.notes.forEach { (key, notes) ->
        if (!key.startsWith(prefix)) return@forEach
        val n = notes.firstOrNull { (it.accountId == null || it.accountId == account.id) && !it.title.isNullOrBlank() } ?: return@forEach
        tracks += MentionRow(MentionKind.Track, source, key.removePrefix(prefix), n.title!!, n.artist, origin = YoinMentionSource.Seen)
    }
    keptAlbums.filter { it.source == source }.forEach { a ->
        albums += MentionRow(MentionKind.Album, source, a.id, a.title, a.subtitle, coverUrl = a.coverUrl ?: ArtworkUrls.asUrl(a.coverRef, 120), origin = YoinMentionSource.Seen)
    }
    return MentionRows(tracks.distinctBy { it.macId }, albums.distinctBy { it.macId }, artists.distinctBy { it.macId })
}

/** The rows for [query] in [account] before its service answers: what it knows, and Library's lists for the one in use. */
fun localMentionRows(query: String, known: MentionRows, contents: LibraryContents?): MentionRows {
    val q = query.trim()
    if (q.isEmpty()) return MentionRows(known.tracks.take(8), known.albums.take(4), known.artists.take(2))
    val library = localSearch(q, contents).mentionRows(YoinMentionSource.Search)
    return rankMentionRows(q, library.merge(known))
}

/** How long the picker waits after a keystroke before asking the service (the page's own search waits 120 ms). */
const val MENTION_SEARCH_DEBOUNCE_MS = 200L

/** The window's @ picker, over every surface but menus and dialogs (PopupLayer). */
@Composable
fun MentionPickerHost(app: YoinApp) {
    val session = app.noteMentions.picker.session ?: return
    key(session.owner) { MentionPicker(app, session) }
}

@Composable
private fun MentionPicker(app: YoinApp, s: PickerSession) {
    val store by app.store.data.collectAsState()
    val feed by app.libraryFeed.state.collectAsState()
    val playback by app.playback.collectAsState()
    val accounts = store.accounts.filter { !it.needsReconnect }
    val active = store.activeAccount
    var chosen by remember { mutableStateOf<String?>(null) }
    val account = accounts.firstOrNull { it.id == chosen } ?: active ?: accounts.firstOrNull()
    val inUse = account != null && account.id == active?.id
    val query = s.query.trim()
    val known = remember(store.plays, store.notes, account, playback.current?.id) {
        if (account == null) {
            MentionRows()
        } else {
            val now = if (inUse) playback.current?.let(app::itemFor) else null
            val kept = app.echoAlbums()[account.id].orEmpty()
            knownMentionRows(store, account, now, kept) { ref -> if (inUse) app.library.value?.coverUrl(ref, 120) else null }
        }
    }
    val local = remember(query, known, if (inUse) feed.contents else null) { localMentionRows(query, known, if (inUse) feed.contents else null) }
    var remote by remember { mutableStateOf<Pair<String, MentionRows>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, account?.id, attempt) {
        remote = null
        searching = false
        failure = null
        val lib = app.library.value
        if (!inUse || query.isEmpty() || lib == null) return@LaunchedEffect
        searching = true
        delay(MENTION_SEARCH_DEBOUNCE_MS)
        val hits = try {
            withTimeout(10_000) { lib.search(query) }
        } catch (e: TimeoutCancellationException) {
            failure = LibraryException(LibraryException.Reason.UNREACHABLE, "No answer", e)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failure = e
            null
        }
        remote = query to rankMentionRows(query, (hits ?: SearchHits()).mentionRows().merge(local))
        searching = false
    }
    val rows = remote?.takeIf { it.first == query }?.second ?: local
    val all = rows.all
    var highlight by remember { mutableIntStateOf(0) }
    LaunchedEffect(query, account?.id) { highlight = 0 }
    // Bumped by ↑ ↓: only the keys bring a row into view, never the pointer.
    var keyMoves by remember { mutableIntStateOf(0) }
    if (highlight > all.lastIndex) highlight = all.lastIndex.coerceAtLeast(0)
    val latest by rememberUpdatedState(s)
    fun pick(row: MentionRow) {
        val key = account?.let { app.noteMentions.keyOf(it) }
        latest.onPick(mentionFor(row.kind, row.source, row.macId, row.title, row.artist, row.album, key))
    }
    KeyLayerEffect(app) { k ->
        when (k.key) {
            PopKey.UP -> { if (all.isNotEmpty()) highlight = (highlight - 1 + all.size) % all.size; keyMoves++; all.isNotEmpty() }
            PopKey.DOWN -> { if (all.isNotEmpty()) highlight = (highlight + 1) % all.size; keyMoves++; all.isNotEmpty() }
            PopKey.ENTER, PopKey.TAB -> all.getOrNull(highlight)?.let { pick(it); true } ?: false
            PopKey.ESCAPE -> { latest.onDismiss(); true }
            else -> false
        }
    }
    AnchoredSurface(
        anchor = s.anchor,
        side = PopSide.BELOW,
        align = PopAlign.START,
        gap = 6.dp,
        visible = true,
        onGone = {},
        shape = RoundedCornerShape(20.dp),
        width = 340.dp,
        maxHeight = 440.dp,
        onOutside = { latest.onDismiss() },
        modifier = Modifier.testTag(MentionPickerTags.SURFACE),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            if (query.isNotEmpty() || searching) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (query.isNotEmpty()) {
                        Icon(YoinSymbols.At, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "@$query",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (searching) Text(stringResource(Res.string.mention_searching), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (accounts.size > 1 && account != null) {
                LazyRow(
                    Modifier.padding(top = 4.dp, bottom = 2.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(accounts, key = { it.id }) { a -> AccountChip(a, a.id == account.id) { chosen = a.id } }
                }
            }
            when {
                all.isEmpty() && query.isEmpty() -> Unit
                all.isEmpty() && searching -> Hint(stringResource(Res.string.mention_searching))
                all.isEmpty() && failure != null -> SearchFailedLine(failure!!, { attempt++ }, Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
                all.isEmpty() -> Hint(stringResource(Res.string.mention_none, account?.label.orEmpty(), query))
                else -> {
                    val list = rememberLazyListState()
                    LaunchedEffect(query, account?.id, keyMoves) {
                        // The first row with its header.
                        list.revealRow(if (highlight == 0) 0 else rowsIndexWithHeaders(rows, highlight), all.size + rows.order.count { rows.of(it).isNotEmpty() })
                    }
                    LazyColumn(Modifier.heightIn(max = 340.dp), state = list) {
                        var at = 0
                        rows.order.forEach { kind ->
                            val group = rows.of(kind)
                            if (group.isEmpty()) return@forEach
                            val title = when {
                                query.isEmpty() && at == 0 -> Res.string.mention_recent
                                kind == MentionKind.Track -> Res.string.filter_songs
                                kind == MentionKind.Album -> Res.string.filter_albums
                                else -> Res.string.filter_artists
                            }
                            item(key = "h:${kind.name}") {
                                Text(
                                    stringResource(title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
                                )
                            }
                            val base = at
                            items(group, key = { "r:${kind.name}:${it.macId}" }) { row ->
                                val index = base + group.indexOf(row)
                                PickerRow(row, index == highlight, onHover = { highlight = index }) { pick(row) }
                            }
                            at += group.size
                        }
                    }
                }
            }
        }
    }
}

/** The list index of row [rowIndex] in [rows] once each kind's header is counted. */
private fun rowsIndexWithHeaders(rows: MentionRows, rowIndex: Int): Int {
    var seen = 0
    var headers = 0
    rows.order.forEach { kind ->
        val n = rows.of(kind).size
        if (n == 0) return@forEach
        headers++
        if (rowIndex < seen + n) return rowIndex + headers
        seen += n
    }
    return rowIndex + headers
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
}

/** A row: the cover on its shape (an artist round), the name and its second line; lit while hovered or chosen by keys. */
@Composable
private fun PickerRow(row: MentionRow, lit: Boolean, onHover: () -> Unit, onPick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    LaunchedEffect(hovered) { if (hovered) onHover() }
    val latest by rememberUpdatedState(onPick)
    Row(
        Modifier.padding(horizontal = 6.dp).fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
            .background(if (lit) c.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .testTag(MentionPickerTags.row(row.kind, row.macId))
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand)
            // A press mentions it (and never takes the focus from the note field).
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val down = e.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                        if (!e.buttons.isPrimaryPressed) continue
                        down.consume()
                        latest()
                    }
                }
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(
            row.coverUrl, Modifier.size(36.dp), if (row.kind == MentionKind.Artist) CircleShape else YoinArtworkShapes.Thumb, requestSize = 72.dp,
            fallbackIcon = row.kind.symbol(),
        )
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                row.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (lit) c.onSecondaryContainer else c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val second = listOfNotNull(row.artist, row.album).filter(String::isNotBlank).joinToString(" · ")
            if (second.isNotEmpty()) {
                Text(second, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (lit) Icon(YoinSymbols.At, null, Modifier.size(16.dp), tint = c.onSecondaryContainer.copy(alpha = 0.7f))
    }
}

@Composable
private fun AccountChip(a: Account, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.height(28.dp).clip(CircleShape).background(if (selected) c.secondaryContainer else c.surfaceContainerHighest)
            .testTag(MentionPickerTags.account(a.id))
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(a.id) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val down = e.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                        down.consume()
                        onClick()
                    }
                }
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(a.label, style = MaterialTheme.typography.labelMedium, color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant, maxLines = 1)
    }
}

/** A mention kind's symbol (a cover's stand-in). */
fun MentionKind.symbol(): ImageVector = when (this) {
    MentionKind.Track -> YoinSymbols.MusicNote
    MentionKind.Album -> YoinSymbols.Album
    MentionKind.Artist -> YoinSymbols.Person
}
