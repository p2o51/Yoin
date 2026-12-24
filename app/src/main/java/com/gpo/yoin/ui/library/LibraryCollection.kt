@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.annotation.StringRes
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.gpo.yoin.ui.blend.BlendCoverResolver
import com.gpo.yoin.ui.newname.NewNameKind
import com.gpo.yoin.ui.newname.NewNameSheet
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.albumNameWithoutVersion
import com.gpo.yoin.data.model.isUnplayableAppleImport
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.symbols.rememberEqualizerSymbolPainter
import com.gpo.yoin.ui.component.ExplicitBadge
import com.gpo.yoin.ui.component.ExplicitBadgeGap
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.MetaOverflow
import com.gpo.yoin.ui.component.NoteMarker
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.component.RowEndBadges
import com.gpo.yoin.ui.component.UnavailableTrackAlpha
import com.gpo.yoin.ui.component.YoinExtendedFloatingActionButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.coverKindTag
import com.gpo.yoin.ui.component.expressivePageSeamBackground
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.nameWithoutKindSuffix
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.shownAlbum
import com.gpo.yoin.ui.component.seamRemainingPx
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.tips.LocalDemoTargets
import com.gpo.yoin.ui.tips.demoTarget
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.launch

/**
 * The grid ↔ list switch morphs each cell (LibraryMorphCell: the cover resizes on its way to its new
 * slot). On probation (owner 2026-12-02): false swaps it for a plain cross-fade of the two layouts
 * ([LibraryLayoutCrossfade]), nothing else changing.
 */
internal const val LibraryLayoutMorph = true

private val GridProgress: () -> Float = { 0f }
private val ListProgress: () -> Float = { 1f }

/** Past Compact, list rows sit side by side, each about this wide at least. */
private val LibraryListMinWidth = 320.dp

/** Between list rows; the grid keeps its 16dp between card rows. */
private val LibraryListRowGap = 12.dp
private val LibraryGridRowGap = 16.dp

/** Around the button that makes a playlist or a Blend: its page margin, and enough for its shadow. */
private val FabShadowRoom = 16.dp

/**
 * Library's collection: every view in ONE grid, the chips filtering it
 * (Spotify's Your Library, owner 2026-12-02). A filter switch is a change of
 * the grid's items, not of page: cells the new view doesn't list fade out, the
 * ones it shares glide to their new places on the spatial spring, and its own
 * fade in. Every view is a grid of shape-backed covers (Recents' cards: Home's
 * backdrop shapes, artists round) by default; [layout] turns the whole
 * collection to rows, the cells morphing between the two ([LibraryMorphCell]).
 *
 * Each view comes back where it was left: a switch records the first cell
 * shown and returns to the next view's own (the top for one not yet seen). At
 * the top of both, nothing scrolls, so the switch is seen whole.
 */

/**
 * Library's release-kind filter (Albums' split pill), held outside the page: the Tips demo phone sets it to act the
 * chips out. Null (everywhere else) leaves the page its own (LibraryContent keeps it for the session).
 */
internal val LocalLibraryKindFilter = staticCompositionLocalOf<MutableState<ReleaseKindFilter>?> { null }
@Composable
internal fun LibraryCollection(
    state: LibraryUiState.Content,
    layout: LibraryLayout,
    onLayoutChange: (LibraryLayout) -> Unit,
    gridState: LazyGridState,
    scrollerEndOverhang: Dp,
    activeSongId: String?,
    isPlaying: Boolean,
    notedSongIds: Set<String>,
    onSortSelected: (view: LibraryTab, sort: LibrarySort) -> Unit,
    onArtistClick: (String) -> Unit,
    onAlbumClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onSongsListClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onFavoriteSongClick: (track: Track, queue: List<Track>, startIndex: Int) -> Unit,
    onSongLongClick: ((Track) -> Unit)?,
    onReshuffleSongs: () -> Unit,
    onLoadMoreSongs: () -> Unit,
    onCreatePlaylist: ((name: String) -> Unit)?,
    coverArtUrlBuilder: ((String) -> String)?,
    modifier: Modifier = Modifier,
    // The listener's Blends, listed as playlists (YOI-162); null while Labs' Blend is off.
    blend: LibraryBlendSlot? = null,
    // Albums' kind and Favorites' group, picked in the chip row's split pill (YOI-92).
    kindFilter: ReleaseKindFilter = ReleaseKindFilter.All,
    favoritesSection: LibraryFavoritesSection? = null,
) {
    val tab = state.selectedTab
    val entityLongClick = LocalLibraryEntityLongClick.current
    // The tip page's phone (null in the app).
    val demo = LocalDemoTargets.current
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val reducedMotion = LocalMotionProfile.current == MotionProfile.AdaptiveReduced

    // Albums' kinds (owner 2026-11-26), offered while the shelf holds two kinds or more.
    val kindFilters = remember(state.albums) {
        state.albums?.let { albums -> ReleaseKindFilter.offeredFor(albums.map { it.releaseType }) }.orEmpty()
    }
    val model = remember(
        tab, state.allItems, state.playlists, state.playlistItems, state.playlistsByYou, state.blends, state.artists, state.albums,
        state.songs, state.favorites, state.canReshuffleSongs, state.songsMore, state.scrollSections,
        kindFilters, kindFilter, favoritesSection, state.pins,
    ) { libraryCollection(state, kindFilters, kindFilter, favoritesSection) }

    KeepEachViewsPlace(gridState = gridState, tab = tab, cells = model.cells)
    KeepPlaceAsPinsMove(
        pins = state.pins,
        // Not the first of visibleItemsInfo: a row still in the top padding is listed before the one the place hangs on.
        firstShownKey = {
            gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == gridState.firstVisibleItemIndex }?.key
        },
        holdPlace = {
            gridState.requestScrollToItem(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        },
    )
    val movedPins = rememberMovedPins(state.pins)
    LoadMoreSongsEffect(
        gridState = gridState,
        more = if (tab == LibraryTab.Songs) state.songsMore else LibrarySongsMore.None,
        itemCount = model.cells.size,
        onLoadMore = onLoadMoreSongs,
    )

    // 0 = grid, 1 = list. The cells' placement springs and this one are the same spring, so a cover
    // resizes on the very curve that carries it to its new slot.
    val morph = remember { Animatable(if (layout == LibraryLayout.List) 1f else 0f) }
    val morphSpec = YoinMotion.spatialSpring<Float>()
    LaunchedEffect(layout, reducedMotion) {
        val target = if (layout == LibraryLayout.List) 1f else 0f
        if (reducedMotion) morph.snapTo(target) else morph.animateTo(target, morphSpec)
    }
    val metrics = remember { LibraryMorphMetrics() }
    LibrarySwitching(metrics, view = listOf(tab, kindFilter, favoritesSection), cells = model.cells)
    val progress: () -> Float = remember(morph) { { morph.value } }
    // The titles turn into the list's (cut) or the grid's (scrolling) while they are hidden mid-morph:
    // on the tap itself a scrolled title jumped back to its start. Read inside the title only.
    val titlesAsList = remember(morph) { derivedStateOf { morph.value >= TitleSwap } }

    val readColors = libraryColorGate(gridState)
    val anchor = KeepGridAnchorAcrossWidthChanges(gridState)
    val bottomPadding = floatingBottomGroupContentPadding()

    // Playlists' and Blend's 新建: its label folds away while the grid scrolls down (M3's extended FAB).
    var fabExpanded by remember { mutableStateOf(true) }
    val fabScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                when {
                    available.y < -1f -> fabExpanded = false
                    available.y > 1f -> fabExpanded = true
                }
                return Offset.Zero
            }
        }
    }
    // What the button makes: Blends too while Labs' Blend is on, and only them on a service that takes no playlists.
    val newKinds = listOfNotNull(
        NewNameKind.Playlist.takeIf { onCreatePlaylist != null },
        NewNameKind.Blend.takeIf { blend != null },
    )
    val newLabel = stringResource(if (blend != null) R.string.library_new_fab else R.string.library_playlist_fab)
    // The kind the 新建 sheet stands on; null while it is closed.
    var newKind by remember { mutableStateOf<NewNameKind?>(null) }

    // Where focus goes back to when New playlist's sheet closes (a keyboard's Enter or Esc), not Library search.
    val newPlaylistFocus = remember { FocusRequester() }

    BoxWithConstraints(modifier = modifier.fillMaxSize().nestedScroll(fabScroll)) {
        val windowInfo = LocalYoinWindowInfo.current
        val viewportHeight = if (constraints.hasBoundedHeight) maxHeight - 8.dp - bottomPadding else Dp.Unspecified
        // One decode size for a cover in either layout (a grid cell's, about): the switch then finds every
        // cover already in memory at the size it asks for, and never re-reads one mid-morph.
        val density = LocalDensity.current
        val requestSizePx = remember(maxWidth, windowInfo.layoutMode) {
            val cell = if (windowInfo.layoutMode == LayoutMode.Compact) (maxWidth - 56.dp) / 3 else 144.dp
            with(density) { cell.coerceAtLeast(LibraryListThumb).roundToPx() }
        }
        val statusHeight = if (viewportHeight != Dp.Unspecified) {
            (viewportHeight - LibrarySparseSortRow - 16.dp).coerceAtLeast(160.dp)
        } else {
            320.dp
        }
        val effects = YoinMotion.fastEffectsSpec<Float>()
        val placement = YoinMotion.spatialSpring<IntOffset>()
        // One layout's grid: [shown] laid out over [state], its cells at [cellProgress] (0 grid, 1 list).
        val collectionGrid: @Composable (shown: LibraryLayout, lazyState: LazyGridState, cellProgress: () -> Float) -> Unit =
            { shown, lazyState, cellProgress ->
            val shownList = shown == LibraryLayout.List
            val titleMarquee: () -> Boolean = remember(shownList, titlesAsList) {
                { !(if (LibraryLayoutMorph) titlesAsList.value else shownList) }
            }
            val columns = if (shownList) {
                libraryListCells(compact = windowInfo.layoutMode == LayoutMode.Compact && !windowInfo.isCompactHeight)
            } else {
                libraryGridCells(itemCount = model.itemCount, viewportHeight = viewportHeight, leading = LibrarySparseSortRow)
            }
            LazyVerticalGrid(
                columns = columns,
                state = lazyState,
                // Items dissolve (artwork) and fade (text) into the chips above
                // instead of being cut at the grid's top edge.
                modifier = Modifier
                    .fillMaxSize()
                    .seamDissolveViewport(
                        background = expressivePageSeamBackground(),
                        remainingPx = { lazyState.seamRemainingPx() },
                    ) { lazyState.seamScrolledPx() },
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = bottomPadding),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(if (shownList) LibraryListRowGap else LibraryGridRowGap),
            ) {
                items(
                    items = model.cells,
                    key = { it.key },
                    span = { cell -> if (cell is LibraryCell.Wide) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                    contentType = { it.contentType },
                ) { cell ->
                    val itemModifier = Modifier.zIndex(if (cell.key in movedPins) 1f else 0f).animateItem(
                        // A cell coming in (the first page, the next page as the grid scrolls on, a
                        // filter) is simply there: fading in, its cover and colours came up see-through
                        // (YOI-74). Moving and leaving keep their springs, the leaving one the faster,
                        // so its name stands under the new one for a few frames only.
                        fadeInSpec = null,
                        placementSpec = if (reducedMotion) null else placement,
                        fadeOutSpec = effects,
                    )
                    // On the tip page's phone a cell has a name for the demo touch, and dips under it.
                    val demoCell = if (demo == null) Modifier else Modifier.demoTarget("libraryCell-${cell.key}")
                    val cellSource = remember(demo, cell.key) {
                        demo?.pressSource("libraryCell-${cell.key}") ?: MutableInteractionSource()
                    }
                    CompositionLocalProvider(LocalLibraryCellKey provides cell.key) {
                        when (cell) {
                            LibraryCell.Head -> LibraryCollectionHead(
                                sort = state.sorts[tab],
                                options = state.sortOptions[tab].orEmpty(),
                                onSortSelected = { picked -> onSortSelected(tab, picked) },
                                layout = layout,
                                onLayoutChange = onLayoutChange,
                                modifier = itemModifier,
                                onReshuffle = if (tab == LibraryTab.Songs && state.canReshuffleSongs && state.songs != null) {
                                    {
                                        onReshuffleSongs()
                                        // A fresh sample shares nothing with the old one.
                                        scope.launch { lazyState.scrollToItem(0) }
                                    }
                                } else {
                                    null
                                },
                            )
                            is LibraryCell.Section -> SectionHeader(
                                title = stringResource(
                                    when (cell.section) {
                                        LibraryFavoritesSection.Artists -> R.string.library_favorites_section_artists
                                        LibraryFavoritesSection.Albums -> R.string.library_favorites_section_albums
                                        LibraryFavoritesSection.Songs -> R.string.library_favorites_section_songs
                                    },
                                ),
                                // The grid's own margin is the page's: no second 16dp.
                                horizontalPadding = 0.dp,
                                modifier = itemModifier,
                            )
                            is LibraryCell.Status -> Box(
                                modifier = itemModifier.fillMaxWidth().height(statusHeight),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (cell.loading) {
                                    YoinLoadingIndicator()
                                } else {
                                    EmptyState(message = stringResource(cell.tab.emptyMessageRes()), horizontalPadding = 0.dp)
                                }
                            }
                            is LibraryCell.Foot -> LibrarySongsFoot(
                                failed = cell.more == LibrarySongsMore.Failed,
                                onRetry = onLoadMoreSongs,
                                modifier = itemModifier,
                            )
                            is LibraryCell.ArtistCell -> ArtistCell(
                                artist = cell.artist,
                                pinned = cell.key in state.pins,
                                inAll = tab == LibraryTab.All,
                                coverArtUrl = libraryCoverArtUrl(cell.artist.coverArt, coverArtUrlBuilder),
                                requestSizePx = requestSizePx,
                                progress = cellProgress,
                                list = shownList,
                                metrics = metrics,
                                titleMarquee = titleMarquee,
                                onClick = { onArtistClick(cell.artist.id.toString()) },
                                onLongClick = entityLongClick?.let { open ->
                                    {
                                        open(
                                            LibraryEntityMenuTarget.ArtistTarget(
                                                cell.artist,
                                                libraryCoverArtUrl(cell.artist.coverArt, coverArtUrlBuilder),
                                            ),
                                        )
                                    }
                                },
                                modifier = itemModifier.then(demoCell),
                                interactionSource = cellSource,
                            )
                            is LibraryCell.AlbumCell -> AlbumCell(
                                album = cell.album,
                                pinned = cell.key in state.pins,
                                inAll = tab == LibraryTab.All,
                                coverArtUrl = libraryCoverArtUrl(cell.album.coverArt, coverArtUrlBuilder)
                                    ?: cell.album.id.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                                        ?.rawId?.let { coverArtUrlBuilder?.invoke(it) },
                                requestSizePx = requestSizePx,
                                extractColors = readColors.value,
                                progress = cellProgress,
                                list = shownList,
                                metrics = metrics,
                                titleMarquee = titleMarquee,
                                onClick = { onAlbumClick(cell.album.id.toString()) },
                                onLongClick = entityLongClick?.let { open ->
                                    {
                                        open(
                                            LibraryEntityMenuTarget.AlbumTarget(
                                                cell.album,
                                                libraryCoverArtUrl(cell.album.coverArt, coverArtUrlBuilder)
                                                    ?: cell.album.id.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                                                        ?.rawId?.let { coverArtUrlBuilder?.invoke(it) },
                                            ),
                                        )
                                    }
                                },
                                modifier = itemModifier.then(demoCell),
                                interactionSource = cellSource,
                            )
                            is LibraryCell.PlaylistCell -> PlaylistCell(
                                playlist = cell.playlist,
                                pinned = cell.key in state.pins,
                                inAll = tab == LibraryTab.All,
                                coverArtUrl = playlistBackdropArtUrl(cell.playlist, coverArtUrlBuilder),
                                requestSizePx = requestSizePx,
                                extractColors = readColors.value,
                                progress = cellProgress,
                                list = shownList,
                                metrics = metrics,
                                titleMarquee = titleMarquee,
                                onClick = { onPlaylistClick(cell.playlist.id.toString()) },
                                onLongClick = entityLongClick?.let { open ->
                                    {
                                        open(
                                            LibraryEntityMenuTarget.PlaylistTarget(
                                                cell.playlist,
                                                playlistBackdropArtUrl(cell.playlist, coverArtUrlBuilder),
                                            ),
                                        )
                                    }
                                },
                                modifier = itemModifier.then(demoCell),
                                interactionSource = cellSource,
                            )
                            is LibraryCell.BlendCell -> BlendCell(
                                blend = cell.blend,
                                pinned = cell.key in state.pins,
                                inAll = tab == LibraryTab.All,
                                covers = blend?.covers ?: BlendCoverResolver.DirectOnly,
                                requestSizePx = requestSizePx,
                                extractColors = readColors.value,
                                progress = cellProgress,
                                list = shownList,
                                metrics = metrics,
                                onClick = { blend?.onOpen?.invoke(cell.blend.id) },
                                onLongClick = entityLongClick?.takeIf { blend != null }?.let { open ->
                                    { blend?.let { open(LibraryEntityMenuTarget.BlendTarget(cell.blend, it)) } }
                                },
                                title = { CellTitle(cell.blend.title, marquee = titleMarquee()) },
                                modifier = itemModifier,
                            )
                            is LibraryCell.SongCell -> SongCell(
                                song = cell.track,
                                coverArtUrl = libraryCoverArtUrl(cell.track.coverArt, coverArtUrlBuilder),
                                requestSizePx = requestSizePx,
                                extractColors = readColors.value,
                                isCurrent = cell.track.id.toString() == activeSongId,
                                isPlaying = isPlaying,
                                hasNote = cell.track.id.toString() in notedSongIds,
                                progress = cellProgress,
                                list = shownList,
                                metrics = metrics,
                                onClick = {
                                    if (cell.favorite) {
                                        onFavoriteSongClick(cell.track, state.favorites?.tracks.orEmpty(), cell.index)
                                    } else {
                                        // Known limit (Subsonic, read a page at a time): the queue is the rows read
                                        // so far, around this one (startWindowQueue's 100); pages read later don't
                                        // join it. Spotify plays its Liked Songs context; Apple Music's list is whole.
                                        onSongsListClick(cell.track, state.songs.orEmpty(), cell.index)
                                    }
                                },
                                onLongClick = onSongLongClick?.let { open -> { open(cell.track) } },
                                modifier = itemModifier,
                            )
                        }
                    }
                }
            }
            }
        if (LibraryLayoutMorph) {
            collectionGrid(layout, gridState, progress)
        } else {
            LibraryLayoutCrossfade(layout = layout, gridState = gridState) { shown, state ->
                collectionGrid(shown, state, if (shown == LibraryLayout.List) ListProgress else GridProgress)
            }
        }
        // The views read by name or by when they were opened, and Playlists (owner 2026-12-02); not
        // Songs (a service's own order) nor Favorites (three short groups).
        if (tab != LibraryTab.Songs && tab != LibraryTab.Favorites) {
            LibraryGridFastScroller(
            state = gridState,
            sections = model.sections,
            leadingItems = model.leadingItems,
            anchor = anchor,
            endOverhang = scrollerEndOverhang,
            bottomInset = bottomPadding,
            modifier = Modifier.matchParentSize(),
            )
        }
        val canCreate = newKinds.isNotEmpty() &&
            ((tab == LibraryTab.Playlists && state.playlists != null) || (tab == LibraryTab.Blends && state.blends != null))
        // The page margin beside the button and as much on its other sides are inside what fades: the fade's layer
        // would cut the button's shadow at its own edge.
        val fabShadowBelow = minOf(FabShadowRoom, bottomPadding)
        AnimatedVisibility(
            visible = canCreate,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                YoinMotion.scaleIn(role = YoinMotionRole.Standard, initialScale = 0.8f),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard) +
                YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = bottomPadding - fabShadowBelow),
        ) {
            YoinExtendedFloatingActionButton(
                onClick = {
                    haptics.performTick()
                    // The view's own kind first; the sheet's choice changes it.
                    newKind = NewNameKind.Blend.takeIf { tab == LibraryTab.Blends } ?: newKinds.first()
                },
                // An empty list has nothing to scroll: a drag over it (a pull to refresh) doesn't fold the label.
                expanded = fabExpanded || model.itemCount == 0,
                // The label row is hidden from accessibility (M3 keeps the name steady whether it is
                // expanded or not): the icon names the button, in both states.
                icon = { Icon(imageVector = YoinSymbols.Add, contentDescription = newLabel) },
                text = { Text(newLabel) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(start = FabShadowRoom, top = FabShadowRoom, end = FabShadowRoom, bottom = fabShadowBelow)
                    .handPointer()
                    .focusRequester(newPlaylistFocus),
            )
        }
    }

    // 新建 (YOI-146, 51 picked A): the name in large type on a sheet, with the cover it makes; a playlist or a
    // Blend, chosen on the sheet where both can be made (YOI-162).
    newKind?.takeIf { it in newKinds }?.let { kind ->
        NewNameSheet(
            kind = kind,
            choices = newKinds,
            onKindChange = { newKind = it },
            onDismiss = { newKind = null },
            onCreate = { name ->
                newKind = null
                when (kind) {
                    NewNameKind.Playlist -> onCreatePlaylist?.invoke(name)
                    NewNameKind.Blend -> blend?.onCreate?.invoke(name)
                }
            },
            returnFocus = newPlaylistFocus,
        )
    }
}

/**
 * The plain switch ([LibraryLayoutMorph] off): the old layout fades out over the new one fading in.
 * The new layout takes [gridState] (it opens on the same first cell, the lazy index both share); the
 * old one, on its way out, holds where it was on a state of its own.
 */
@Composable
private fun LibraryLayoutCrossfade(
    layout: LibraryLayout,
    gridState: LazyGridState,
    content: @Composable (shown: LibraryLayout, state: LazyGridState) -> Unit,
) {
    AnimatedContent(
        targetState = layout,
        transitionSpec = {
            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
        },
        label = "libraryLayout",
    ) { shown ->
        val leaving = shown != layout
        val held = remember(leaving) {
            if (leaving) LazyGridState(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) else null
        }
        content(shown, held ?: gridState)
    }
}

/** List rows: one column on a phone; past Compact, as many [LibraryListMinWidth] rows as fit side by side. */
private fun libraryListCells(compact: Boolean): GridCells =
    if (compact) GridCells.Fixed(1) else GridCells.Adaptive(minSize = LibraryListMinWidth)

/** The plain field [KeepEachViewsPlace] keeps the view it last saw in. */
private class LibraryShownView(var tab: LibraryTab)

/**
 * Each view comes back where it was left. On a switch, before the grid
 * measures the new view's cells, the old view's first cell shown is recorded
 * and the new view's own is asked for (the top for one not seen yet). A grid
 * at the top that goes back to the top asks for nothing: the head row keeps
 * it there by its key and the switch plays out in place.
 */
@Composable
private fun KeepEachViewsPlace(gridState: LazyGridState, tab: LibraryTab, cells: List<LibraryCell>) {
    val shown = remember { LibraryShownView(tab) }
    val places = remember { HashMap<LibraryTab, Pair<Any, Int>>() }
    SideEffect {
        val previous = shown.tab
        if (previous == tab) return@SideEffect
        shown.tab = tab
        val atTop = gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
        val first = gridState.layoutInfo.visibleItemsInfo.firstOrNull()
        if (atTop || first == null) {
            places.remove(previous)
        } else {
            places[previous] = first.key to gridState.firstVisibleItemScrollOffset
        }
        val saved = places[tab]
        val index = saved?.let { (key, _) -> cells.indexOfFirst { it.key == key } }?.takeIf { it >= 0 }
        when {
            index != null -> gridState.requestScrollToItem(index, saved.second)
            !atTop -> gridState.requestScrollToItem(0)
        }
    }
}

private fun LibraryTab.emptyMessageRes(): Int = when (this) {
    LibraryTab.All -> R.string.library_empty_all
    LibraryTab.Playlists -> R.string.library_empty_playlists
    LibraryTab.Artists -> R.string.library_empty_artists
    LibraryTab.Albums -> R.string.library_empty_albums
    LibraryTab.Songs -> R.string.library_empty_songs
    LibraryTab.Favorites -> R.string.library_empty_favorites
    LibraryTab.Blends -> R.string.library_empty_blends
}

// ── Cells ───────────────────────────────────────────────────────────────

/**
 * A cell's name. In the grid it scrolls when it doesn't fit (YOI-71, 51: no more "…"; iOS's grid does the same);
 * list rows, many to a screen, keep the cut.
 */
@Composable
private fun CellTitle(text: String, marquee: Boolean = false, fillWidth: Boolean = true, modifier: Modifier = Modifier) {
    if (marquee) {
        MarqueeText(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = modifier.seamFade(),
            running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
            fillWidth = fillWidth,
        )
        return
    }
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.seamFade(),
    )
}

@Composable
private fun CellSubtitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.seamFade(),
    )
}

/** A cell's subtitle [line], with the pin before it while [pinned]; without a line, the [kind] stands in for the pin's. */
@Composable
private fun CellPinnedLine(pinned: Boolean, @StringRes kind: Int, line: (@Composable () -> Unit)?) {
    if (line != null) {
        LibraryPinnedLine(pinned, line = line)
    } else {
        LibraryPinnedOnlyLine(pinned) { CellSubtitle(stringResource(kind)) }
    }
}

/** "Kind · creator" — a row's line in All, where the kinds mix (Spotify's). */
@Composable
private fun KindLine(kind: String, creator: String?) {
    MetaLine(
        groups = buildList {
            add(MetaGroup.Plain(kind))
            creator?.takeIf { it.isNotBlank() }?.let { add(MetaGroup.Plain(it, muted = true)) }
        },
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.seamFade(),
    )
}

/** Round, as everywhere (Recents' artists): no backdrop shape behind a portrait. */
@Composable
private fun ArtistCell(
    artist: Artist,
    pinned: Boolean,
    inAll: Boolean,
    coverArtUrl: String?,
    requestSizePx: Int,
    progress: () -> Float,
    list: Boolean,
    metrics: LibraryMorphMetrics,
    titleMarquee: () -> Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val albumCount = artist.albumCount
    LibraryMorphCell(
        progress = progress,
        list = list,
        metrics = metrics,
        interactionSource = interactionSource,
        onClick = onClick,
        onLongClick = onLongClick,
        centered = true,
        artwork = {
            WidgetBackdropArtwork(
                model = coverArtUrl,
                kind = WidgetShapeKind.Artist,
                contentDescription = artist.name,
                extractBackdropColors = false,
                interactionSource = interactionSource,
                requestSizePx = requestSizePx,
            )
        },
        // Its own width only: the card centres it over its line.
        title = { CellTitle(artist.name, marquee = titleMarquee(), fillWidth = false) },
        gridSubtitle = {
            CellPinnedLine(
                pinned = pinned,
                kind = R.string.library_kind_artist,
                line = albumCount?.let { count ->
                    {
                        Text(
                            text = pluralStringResource(R.plurals.library_artist_grid_album_count, count, count),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.seamFade(),
                        )
                    }
                },
            )
        },
        listSubtitle = {
            CellPinnedLine(
                pinned = pinned,
                kind = R.string.library_kind_artist,
                line = when {
                    inAll -> { { CellSubtitle(stringResource(R.string.library_kind_artist)) } }
                    albumCount != null -> {
                        { CellSubtitle(pluralStringResource(R.plurals.library_artist_row_album_count, albumCount, albumCount)) }
                    }
                    else -> null
                },
            )
        },
        modifier = modifier,
    )
}

/**
 * Home's Bun behind the cover; the kind, the version tag and the "E" on the
 * shape's band in the grid, at the row's end in the list.
 */
@Composable
private fun AlbumCell(
    album: Album,
    pinned: Boolean,
    inAll: Boolean,
    coverArtUrl: String?,
    requestSizePx: Int,
    extractColors: Boolean,
    progress: () -> Float,
    list: Boolean,
    metrics: LibraryMorphMetrics,
    titleMarquee: () -> Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val kindTag = coverKindTag(album.releaseType)
    val hasEndMarks = album.version != null || album.isExplicit || (kindTag != null && !inAll)
    LibraryMorphCell(
        progress = progress,
        list = list,
        metrics = metrics,
        interactionSource = interactionSource,
        onClick = onClick,
        onLongClick = onLongClick,
        artwork = {
            WidgetBackdropArtwork(
                model = coverArtUrl,
                kind = WidgetShapeKind.Album,
                contentDescription = album.name,
                extractBackdropColors = extractColors,
                interactionSource = interactionSource,
                requestSizePx = requestSizePx,
                version = album.version,
                explicit = album.isExplicit,
                kindTag = kindTag,
                pressMorph = false,
                bandAlpha = { 1f - progress().coerceIn(0f, 1f) },
            )
        },
        // The name alone: the kind, the version and the "E" are marks of their own.
        title = { CellTitle(nameWithoutKindSuffix(albumNameWithoutVersion(album.name, album.version), album.releaseType), marquee = titleMarquee()) },
        gridSubtitle = {
            CellPinnedLine(
                pinned = pinned,
                kind = R.string.library_kind_album,
                line = album.artist?.let { artist -> { CellSubtitle(artist) } },
            )
        },
        listSubtitle = {
            CellPinnedLine(
                pinned = pinned,
                kind = R.string.library_kind_album,
                line = if (inAll) {
                    { KindLine(kind = kindTag ?: stringResource(R.string.library_kind_album), creator = album.artist) }
                } else {
                    album.artist?.let { artist -> { CellSubtitle(artist) } }
                },
            )
        },
        trailing = if (hasEndMarks) {
            {
                RowEndBadges(
                    version = album.version,
                    explicit = album.isExplicit,
                    // All's line already names the kind.
                    kind = kindTag.takeIf { !inAll },
                )
            }
        } else {
            null
        },
        modifier = modifier,
    )
}

/** Home's Ghostish behind the cover (Recents' playlists). */
@Composable
private fun PlaylistCell(
    playlist: Playlist,
    pinned: Boolean,
    inAll: Boolean,
    coverArtUrl: String?,
    requestSizePx: Int,
    extractColors: Boolean,
    progress: () -> Float,
    list: Boolean,
    metrics: LibraryMorphMetrics,
    titleMarquee: () -> Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
) {
    val fallback = stringResource(R.string.library_playlist_fallback)
    val owner = playlist.owner?.takeIf { it.isNotBlank() }
    LibraryMorphCell(
        progress = progress,
        list = list,
        metrics = metrics,
        interactionSource = interactionSource,
        onClick = onClick,
        onLongClick = onLongClick,
        artwork = {
            WidgetBackdropArtwork(
                model = coverArtUrl,
                kind = WidgetShapeKind.Playlist,
                contentDescription = playlist.name,
                extractBackdropColors = extractColors,
                interactionSource = interactionSource,
                requestSizePx = requestSizePx,
                pressMorph = false,
            )
        },
        title = { CellTitle(playlist.name, marquee = titleMarquee()) },
        gridSubtitle = { LibraryPinnedLine(pinned) { CellSubtitle(owner ?: fallback) } },
        listSubtitle = {
            LibraryPinnedLine(pinned) {
                if (inAll) {
                    KindLine(kind = fallback, creator = owner)
                } else {
                    PlaylistMeta(playlist, modifier = Modifier.seamFade())
                }
            }
        },
        modifier = modifier,
    )
}

/**
 * Home's song circle behind the cover. The song playing now says so (its
 * circle turns into the rounded triangle, its title in the accent, the
 * equalizer before it); a song Yoin can't play is
 * dimmed, and a tap says why in place of its line.
 */
@Composable
private fun SongCell(
    song: Track,
    coverArtUrl: String?,
    requestSizePx: Int,
    extractColors: Boolean,
    isCurrent: Boolean,
    isPlaying: Boolean,
    hasNote: Boolean,
    progress: () -> Float,
    list: Boolean,
    metrics: LibraryMorphMetrics,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberYoinHaptics()
    val unavailable = song.isUnplayableAppleImport
    var showReason by remember { mutableStateOf(false) }
    val noteTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
    val titleColor by animateColorAsState(
        targetValue = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        animationSpec = YoinMotion.effectsSpring(),
        label = "songCellTitle",
    )
    val reason = stringResource(R.string.cmp_unavailable_apple_import)
    val artist = song.artist.orEmpty()
    LibraryMorphCell(
        progress = progress,
        list = list,
        metrics = metrics,
        interactionSource = interactionSource,
        onClick = {
            if (unavailable) {
                showReason = !showReason
            } else {
                haptics.performContextClick()
                onClick()
            }
        },
        onLongClick = onLongClick,
        contentAlpha = if (unavailable) UnavailableTrackAlpha else 1f,
        artwork = {
            WidgetBackdropArtwork(
                model = coverArtUrl,
                kind = WidgetShapeKind.Song,
                contentDescription = song.title.orEmpty(),
                extractBackdropColors = extractColors,
                interactionSource = interactionSource,
                requestSizePx = requestSizePx,
                pressMorph = false,
                current = isCurrent,
            )
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.seamFade()) {
                AnimatedVisibility(
                    visible = isCurrent,
                    enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                    exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                ) {
                    Icon(
                        painter = rememberEqualizerSymbolPainter(playing = isPlaying),
                        contentDescription = stringResource(R.string.detail_album_cd_now_playing),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 6.dp).size(16.dp),
                    )
                }
                Text(
                    text = song.title.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (song.isExplicit) {
                    ExplicitBadge(
                        textStyle = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = ExplicitBadgeGap),
                    )
                }
                NoteMarker(
                    visible = hasNote,
                    description = stringResource(R.string.cmp_song_cd_has_note),
                    tint = { noteTint },
                )
            }
        },
        gridSubtitle = { CellSubtitle(if (showReason) reason else artist) },
        listSubtitle = {
            if (showReason) {
                CellSubtitle(reason)
            } else {
                MetaLine(
                    groups = buildList {
                        if (artist.isNotBlank()) add(MetaGroup.Plain(artist))
                        song.shownAlbum.takeIf { it.isNotBlank() }?.let { add(MetaGroup.Plain(it, muted = true)) }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    overflow = MetaOverflow.Share,
                    modifier = Modifier.seamFade(),
                )
            }
        },
        trailing = song.durationSec?.let { seconds ->
            {
                Text(
                    text = formatTrackDuration(seconds),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.seamFade(),
                )
            }
        },
        modifier = modifier,
    )
}

