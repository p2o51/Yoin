package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.interaction.MutableInteractionSource
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.desktop.shell.escLeavesSearch
import com.gpo.yoin.desktop.res.*
import com.gpo.yoin.desktop.shell.Chip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Box
import com.gpo.yoin.desktop.shell.menuTargetRing
import com.gpo.yoin.desktop.shell.pressEndsTyping
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.GoogleSansFlexRoundedDisplay
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.album_play
import com.gpo.yoin.desktop.res.artist_top
import com.gpo.yoin.desktop.res.filter_albums
import com.gpo.yoin.desktop.res.filter_artists
import com.gpo.yoin.desktop.res.filter_playlists
import com.gpo.yoin.desktop.res.filter_songs
import com.gpo.yoin.desktop.res.kind_album
import com.gpo.yoin.desktop.res.kind_artist
import com.gpo.yoin.desktop.res.n_albums
import com.gpo.yoin.desktop.res.nav_back
import com.gpo.yoin.desktop.res.search_best
import com.gpo.yoin.desktop.res.search_hint
import com.gpo.yoin.desktop.res.search_no_results
import com.gpo.yoin.desktop.res.search_notes
import com.gpo.yoin.desktop.res.search_inbox
import com.gpo.yoin.desktop.res.search_no_memories
import com.gpo.yoin.desktop.res.search_show_all
import com.gpo.yoin.shared.search.MatchStrength
import com.gpo.yoin.shared.search.SearchFilter
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.holds
import com.gpo.yoin.shared.search.leadingArtist
import com.gpo.yoin.desktop.shell.FailedState
import com.gpo.yoin.desktop.shell.Load
import com.gpo.yoin.desktop.shell.LoadingState
import com.gpo.yoin.desktop.shell.LocalMainWidth
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.SearchClearKey
import com.gpo.yoin.desktop.shell.SectionTitle
import com.gpo.yoin.desktop.shell.ShellLayout
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.menuLabels
import com.gpo.yoin.desktop.shell.trackMenu
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.gpo.yoin.desktop.app.latencyMark
import com.gpo.yoin.ui.component.formatTrackDurationMs
import org.jetbrains.compose.resources.stringResource

object ArtistTags {
    const val FOLLOW = "artist.follow"
    const val LATEST = "artist.latest"
    fun filter(f: com.gpo.yoin.shared.release.ReleaseKindFilter) = "artist.filter.${f.name}"
}

/**
 * An artist (Android `ArtistDetailScreen`): the head with Follow / Favorite where the service has it (Spotify: Follow /
 * Following, Your Library; Subsonic: Favorite / Favorited, a star; Apple Music: none — Android `Capability.FAVORITES`),
 * top songs, and the discography newest first with Android's kind filter (All / Albums / Singles & EPs / Compilations,
 * :shared `ReleaseKindFilter`, offered when two kinds or more are there).
 */
@Composable
fun ArtistPage(app: YoinApp, route: Route.Artist) {
    val (load, retry) = rememberDetailLoad<com.gpo.yoin.desktop.data.ArtistPage>(app, ItemKind.ARTIST, route.id)
    // YOI-61 phase 2: until the artist is read, the page stands on the item it was opened from (its head at once).
    val item = remember(route.id) { app.details.item(route.source, ItemKind.ARTIST, route.id) }
    val a = (load as? Load.Ready)?.value ?: item?.let { com.gpo.yoin.desktop.data.ArtistPage(it, emptyList()) }
    if (a == null) {
        if (load is Load.Failed) DetailFailedState(app, load.error, retry) else LoadingState()
        return
    }
    val pending = load !is Load.Ready
    val lib = app.library.value
    val playScope = androidx.compose.runtime.rememberCoroutineScope()
    var filter by androidx.compose.runtime.saveable.rememberSaveable(route.id) { mutableStateOf(com.gpo.yoin.shared.release.ReleaseKindFilter.All) }
    // Newest first, each explicit / clean pair once (Android `explicitTwinsKept`: the edition you rated or played more,
    // else the explicit one); the newest is tagged Latest.
    val storeNow by app.store.data.collectAsState()
    val releases = remember(a.albums, storeNow.plays, storeNow.albumScores, storeNow.albumRatings) {
        com.gpo.yoin.desktop.data.ArtistReleases.shown(a.albums, com.gpo.yoin.desktop.data.ArtistReleases.engagementIn(storeNow))
    }
    val latest = com.gpo.yoin.desktop.data.ArtistReleases.latestKey(releases)
    val offered = remember(releases) { com.gpo.yoin.shared.release.YoinReleaseMarks.offeredFilters(releases.mapNotNull { it.releaseKind }) }
    val shown = releases.filter { com.gpo.yoin.shared.release.YoinReleaseMarks.filterAccepts(filter, it.releaseKind) }
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 20.dp, end = 32.dp, top = 16.dp, bottom = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundKey(YoinSymbols.Back, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "Esc", size = 44.dp)
                Spacer(Modifier.width(12.dp))
                CoverImage(a.artist.coverUrl, Modifier.size(120.dp), CircleShape, requestSize = 240.dp, fallbackIcon = YoinSymbols.Artist)
                Column(Modifier.padding(start = 20.dp).weight(1f)) {
                    Text(
                        a.artist.title, color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.displaySmall.copy(fontFamily = GoogleSansFlexRoundedDisplay, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.latencyMark("page.content", a.artist.key),
                    )
                    // While the artist is read the count isn't known yet: the line keeps its place, empty.
                    Text(
                        if (pending) "" else stringResource(Res.string.n_albums, releases.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (lib != null && lib.favoriteItems && lib.source == route.source) {
                    ArtistFollowKey(app, a.artist)
                    Spacer(Modifier.width(12.dp))
                }
                PlayButton(stringResource(Res.string.album_play)) {
                    when {
                        pending -> playScope.launch { app.playItem(a.artist) }
                        a.topTracks.isNotEmpty() -> app.play(a.topTracks)
                        else -> a.albums.firstOrNull()?.let { app.open(it) }
                    }
                }
            }
            if (pending) {
                // The rest is being read: nothing for a moment, then a quiet ring; a failure says so in place.
                Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                    if (load is Load.Failed) FailedState(load.error, retry) else LoadingState()
                }
            } else {
                if (a.topTracks.isNotEmpty()) {
                    SectionTitle(stringResource(Res.string.artist_top), Modifier.padding(top = 28.dp, start = 12.dp, bottom = 8.dp))
                    SongRows(app, a.topTracks.take(10))
                }
                Row(Modifier.padding(top = 28.dp, start = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(stringResource(Res.string.artist_discography), Modifier.weight(1f))
                    if (offered.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            offered.forEach { f ->
                                Box(Modifier.testTag(ArtistTags.filter(f))) {
                                    Chip(
                                        stringResource(
                                            when (f) {
                                                com.gpo.yoin.shared.release.ReleaseKindFilter.All -> Res.string.artist_filter_all
                                                com.gpo.yoin.shared.release.ReleaseKindFilter.Albums -> Res.string.artist_filter_albums
                                                com.gpo.yoin.shared.release.ReleaseKindFilter.SinglesAndEps -> Res.string.artist_filter_singles
                                                com.gpo.yoin.shared.release.ReleaseKindFilter.Compilations -> Res.string.artist_filter_compilations
                                            },
                                        ),
                                        filter == f,
                                    ) { filter = f }
                                }
                            }
                        }
                    }
                }
                CoverGrid(app, shown, Modifier.padding(start = 12.dp), latestKey = latest)
            }
        }
        PageScrollbar(scroll)
    }
}

/**
 * Follow / Favorite (Android `ArtistFollowStar` with its label on a wide hero): the star, filled once on; optimistic, put
 * back with a toast when the service refuses. The state is the service's when it can tell (Spotify), else the artist's star.
 */
@Composable
private fun ArtistFollowKey(app: YoinApp, artist: LibraryItem) {
    val lib = app.library.value ?: return
    var on by remember(artist.key) { mutableStateOf(artist.starred) }
    LaunchedEffect(artist.key) { runCatching { lib.isFavorite(ItemKind.ARTIST, artist.id) }.getOrNull()?.let { on = it } }
    val spotify = artist.source == com.gpo.yoin.desktop.player.DesktopSource.SPOTIFY_CONNECT
    val label = stringResource(
        when {
            spotify && on -> Res.string.artist_following
            spotify -> Res.string.artist_follow
            on -> Res.string.artist_favorited
            else -> Res.string.artist_favorite
        },
    )
    val failed = stringResource(Res.string.artist_follow_failed)
    // Android's pop on a change (1.25 on, 1.15 off), back on the spatial spring.
    val pop = remember { androidx.compose.animation.core.Animatable(1f) }
    var changed by remember { mutableStateOf(0) }
    LaunchedEffect(changed) {
        if (changed == 0) return@LaunchedEffect
        if (com.gpo.yoin.desktop.ported.theme.YoinMotion.reduced) {
            pop.snapTo(1f)
            return@LaunchedEffect
        }
        pop.animateTo(if (on) 1.25f else 1.15f, com.gpo.yoin.desktop.ported.theme.YoinMotion.fastSpatialSpring())
        pop.animateTo(1f, com.gpo.yoin.desktop.ported.theme.YoinMotion.spatialSpring())
    }
    val scale = pop.value
    TonalPill(
        label, if (on) YoinSymbols.StarFilled else YoinSymbols.Star,
        Modifier.testTag(ArtistTags.FOLLOW).graphicsLayer { scaleX = scale; scaleY = scale },
        container = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        content = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        val next = !on
        on = next
        changed++
        app.launch {
            val ok = runCatching { lib.setFavorite(ItemKind.ARTIST, artist.id, next) }.isSuccess
            if (!ok) {
                on = !next
                app.showSnack(failed)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverGrid(
    app: YoinApp,
    items: List<LibraryItem>,
    modifier: Modifier = Modifier,
    size: Int = 112,
    /** The artist page's newest release: "Latest" in the accent before its year (Android `detail_artist_latest`). */
    latestKey: String? = null,
) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items.forEach { a ->
            val hover = remember { MutableInteractionSource() }
            Column(Modifier.width((size + 8).dp).itemGestures(app, a, hover)) {
                CellCover(a) { BackdropArtwork(a.coverUrl, a.kind, size = size.dp, letterName = a.letterName) }
                Text(a.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (latestKey != null && a.key == latestKey) {
                        Text(
                            stringResource(Res.string.artist_latest) + " · ",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.primary,
                            maxLines = 1, modifier = Modifier.testTag(ArtistTags.LATEST),
                        )
                    }
                    Text(
                        when (a.kind) {
                            ItemKind.ARTIST -> stringResource(Res.string.kind_artist)
                            ItemKind.ALBUM -> listOfNotNull(a.year?.toString(), a.subtitle).joinToString(" · ")
                            else -> a.subtitle.orEmpty()
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    RowEndMarks(a, showKind = true)
                }
            }
        }
    }
}

@Composable
fun SongRows(app: YoinApp, songs: List<TrackItem>, query: String? = null) {
    val labels = menuLabels()
    // Songs with a note of yours wear the note mark (Android `hasNote`), read as the set of noted keys only.
    val noted by remember(app) { app.store.data.map { d -> d.notes.filterValues { it.isNotEmpty() }.keys }.distinctUntilChanged() }
        .collectAsState(app.store.data.value.notes.filterValues { it.isNotEmpty() }.keys)
    Column {
        songs.forEachIndexed { i, t ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).menuTargetRing(app, t.key, RoundedCornerShape(10.dp))
                    .contextMenu({ app.openMenu(it) }) { at -> trackMenu(app, labels, at, t, songs, i) }
                    // A click plays (YOI-61: on the press; the double-click did the same, after a 300 ms wait).
                    .desktopClickable { app.play(songs, i) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(t.track.coverUrl, Modifier.size(44.dp), YoinArtworkShapes.Thumb, requestSize = 88.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(highlight(t.track.title, query), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (t.explicit) {
                            Spacer(Modifier.width(6.dp))
                            com.gpo.yoin.ui.component.ExplicitBadge(MaterialTheme.typography.bodyMedium)
                        }
                        if (t.key in noted) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                YoinSymbols.Note, stringResource(Res.string.search_noted),
                                Modifier.size(12.dp).testTag(SearchTags.noted(t.key)),
                                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                            )
                        }
                    }
                    Text(listOfNotNull(t.track.artist, t.track.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                t.track.durationMs?.let { Text(formatTrackDurationMs(it, hours = true), style = MaterialTheme.typography.labelMedium.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** [text] with the words [q] met lit, folded as :shared search folds them (Björk for "bjork", full-width for plain). */
@Composable
internal fun highlight(text: String, q: String?) = buildAnnotatedString {
    append(text)
    val range = highlightRange(text, q)
    if (!range.isEmpty()) addStyle(SpanStyle(color = MaterialTheme.colorScheme.primary), range.first, range.last + 1)
}

/** Where [q] meets [text] (original indexes), through :shared [SearchQuery]; empty when it doesn't. */
fun highlightRange(text: String, q: String?): IntRange {
    if (q.isNullOrBlank()) return IntRange.EMPTY
    return SearchQuery(q).match(text).originalRange
}

/**
 * Library search's matching, by :shared's rule for a row ([holds]: every word typed, in any order, across what the row
 * shows). A plain-ASCII query inside a plain-ASCII name skips the fold (YOI-61: the local hits paint on the next frame).
 */
internal class LocalMatch(raw: String) {
    private val s = raw.trim()
    private val ascii = s.all { it.code < 128 }
    private val query = SearchQuery(s)

    fun prefix(text: String): Boolean =
        (ascii && text.startsWith(s, ignoreCase = true)) || query.match(text).strength >= MatchStrength.Prefix

    fun contains(vararg texts: String?): Boolean =
        (ascii && texts.any { it != null && it.contains(s, ignoreCase = true) }) || query.holds(*texts)
}

/** How long Search waits after a keystroke before it asks the server (YOI-61: 250 → 120 ms; local hits render at 0 ms). */
const val SEARCH_DEBOUNCE_MS = 120L

/**
 * Instant 0 ms local search over the in-memory [LibraryContents] (YOI-61 phase 4): prefix matches rank ahead of
 * substring matches so typing paints results on the very next frame while the server query runs in the background.
 */
fun localSearch(query: String, contents: LibraryContents?): SearchHits {
    val s = query.trim()
    if (s.isEmpty() || contents == null) return SearchHits()
    val m = LocalMatch(s)
    fun rankItems(items: List<LibraryItem>, limit: Int): List<LibraryItem> {
        if (items.isEmpty()) return emptyList()
        val prefix = ArrayList<LibraryItem>()
        val contains = ArrayList<LibraryItem>()
        for (it in items) {
            when {
                m.prefix(it.title) -> prefix += it
                m.contains(it.title, it.subtitle) -> contains += it
            }
            if (prefix.size >= limit) break
        }
        return if (prefix.size >= limit) prefix.take(limit) else (prefix + contains).take(limit)
    }
    fun rankSongs(songs: List<TrackItem>, limit: Int): List<TrackItem> {
        if (songs.isEmpty()) return emptyList()
        val prefix = ArrayList<TrackItem>()
        val contains = ArrayList<TrackItem>()
        for (t in songs) {
            val tr = t.track
            when {
                m.prefix(tr.title) -> prefix += t
                m.contains(tr.title, tr.artist, tr.album) -> contains += t
            }
            if (prefix.size >= limit) break
        }
        return if (prefix.size >= limit) prefix.take(limit) else (prefix + contains).take(limit)
    }
    return SearchHits(
        songs = rankSongs(contents.songs, 20),
        albums = rankItems(contents.albums, 20),
        artists = rankItems(contents.artists, 8),
        playlists = rankItems(contents.playlists, 12),
    )
}

/** Merges instant [local] hits with server [remote] hits without duplicates (remote ranking first when present). */
fun mergeSearchHits(local: SearchHits, remote: SearchHits): SearchHits {
    if (remote.isEmpty) return local
    if (local.isEmpty) return remote
    return SearchHits(
        songs = (remote.songs + local.songs).distinctBy { it.key },
        albums = (remote.albums + local.albums).distinctBy { it.key },
        artists = (remote.artists + local.artists).distinctBy { it.key },
        playlists = (remote.playlists + local.playlists).distinctBy { it.key },
    )
}

/**
 * Search (prototype dkSearch): the top row's field drives it (or this page's own field when the row only
 * has the round search key); Android's type chips (All, Songs, Albums, Memories, Artists, Playlists), then best match,
 * songs, what the Inbox keeps (YOI-97: the one search, the Inbox has none of its own), your notes and memories, albums,
 * artists, playlists.
 *
 * YOI-61 phase 4: matches the in-memory [LibraryContents] synchronously at 0 ms on every keystroke, then
 * seamlessly merges server results once the debounced remote search returns. YOI-81: notes and memories are :shared's
 * search over every account's memory ledger ([searchMemories]: song and album notes, reviews, Memory titles, folded the
 * same as on Android and iOS), also at 0 ms, and each one opens where it was written ([openSearchHit]).
 */
@Composable
fun SearchPage(app: YoinApp, m: ShellLayout.Metrics) {
    val q = app.searchQuery
    val trimmed = q.trim()
    var debounced by remember { mutableStateOf(trimmed) }
    val filters = remember { desktopSearchFilters() }
    // Kept with the page's place, so Back from a result comes back to the chip it was opened under.
    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(SearchFilter.All) }
    // Keep the in-memory library warm so local search answers on frame 0 even before opening Library.
    LaunchedEffect(app.libraryEpoch) { app.libraryFeed.open() }
    LaunchedEffect(trimmed) {
        if (trimmed.isEmpty()) {
            debounced = ""
        } else {
            delay(SEARCH_DEBOUNCE_MS)
            debounced = trimmed
        }
    }
    val feed by app.libraryFeed.state.collectAsState()
    val store by app.store.data.collectAsState()
    val localHits = remember(trimmed, feed.contents) { localSearch(trimmed, feed.contents) }
    val ledger = rememberMemoryLedger(app)
    val aiTitles = remember(store.memoryCopies) { memoryAiTitles(store) }
    val activeId = store.activeAccount?.id
    // The Inbox's entries that hold the query (in memory, at 0 ms like the local library).
    val inboxHits = remember(trimmed, store.inbox) { inboxSearchHits(store.inbox, trimmed) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        if (m.search == ShellLayout.Search.ICON) {
            var focused by remember { mutableStateOf(false) }
            com.gpo.yoin.desktop.shell.ReleaseSearchField(app) { focused }
            Row(
                Modifier.padding(start = 32.dp, end = 32.dp, top = 20.dp).fillMaxWidth().height(52.dp).clip(YoinShapeTokens.Full)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.padding(start = 12.dp).weight(1f)) {
                    if (q.isEmpty()) Text(stringResource(Res.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    BasicTextField(
                        q, { app.search(it) }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().focusRequester(app.searchFocus).onFocusChanged { focused = it.isFocused; app.typing = it.isFocused }
                            .escLeavesSearch(app, focusManager),
                    )
                }
                SearchClearKey(q, app.searchFocus, size = 36.dp) { app.search("") }
            }
            // Search opens ready to type; back from a result, Space and the arrows stay the player's.
            var opened by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                if (!opened || app.searchFocusWanted) runCatching { app.searchFocus.requestFocus() }
                opened = true
                app.searchFocusWanted = false
            }
        }
        if (trimmed.isEmpty()) return@Column
        SearchFilterChips(filters, filter, Modifier.padding(start = 32.dp, end = 32.dp, top = 16.dp)) { filter = it }
        // One per library, so another account (or an emptied field) never shows the last one's rows; kept by the app, so
        // Back from a result finds every page read.
        val library = remember(app.libraryEpoch) { app.library.value }
        val service = remember(library) { app.serviceSearch(library, trimmed) }
        LaunchedEffect(service, app.libraryEpoch, debounced, service.attempt) { service.ask(debounced, app.libraryEpoch to service.attempt) }
        val retry: () -> Unit = service::tryAgain
        val answer = service.answer
        val failure = service.failure
        // The library's own hits on the keystroke's frame, with the service's last answer until its next one is in.
        val merged = remember(trimmed, localHits, answer, service.paged) { shownSearchHits(trimmed, localHits, answer, service.paged) }
        // What the chip lists of the service's rows (Memories none of them); the notes and memories are laid out
        // against what All shows, so a note on a listed song joins it.
        val r = remember(merged, filter) { merged.shownFor(filter) }
        val allRows = remember(merged) { merged.shownFor(SearchFilter.All) }
        val memoryTiles = remember(trimmed, allRows, ledger, aiTitles, activeId) {
            searchMemories(trimmed, allRows, ledger.orEmpty(), aiTitles, activeId).memories
        }
        val showMemories = filter == SearchFilter.All || filter == SearchFilter.Memories
        val showInbox = filter == SearchFilter.All && inboxHits.isNotEmpty()
        val hasAny = !r.isEmpty || (showMemories && memoryTiles.isNotEmpty()) || showInbox
        val stillLoading = if (filter == SearchFilter.Memories) ledger == null else answer?.query != trimmed
        when {
            !hasAny && filter != SearchFilter.Memories && failure != null -> FailedState(failure, retry)
            !hasAny && stillLoading -> LoadingState()
            !hasAny -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (filter == SearchFilter.Memories) stringResource(Res.string.search_no_memories) else stringResource(Res.string.search_no_results, trimmed),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Column
            }
            else -> {
                val scroll = rememberScrollState()
                // Other words start at the top; back from a result, the list is where it was.
                var listed by remember { mutableStateOf(trimmed) }
                LaunchedEffect(trimmed) {
                    if (listed != trimmed) {
                        listed = trimmed
                        scroll.scrollTo(0)
                    }
                }
                val paged = filter.itemKind()
                if (paged != null) SearchPaging(service, trimmed, paged, scroll)
                val hitCount = r.songs.size + r.albums.size + r.artists.size + r.playlists.size + (if (showMemories) memoryTiles.size else 0) +
                    (if (showInbox) inboxHits.size else 0)
                Box(Modifier.fillMaxSize().latencyMark("search.results", "$trimmed:$hitCount").pressEndsTyping(app, focusManager)) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    // The service's part is missing: what is listed is only what's kept here.
                    if (failure != null && filter != SearchFilter.Memories) SearchFailedLine(failure, retry, Modifier.padding(start = 12.dp))
                    when (filter) {
                        SearchFilter.All -> SearchAll(app, r, trimmed, memoryTiles, allRows, activeId, inboxHits) { filter = SearchFilter.Memories }
                        SearchFilter.Songs -> SongRows(app, r.songs, trimmed)
                        SearchFilter.Memories -> MemoryHitRows(app, memoryTiles, allRows, activeId, Modifier.padding(horizontal = 12.dp))
                        SearchFilter.Albums, SearchFilter.Artists, SearchFilter.Playlists ->
                            CoverGrid(app, r.albums + r.artists + r.playlists, Modifier.padding(start = 12.dp), size = 112)
                    }
                    if (paged != null) SearchPagingFooter(service, paged)
                }
                PageScrollbar(scroll)
                }
            }
        }
    }
}

/** How many notes and memories All shows before "Show all" (the Memories chip lists every one). */
const val SEARCH_ALL_MEMORIES = 6

/**
 * The All list: best match and songs side by side (one over the other on a page under [ShellLayout.SEARCH_SIDE_BY_SIDE]),
 * your notes and memories, then albums, artists and playlists.
 */
@Composable
private fun SearchAll(
    app: YoinApp,
    r: SearchHits,
    trimmed: String,
    memoryTiles: List<com.gpo.yoin.shared.search.SearchPageTile>,
    rows: SearchHits,
    activeId: String?,
    inboxHits: List<com.gpo.yoin.desktop.data.InboxEntryRecord>,
    onShowAllMemories: () -> Unit,
) {
    // The artist typed in full leads (:shared's rule); the card has no form for a song, whose list is beside it.
    val best = remember(r, trimmed) {
        SearchQuery(trimmed).leadingArtist(r.serviceRows())?.let(r.artists::getOrNull) ?: r.albums.firstOrNull() ?: r.artists.firstOrNull()
    }
    if (LocalMainWidth.current >= ShellLayout.SEARCH_SIDE_BY_SIDE) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            best?.let { BestMatch(app, it, Modifier.width(360.dp)) }
            if (r.songs.isNotEmpty()) SongHits(app, r.songs, trimmed, Modifier.weight(1f))
        }
    } else {
        best?.let { BestMatch(app, it) }
        if (r.songs.isNotEmpty()) SongHits(app, r.songs, trimmed)
    }
    if (inboxHits.isNotEmpty()) {
        // The Inbox has no chip: Show all lists the rest here.
        var inboxAll by remember(trimmed) { mutableStateOf(false) }
        Column {
            SectionTitle(
                stringResource(Res.string.search_inbox), Modifier.padding(start = 12.dp, bottom = 8.dp),
                trailing = if (!inboxAll && inboxHits.size > SEARCH_ALL_INBOX) {
                    {
                        Text(
                            stringResource(Res.string.search_show_all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clip(YoinShapeTokens.Full).testTag(SearchTags.SHOW_ALL_INBOX)
                                .desktopClickable(role = androidx.compose.ui.semantics.Role.Button, focusShape = YoinShapeTokens.Full) { inboxAll = true }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                } else null,
            )
            InboxHitRows(app, if (inboxAll) inboxHits else inboxHits.take(SEARCH_ALL_INBOX), trimmed, Modifier.padding(horizontal = 12.dp))
        }
    }
    if (memoryTiles.isNotEmpty()) {
        Column {
            SectionTitle(
                stringResource(Res.string.search_notes), Modifier.padding(start = 12.dp, bottom = 8.dp),
                trailing = if (memoryTiles.size > SEARCH_ALL_MEMORIES) {
                    {
                        Text(
                            stringResource(Res.string.search_show_all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clip(YoinShapeTokens.Full).testTag(SearchTags.SHOW_ALL_MEMORIES)
                                .desktopClickable(role = androidx.compose.ui.semantics.Role.Button, focusShape = YoinShapeTokens.Full, onClick = onShowAllMemories)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                } else null,
            )
            MemoryHitRows(app, memoryTiles.take(SEARCH_ALL_MEMORIES), rows, activeId, Modifier.padding(horizontal = 12.dp))
        }
    }
    listOf(Res.string.filter_albums to r.albums, Res.string.filter_artists to r.artists, Res.string.filter_playlists to r.playlists).forEach { (t, list) ->
        if (list.isNotEmpty()) {
            Column {
                SectionTitle(stringResource(t), Modifier.padding(start = 12.dp, bottom = 10.dp))
                CoverGrid(app, list, Modifier.padding(start = 12.dp), size = 100)
            }
        }
    }
}

/** All's best match: an album or an artist on a card. */
@Composable
private fun BestMatch(app: YoinApp, b: LibraryItem, modifier: Modifier = Modifier) {
    val hover = remember { MutableInteractionSource() }
    Column(modifier) {
        SectionTitle(stringResource(Res.string.search_best), Modifier.padding(start = 12.dp, bottom = 8.dp))
        Row(
            Modifier.fillMaxWidth().height(150.dp).clip(YoinContainerShapes.Panel).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .itemGestures(app, b, hover).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CellCover(b) { BackdropArtwork(b.coverUrl, b.kind, size = 108.dp) }
            Column(Modifier.padding(start = 16.dp)) {
                Text(b.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(stringResource(if (b.kind == ItemKind.ARTIST) Res.string.kind_artist else Res.string.kind_album), b.subtitle, b.year?.toString()).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** All's first songs. */
@Composable
private fun SongHits(app: YoinApp, songs: List<TrackItem>, query: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(Res.string.filter_songs), Modifier.padding(start = 12.dp, bottom = 8.dp))
        SongRows(app, songs.take(6), query)
    }
}
