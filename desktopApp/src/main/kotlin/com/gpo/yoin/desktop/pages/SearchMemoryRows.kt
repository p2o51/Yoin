package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.ConfirmSpec
import com.gpo.yoin.desktop.app.PanelTab
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.memories.MacMemoryLedger
import com.gpo.yoin.desktop.data.memories.MemoryExcerpt
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.ratingLabel
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.filter_albums
import com.gpo.yoin.desktop.res.filter_all
import com.gpo.yoin.desktop.res.filter_artists
import com.gpo.yoin.desktop.res.filter_playlists
import com.gpo.yoin.desktop.res.filter_songs
import com.gpo.yoin.desktop.res.mem_switch_body_album
import com.gpo.yoin.desktop.res.mem_switch_confirm_album
import com.gpo.yoin.desktop.res.mem_switch_title
import com.gpo.yoin.desktop.res.memory_ledger_from
import com.gpo.yoin.desktop.res.memory_ledger_unknown_song
import com.gpo.yoin.desktop.res.search_filter_memories
import com.gpo.yoin.desktop.res.search_your_memory
import com.gpo.yoin.desktop.res.search_your_note
import com.gpo.yoin.desktop.shell.Chip
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.search.SearchFilter
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.shared.search.SearchPageTile
import com.gpo.yoin.shared.search.SearchTileKind
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

object SearchTags {
    const val CHIPS = "search.chips"
    const val MEMORIES = "search.memories"
    const val SHOW_ALL_MEMORIES = "search.memories.all"
    const val INBOX = "search.inbox"
    const val SHOW_ALL_INBOX = "search.inbox.all"
    fun inboxHit(id: String) = "search.inbox.$id"
    fun filter(f: SearchFilter) = "search.filter.${f.name}"
    fun hit(key: String) = "search.hit.$key"
    fun noted(key: String) = "search.noted.$key"
}

/**
 * Every account's memory ledger ([MacMemoryLedger]), read off the main thread and kept across pages for the same store
 * (Home's All Memories card keeps the same copy); null while it is first read.
 */
@Composable
internal fun rememberMemoryLedger(app: YoinApp): List<MemoryLedgerEntry>? {
    val storeKey by remember(app) { app.store.data.map { it.memoriesKey() }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.memoriesKey())
    @Suppress("UNCHECKED_CAST")
    val kept = remember(storeKey) { app.keptMemoryLedger?.takeIf { it.first == storeKey }?.second as? List<MemoryLedgerEntry> }
    val entries by produceState(kept, storeKey) {
        if (kept != null) {
            value = kept
            return@produceState
        }
        val fresh = withContext(Dispatchers.IO) { MacMemoryLedger.entries(app.store.data.value, app.echoAlbums()) }
        app.keptMemoryLedger = storeKey to fresh
        value = fresh
    }
    return entries
}

/** Search's type chips (Android's: All, Songs, Albums, Memories, Artists, Playlists); a choice takes effect on the press. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchFilterChips(filters: List<SearchFilter>, selected: SearchFilter, modifier: Modifier = Modifier, onSelect: (SearchFilter) -> Unit) {
    FlowRow(modifier.testTag(SearchTags.CHIPS), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        filters.forEach { f ->
            Box(Modifier.testTag(SearchTags.filter(f))) {
                Chip(stringResource(f.label()), f == selected) { onSelect(f) }
            }
        }
    }
}

private fun SearchFilter.label() = when (this) {
    SearchFilter.All -> Res.string.filter_all
    SearchFilter.Songs -> Res.string.filter_songs
    SearchFilter.Albums -> Res.string.filter_albums
    SearchFilter.Memories -> Res.string.search_filter_memories
    SearchFilter.Artists -> Res.string.filter_artists
    SearchFilter.Playlists -> Res.string.filter_playlists
}

/**
 * Note and memory hits, one card each (the Memories chip lists them all; All its first few): what it is (your note at
 * its second, or the memory's title and score), the song or album, the words with the hit marked, and whose account it
 * was written in when not the one in use. A click opens it ([searchHitOpen] → [openSearchHit]).
 */
@Composable
fun MemoryHitRows(app: YoinApp, tiles: List<SearchPageTile>, hits: SearchHits, activeProfileId: String?, modifier: Modifier = Modifier) {
    val accounts = app.store.data.value.accounts
    Column(modifier.testTag(SearchTags.MEMORIES), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.forEach { tile ->
            val open = remember(tile, hits, activeProfileId) { searchHitOpen(tile, hits, activeProfileId) }
            MemoryHitRow(app, tile, hits, open, from = { id -> accounts.firstOrNull { it.id == id }?.label ?: id })
        }
    }
}

@Composable
private fun MemoryHitRow(app: YoinApp, tile: SearchPageTile, hits: SearchHits, open: SearchHitOpen, from: (String) -> String) {
    val c = MaterialTheme.colorScheme
    val note = tile.note
    val memory = tile.hit
    val song = if (tile.kind == SearchTileKind.Song) hits.songs.getOrNull(tile.index) else null
    val album = if (tile.kind == SearchTileKind.Album) hits.albums.getOrNull(tile.index) else null
    val cover = song?.track?.coverUrl ?: album?.coverUrl ?: ledgerCover(app, note?.album ?: memory?.album, 120)
    val name = when {
        note != null -> listOfNotNull(note.trackTitle ?: song?.track?.title ?: stringResource(Res.string.memory_ledger_unknown_song), note.album?.artist?.takeIf(String::isNotBlank) ?: song?.track?.artist)
        memory != null -> listOfNotNull(memory.album.name, memory.album.artist.takeIf(String::isNotBlank))
        else -> emptyList()
    }.joinToString(" · ")
    val otherAccount = note?.isOtherAccount ?: memory?.isOtherAccount ?: false
    val owner = note?.profileId ?: memory?.album?.profileId
    val opens = open != SearchHitOpen.None
    // The score and the note's second: tertiary where it reads on the row (light), else the row's own ink (dark, where
    // the container is light and tertiary a pale tint on it).
    val figure = remember(c.tertiary, c.primaryContainer, c.onPrimaryContainer) { readableOn(c.tertiary, c.primaryContainer, c.onPrimaryContainer) }
    Row(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).testTag(SearchTags.hit(tile.key))
            .background(c.primaryContainer)
            .desktopClickable(enabled = opens, hand = opens, onClickLabel = name) { openSearchHit(app, open, hits.songs) }
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        CoverImage(
            cover, Modifier.size(44.dp), YoinArtworkShapes.Thumb, requestSize = 88.dp,
            fallbackIcon = if (note != null) YoinSymbols.MusicNote else YoinSymbols.Album,
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note != null) {
                    Text(stringResource(Res.string.search_your_note), style = MaterialTheme.typography.labelMedium, color = c.onPrimaryContainer.copy(alpha = 0.75f))
                    note.positionMs?.takeIf { it > 0L }?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(MemoryExcerpt.anchorTime(it), style = MaterialTheme.typography.labelLarge.withTabularFigures().copy(fontWeight = FontWeight.SemiBold), color = figure)
                    }
                } else if (memory != null) {
                    Text(
                        memory.title ?: stringResource(Res.string.search_your_memory), style = MaterialTheme.typography.labelMedium,
                        color = c.onPrimaryContainer.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    ratingLabel(memory.albumScore ?: memory.mark?.score)?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(it, style = MaterialTheme.typography.labelLarge.withTabularFigures().copy(fontWeight = FontWeight.SemiBold), color = figure)
                    }
                }
            }
            Text(name, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = c.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
            (note?.fragment ?: memory?.fragment)?.let { f ->
                Text(marked(f, c.onPrimaryContainer), style = MaterialTheme.typography.bodyMedium, color = c.onPrimaryContainer, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            if (otherAccount && owner != null) {
                Text(stringResource(Res.string.memory_ledger_from, from(owner)), style = MaterialTheme.typography.labelSmall, color = c.onPrimaryContainer.copy(alpha = 0.75f), modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/**
 * A hit's words with the part the query met marked (UTF-16 offsets, :shared's): in the row's own [ink], heavier, on a
 * marker of that ink. The row is primaryContainer in both themes, so `primary` read as a pale tint on it in dark; the
 * row's ink keeps the mark as readable as the words around it in light and dark alike.
 */
@Composable
private fun marked(f: SearchFragment, ink: androidx.compose.ui.graphics.Color): AnnotatedString =
    remember(f, ink) { markedFragment(f, ink) }

internal fun markedFragment(f: SearchFragment, ink: androidx.compose.ui.graphics.Color): AnnotatedString {
    val r = f.highlight
    if (r.isEmpty() || r.first < 0 || r.last >= f.text.length) return AnnotatedString(f.text)
    return buildAnnotatedString {
        append(f.text)
        addStyle(SpanStyle(color = ink, fontWeight = FontWeight.Bold, background = ink.copy(alpha = MARK_ALPHA)), r.first, r.last + 1)
    }
}

/** [preferred] when it reads on [background] (WCAG contrast ≥ [MIN_FIGURE_CONTRAST]), else [fallback] (the row's ink). */
internal fun readableOn(preferred: androidx.compose.ui.graphics.Color, background: androidx.compose.ui.graphics.Color, fallback: androidx.compose.ui.graphics.Color) =
    if (contrast(preferred, background) >= MIN_FIGURE_CONTRAST) preferred else fallback

internal fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

/** Large-ish bold figures: WCAG AA for large text. */
internal const val MIN_FIGURE_CONTRAST = 3f

/** The marker behind a search hit's matched words: the row's ink, faint. */
internal const val MARK_ALPHA = 0.14f

/**
 * Follows a hit: a note on a returned song plays the search's songs from it, shows the Note panel and seeks to the
 * note's second once the song is current; a note elsewhere or a memory opens its album with the scrapbook (at the song);
 * another account's after the switch notice (All Memories' way, [openLedgerAlbum]).
 */
fun openSearchHit(app: YoinApp, open: SearchHitOpen, songs: List<TrackItem>) {
    when (open) {
        is SearchHitOpen.PlaySong -> {
            val t = songs.getOrNull(open.index) ?: return
            app.play(songs, open.index)
            app.openPanel(PanelTab.NOTE)
            open.seekToMs?.let { at -> app.launch { app.player.seekWhenCurrent(t.track.id, at) } }
        }
        is SearchHitOpen.OpenAlbum -> {
            val go = {
                open.item?.let(app.details::rememberItem)
                app.nav.go(Route.Album(open.albumId, open.source, focusTrackId = open.focusTrackId, scrapbook = true))
            }
            if (!open.switchAccount) return go()
            val account = app.store.data.value.accounts.firstOrNull { it.id == open.profileId } ?: return
            app.launch {
                app.dialog = ConfirmSpec(
                    title = getString(Res.string.mem_switch_title, account.label),
                    body = getString(Res.string.mem_switch_body_album, open.subject),
                    confirm = getString(Res.string.mem_switch_confirm_album),
                    cancel = getString(Res.string.dialog_cancel),
                    icon = YoinSymbols.Album,
                    objectTitle = open.subject,
                ) {
                    app.switchAccount(account.id)
                    go()
                }
            }
        }
        SearchHitOpen.None -> Unit
    }
}
