@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.tips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.component.YoinButtonGroup
import com.gpo.yoin.ui.inbox.InboxAccountState
import com.gpo.yoin.ui.inbox.InboxAccountUi
import com.gpo.yoin.ui.inbox.InboxAddSheetContent
import com.gpo.yoin.ui.inbox.InboxPane
import com.gpo.yoin.ui.inbox.InboxRowUi
import com.gpo.yoin.ui.inbox.InboxSheetMode
import com.gpo.yoin.ui.inbox.InboxSheetState
import com.gpo.yoin.ui.inbox.InboxUiState
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import com.gpo.yoin.ui.inbox.rememberInboxStage
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryInboxChip
import com.gpo.yoin.ui.library.LibraryInboxSlot
import com.gpo.yoin.ui.library.LibraryItem
import com.gpo.yoin.ui.library.LibrarySort
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.navigation.YoinSection
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Inbox (2026-12-04) on its real parts: Library's chip row with the Inbox chip first, the Inbox's list, its
 * "+" sheet's content and an opened piece, over the demo albums. Song recognition isn't offered yet,
 * so it isn't shown. Five steps:
 *
 * 1. Library at rest, then a tap on 收件箱: the list.
 * 2. 添加 → the sheet; 粘贴链接: the copied link kept (its receipt), the album on top of the list.
 * 3. A piece opened, and turned over to the accounts that have it.
 * 4. A piece pulled to the start: 加入资料库, its cover flies into its category.
 * 5. A piece pulled to the end: 归档.
 */
@Composable
internal fun InboxDemo(playing: Boolean) {
    val covers = demoCoverUrls()
    val albums = demoLibraryAlbums()
    val start = remember(covers) { demoInboxRows(covers) }
    var step by remember { mutableIntStateOf(0) }
    var inboxOn by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf(start) }
    var sheet by remember { mutableStateOf<InboxSheetState?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val stage = rememberInboxStage()
    val scope = rememberCoroutineScope()
    val springs = rememberInboxSprings()
    val added = remember(covers) { demoInboxAdded(covers) }
    val kept = remember(covers, added) { demoInboxKept(covers, added) }
    val library = remember(albums) {
        LibraryUiState.Content(
            selectedTab = LibraryTab.All,
            artists = emptyList(),
            albums = albums,
            songs = emptyList(),
            playlists = emptyList(),
            favorites = null,
            searchQuery = "",
            searchResults = null,
            isSearching = false,
            availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
            allItems = albums.map { LibraryItem.AlbumItem(it) },
            sorts = mapOf(LibraryTab.All to LibrarySort.Recents),
            sortOptions = mapOf(LibraryTab.All to listOf(LibrarySort.Recents, LibrarySort.Alphabetical)),
        )
    }

    /** Pulls [id]'s piece past the line toward [direction] (-1 start, +1 end) and lets it go. */
    suspend fun DemoFinger.pull(id: String, direction: Int) {
        moveTo("inboxRow-$id", fx = if (direction < 0) 0.8f else 0.2f)
        delay(250)
        val from = at("inboxRow-$id", fx = if (direction < 0) 0.8f else 0.2f)
        drag(from.x + direction * PullShare, from.y, PullMs) { p -> scope.launch { stage.pullOnWall?.invoke(id, direction * p * 0.6f) } }
        stage.leaveFromWall?.invoke(id, direction)
    }

    DemoSteps(step = step, lines = InboxSteps) {
        DemoPhone(playing = playing, script = {
            step = 0
            inboxOn = false
            rows = start
            sheet = null
            expanded = null
            delay(1_400)
            // 1. The chip.
            moveTo("libraryChip-Inbox")
            delay(250)
            tap { inboxOn = true }
            delay(1_400)
            // 2. Add: a copied link pasted (粘贴 at the field's end), kept as a shared one is.
            step = 1
            moveTo("inboxAdd")
            delay(250)
            tap { sheet = InboxSheetState(open = true) }
            delay(1_000)
            moveTo("inboxPaste", fx = 0.92f)
            delay(250)
            tap {
                sheet = InboxSheetState(open = true, mode = InboxSheetMode.Link, shared = kept)
                rows = listOf(added) + rows
            }
            delay(1_800)
            sheet = null
            delay(1_200)
            // 3. Open a piece.
            step = 2
            moveTo("inboxRow-${start[0].id}", fx = 0.4f)
            delay(250)
            tap { expanded = start[0].id }
            delay(1_000)
            // Turned over: where it was found.
            moveTo("inboxCardMore")
            delay(200)
            tap { stage.open?.let { card -> scope.launch { card.more.animateTo(1f, springs.place) } } }
            delay(1_700)
            // Pulled down, it goes back to its place.
            val from = at("inboxCardMore")
            drag(from.x, from.y + PullDownShare, PullDownMs) { p ->
                val far = p * PullDownShare * (stage.overlay?.size?.height ?: 0)
                scope.launch { stage.open?.pull?.snapTo(far) }
            }
            expanded = null
            delay(700)
            // 4. Pull to the start: 加入资料库.
            step = 3
            pull(start[1].id, -1)
            delay(2_000)
            // 5. Pull to the end: 归档.
            step = 4
            pull(start[2].id, 1)
            delay(1_600)
            lift()
            delay(1_000)
        }) {
            LibraryContent(
                uiState = library,
                onTabSelected = {},
                onSearchQueryChanged = {},
                onClearSearch = {},
                onNavigateToSettings = {},
                onArtistClick = {},
                onAlbumClick = {},
                onPlaylistClick = {},
                onSongClick = {},
                onRetry = {},
                coverArtUrlBuilder = null,
                modifier = Modifier.fillMaxSize(),
                inbox = LibraryInboxSlot(
                    chip = LibraryInboxChip(selected = inboxOn, full = false, onSelectedChange = { inboxOn = it }, onFullClick = {}),
                    stage = stage,
                ) { modifier ->
                    InboxPane(
                        state = InboxUiState(rows = rows, loaded = true),
                        onAddToLibrary = { id, _ -> rows = rows.filterNot { it.id == id } },
                        onArchive = { id -> rows = rows.filterNot { it.id == id } },
                        onResearch = { _, _ -> },
                        onAddClick = {},
                        onCapacityClick = {},
                        modifier = modifier,
                        now = DemoNow,
                        expandedOverride = { expanded },
                        addVisible = sheet == null,
                    )
                },
            )
            sheet?.let { shown ->
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    ) {
                        Box(Modifier.padding(top = 28.dp, bottom = 24.dp)) {
                            InboxAddSheetContent(shown, onPaste = {}, onPasteText = {}, onAdd = {}, onModeChange = {}, autoFocus = false, onPickImages = {}, onTakePhoto = {}, onPickAudio = {})
                        }
                    }
                }
            }
            if (sheet == null) {
                YoinButtonGroup(
                    selectedSection = YoinSection.LIBRARY,
                    currentTrackId = null,
                    currentTrackTitle = null,
                    currentTrackArtist = null,
                    currentTrackCoverArtUrl = null,
                    isPlaybackReady = false,
                    connectionErrorMessage = null,
                    onHomeClick = {},
                    onNowPlayingClick = {},
                    onLibraryClick = {},
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

/** The five steps' captions (copy: Rebecca, 2026-12-04). */
internal val InboxSteps = listOf(
    R.string.tip_inbox_step_1,
    R.string.tip_inbox_step_2,
    R.string.tip_inbox_step_3,
    R.string.tip_inbox_step_4,
    R.string.tip_inbox_step_5,
)

private const val DemoNow = 1_764_806_400_000L
private const val MinuteMs = 60_000L

/** How far across the screen a pull goes, and over how long. */
private const val PullShare = 0.42f
private const val PullMs = 650
private const val PullDownShare = 0.14f
private const val PullDownMs = 360

private fun demoAccounts(found: Boolean, title: String, detail: String) = listOf(
    InboxAccountUi(
        "demo-nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, isActive = true, // i18n-allow: service name
        state = if (found) InboxAccountState.Found(title, detail, null, null, false) else InboxAccountState.NotFound,
    ),
    InboxAccountUi(
        "demo-sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = false, // i18n-allow: service name
        state = InboxAccountState.Found(title, detail, null, null, inLibrary = !found),
    ),
)

private fun demoInboxRows(covers: List<String>): List<InboxRowUi> = listOf(
    Triple(0, InboxOrigin.Link, 12L),
    Triple(1, InboxOrigin.Searched, 140L),
    Triple(2, InboxOrigin.Scanned, 60L * 26),
    Triple(3, InboxOrigin.Shared, 60L * 24 * 3),
    Triple(5, InboxOrigin.Searched, 60L * 24 * 8),
).map { (i, origin, minutes) ->
    val album = DemoAlbums[i]
    val kind = if (origin == InboxOrigin.Scanned) InboxKind.Album else InboxKind.Song
    val title = if (kind == InboxKind.Album) album.name else DemoTrackTitles[i % DemoTrackTitles.size]
    InboxRowUi(
        id = "tip-inbox-$i",
        kind = kind,
        title = title,
        artist = album.artist,
        album = album.name.takeIf { kind == InboxKind.Song },
        coverUrl = covers[i],
        origin = origin,
        originService = "Spotify".takeIf { origin == InboxOrigin.Link || origin == InboxOrigin.Shared }, // i18n-allow: service name
        listedAt = DemoNow - minutes * MinuteMs,
        accounts = demoAccounts(found = true, title = title, detail = album.name),
    )
}

private fun demoInboxAdded(covers: List<String>): InboxRowUi {
    val album = DemoAlbums[4]
    return InboxRowUi(
        id = "tip-inbox-added",
        kind = InboxKind.Album,
        title = album.name,
        artist = album.artist,
        album = null,
        coverUrl = covers[4],
        origin = InboxOrigin.Shared,
        originService = "Spotify", // i18n-allow: service name
        listedAt = DemoNow,
        accounts = demoAccounts(found = true, title = album.name, detail = album.artist),
    )
}

/** The pasted link, kept and read: the receipt the sheet shows. */
private fun demoInboxKept(covers: List<String>, added: InboxRowUi) = ShareToInboxState.Kept(
    entryId = added.id,
    link = YoinMusicLink(
        YoinMusicLinkService.Spotify,
        YoinMusicLinkKind.Album,
        "tip-inbox-added",
        storefront = null,
        url = "https://open.spotify.com/album/tip-inbox-added",
    ),
    kind = InboxKind.Album,
    title = added.title,
    artist = added.artist,
    artworkUrl = covers[4],
    resolving = false,
)
