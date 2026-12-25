package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.res.library_index_month_pattern
import com.gpo.yoin.desktop.res.library_index_short_month_pattern
import com.gpo.yoin.desktop.res.library_recents_not_opened
import com.gpo.yoin.desktop.res.library_recents_this_month
import com.gpo.yoin.desktop.res.library_recents_this_week
import com.gpo.yoin.desktop.res.library_recents_today
import com.gpo.yoin.desktop.shell.itemPlacement
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.desktop.shell.ClickFire
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.menuTargetRing
import com.gpo.yoin.desktop.shell.reportsTyping
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.gpo.yoin.desktop.res.library_albums_so_far
import com.gpo.yoin.desktop.res.library_more_songs_failed
import com.gpo.yoin.desktop.res.library_update_failed
import com.gpo.yoin.desktop.res.library_updating
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.GoogleSansFlexRoundedDisplay
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.desktop.res.*
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.data.itemKey
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.SearchClearKey
import com.gpo.yoin.desktop.shell.popAnchor
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.ui.component.ExplicitBadge
import com.gpo.yoin.ui.component.RowEndBadges
import com.gpo.yoin.ui.component.coverKindTag
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.pluralStringResource
import com.gpo.yoin.desktop.res.filter_albums
import com.gpo.yoin.desktop.res.filter_all
import com.gpo.yoin.desktop.res.filter_artists
import com.gpo.yoin.desktop.res.filter_favorites
import com.gpo.yoin.desktop.res.filter_downloaded
import com.gpo.yoin.desktop.offline.downloadAccount
import com.gpo.yoin.desktop.res.filter_playlists
import com.gpo.yoin.desktop.res.filter_songs
import com.gpo.yoin.desktop.res.library_empty
import com.gpo.yoin.desktop.res.library_search
import com.gpo.yoin.desktop.res.library_title
import com.gpo.yoin.desktop.shell.TabChip
import com.gpo.yoin.desktop.shell.FailedState
import com.gpo.yoin.desktop.shell.Load
import com.gpo.yoin.desktop.shell.LoadingState
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.menuLabels
import com.gpo.yoin.desktop.shell.trackMenu
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.formatTrackDurationMs
import org.jetbrains.compose.resources.stringResource

enum class LibraryFilter {
    INBOX, ALL, PLAYLISTS, ARTISTS, ALBUMS, SONGS, FAVORITES,

    /** What the account downloaded (`offline/DownloadUi.kt`): only where it can download. */
    DOWNLOADED,
    ;

    /** The view lists the library (search, sort, layout): not the Inbox or Downloaded, which have their own. */
    val listsLibrary: Boolean get() = this != INBOX && this != DOWNLOADED
}

/** Test tags of the Library page. */
object LibraryTags {
    const val SORT = "library.sort"
    const val LAYOUT = "library.layout"
    const val GRID = "library.grid"
    const val EXIT_FULL_SCREEN = "library.exitFullScreen"
    fun chip(f: LibraryFilter) = "library.chip.${f.name}"
    fun cell(key: String) = "library.cell.$key"
}

/**
 * The cells a filter shows over one collection (Android LibraryCollection: a chip is a filter over All, cells keep their
 * keys across filters), in [sort]'s order (Android `LibrarySorter`; the service's order without one).
 */
fun libraryCells(
    c: LibraryContents,
    filter: LibraryFilter,
    query: String,
    sort: LibrarySort?,
    lastSeen: Map<String, Long> = emptyMap(),
    ignoreArticles: Boolean = false,
): List<LibraryItem> {
    val base = when (filter) {
        LibraryFilter.ALL -> c.playlists + c.albums + c.artists
        LibraryFilter.PLAYLISTS -> c.playlists
        LibraryFilter.ARTISTS -> c.artists
        LibraryFilter.ALBUMS -> c.albums
        LibraryFilter.FAVORITES -> c.favorites.artists + c.favorites.albums
        LibraryFilter.SONGS, LibraryFilter.INBOX, LibraryFilter.DOWNLOADED -> emptyList()
    }
    val q = query.trim()
    val match = LocalMatch(q)
    val shown = if (q.isEmpty()) base else base.filter { match.contains(it.title, it.subtitle) }
    return if (sort == null) shown else LibrarySorting.sorted(shown, sort, lastSeen, ignoreArticles)
}

@Composable
private fun filterLabel(f: LibraryFilter) = stringResource(
    when (f) {
        LibraryFilter.INBOX -> Res.string.inbox_tab
        LibraryFilter.ALL -> Res.string.filter_all
        LibraryFilter.PLAYLISTS -> Res.string.filter_playlists
        LibraryFilter.ARTISTS -> Res.string.filter_artists
        LibraryFilter.ALBUMS -> Res.string.filter_albums
        LibraryFilter.SONGS -> Res.string.filter_songs
        LibraryFilter.FAVORITES -> Res.string.filter_favorites
        LibraryFilter.DOWNLOADED -> Res.string.filter_downloaded
    },
)

@Composable
fun librarySortLabel(s: LibrarySort) = stringResource(
    when (s) {
        LibrarySort.Recents -> Res.string.library_sort_recents
        LibrarySort.RecentlyAdded -> Res.string.library_sort_recently_added
        LibrarySort.Alphabetical -> Res.string.library_sort_alphabetical
        LibrarySort.Creator -> Res.string.library_sort_creator
    },
)

/**
 * Library (prototype dkLibrary / Android LibraryCollection): Inbox first, then the filter chips over one collection, a
 * search field, Android's sort (Recents / Recently added / Alphabetical / Creator, per view and account) and the grid / list
 * switch (one for every view). The lists come from [com.gpo.yoin.desktop.app.LibraryFeed]: what was kept shows at once (this
 * run's, or the snapshot from the last launch) and is read again in the background only when stale; a first read shows the
 * albums as they arrive. Songs page on as the list nears its end.
 */
private data class LibraryStoreSlice(
    val activeAccountId: String?,
    val libraryLayout: String,
    val librarySortName: String?,
    val libraryOpens: Map<String, Long>,
    val plays: List<com.gpo.yoin.desktop.data.PlayRecord>,
)

/**
 * The one Library's full screen (YOI-93): the Library panel filling the content area. [onExitFullScreen] puts a key at
 * the head's end that gives the page back (⌘2).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryPage(app: YoinApp, onExitFullScreen: (() -> Unit)? = null) {
    LibraryBench.pageOpened()
    val view by app.libraryFeed.state.collectAsState()
    LaunchedEffect(app.libraryEpoch) { app.libraryFeed.open() }
    val savedFilter = remember { app.store.data.value.settings.libraryFilter }
    var filter by remember { mutableStateOf(runCatching { LibraryFilter.valueOf(savedFilter) }.getOrDefault(LibraryFilter.ALL)) }
    // Downloaded is there for an account that downloads (Navidrome / Subsonic); another account goes back to All.
    val canDownload = app.downloadAccount() != null
    LaunchedEffect(canDownload) { if (!canDownload && filter == LibraryFilter.DOWNLOADED) filter = LibraryFilter.ALL }
    // YOI-61 phase 4: narrow store subscription so volume / panel / unrelated edits don't recompose Library;
    // only collect libraryOpens/plays when Recents sort actually reads them.
    val slice by remember(app, filter) {
        app.store.data.map { d ->
            val sortKey = "${d.activeAccount?.id}/${filter.name}"
            LibraryStoreSlice(
                activeAccountId = d.activeAccount?.id,
                libraryLayout = d.settings.libraryLayout,
                librarySortName = d.settings.librarySorts[sortKey],
                libraryOpens = d.libraryOpens,
                plays = d.plays,
            )
        }.distinctUntilChanged()
    }.collectAsState(
        app.store.data.value.let { d ->
            val sortKey = "${d.activeAccount?.id}/${filter.name}"
            LibraryStoreSlice(d.activeAccount?.id, d.settings.libraryLayout, d.settings.librarySorts[sortKey], d.libraryOpens, d.plays)
        },
    )
    // Kept while a page opened from here covers the Library; each account's own.
    var query by key(slice.activeAccountId) { rememberSaveable { mutableStateOf("") } }
    val typed = query.trim()
    val finding = if (filter == LibraryFilter.SONGS) typed else ""
    LaunchedEffect(finding, app.libraryEpoch) {
        if (finding.isNotEmpty()) delay(SEARCH_DEBOUNCE_MS)
        app.libraryFeed.findSongs(finding)
    }
    val layout = remember(slice.libraryLayout) { runCatching { LibraryLayout.valueOf(slice.libraryLayout) }.getOrDefault(LibraryLayout.Grid) }
    val source = app.library.value?.source
    val (albumsDated, playlistsDated) = LibrarySorting.dated(source)
    val offered = LibrarySorting.options(filter, albumsDated, playlistsDated)
    val sortKey = "${slice.activeAccountId}/${filter.name}"
    val sort = LibrarySorting.resolve(slice.librarySortName, offered)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 24.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.library_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = GoogleSansFlexRoundedDisplay, fontWeight = FontWeight.SemiBold))
            Spacer(Modifier.width(20.dp))
            if (filter.listsLibrary) {
                val field = remember { FocusRequester() }
                Row(
                    Modifier.width(260.dp).height(40.dp).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(YoinSymbols.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(Modifier.padding(start = 8.dp).weight(1f)) {
                        if (query.isEmpty()) Text(stringResource(Res.string.library_search), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BasicTextField(
                            query, { query = it }, singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth().focusRequester(field).reportsTyping(app),
                        )
                    }
                    SearchClearKey(query, field) { query = "" }
                }
                Spacer(Modifier.width(16.dp))
            }
            // The status line takes the rest of the row (it may be empty), so the collapse key keeps the row's end.
            Box(Modifier.weight(1f)) { LibraryStatus(view) }
            if (onExitFullScreen != null) {
                RoundKey(
                    YoinSymbols.CloseFullscreen, stringResource(Res.string.library_exit_full_screen), onExitFullScreen,
                    modifier = Modifier.testTag(LibraryTags.EXIT_FULL_SCREEN), keys = "${com.gpo.yoin.desktop.shell.CMD} 2", size = 36.dp, iconSize = 18.dp,
                    fire = ClickFire.Press,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 32.dp, end = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Downloaded only where the account can download.
                LibraryFilter.entries.filter { it != LibraryFilter.DOWNLOADED || canDownload }.forEach { f ->
                    Box(Modifier.testTag(LibraryTags.chip(f))) {
                        TabChip(filterLabel(f), filter == f) {
                            filter = f
                            app.store.settings { it.copy(libraryFilter = f.name) }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (filter.listsLibrary) {
                // Android's sort row: the order (a menu of the view's options, the current one checked), then the layout switch.
                if (offered.size >= 2 && sort != null) {
                    val labels = LibrarySort.entries.associateWith { librarySortLabel(it) }
                    val sortLabel = stringResource(Res.string.library_sort_action)
                    Row(
                        Modifier.popAnchor(app, Anchors.LIBRARY_SORT).testTag(LibraryTags.SORT).clip(YoinShapeTokens.Full).pointerHoverIcon(PointerIcon.Hand)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = sortLabel) {
                                app.openMenu(
                                    com.gpo.yoin.desktop.shell.MenuSpec(
                                        androidx.compose.ui.geometry.Offset.Zero, null,
                                        listOf(offered.map { o ->
                                            com.gpo.yoin.desktop.shell.MenuAction(null, labels.getValue(o), checked = o == sort) {
                                                app.store.settings { it.copy(librarySorts = it.librarySorts + (sortKey to o.name)) }
                                            }
                                        }),
                                        anchor = Anchors.LIBRARY_SORT, width = 220.dp,
                                    ),
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(YoinSymbols.Sort, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(labels.getValue(sort), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                val next = if (layout == LibraryLayout.Grid) LibraryLayout.List else LibraryLayout.Grid
                RoundKey(
                    if (layout == LibraryLayout.Grid) YoinSymbols.ViewList else YoinSymbols.ViewCards,
                    stringResource(if (layout == LibraryLayout.Grid) Res.string.library_layout_show_list else Res.string.library_layout_show_grid),
                    { app.store.settings { it.copy(libraryLayout = next.name) } },
                    modifier = Modifier.testTag(LibraryTags.LAYOUT), size = 36.dp, iconSize = 20.dp,
                )
            }
        }
        if (filter == LibraryFilter.INBOX) {
            InboxPane(app)
            return@Column
        }
        if (filter == LibraryFilter.DOWNLOADED) {
            com.gpo.yoin.desktop.offline.DownloadsPane(app)
            return@Column
        }
        val c = view.contents
        when {
            c == null && view.error != null -> FailedState(view.error!!, { app.libraryFeed.reload() })
            c == null -> LoadingState()
            else -> {
                // Sorted and filtered once per change (20,000 albums), not on every recomposition.
                val hiddenPlaylists = app.hiddenPlaylists.toSet()
                val lastSeen = remember(sort, slice.libraryOpens, slice.plays, c.recent) {
                    if (sort != LibrarySort.Recents) {
                        emptyMap()
                    } else {
                        val plays = HashMap<String, Long>()
                        slice.plays.forEach { p -> p.track.albumId?.let { plays.merge(itemKey(p.track.source, ItemKind.ALBUM, it), p.playedAt, ::maxOf) } }
                        LibrarySorting.lastSeen(slice.libraryOpens, plays, c.recent)
                    }
                }
                val cells = remember(c, filter, query, sort, hiddenPlaylists, lastSeen) {
                    if (filter == LibraryFilter.SONGS) {
                        emptyList()
                    } else {
                        // A playlist being deleted here leaves at once (Mac 0.8 WP12; renames reach the kept list).
                        val kept = if (hiddenPlaylists.isEmpty()) c else c.copy(playlists = c.playlists.filterNot { it.id in hiddenPlaylists })
                        libraryCells(kept, filter, query, sort, lastSeen, ignoreArticles = source == DesktopSource.SUBSONIC)
                    }
                }
                val songs = remember(c, filter, typed, view.found) {
                    val base = when (filter) {
                        LibraryFilter.SONGS -> c.songs
                        LibraryFilter.FAVORITES -> c.favorites.songs
                        else -> emptyList()
                    }
                    if (typed.isEmpty() || (base.isEmpty() && filter != LibraryFilter.SONGS)) {
                        base
                    } else {
                        val match = LocalMatch(typed)
                        fun holds(t: TrackItem) = match.contains(t.track.title, t.track.artist, t.track.album)
                        // The last search's rows stay while they fit what is typed now, until its own come.
                        val found = view.found?.takeIf { filter == LibraryFilter.SONGS }
                            ?.let { f -> if (f.query == typed) f.songs else f.songs.filter(::holds) }.orEmpty()
                        (base.filter(::holds) + found).distinctBy { it.key }
                    }
                }
                // Filtered, Songs looks past the rows read so far: the service's search, or the list's next pages.
                val searching = finding.isNotEmpty() && app.libraryFeed.findsSongs
                val found = view.found?.takeIf { it.query == finding }
                // The fast scroller's sections for this order (Android LibraryIndex): letters, months, Today / This week ….
                val words = rememberIndexWords()
                val sections = remember(cells, sort, lastSeen, words) {
                    LibraryIndex.of(
                        cells, sort, source == DesktopSource.SUBSONIC, lastSeen, app.clock(), app.zone,
                        java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).firstDayOfWeek, words,
                    )
                }
                CollectionGrid(
                    app, cells, songs,
                    sections = sections,
                    layout = layout,
                    inAll = filter == LibraryFilter.ALL,
                    // A failed page waits for the footer's try again.
                    onNearEnd = when {
                        filter != LibraryFilter.SONGS -> null
                        searching -> if (found != null && !found.end && found.error == null) ({ app.libraryFeed.loadMoreFound() }) else null
                        !view.songsEnd && view.songsError == null -> ({ app.libraryFeed.loadMoreSongs() })
                        else -> null
                    },
                    footer = when {
                        // A first read shows the lists as they come: not empty yet.
                        filter != LibraryFilter.SONGS -> if (view.albumsSoFar > 0 && cells.isEmpty() && songs.isEmpty()) LibraryFooter.LOADING else null
                        searching -> when {
                            found?.error != null -> LibraryFooter.FAILED
                            found?.end != true -> LibraryFooter.LOADING
                            else -> null
                        }
                        view.songsError != null -> LibraryFooter.FAILED
                        view.songsLoading || (!view.songsEnd && (view.refreshing || finding.isNotEmpty())) -> LibraryFooter.LOADING
                        else -> null
                    },
                    benchKey = filter,
                    pageAgain = listOf(view.refreshing, view.songsLoading, view.songPages, found?.loading, found?.pages),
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
    layout: LibraryLayout = LibraryLayout.Grid,
    /** All mixes kinds: a list row says what each is ("EP · Kiri Ono"), Android's KindLine. */
    inAll: Boolean = false,
    onNearEnd: (() -> Unit)? = null,
    footer: LibraryFooter? = null,
    benchKey: Any? = null,
    /** Changes when a read ends (the feed refreshed, a page landed): still near the end, the next page is asked for. */
    pageAgain: Any? = null,
    /** The fast scroller's sections ([LibraryIndex]); the collections' grid only (Songs pages on, with the plain bar). */
    sections: List<ScrollSection> = emptyList(),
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
    val list = layout == LibraryLayout.List
    Box(Modifier.fillMaxSize()) {
    LazyVerticalGrid(
        // Android: a list of 320-wide rows (one column on a phone), a grid of 116-wide cells.
        if (list) GridCells.Adaptive(320.dp) else GridCells.Adaptive(116.dp),
        state = grid,
        modifier = Modifier.testTag(LibraryTags.GRID),
        // The top 6: the first row's hover layer reaches past its cells (CellOutset).
        contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = CellOutset, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (list) 12.dp else 16.dp),
    ) {
        items(cells, key = { it.key }) { a ->
            if (list) LibraryListRow(app, a, inAll, itemPlacement()) else LibraryGridCell(app, a, itemPlacement())
        }
        items(songs.size, key = { i -> "s:" + songs[i].key }, span = { GridItemSpan(maxLineSpan) }) { i ->
            val t = songs[i]
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).menuTargetRing(app, t.key, RoundedCornerShape(10.dp))
                    .contextMenu({ app.openMenu(it) }) { at -> trackMenu(app, labels, at, t, songs, i) }
                    // A click plays (it and the double-click did the same thing; YOI-61: on the press, no 300 ms wait).
                    .desktopClickable { app.play(songs, i, songsContext(songs)) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(t.track.coverUrl, Modifier.size(44.dp), YoinArtworkShapes.Thumb, requestSize = 88.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    TitleWithExplicit(t.track.title, t.explicit, MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                    Text(listOfNotNull(t.track.artist, t.track.album).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                t.track.durationMs?.let { Text(formatTrackDurationMs(it, hours = true), style = MaterialTheme.typography.labelMedium.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
                                .desktopClickable(fire = ClickFire.Release) { app.libraryFeed.retrySongs() }.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
    if (songs.isEmpty() && footer == null) LibraryFastScroller(grid, cells.size, sections) else PageScrollbar(grid)
    }
}

/** The fast scroller's words in the app's language: Recents' relative sections and the month formats. */
@Composable
private fun rememberIndexWords(): LibraryIndex.Words {
    val today = stringResource(Res.string.library_recents_today)
    val week = stringResource(Res.string.library_recents_this_week)
    val month = stringResource(Res.string.library_recents_this_month)
    val never = stringResource(Res.string.library_recents_not_opened)
    val monthPattern = stringResource(Res.string.library_index_month_pattern)
    val shortPattern = stringResource(Res.string.library_index_short_month_pattern)
    return remember(today, week, month, never, monthPattern, shortPattern) {
        val locale = java.util.Locale.getDefault()
        val long = java.time.format.DateTimeFormatter.ofPattern(monthPattern, locale)
        val short = java.time.format.DateTimeFormatter.ofPattern(shortPattern, locale)
        object : LibraryIndex.Words {
            override val today = today
            override val thisWeek = week
            override val thisMonth = month
            override val notOpened = never
            override fun month(ms: Long, zone: java.time.ZoneId) = long.format(java.time.Instant.ofEpochMilli(ms).atZone(zone))
            override fun shortMonth(ms: Long, zone: java.time.ZoneId) = short.format(java.time.Instant.ofEpochMilli(ms).atZone(zone))
        }
    }
}

/** A title with the Explicit "E" after it (Android `ExplicitTitle`), one line. */
@Composable
fun TitleWithExplicit(title: String, explicit: Boolean, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = color, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (explicit) {
            Spacer(Modifier.width(6.dp))
            ExplicitBadge(style)
        }
    }
}

/** A grid cell: the cover, the title, and under it the artist with the kind (EP / Single) and the E as plain marks. */
@Composable
private fun LibraryGridCell(app: YoinApp, a: LibraryItem, modifier: Modifier) {
    val hover = remember { MutableInteractionSource() }
    Column(modifier.testTag(LibraryTags.cell(a.key)).itemGestures(app, a, hover)) {
        CellCover(a) {
            CoverImage(
                a.coverUrl, Modifier.fillMaxWidth().aspectRatioSquare(),
                if (a.kind == ItemKind.ARTIST) CircleShape else YoinArtworkShapes.Cover, requestSize = 240.dp,
                fallbackIcon = when (a.kind) {
                    ItemKind.ARTIST -> YoinSymbols.Artist
                    ItemKind.PLAYLIST -> YoinSymbols.Playlist
                    else -> YoinSymbols.Album
                },
                letterName = a.letterName,
            )
        }
        Text(a.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (a.kind != ItemKind.ARTIST) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.subtitle.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                RowEndMarks(a, showKind = true)
            }
        }
    }
}

/**
 * A list row (Android `LibraryMorphCell` list form): the cover on its Yoin shape (56), the title, a subtitle per kind — in All
 * "Kind · creator", else the artist / owner / album count — and the row's end marks (the kind outside All, the E).
 */
@Composable
private fun LibraryListRow(app: YoinApp, a: LibraryItem, inAll: Boolean, modifier: Modifier) {
    val v = MaterialTheme.colorScheme.onSurfaceVariant
    val hover = remember { MutableInteractionSource() }
    Row(
        modifier.fillMaxWidth().testTag(LibraryTags.cell(a.key)).itemGestures(app, a, hover, shape = RoundedCornerShape(14.dp), outset = 4.dp).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CellCover(a) { BackdropArtwork(a.coverUrl, a.kind, size = 56.dp, letterName = a.letterName) }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(a.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val kind = when (a.kind) {
                ItemKind.ARTIST -> stringResource(Res.string.kind_artist)
                ItemKind.PLAYLIST -> stringResource(Res.string.kind_playlist)
                else -> coverKindTag(a.releaseKind) ?: stringResource(Res.string.kind_album)
            }
            val line: String? = when {
                a.kind == ItemKind.ARTIST && inAll -> kind
                a.kind == ItemKind.ARTIST -> a.songCount?.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.library_artist_album_count, it, it) }
                inAll -> null
                a.kind == ItemKind.PLAYLIST -> listOfNotNull(a.subtitle, a.songCount?.let { stringResource(Res.string.n_songs, it) }).joinToString(" · ")
                else -> a.subtitle
            }
            if (inAll && a.kind != ItemKind.ARTIST) {
                // Android's KindLine: the kind, then the creator muted.
                Row {
                    Text(kind, style = MaterialTheme.typography.bodySmall, color = v, maxLines = 1)
                    a.subtitle?.let { Text(" · $it", style = MaterialTheme.typography.bodySmall, color = v.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            } else if (line != null) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = v, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        RowEndMarks(a, showKind = !inAll)
    }
}

/** The row's end marks (Android `RowEndBadges`): the kind as plain text (an EP or a single), then the E. */
@Composable
fun RowEndMarks(a: LibraryItem, showKind: Boolean) {
    val kind = if (showKind && a.kind == ItemKind.ALBUM) coverKindTag(a.releaseKind) else null
    if (kind == null && !a.explicit) return
    RowEndBadges(version = null, explicit = a.explicit, modifier = Modifier.padding(start = 6.dp), kind = kind)
}

fun Modifier.aspectRatioSquare() = aspectRatio(1f)


/** Library › Songs on Spotify is Liked Songs: it plays as that context there (Android `ActivityContext.LikedSongs`). */
private fun songsContext(songs: List<com.gpo.yoin.desktop.data.TrackItem>): com.gpo.yoin.desktop.player.PlayContext? =
    if (songs.firstOrNull()?.track?.source == com.gpo.yoin.desktop.player.DesktopSource.SPOTIFY_CONNECT) com.gpo.yoin.desktop.player.PlayContext.LikedSongs else null
