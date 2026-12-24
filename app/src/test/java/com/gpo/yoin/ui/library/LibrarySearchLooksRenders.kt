package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.search.MatchStrength
import com.gpo.yoin.shared.search.MatchTier
import com.gpo.yoin.shared.search.MemorySearchMatches
import com.gpo.yoin.shared.search.NoteSearchHit
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.SearchScore
import com.gpo.yoin.shared.search.fragment
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of the search surface (not a check: skipped unless YOIN_RENDER_OUT names a folder): All on a
 * tablet both ways, the chip row with Memories on, and the service's rows landing above the notes, into
 * `<YOIN_RENDER_OUT>/search-*.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibrarySearchLooksRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibrarySearchLooksRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private lateinit var covers: File

    private var answered by mutableStateOf(true)
    private var filter by mutableStateOf(LibrarySearchFilter.All)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun allOnATablet() = still("all-tablet", 800, 1280)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun allInLandscape() = still("all-landscape", 1280, 800)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun memoriesOnAPhone() {
        open(412, 915)
        shot("search-chips-rest")
        rule.onNode(hasText(MEMORIES) and hasClickAction()).performScrollTo()
        settle()
        shot("search-chips-scrolled")
        rule.onNode(hasText(MEMORIES) and hasClickAction()).performClick()
        settle()
        shot("search-chips-memories")
    }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun rowsLandAboveTheNotes() {
        answered = false
        open(412, 915)
        shot("search-landing-000ms")
        rule.mainClock.autoAdvance = false
        answered = true
        var elapsed = 0L
        for (at in listOf(32L, 64L, 96L, 128L, 176L, 240L, 600L)) {
            rule.mainClock.advanceTimeBy(at - elapsed)
            elapsed = at
            shot("search-landing-${at.toString().padStart(3, '0')}ms")
        }
        rule.mainClock.autoAdvance = true
    }

    private fun still(name: String, width: Int, height: Int) {
        open(width, height)
        shot("search-$name")
    }

    private fun open(width: Int, height: Int) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).decoderCoroutineContext(OneDecoder).build())
        covers = File(context.cacheDir, "search-render-covers").apply { mkdirs() }
        val results = results()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    LibraryContent(
                        uiState = LibraryUiState.Content(
                            selectedTab = LibraryTab.All,
                            artists = emptyList(),
                            albums = emptyList(),
                            songs = emptyList(),
                            playlists = emptyList(),
                            favorites = null,
                            searchQuery = QUERY,
                            searchResults = results.takeIf { answered },
                            isSearching = !answered,
                            searchFocusRequestId = 1L,
                            searchHideKeyboardRequestId = 1L,
                            searchFilter = filter,
                            canSearchSpotifyCatalog = true,
                            searchScope = LibrarySearchScope.SpotifyGlobal,
                            searchMemories = MemorySearchMatches(notes = listOf(note())),
                            searchProfileId = "p",
                        ),
                        onTabSelected = {},
                        onSearchQueryChanged = {},
                        onClearSearch = {},
                        onSearchFilterSelected = { filter = it },
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        onRetry = {},
                        coverArtUrlBuilder = null,
                        inbox = LibraryInboxSlot(
                            chip = LibraryInboxChip(selected = false, full = false, onSelectedChange = {}, onFullClick = {}),
                        ) {},
                        blend = LibraryBlendSlot(chip = LibraryBlendChip(selected = false) {}),
                    )
                }
            }
        }
        settle()
    }

    private fun results() = SearchResults(
        tracks = listOf(
            "Moonlight" to "Kiri Ono", "Paper Moon" to "Ada Vale", "Moon River" to "Sora Hayama", "月光 (Moon)" to "林间",
            "Moonwalk Home" to "Late Ferry", "Blue Moon" to "Dana Field", "Half Moon" to "Kiri Ono", "Moon Phase" to "Low Tide",
            "Moon Song" to "Ada Vale", "To the Moon" to "Sora Hayama", "Moondust" to "Late Ferry", "New Moon" to "林间",
        ).mapIndexed { i, (title, artist) ->
            Track(MediaId.spotify("s$i"), title, artist, null, "Moon", null, cover("s$i", i), 200, null, null, null, null)
        },
        albums = listOf("Moon Tapes" to "Kiri Ono", "Moonrise" to "Ada Vale", "Dark Moon" to "Late Ferry", "Moon Hotel" to "Low Tide", "夜之 Moon" to "林间", "Moons" to "Dana Field", "Sea of Moon" to "Ada Vale", "Moonlit" to "Kiri Ono")
            .mapIndexed { i, (name, artist) -> Album(MediaId.spotify("al$i"), name, artist, null, cover("al$i", i + 4), 10, null, 2024, null) },
        artists = listOf("Moon Harbor", "The Moons", "Moonbeam", "Moon Radio", "Moonchild Trio", "Red Moon").mapIndexed { i, name ->
            Artist(MediaId.spotify("ar$i"), name, albumCount = null, coverArt = cover("ar$i", i + 9))
        },
        playlists = listOf("Moon Drive", "Moonlit Study", "Full Moon", "Moon & Sea", "Moon Loops", "Slow Moon").mapIndexed { i, name ->
            Playlist(MediaId.spotify("pl$i"), name, "Dana", cover("pl$i", i + 2), 20, 4_000)
        },
    )

    private fun note(): NoteSearchHit {
        val text = "窗外的 moon 很亮，回家路上单曲循环"
        val query = SearchQuery(QUERY)
        return NoteSearchHit(
            entryId = "n1",
            profileId = "p",
            provider = MediaId.PROVIDER_SPOTIFY,
            songId = "other",
            trackTitle = "夜航",
            album = null,
            positionMs = 92_000L,
            fragment = query.fragment(query.match(text)) ?: SearchFragment(text, IntRange.EMPTY),
            score = SearchScore(MatchTier.Body, MatchStrength.WordPrefix),
            at = 0L,
            isOtherAccount = false,
        )
    }

    private fun cover(name: String, seed: Int): CoverRef =
        CoverRef.Url(Uri.parse(InboxRenders.coverFile(covers, name, seed)).toString())

    private fun settle() {
        // Covers come off the image loader's own threads: give them a few rounds.
        repeat(8) {
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    /** The search surface is a dialog window of its own (Robolectric doesn't compose them): its view drawn over the page. */
    private fun shot(name: String) {
        val shown = rule.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        ShadowDialog.getLatestDialog()?.window?.decorView?.draw(Canvas(shown))
        File(out!!, "$name.png").outputStream().use { shown.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val QUERY = "moon"
        const val MEMORIES = "Memories"

        @OptIn(ExperimentalCoroutinesApi::class)
        val OneDecoder = Dispatchers.IO.limitedParallelism(1)
    }
}
