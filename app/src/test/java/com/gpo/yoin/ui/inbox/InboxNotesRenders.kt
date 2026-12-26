package com.gpo.yoin.ui.inbox

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistMatchProgress
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibraryContent
import com.gpo.yoin.ui.library.LibraryInboxChip
import com.gpo.yoin.ui.library.LibraryInboxSlot
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of an imported playlist and of an opened song (not a check: skipped unless YOIN_RENDER_OUT names a
 * folder): the playlist pulled to the start on the wall, the page of its songs at rest and scrolled, a song's card
 * and its other side. Songs and accounts are made up. Files: `<YOIN_RENDER_OUT>/<what>-<frame>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxNotesRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxNotesRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File
    private var page by mutableStateOf<InboxPlaylistPageState?>(null)
    private var listAdd by mutableStateOf(InboxPlaylistAdd.Whole)
    private var stage: InboxStage? = null
    private lateinit var springs: InboxSprings

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneLight() = everything("phone-light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun phoneDark() = everything("phone-dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-land-night-hdpi")
    @Test fun tabletLandscapeDark() = everything("tablet-land-dark", 1280, 800)

    private fun everything(frame: String, width: Int, height: Int) {
        start(width, height)
        settle()
        save("wall-$frame")
        val list = stage!!.wall["list"]!!
        val at = stage!!.place(list).center
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(at) }
        repeat(14) {
            rule.onRoot().performTouchInput { moveBy(Offset(-list.slot.k * 0.045f, 0f)) }
            rule.mainClock.advanceTimeByFrame()
        }
        rule.mainClock.advanceTimeBy(900)
        save("wall-pulled-$frame")
        rule.runOnUiThread { listAdd = InboxPlaylistAdd.Review }
        repeat(3) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(300)
        }
        save("wall-pulled-review-$frame")
        // Back to where it was, so nothing is let go of past the line.
        rule.onRoot().performTouchInput { cancel() }
        rule.mainClock.autoAdvance = true
        settle()
        rule.runOnIdle { stage!!.wall["song"]!!.let { stage!!.open(InboxCard(it.row, it), springs) } }
        settle()
        save("card-$frame")
        rule.runOnIdle { stage!!.scope.launch { stage!!.open!!.more.snapTo(1f) } }
        settle()
        save("card-turned-$frame")

        page = playlistPage()
        settle()
        save("playlist-$frame")
        page = playlistPage().let { full ->
            full.copy(
                matched = emptyList(), unmatched = emptyList(), checkedCount = 7, remainingUnchecked = 5,
                activeProgress = InboxPlaylistMatchProgress("list", "sp", "Spotify", "周末慢慢听", 7, 12),
            )
        }
        settle()
        save("playlist-matching-$frame")
        page = playlistPage()
        settle()
        rule.onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 420f * density()) }
        settle()
        save("playlist-scrolled-$frame")
    }

    private fun density() = ApplicationProvider.getApplicationContext<Context>().resources.displayMetrics.density

    private fun cover(name: String, seed: Int) = InboxRenders.coverFile(covers, name, seed)

    private fun start(width: Int, height: Int) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<Context>()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
        covers = File(context.cacheDir, "inbox-notes-covers").apply { mkdirs() }
        InboxInspection.still = true
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        val shown = page
                        key(shown != null) { if (shown == null) Wall() else Page(shown) }
                    }
                }
            }
        }
    }

    @Composable
    private fun Page(state: InboxPlaylistPageState) = InboxPlaylistScreen(
        state = state,
        onBackClick = {},
        onSelectAccount = {},
        onPlayAll = {},
        onPlayTrack = {},
        onSavePlaylist = {},
        onContinueMatching = {},
        onReplaceMissing = {},
        onRemoveMissing = {},
    )

    @Composable
    private fun Wall() {
        val stage = rememberInboxStage().also { stage = it }
        springs = rememberInboxSprings()
        LibraryContent(
            uiState = LibraryUiState.Content(
                selectedTab = LibraryTab.All, artists = emptyList(), albums = emptyList(), songs = emptyList(), playlists = emptyList(),
                favorites = null, searchQuery = "", searchResults = null, isSearching = false,
                availableTabs = listOf(LibraryTab.Playlists, LibraryTab.Artists, LibraryTab.Albums, LibraryTab.Songs),
            ),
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
            inbox = LibraryInboxSlot(
                chip = LibraryInboxChip(selected = true, full = false, onSelectedChange = {}, onFullClick = {}),
                stage = stage,
            ) { modifier ->
                InboxPane(
                    state = InboxUiState(wall(), loaded = true),
                    onAddToLibrary = { _, _ -> },
                    onResearch = { _, _ -> },
                    onAddClick = {},
                    onCapacityClick = {},
                    modifier = modifier,
                    now = InboxRenders.NOW,
                )
            },
        )
    }

    private fun wall(): List<InboxRowUi> {
        val base = InboxRenders.rows(::cover)
        fun at(row: InboxRowUi, minutes: Long) = row.copy(listedAt = InboxRenders.NOW - minutes * InboxRenders.MIN)
        return listOf(
            at(base[2], 6).copy(
                id = "song", title = "Tideglass", artist = "Mira Sol", album = "Slow Light", coverUrl = cover("song", 3),
                accounts = listOf(
                    InboxRenders.account("sp", InboxRenders.found("Tideglass", "Slow Light")).copy(face = InboxAccountFace(0)),
                    InboxRenders.account("nav", InboxRenders.found("Tideglass", "Slow Light", inLibrary = true)).copy(face = InboxAccountFace(3)),
                    InboxRenders.account("am", InboxRenders.found("Tideglass (Single Version)", "Tideglass - Single")).copy(face = InboxAccountFace(5)),
                ),
            ),
            at(base[0], 24).copy(
                id = "list", kind = InboxKind.Playlist, title = "周末慢慢听", artist = "Mira Sol 等", album = null, coverUrl = cover("list", 12),
                accounts = emptyList(), page = InboxPage.Songs, playlistAdd = listAdd,
            ),
            at(base[4], 60 * 26),
            at(base[5], 60 * 27),
            at(base[1], 60 * 28),
        )
    }

    private fun playlistPage(): InboxPlaylistPageState.Content {
        val tracks = (Found + Missing).map { (title, artist) -> InboxPlaylistTrack(title, listOf(artist), "Slow Light", 214) }
        val entry = InboxEntry(
            id = "list", kind = InboxKind.Playlist, title = "周末慢慢听", artist = "", album = null,
            artworkUrl = cover("list", 12), coverKey = null, coverProfileId = null, isrc = null, upc = null, durationSec = null,
            origin = InboxOrigin.Link, originService = null, originProvider = null, originId = null, addedAt = 0, listedAt = 0,
        )
        return InboxPlaylistPageState.Content(
            entry = entry,
            playlist = InboxPlaylist("list", YoinMusicLinkService.NetEaseMusic, "晚风电台", null, false, tracks.size, tracks, 0),
            accounts = listOf(
                InboxPlaylistAccountTab("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true, canSavePlaylist = true, face = InboxAccountFace(0)),
                InboxPlaylistAccountTab("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, isActive = false, canSavePlaylist = true, face = InboxAccountFace(3)),
                InboxPlaylistAccountTab("am", "Apple Music", MediaId.PROVIDER_APPLE_MUSIC, isActive = false, canSavePlaylist = true, face = InboxAccountFace(5)),
            ),
            selectedProfileId = "sp",
            matched = Found.mapIndexed { i, (title, artist) ->
                InboxPlaylistMatchedRow(i, MediaId(MediaId.PROVIDER_SPOTIFY, "t$i"), title, artist, "Slow Light", 180 + i * 7, picked = i == 3, coverUrl = cover("m$i", i * 5 + 1), added = i == 1)
            },
            unmatched = Missing.mapIndexed { i, (title, artist) -> 
                val candidate = InboxPlaylistCandidate("雨后", "Mira Sol", cover("u$i", 17)).takeIf { i == 0 }
                InboxPlaylistUnmatchedRow(Found.size + i, title, artist, null, candidate)
            },
            checkedCount = tracks.size,
            totalTracks = tracks.size,
            remainingUnchecked = 0,
            activeProgress = null,
            saving = false,
        )
    }

    private fun settle() {
        repeat(8) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            // Covers are read on real threads.
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    private fun save(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        val OneDecoder = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val Found = listOf(
            "Slow Light" to "Mira Sol", "纸月亮" to "Paper Harbour", "Harbour" to "Late Train", "Saltwater" to "Mira Sol", "Blue Hour" to "Ines Vale",
            "Small Rooms" to "The Quiet Year", "Afterglow" to "Paper Harbour", "Low Tide, High Window" to "Ines Vale", "Northbound" to "Late Train",
        )
        val Missing = listOf("雨后（现场版）" to "Mira Sol", "Unlisted Demo" to "The Quiet Year", "B-Side No. 4" to "Late Train")
    }
}
