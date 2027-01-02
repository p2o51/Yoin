package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.app.latencyLive
import com.gpo.yoin.desktop.app.refreshAlbumSaved
import com.gpo.yoin.desktop.app.latencyTarget
import com.gpo.yoin.desktop.res.bar_library_add
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.NotePlace
import com.gpo.yoin.desktop.app.NoteRef
import com.gpo.yoin.desktop.app.Route
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.desktop.res.note_sticky_hint
import com.gpo.yoin.desktop.shell.NoteEditCard
import com.gpo.yoin.desktop.shell.NoteEditColors
import com.gpo.yoin.desktop.shell.NoteEditTags
import com.gpo.yoin.desktop.shell.noteMenu
import com.gpo.yoin.desktop.shell.noteMenuLabels
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.notes.toggleTodo
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryMembership
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.DashedSticky
import com.gpo.yoin.desktop.ported.component.NotesClipping
import com.gpo.yoin.desktop.ported.component.ScoreCookie
import com.gpo.yoin.desktop.ported.component.Sticky
import com.gpo.yoin.desktop.ported.component.Ticket
import com.gpo.yoin.desktop.ported.component.dotPaper
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.desktop.ported.component.scrapTilt
import com.gpo.yoin.desktop.ported.component.scrapbookColors
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.GoogleSansFlexRoundedDisplay
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.gpo.yoin.desktop.res.bar_unlike
import com.gpo.yoin.desktop.res.bar_like
import com.gpo.yoin.desktop.res.bar_library_added
import com.gpo.yoin.desktop.shell.menuTargetRing
import com.gpo.yoin.desktop.shell.popAnchor
import com.gpo.yoin.desktop.shell.itemMenu
import com.gpo.yoin.desktop.res.album_hint
import com.gpo.yoin.desktop.res.album_hint_win
import com.gpo.yoin.desktop.res.album_last_played
import com.gpo.yoin.desktop.res.album_play
import com.gpo.yoin.desktop.res.album_shuffle
import com.gpo.yoin.desktop.res.kind_album
import com.gpo.yoin.desktop.res.kind_playlist
import com.gpo.yoin.desktop.res.n_minutes
import com.gpo.yoin.desktop.res.n_plays
import com.gpo.yoin.desktop.res.n_tracks
import com.gpo.yoin.desktop.res.nav_back
import com.gpo.yoin.desktop.res.page_more
import com.gpo.yoin.desktop.res.note_save
import com.gpo.yoin.desktop.res.scrap_album_note
import com.gpo.yoin.desktop.res.scrap_close
import com.gpo.yoin.desktop.res.scrap_open
import com.gpo.yoin.desktop.shell.FailedState
import com.gpo.yoin.desktop.shell.Load
import com.gpo.yoin.desktop.shell.LoadingState
import com.gpo.yoin.desktop.shell.LocalMainWidth
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.ShellLayout
import com.gpo.yoin.desktop.shell.Tip
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.menuLabels
import com.gpo.yoin.desktop.shell.trackMenu
import com.gpo.yoin.desktop.shell.AlbumReviewLine
import com.gpo.yoin.desktop.shell.AlbumScoreKey
import com.gpo.yoin.desktop.shell.ScrapReview
import com.gpo.yoin.desktop.shell.requestRateAlbum
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.AlbumScore
import com.gpo.yoin.desktop.data.AlbumScoreKind
import com.gpo.yoin.shared.detail.ScrapbookTilt
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource
import com.gpo.yoin.desktop.app.latencyMark
import com.gpo.yoin.desktop.shell.ClickFire
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.desktop.shell.itemPlacement
import com.gpo.yoin.ui.component.formatTrackDurationMs

@Composable
fun AlbumPage(app: YoinApp, route: Route.Album) {
    val (load, retry) = rememberDetailLoad<TrackCollection>(app, ItemKind.ALBUM, route.id)
    // YOI-61 phase 2: until the album is read, the page stands on the item it was opened from (its head at once).
    val item = remember(route.id) { app.details.item(route.source, ItemKind.ALBUM, route.id) }
    val shown = (load as? Load.Ready)?.value ?: item?.let { TrackCollection(it, emptyList()) }
    if (shown != null) {
        CollectionPage(app, shown, focusTrackId = route.focusTrackId, openScrapbook = route.scrapbook, waiting = load.takeIf { it !is Load.Ready }, onRetry = retry)
    } else if (load is Load.Failed) {
        DetailFailedState(app, load.error, retry)
    } else {
        LoadingState()
    }
}

@Composable
fun PlaylistPage(app: YoinApp, route: Route.Playlist) {
    val (load, retry) = rememberDetailLoad<TrackCollection>(app, ItemKind.PLAYLIST, route.id)
    val item = remember(route.id) { app.details.item(route.source, ItemKind.PLAYLIST, route.id) }
    // A playlist write (here or from the popover) reads it again quietly: the page stays, the rows change in place
    // (Android's page re-reads after a removal); the rows hidden at once come back only if the read still has them.
    var fresh by remember(load) { mutableStateOf<TrackCollection?>(null) }
    val firstEpoch = remember(load) { app.playlistsEpoch }
    LaunchedEffect(load, app.playlistsEpoch) {
        if (load !is Load.Ready || app.playlistsEpoch == firstEpoch) return@LaunchedEffect
        val again = runCatching { app.loadDetail<TrackCollection>(ItemKind.PLAYLIST, route.id, refresh = true).await() }.getOrNull() ?: return@LaunchedEffect
        fresh = again
        app.hiddenPlaylistRows.remove(route.id)
    }
    val ready = (load as? Load.Ready)?.value
    val c = fresh ?: ready ?: item?.let { TrackCollection(it, emptyList()) }
    if (c != null) {
        val hidden = if (ready != null) app.hiddenPlaylistRows[route.id].orEmpty() else emptySet()
        val shown = c.copy(
            head = app.shownPlaylist(c.head),
            tracks = if (hidden.isEmpty()) c.tracks else c.tracks.filterIndexed { i, _ -> i !in hidden },
        )
        CollectionPage(app, shown, focusTrackId = null, rowIndex = { t -> rowIndexIn(c, hidden, t) }, waiting = load.takeIf { it !is Load.Ready }, onRetry = retry)
    } else if (load is Load.Failed) {
        DetailFailedState(app, load.error, retry)
    } else {
        LoadingState()
    }
}

/** The row's index in the playlist as read ([c]), for a shown list with [hidden] rows taken out. */
private fun rowIndexIn(c: TrackCollection, hidden: Set<Int>, shownIndex: Int): Int {
    var seen = -1
    for (i in c.tracks.indices) {
        if (i in hidden) continue
        seen++
        if (seen == shownIndex) return i
    }
    return shownIndex
}

/** Test tags of the album / playlist page header. */
object PageTags {
    const val TITLE = "page.title"
    const val MORE = "page.more"
    const val HINT = "page.hint"
    fun row(i: Int) = "page.row.$i"
    fun rowPlay(i: Int) = "page.row.$i.play"
}

/** How long the one-time album hint stays (Android `AlbumDesktopHintMs`, owner: 「3 秒钟后消失」). */
internal const val AlbumHintMs = 3_000L

/** The album's score: the mean of its rated songs (Memories' album rule), null when none is rated. */
fun albumScore(tracks: List<TrackItem>, ratings: Map<String, Float>): Float? =
    tracks.mapNotNull { ratings[it.key] }.takeIf { it.isNotEmpty() }?.average()?.toFloat()

/**
 * An album (or playlist) page (SPEC item 7): the track list uses the page; a single click on a song opens
 * the scrapbook on the right, scrolled to that song's entries (it scrolls on its own and has a close
 * key); a double click plays; a right click opens the track menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionPage(
    app: YoinApp,
    c: TrackCollection,
    focusTrackId: String?,
    rowIndex: (Int) -> Int = { it },
    openScrapbook: Boolean = false,
    waiting: Load<TrackCollection>? = null,
    onRetry: () -> Unit = {},
) {
    val stored by app.store.data.collectAsState()
    // Album links: the linked copies' records shown on this copy, as Android's scrapbook (pages/AlbumLinks.kt).
    val store = rememberLinkedStore(app, c, stored)
    // YOI-61 phase 4: observe only the playing track id so volume drags, position samples and play/pause don't recompose the page.
    val playingId by remember(app) { app.playback.map { it.current?.id }.distinctUntilChanged() }
        .collectAsState(app.playback.value.current?.id)
    val head = c.head
    val isAlbum = head.kind == ItemKind.ALBUM
    // [waiting]: the head only, from the item the page was opened from (YOI-61 phase 2) — the songs are being read.
    val pending = waiting != null
    var selected by remember(head.key, pending) { mutableStateOf(focusTrackId?.let { id -> c.tracks.firstOrNull { it.track.id == id }?.key }) }
    var scrapOpen by remember(head.key) { mutableStateOf((focusTrackId != null || openScrapbook) && isAlbum) }
    // The songs' average (kept for Home and the rail) and, for an album, your own score and review (Mac 0.8 WP14):
    // the page shows Android's albumScore() — yours, else the average with "N/M rated", else none.
    val average = remember(c.tracks, store.ratings) { albumScore(c.tracks, store.ratings) }
    val ratedCount = remember(c.tracks, store.ratings) { c.tracks.count { store.ratings[it.key] != null } }
    val trackIds = remember(c.tracks) { c.tracks.mapTo(HashSet(c.tracks.size * 2)) { it.track.id } }
    val lastPlay = remember(store.plays, trackIds) {
        if (trackIds.isEmpty()) null else store.plays.firstOrNull { it.track.id in trackIds }?.playedAt
    }
    LaunchedEffect(average, head.key, pending) { if (isAlbum && !pending) app.store.setAlbumScore(head.key, average) }
    val own = remember(isAlbum, head.source, head.id, store.albumRatings, store.activeAccountId, store.accounts) {
        if (isAlbum) store.albumRatingOf(head.source, head.id) else null
    }
    val score = com.gpo.yoin.desktop.shell.albumScoreOf(own, average, ratedCount)
    val rate = { anchor: String -> app.requestRateAlbum(head, average, ratedCount, c.tracks.size, anchor) }
    val mainW = LocalMainWidth.current
    val side = mainW >= ShellLayout.ALBUM_SIDE_BY_SIDE
    val labels = menuLabels()
    // Your review's one line in the header was cut: then the board has the whole of it.
    var reviewCut by remember(head.key) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Header(app, c, score, own, ratedCount, average, lastPlay, scrapOpen && isAlbum, onToggleScrap = { scrapOpen = !scrapOpen }, onRate = rate, onReviewCut = { reviewCut = it }, pending = pending)
            Row(Modifier.weight(1f).fillMaxWidth()) {
                val listVisible = !(scrapOpen && !side)
                if (waiting != null) {
                    // The songs are being read: nothing for a moment, then a quiet ring; a failure says so in place.
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        if (waiting is Load.Failed) FailedState(waiting.error, onRetry) else LoadingState()
                    }
                } else if (listVisible) {
                    TrackList(
                        app, c, store, playingId, selected,
                        onSelect = { t -> selected = t.key; if (isAlbum) scrapOpen = true },
                        labels = labels,
                        onViewScrapbook = { t -> selected = t.key; scrapOpen = true },
                        rowIndex = rowIndex,
                        modifier = Modifier.weight(if (scrapOpen && side) 0.44f else 1f),
                    )
                }
                AnimatedVisibility(
                    scrapOpen && !pending,
                    modifier = Modifier.weight(if (side) 0.56f else 1f),
                    enter = expandHorizontally(YoinMotion.spatialSpring(), expandFrom = Alignment.Start) + fadeIn(YoinMotion.defaultEffectsSpec()),
                    exit = shrinkHorizontally(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Start) + fadeOut(YoinMotion.fastEffectsSpec()),
                ) {
                    Scrapbook(app, c, store, playingId, selected, own, BoardRule.of(mainW, beside = side, own?.words != null, reviewCut), onRate = rate) { scrapOpen = false }
                }
            }
        }
        // How the list works, once (D8, owner 2026-12-16): the first album page shows a pill for 3 s, then never repeats.
        if (isAlbum) {
            AlbumHint(
                app = app,
                ready = !pending && c.tracks.isNotEmpty(),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            )
        }
    }
}

/** The one-time album hint (Android `AlbumDesktopHint`): a pill on the inverse surface that rises in, stays [AlbumHintMs] and sinks away. */
@Composable
private fun AlbumHint(app: YoinApp, ready: Boolean, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(app, ready) {
        if (!ready || app.store.data.value.settings.albumTipShown) return@LaunchedEffect
        app.store.settings { it.copy(albumTipShown = true) }
        visible = true
        kotlinx.coroutines.delay(AlbumHintMs)
        visible = false
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = slideInVertically(YoinMotion.spatialSpring()) { if (YoinMotion.reduced) 0 else it / 2 } + fadeIn(YoinMotion.defaultEffectsSpec()),
        exit = slideOutVertically(YoinMotion.spatialSpring()) { if (YoinMotion.reduced) 0 else it / 2 } + fadeOut(YoinMotion.surfaceExitSpec()),
    ) {
        Surface(
            shape = YoinShapeTokens.ExtraLarge,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 6.dp,
            modifier = Modifier
                .testTag(PageTags.HINT)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(
                text = stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.album_hint, Res.string.album_hint_win)),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun Header(
    app: YoinApp,
    c: TrackCollection,
    score: AlbumScore,
    own: AlbumRatingRecord?,
    ratedCount: Int,
    average: Float?,
    lastPlay: Long?,
    scrapOpen: Boolean,
    onToggleScrap: () -> Unit,
    onRate: (String) -> Unit,
    onReviewCut: (Boolean) -> Unit = {},
    pending: Boolean = false,
) {
    val head = c.head
    // While the songs are read the facts come from the item (its song count and length, when the list had them).
    val minutes = if (pending) (head.durationSec ?: 0) / 60L else c.tracks.sumOf { (it.track.durationMs ?: 0L) } / 60_000
    val songCount = if (pending) head.songCount else c.tracks.size
    val playScope = androidx.compose.runtime.rememberCoroutineScope()
    // What the library has of the album, for the ⋯ / cover menu's library row and the songs' keys (Android's detail menu);
    // asked again once the songs are read, and when the window comes back to the front.
    LaunchedEffect(head.key, pending, app.forwardEpoch) { app.refreshAlbumSaved(head) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundKey(YoinSymbols.Back, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "Esc", size = 44.dp)
        Spacer(Modifier.width(12.dp))
        val roomy = BoardRule.headerCover(LocalMainWidth.current)
        if (roomy) {
            val labels = menuLabels()
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            // Right-click the cover: the album / playlist menu (Add to playlist ›, Clear album scores…); it keeps a ring.
            CoverImage(
                head.coverUrl,
                Modifier.size(76.dp).popAnchor(app, com.gpo.yoin.desktop.app.Anchors.ALBUM_COVER).menuTargetRing(app, head.key, YoinArtworkShapes.Thumb)
                    .contextMenu({ app.openMenu(it) }) { at -> itemMenu(app, labels, at, head, scope, onItsPage = true) },
                YoinArtworkShapes.Thumb, requestSize = 152.dp,
                fallbackIcon = if (head.kind == ItemKind.PLAYLIST) YoinSymbols.Playlist else YoinSymbols.MusicNote, letterName = head.letterName,
            )
        }
        // Android's album header (AlbumDetailScreen title cluster): the title, then one line of who and what
        // (artist · Album · year) in one size, then a quieter line of facts (YOI-43: one run of mixed sizes
        // and weights read as cramped).
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val titleStyle = MaterialTheme.typography.headlineMedium.copy(fontFamily = GoogleSansFlexRoundedDisplay, fontWeight = FontWeight.Medium)
                Text(
                    // Apple Music's " - EP" / " - Single" isn't said twice: the kind is in the line below (Android `nameWithoutKindSuffix`).
                    if (head.kind == ItemKind.ALBUM) com.gpo.yoin.shared.release.YoinReleaseMarks.nameWithoutKindSuffix(head.title, head.releaseKind) else head.title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).popAnchor(app, com.gpo.yoin.desktop.app.Anchors.PAGE_TITLE).testTag(PageTags.TITLE)
                        .let { m -> val (pa, ps) = com.gpo.yoin.desktop.app.LocalProbePage.current; m.latencyMark("page.content", head.key, pa, ps) },
                )
                // The album's E (Android: after the title in the header).
                if (head.explicit || (head.kind == ItemKind.ALBUM && c.tracks.any { it.explicit })) {
                    Spacer(Modifier.width(10.dp))
                    com.gpo.yoin.ui.component.ExplicitBadge(titleStyle)
                }
            }
            val line = MaterialTheme.typography.bodyLarge
            val dot = @Composable { Text("·", style = line, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) }
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                head.subtitle?.let { s ->
                    Text(
                        s, style = line.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).then(
                            if (head.artistId != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { app.nav.go(Route.Artist(head.artistId, head.source)) } else Modifier,
                        ),
                    )
                    dot()
                }
                // Android's header kind (`headerKind`: the real one, Album when unknown).
                val kind = if (head.kind == ItemKind.ALBUM) com.gpo.yoin.ui.component.releaseKindLabel(com.gpo.yoin.shared.release.YoinReleaseMarks.headerKind(head.releaseKind)).orEmpty()
                else stringResource(Res.string.kind_playlist)
                Text(kind, style = line.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.primary, maxLines = 1)
                head.year?.let {
                    dot()
                    Text(it.toString(), style = line.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
            val facts = listOfNotNull(
                songCount?.let { stringResource(Res.string.n_tracks, it) },
                minutes.takeIf { !pending || it > 0 }?.let { stringResource(Res.string.n_minutes, it.toInt()) },
                lastPlay?.let { timeAgo(it) }?.let { stringResource(Res.string.album_last_played, it) },
            ).joinToString("  ·  ")
            Text(
                facts, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
            )
            // Your review, one line (Android's page-1 comment); a click edits it in Rate and comment.
            if (own?.words != null) AlbumReviewLine(app, own, onReviewCut) { onRate(com.gpo.yoin.desktop.app.Anchors.ALBUM_REVIEW) }
        }
        // D8 (owner 2026-12-16: the bar was crammed with keys): the score, then only Play and Shuffle, then ⋯. The
        // scrapbook toggle and Download live in ⋯ (a song's click opens the scrapbook too, and it has its own ✕); the
        // download key comes back beside Play only while the album is downloading, downloaded or failed, so its
        // ring and tick still show. The title column gets the room the keys gave up.
        if (head.kind == ItemKind.ALBUM) {
            // Your score, else the songs' average, else the empty mould: a click opens Rate and comment (Android's
            // emblem on page 1 opens the rate sheet).
            AlbumScoreKey(app, head, score, ratedCount, c.tracks.size, average)
            Spacer(Modifier.width(16.dp))
        } else if (score.shown != null && roomy) {
            ScoreCookie(score.shown, size = 44.dp, average = true)
            Spacer(Modifier.width(16.dp))
        }
        // Download (Navidrome / Subsonic), only once it has a state to show: a ring while the songs come down, the tick.
        com.gpo.yoin.desktop.offline.DownloadKey(app, head, c.tracks, pending, onlyWithStatus = true, trailingGap = 8.dp)
        // Before the songs are read, Play and Shuffle read them first (the same read the page is waiting for).
        PlayButton(stringResource(Res.string.album_play)) {
            if (pending) playScope.launch { app.playItem(head) } else app.play(c.tracks, 0, c.playContext())
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer)) {
            RoundKey(
                YoinSymbols.Shuffle, stringResource(Res.string.album_shuffle),
                { if (pending) playScope.launch { app.playItem(head, shuffle = true) } else app.play(c.tracks.shuffled()) },
                size = 48.dp, tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Spacer(Modifier.width(8.dp))
        // ⋯ (Android's detail ▾ / overflow): the album / playlist menu under the key — the scrapbook (an album's), then
        // Play next … Download, Copy link, Open in …, and a playlist of the user's own Rename… / Delete playlist….
        run {
            val labels = menuLabels()
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val scrapLabel = stringResource(if (scrapOpen) Res.string.scrap_close else Res.string.scrap_open)
            RoundKey(
                YoinSymbols.MoreHorizontal, stringResource(Res.string.page_more),
                {
                    val anchorRect = app.anchors[com.gpo.yoin.desktop.app.Anchors.PAGE_MORE]
                    val at = anchorRect?.bottomRight ?: androidx.compose.ui.geometry.Offset.Zero
                    val page = if (head.kind == ItemKind.ALBUM) {
                        listOf(com.gpo.yoin.desktop.shell.MenuAction(YoinSymbols.Note, scrapLabel, onClick = onToggleScrap))
                    } else {
                        emptyList()
                    }
                    app.openMenu(
                        itemMenu(app, labels, at, head, scope, anchor = com.gpo.yoin.desktop.app.Anchors.PAGE_MORE, onItsPage = true, pageActions = page, withPlay = false),
                    )
                },
                modifier = Modifier.popAnchor(app, com.gpo.yoin.desktop.app.Anchors.PAGE_MORE).testTag(PageTags.MORE),
                selected = app.menu?.anchor == com.gpo.yoin.desktop.app.Anchors.PAGE_MORE,
            )
        }
    }
}

@Composable
fun PlayButton(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg by animateColorAsState(if (hovered) MaterialTheme.colorScheme.primary.copy(alpha = 0.88f) else MaterialTheme.colorScheme.primary, YoinMotion.fastEffectsSpec())
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier.height(48.dp).clip(YoinShapeTokens.Full).background(if (pressed) MaterialTheme.colorScheme.primary.copy(alpha = 0.80f) else bg)
            .desktopClickable(fire = ClickFire.Release, interactionSource = source, indication = null, focusShape = YoinShapeTokens.Full, onClick = onClick)
            .padding(start = 18.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.PlayFilled, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackList(
    app: YoinApp,
    c: TrackCollection,
    store: StoreData,
    playingId: String?,
    selected: String?,
    onSelect: (TrackItem) -> Unit,
    labels: com.gpo.yoin.desktop.shell.MenuLabels,
    onViewScrapbook: (TrackItem) -> Unit,
    rowIndex: (Int) -> Int = { it },
    modifier: Modifier,
) {
    val isAlbum = c.head.kind == ItemKind.ALBUM
    val hearts by app.marks.hearts.collectAsState()
    val listState = rememberLazyListState()
    val probeId = remember { Any() } // the latency probe: each list drawn anew counts as a change, even of the same album
    Box(
        modifier.fillMaxHeight().latencyTarget("album.list")
            .latencyLive("album.scroll") { listState.firstVisibleItemIndex * 100_000 + listState.firstVisibleItemScrollOffset },
    ) {
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)) {
        // A playlist may list a song twice: its rows are keyed by place too.
        itemsIndexed(c.tracks, key = { i, t -> if (isAlbum) t.key else "${rowIndex(i)}:${t.key}" }) { i, t ->
            val source = remember { MutableInteractionSource() }
            val hovered by source.collectIsHoveredAsState()
            val now = t.track.id == playingId
            val sel = t.key == selected
            // Hover and press: the theme's state layer (instant); the selection is the container fill.
            val bg = if (sel) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
            val heart = app.marks.heartOf(t, hearts)
            val score = store.ratings[t.key]
            Row(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(bg).testTag(PageTags.row(i))
                    .menuTargetRing(app, t.key, RoundedCornerShape(12.dp))
                    .then(if (i == 0) Modifier.popAnchor(app, com.gpo.yoin.desktop.app.Anchors.ALBUM_ROWS).latencyMark("page.tracks", "${c.head.key}#" + System.identityHashCode(probeId)) else Modifier)
                    .contextMenu({ app.openMenu(it) }) { at ->
                        trackMenu(
                            app, labels, at, t, c.tracks, i, onViewScrapbook = if (isAlbum) ({ onViewScrapbook(t) }) else null,
                            playlist = c.head.takeIf { !isAlbum }, playlistRow = rowIndex(i),
                        )
                    }
                    // YOI-61: the press selects (AppKit tables select on mouse-down); the second click of a double-click
                    // (macOS's click count) plays — the first is never held back to wait for it.
                    .desktopClickable(
                        interactionSource = source,
                        onDoubleClick = { app.play(c.tracks, i, c.playContext()) },
                    ) { onSelect(t) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                    when {
                        now -> Icon(YoinSymbols.Equalizer, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        // The hover's play glyph plays (Spotify's row), on release; its press never selects the row.
                        hovered -> Box(
                            Modifier.size(28.dp).clip(CircleShape).testTag(PageTags.rowPlay(i))
                                .desktopClickable(fire = ClickFire.Release, onClickLabel = labels.play) { app.play(c.tracks, i, c.playContext()) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(YoinSymbols.PlayFilled, labels.play, modifier = Modifier.size(16.dp)) }
                        else -> Text("${if (isAlbum) (t.number ?: i + 1) else i + 1}", style = MaterialTheme.typography.bodyMedium.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!isAlbum) {
                    CoverImage(t.track.coverUrl, Modifier.padding(start = 8.dp).size(36.dp), YoinArtworkShapes.Thumb, requestSize = 72.dp)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            t.track.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false),
                        )
                        if (t.explicit) {
                            Spacer(Modifier.width(6.dp))
                            com.gpo.yoin.ui.component.ExplicitBadge(MaterialTheme.typography.bodyLarge)
                        }
                        if (store.notes[t.key].orEmpty().isNotEmpty()) {
                            Icon(YoinSymbols.Note, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp).size(14.dp))
                        }
                        com.gpo.yoin.desktop.offline.DownloadedMark(app, t)
                    }
                    if (!isAlbum || t.track.artist != c.head.subtitle) {
                        Text(t.track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(score?.let { ratingLabel(it) } ?: "", style = MaterialTheme.typography.labelLarge.withTabularFigures().copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(40.dp))
                Text(t.track.durationMs?.let { formatTrackDurationMs(it, hours = true) } ?: "", style = MaterialTheme.typography.bodyMedium.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
                TrackHeartKey(heart) { app.toggleLike(t) }
            }
        }
        // The release closes the list (Android AlbumReleaseDateLine): the date, then the label, set apart from
        // the songs. How to use the list is a tooltip on the songs and a one-time tip, not a line here (YOI-43).
        if (c.releaseDate != null || c.labels.isNotEmpty()) {
            item {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    releaseDateText(c.releaseDate)?.let { Text(it, style = MaterialTheme.typography.labelLarge.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    c.labels.firstOrNull()?.let { Text("℗ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)) }
                }
            }
        }
    }
    PageScrollbar(listState)
    }
}

/**
 * What the scrapbook's head shows beside the page (51, YOI-250: the board leaves out what the page already shows). The
 * page's header always has the title, the score (a click rates and comments); so the board has none of them, nor the pen.
 */
data class BoardRule(
    /** The cover: only while the header is too narrow for its own. */
    val cover: Boolean,
    /** Your review as a clipping: only when the header's one line can't show it whole. */
    val review: Boolean,
    /** The release date: beside the list it stands at the list's foot already. */
    val released: Boolean,
) {
    companion object {
        /** The header has its cover from this page width. */
        fun headerCover(mainWidth: Float) = mainWidth >= 720f

        fun of(mainWidth: Float, beside: Boolean, reviewed: Boolean, reviewCut: Boolean) =
            BoardRule(cover = !headerCover(mainWidth), review = reviewed && reviewCut, released = !beside)
    }
}

/**
 * The album's scrapbook (Android AlbumScrapbookPage, cut down): dot paper; what the page's header lacks ([BoardRule]);
 * the album notes as stickies with a dashed one to add; then a cluster per song that has something on it
 * (score, heart, notes) or is selected: its ticket and its notes. It scrolls on its own and follows the
 * selected song.
 */
@Composable
private fun Scrapbook(
    app: YoinApp,
    c: TrackCollection,
    store: StoreData,
    playingId: String?,
    selected: String?,
    own: AlbumRatingRecord?,
    rule: BoardRule,
    onRate: (String) -> Unit,
    onClose: () -> Unit,
) {
    val colors = scrapbookColors()
    val seed = c.head.id
    val albumKey = c.head.key
    val best = c.tracks.maxByOrNull { store.ratings[it.key] ?: -1f }?.takeIf { store.ratings[it.key] != null }?.key
    val hearts by app.marks.hearts.collectAsState()
    fun liked(t: TrackItem) = (app.marks.heartOf(t, hearts) as? Heart.Favorite)?.liked == true
    val clusters = c.tracks.filter { t ->
        t.key == selected || store.ratings[t.key] != null || liked(t) || store.notes[t.key].orEmpty().isNotEmpty()
    }
    val list = rememberLazyListState()
    // The phone's About for the album (cloud sync, read only), Apple Music's own notes, and the credits line (WP6, YOI-34).
    val about = remember(store.albumAbouts, albumKey, c.labels, c.releaseDate, c.editorialNotes) {
        com.gpo.yoin.desktop.data.AlbumAboutView.of(store.albumAbouts, albumKey, c.labels, c.releaseDate, c.editorialNotes)
    }
    val hasAbout = about.form != com.gpo.yoin.desktop.data.AlbumAboutView.Form.NONE
    val released = c.releaseDate.takeIf { rule.released }
    val hasHead = rule.cover || rule.review || released != null || about.credits.any { it.date == null }
    val leading = 1 + (if (hasHead) 1 else 0) + (if (hasAbout) 1 else 0) // the head, the stickies, the About
    LaunchedEffect(selected, clusters.size) {
        val i = clusters.indexOfFirst { it.key == selected }
        if (i >= 0) list.animateScrollToItem(leading + i)
    }
    val draft = remember(albumKey) { app.albumNoteDraft(c.head) }
    var writing by remember(draft) { mutableStateOf(draft.text.isNotEmpty()) }
    val noteLabels = noteMenuLabels()
    val stickyHint = stringResource(Res.string.note_sticky_hint)
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().padding(end = 12.dp, bottom = 12.dp, top = 8.dp).clip(RoundedCornerShape(24.dp)).background(colors.paper).dotPaper(colors.dots)) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (hasHead) {
                item(key = "head") {
                    // The ✕ keeps its corner free.
                    Row(Modifier.padding(end = 36.dp), verticalAlignment = Alignment.Top) {
                        if (rule.cover) {
                            CoverImage(c.head.coverUrl, Modifier.padding(end = 28.dp).size(150.dp).scrapTilt(ScrapbookTilt.tilt(seed, "cover", ScrapbookTilt.COVER)), YoinArtworkShapes.Hero, requestSize = 300.dp)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            // Android's credits line (label · producer · mastering · recorded …), the date first.
                            com.gpo.yoin.desktop.ported.component.AlbumCreditsBlock(about.credits, released, colors)
                            if (rule.review && own != null) {
                                ScrapReview(app, own, ScrapbookTilt.tilt(seed, "review", ScrapbookTilt.CARD), colors) { onRate(com.gpo.yoin.desktop.app.Anchors.ALBUM_SCRAP_REVIEW) }
                            }
                        }
                    }
                }
            }
            item(key = "stickies") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Android `observeForAlbum`: oldest first. A click opens one in place (the note card); right-click = its menu.
                    store.albumNotes[albumKey].orEmpty().sortedBy { it.createdAt }.forEach { n ->
                        val ref = NoteRef(albumKey, n.id, album = true)
                        if (app.editingNote == ref && app.editingIn == NotePlace.SCRAPBOOK) {
                            val edit = remember(ref, n.text) { app.noteEdit(ref, n.text) }
                            NoteEditCard(
                                draft = edit, positionMs = null,
                                colors = NoteEditColors(colors.sticky, colors.onSticky, colors.onSticky, colors.onSticky, colors.sticky),
                                canDelete = true,
                                onDelete = { app.deleteNote(ref) },
                                onDone = { t -> app.finishEditing(ref, edit, t) },
                                onCancel = { app.stopEditing(ref) },
                                hint = stickyHint,
                                onTyping = { app.typing = it },
                                modifier = Modifier.widthIn(max = 360.dp),
                            )
                        } else {
                            Sticky(
                                n.text, shortDate(n.createdAt), ScrapbookTilt.tilt(seed, n.id, ScrapbookTilt.PAPER), colors,
                                Modifier.widthIn(max = 320.dp).testTag(NoteEditTags.row(n.id))
                                    .contextMenu({ app.openMenu(it) }) { at -> noteMenu(app, noteLabels, at, ref, n, playingHere = false, place = NotePlace.SCRAPBOOK) }
                                    .pointerHoverIcon(PointerIcon.Hand).clickable { app.startEditing(ref, NotePlace.SCRAPBOOK) },
                                onToggle = { line -> app.toggleTodo(ref, n.text, line) },
                            )
                        }
                    }
                    if (writing) {
                        Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(6.dp)).background(colors.sticky).padding(14.dp)) {
                            Box {
                                if (draft.text.isEmpty()) Text(stringResource(Res.string.scrap_album_note), color = colors.onSticky.copy(alpha = 0.6f), style = MaterialTheme.typography.bodyMedium)
                                com.gpo.yoin.desktop.notes.NoteField(
                                    draft,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSticky),
                                    ink = com.gpo.yoin.desktop.ported.component.NoteInk(colors.ink),
                                    quiet = colors.onSticky.copy(alpha = 0.45f),
                                    cursor = colors.onSticky,
                                    onFocus = { app.typing = it },
                                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                                        .onPreviewKeyEvent { e ->
                                            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { writing = false; draft.setText(""); true } else false
                                        },
                                )
                            }
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                com.gpo.yoin.desktop.notes.NoteFormatBar(draft, colors.onSticky, focus, Modifier.weight(1f).offset(x = (-6).dp))
                                Text(
                                    stringResource(Res.string.note_save), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = colors.onSticky,
                                    modifier = Modifier.pointerHoverIcon(PointerIcon.Hand).clickable {
                                        if (draft.text.isNotBlank()) app.addAlbumNote(c.head, draft.text)
                                        draft.setText("")
                                        writing = false
                                    },
                                )
                            }
                        }
                        // Just opened, not back with words left from before.
                        LaunchedEffect(Unit) { if (draft.text.isEmpty()) runCatching { focus.requestFocus() } }
                    } else {
                        Tip(stringResource(Res.string.scrap_album_note)) { DashedSticky(colors, { writing = true }, label = stringResource(Res.string.scrap_album_note)) }
                    }
                    // Album links (Android's link hint, linked line and Link to…): pages/AlbumLinks.kt.
                    AlbumLinkPiece(app, c, colors)
                }
            }
            // Android's order: the About right after the opening, before the songs.
            if (hasAbout) {
                item(key = "about") {
                    com.gpo.yoin.desktop.ported.component.AlbumAboutPiece(about, ScrapbookTilt.tilt(seed, "albumabout", ScrapbookTilt.CARD))
                }
            }
            itemsIndexed(clusters, key = { _, t -> "c:" + t.key }) { i, t ->
                val notes = store.notes[t.key].orEmpty().sortedBy { it.atMs ?: -1 }
                val mirror = (i % 2 == 1) xor ScrapbookTilt.startsMirrored(seed)
                Column(
                    Modifier.fillMaxWidth().then(itemPlacement()),
                    horizontalAlignment = if (mirror) Alignment.End else Alignment.Start,
                ) {
                    val plays = t.playCount
                    Ticket(
                        number = t.number, title = t.track.title,
                        meta = listOfNotNull(t.track.durationMs?.let { formatTrackDurationMs(it, hours = true) }, plays?.let { stringResource(Res.string.n_plays, it) }).joinToString("  "),
                        score = store.ratings[t.key], liked = liked(t), best = t.key == best,
                        playing = t.track.id == playingId,
                        tilt = ScrapbookTilt.tilt(seed, t.track.id, ScrapbookTilt.TICKET), colors = colors,
                        onClick = { app.play(c.tracks, c.tracks.indexOf(t), c.playContext()) },
                        modifier = Modifier.widthIn(min = 200.dp, max = 320.dp).fillMaxWidth(),
                    )
                    // The note open for editing leaves the clipping and sits under it as the note card.
                    val editing = notes.firstOrNull { app.editingNote == NoteRef(t.key, it.id) && app.editingIn == NotePlace.SCRAPBOOK }
                    val shown = notes.filter { it !== editing }
                    val playingHere = playingId == t.track.id
                    if (shown.isNotEmpty()) {
                        NotesClipping(
                            shown.map { n -> n.atMs?.let { formatTrackDurationMs(it, hours = true) } to n.text },
                            ScrapbookTilt.tilt(seed, t.track.id + "/notes", ScrapbookTilt.CARD), colors,
                            modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp).widthIn(max = 380.dp),
                            onLine = { li ->
                                val n = shown[li]
                                if (playingId != t.track.id) app.play(c.tracks, c.tracks.indexOf(t), c.playContext())
                                n.atMs?.let { app.player.seekTo(it) }
                            },
                            lineModifier = { li ->
                                val n = shown[li]
                                Modifier.testTag(NoteEditTags.row(n.id))
                                    .contextMenu({ app.openMenu(it) }) { at -> noteMenu(app, noteLabels, at, NoteRef(t.key, n.id), n, playingHere, NotePlace.SCRAPBOOK) }
                            },
                            onToggle = { li, line -> shown.getOrNull(li)?.let { n -> app.toggleTodo(NoteRef(t.key, n.id), n.text, line) } },
                        )
                    }
                    if (editing != null) {
                        val ref = NoteRef(t.key, editing.id)
                        val edit = remember(ref, editing.text) { app.noteEdit(ref, editing.text) }
                        NoteEditCard(
                            draft = edit, positionMs = editing.atMs,
                            colors = NoteEditColors(colors.clipping, colors.onClipping, colors.ink, colors.ink, colors.onInk),
                            canDelete = true,
                            onDelete = { app.deleteNote(ref) },
                            onDone = { text -> app.finishEditing(ref, edit, text) },
                            onCancel = { app.stopEditing(ref) },
                            nowMs = if (playingHere) app::positionNow else null,
                            onAlignToNow = { text, atMs -> app.finishEditing(ref, edit, text, atMs) },
                            onTyping = { app.typing = it },
                            modifier = Modifier.padding(top = 6.dp, start = 24.dp, end = 24.dp).widthIn(max = 380.dp),
                        )
                    }
                }
            }
            // 被提及: every note and review on this Mac that names the album or one of its songs (Android's scrapbook foot).
            item(key = "backlinks") {
                com.gpo.yoin.desktop.notes.AlbumBacklinks(app, c, colors.ink, colors.clipping, colors.onClipping, Modifier.padding(top = 8.dp).widthIn(max = 460.dp))
            }
        }
        PageScrollbar(list)
        Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
            RoundKey(YoinSymbols.Close, stringResource(Res.string.scrap_close), onClose, size = 36.dp, iconSize = 18.dp)
        }
    }
}

/**
 * A row's heart (Android album rows: the favorite toggle where the service has favorites, else the
 * library button): Subsonic likes, Apple Music adds to the library (and shows it's there).
 */
@Composable
private fun TrackHeartKey(heart: Heart, onClick: () -> Unit) {
    val on = heart.on
    val enabled = when (heart) {
        is Heart.Favorite -> true
        is Heart.Library -> heart.membership != LibraryMembership.ADDED && !heart.working
        Heart.None -> false
    }
    if (heart == Heart.None) {
        Spacer(Modifier.size(32.dp))
        return
    }
    val heartLabel = stringResource(
        when (heart) {
            is Heart.Library -> if (heart.membership == LibraryMembership.ADDED) Res.string.bar_library_added else Res.string.bar_library_add
            else -> if (on) Res.string.bar_unlike else Res.string.bar_like
        },
    )
    Box(
        Modifier.size(32.dp).clip(CircleShape)
            .background(if (on) MaterialTheme.colorScheme.tertiaryContainer else Color.Transparent)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick) else Modifier)
            // VoiceOver: the row's heart says what it does (the glyph alone doesn't).
            .semantics(mergeDescendants = true) { contentDescription = heartLabel },
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (on) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        when {
            heart is Heart.Library && heart.working ->
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = tint, strokeWidth = 2.dp)
            heart is Heart.Library -> Icon(
                when (heart.membership) {
                    LibraryMembership.ADDED -> YoinSymbols.LibraryAdded
                    LibraryMembership.PENDING -> YoinSymbols.Refresh
                    else -> YoinSymbols.LibraryAdd
                },
                null, Modifier.size(18.dp), tint = tint,
            )
            else -> Icon(if (on) YoinSymbols.FavoriteFilled else YoinSymbols.Favorite, null, Modifier.size(18.dp), tint = tint)
        }
    }
}

/** What a play from this page starts on Spotify: the album or the playlist itself (Android `ActivityContext`). */
internal fun TrackCollection.playContext(): com.gpo.yoin.desktop.player.PlayContext? = when (head.kind) {
    ItemKind.ALBUM -> com.gpo.yoin.desktop.player.PlayContext.Album(head.id)
    ItemKind.PLAYLIST -> com.gpo.yoin.desktop.player.PlayContext.Playlist(head.id)
    else -> null
}
