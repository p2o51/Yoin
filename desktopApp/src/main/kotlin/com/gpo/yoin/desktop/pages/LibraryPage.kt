package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.shell.menuTargetRing
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.LibraryContents
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.gpo.yoin.desktop.res.library_albums_so_far
import com.gpo.yoin.desktop.res.library_more_songs_failed
import com.gpo.yoin.desktop.res.library_update_failed
import com.gpo.yoin.desktop.res.library_updating
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.formatTrackDuration
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.filter_albums
import com.gpo.yoin.desktop.res.filter_all
import com.gpo.yoin.desktop.res.filter_artists
import com.gpo.yoin.desktop.res.filter_favorites
import com.gpo.yoin.desktop.res.filter_playlists
import com.gpo.yoin.desktop.res.filter_songs
import com.gpo.yoin.desktop.res.library_empty
import com.gpo.yoin.desktop.res.library_search
import com.gpo.yoin.desktop.res.library_sort_az
import com.gpo.yoin.desktop.res.library_sort_recent
import com.gpo.yoin.desktop.res.library_title
import com.gpo.yoin.desktop.shell.Chip
import com.gpo.yoin.desktop.shell.FailedState
import com.gpo.yoin.desktop.shell.Load
import com.gpo.yoin.desktop.shell.LoadingState
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.menuLabels
import com.gpo.yoin.desktop.shell.trackMenu
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

enum class LibraryFilter { ALL, PLAYLISTS, ARTISTS, ALBUMS, SONGS, FAVORITES }

/**
 * The cells a filter shows over one collection (Android LibraryCollection: a chip is a filter over All,
 * cells keep their keys across filters). [recentFirst] orders by the last play, else A–Z.
 */
fun libraryCells(c: LibraryContents, filter: LibraryFilter, query: String, recentFirst: Boolean): List<LibraryItem> {
    val rank = c.recent.withIndex().associate { (i, it) -> it.key to i }
    fun List<LibraryItem>.ordered() = if (recentFirst) sortedWith(compareBy({ rank[it.key] ?: Int.MAX_VALUE }, { it.title.lowercase() })) else sortedBy { it.title.lowercase() }
    val base = when (filter) {
        LibraryFilter.ALL -> (c.playlists + c.albums + c.artists).ordered()
        LibraryFilter.PLAYLISTS -> c.playlists.ordered()
        LibraryFilter.ARTISTS -> c.artists.sortedBy { it.title.lowercase() }
        LibraryFilter.ALBUMS -> c.albums.ordered()
        LibraryFilter.FAVORITES -> c.favorites.artists + c.favorites.albums
        LibraryFilter.SONGS -> emptyList()
    }
    val q = query.trim()
    return if (q.isEmpty()) base else base.filter { it.title.contains(q, true) || it.subtitle?.contains(q, true) == true }
}

/**
 * Library (prototype dkLibrary / Android LibraryCollection): one grid, chips as filters, a search field and the order.
 * The lists come from [com.gpo.yoin.desktop.app.LibraryFeed]: what was kept shows at once (this run's, or the snapshot
 * from the last launch) and is read again in the background only when stale; a first read shows the albums as they
 * arrive. Songs page on as the list nears its end.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryPage(app: YoinApp) {
    LibraryBench.pageOpened()
    val view by app.libraryFeed.state.collectAsState()
    LaunchedEffect(app.libraryEpoch) { app.libraryFeed.open() }
    val savedFilter = remember { app.store.data.value.settings.libraryFilter }
    var filter by remember { mutableStateOf(runCatching { LibraryFilter.valueOf(savedFilter) }.getOrDefault(LibraryFilter.ALL)) }
    var query by remember { mutableStateOf("") }
    var recentFirst by remember { mutableStateOf(true) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 24.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.library_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.width(20.dp))
            Row(
                Modifier.width(260.dp).height(40.dp).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.padding(start = 8.dp).weight(1f)) {
                    if (query.isEmpty()) Text(stringResource(Res.string.library_search), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().onFocusChanged { app.typing = it.isFocused },
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            LibraryStatus(view, Modifier.weight(1f))
        }
        Row(Modifier.padding(start = 32.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LibraryFilter.entries.forEach { f ->
                Chip(
                    stringResource(
                        when (f) {
                            LibraryFilter.ALL -> Res.string.filter_all
                            LibraryFilter.PLAYLISTS -> Res.string.filter_playlists
                            LibraryFilter.ARTISTS -> Res.string.filter_artists
                            LibraryFilter.ALBUMS -> Res.string.filter_albums
                            LibraryFilter.SONGS -> Res.string.filter_songs
                            LibraryFilter.FAVORITES -> Res.string.filter_favorites
                        },
                    ),
                    filter == f,
                ) {
                    filter = f
                    app.store.settings { it.copy(libraryFilter = f.name) }
                }
            }
            Spacer(Modifier.width(12.dp))
            Row(
                Modifier.clip(YoinShapeTokens.Full).pointerHoverIcon(PointerIcon.Hand).combinedClickable { recentFirst = !recentFirst }.padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Sort, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(if (recentFirst) Res.string.library_sort_recent else Res.string.library_sort_az),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        val c = view.contents
        when {
            c == null && view.error != null -> FailedState(view.error!!, { app.libraryFeed.reload() })
            c == null -> LoadingState()
            else -> {
                // Sorted and filtered once per change (20,000 albums), not on every recomposition.
                val hiddenPlaylists = app.hiddenPlaylists.toSet()
                val cells = remember(c, filter, query, recentFirst, hiddenPlaylists) {
                    if (filter == LibraryFilter.SONGS) {
                        emptyList()
                    } else {
                        // A playlist being deleted here leaves at once (Mac 0.8 WP12; renames reach the kept list).
                        val kept = if (hiddenPlaylists.isEmpty()) c else c.copy(playlists = c.playlists.filterNot { it.id in hiddenPlaylists })
                        libraryCells(kept, filter, query, recentFirst)
                    }
                }
                val songs = remember(c, filter, query) {
                    val base = when (filter) {
                        LibraryFilter.SONGS -> c.songs
                        LibraryFilter.FAVORITES -> c.favorites.songs
                        else -> emptyList()
                    }
                    if (query.isBlank()) base else base.filter { it.track.title.contains(query, true) || it.track.artist.contains(query, true) }
                }
                val paging = filter == LibraryFilter.SONGS && query.isBlank()
                CollectionGrid(
                    app, cells, songs,
                    onNearEnd = if (paging && !view.songsEnd) ({ app.libraryFeed.loadMoreSongs() }) else null,
                    footer = when {
                        !paging -> null
                        view.songsError != null -> LibraryFooter.FAILED
                        view.songsLoading || (!view.songsEnd && view.refreshing) -> LibraryFooter.LOADING
                        else -> null
                    },
                    benchKey = filter,
                    pageAgain = view.refreshing to view.songsLoading,
                )
            }
        }
    }
}

/** The quiet line beside the search field: updating, a failed update over the kept lists, or albums so far. */
@Composable
private fun LibraryStatus(view: com.gpo.yoin.desktop.app.LibraryView, modifier: Modifier = Modifier) {
    val text = when {
        view.albumsSoFar > 0 -> stringResource(Res.string.library_albums_so_far, "%,d".format(view.albumsSoFar))
        view.refreshing && view.contents != null -> stringResource(Res.string.library_updating)
        view.error != null && view.contents != null -> stringResource(Res.string.library_update_failed)
        else -> null
    } ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (view.refreshing) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

enum class LibraryFooter { LOADING, FAILED }

@Composable
private fun CollectionGrid(
    app: YoinApp,
    cells: List<LibraryItem>,
    songs: List<TrackItem>,
    onNearEnd: (() -> Unit)? = null,
    footer: LibraryFooter? = null,
    benchKey: Any? = null,
    /** Changes when a read ends (the feed refreshed, a page landed): still near the end, the next page is asked for. */
    pageAgain: Any? = null,
) {
    val labels = menuLabels()
    val grid = rememberLazyGridState()
    val nearEnd by rememberUpdatedState(onNearEnd)
    // The Songs view pages on: 40 rows before the end, the next page is asked for.
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.let { (it.visibleItemsInfo.lastOrNull()?.index ?: 0) >= it.totalItemsCount - 40 } }
            .collect { near -> if (near) nearEnd?.invoke() }
    }
    LaunchedEffect(songs.size, onNearEnd != null, pageAgain) {
        val info = grid.layoutInfo
        if ((info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 40) nearEnd?.invoke()
    }
    LibraryBench.Attach(app, grid, benchKey)
    if (cells.isEmpty() && songs.isEmpty() && footer == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(Res.string.library_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyVerticalGrid(
        GridCells.Adaptive(116.dp),
        state = grid,
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(cells, key = { it.key }) { a ->
            Column(Modifier.animateItem().itemGestures(app, a)) {
                CoverImage(
                    a.coverUrl, Modifier.fillMaxWidth().aspectRatioSquare(),
                    if (a.kind == ItemKind.ARTIST) CircleShape else YoinArtworkShapes.Cover, requestSize = 240.dp,
                    fallbackIcon = when (a.kind) {
                        ItemKind.ARTIST -> YoinSymbols.Artist
                        ItemKind.PLAYLIST -> YoinSymbols.Playlist
                        else -> YoinSymbols.Album
                    },
                )
                Text(a.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                if (a.kind != ItemKind.ARTIST) Text(a.subtitle.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        items(songs.size, key = { i -> "s:" + songs[i].key }, span = { GridItemSpan(maxLineSpan) }) { i ->
            val t = songs[i]
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).menuTargetRing(app, t.key, RoundedCornerShape(10.dp)).pointerHoverIcon(PointerIcon.Hand)
                    .contextMenu({ app.openMenu(it) }) { at -> trackMenu(app, labels, at, t, songs, i) }
                    .combinedClickableCompat(onDouble = { app.play(songs, i, songsContext(songs)) }) { app.play(songs, i, songsContext(songs)) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(t.track.coverUrl, Modifier.size(44.dp), YoinArtworkShapes.Thumb, requestSize = 88.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(t.track.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(t.track.artist, t.track.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                t.track.durationMs?.let { Text(formatTrackDuration(it), style = MaterialTheme.typography.labelMedium.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (footer != null) {
            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
                    when (footer) {
                        LibraryFooter.LOADING -> androidx.compose.material3.CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        LibraryFooter.FAILED -> Text(
                            stringResource(Res.string.library_more_songs_failed),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clip(YoinShapeTokens.Full).pointerHoverIcon(PointerIcon.Hand)
                                .combinedClickable { app.libraryFeed.retrySongs() }.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

fun Modifier.aspectRatioSquare() = aspectRatio(1f)

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onDouble: () -> Unit, onClick: () -> Unit) = combinedClickable(onDoubleClick = onDouble, onClick = onClick)

/** Library › Songs on Spotify is Liked Songs: it plays as that context there (Android `ActivityContext.LikedSongs`). */
private fun songsContext(songs: List<com.gpo.yoin.desktop.data.TrackItem>): com.gpo.yoin.desktop.player.PlayContext? =
    if (songs.firstOrNull()?.track?.source == com.gpo.yoin.desktop.player.DesktopSource.SPOTIFY_CONNECT) com.gpo.yoin.desktop.player.PlayContext.LikedSongs else null
