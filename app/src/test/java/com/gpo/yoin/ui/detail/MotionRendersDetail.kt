package com.gpo.yoin.ui.detail

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.AlbumScrapbookAlbumNote
import com.gpo.yoin.data.album.AlbumScrapbookAsk
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.shared.albumabout.AlbumAboutAsk
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.library.LibraryCollectionHead
import com.gpo.yoin.ui.library.LibraryLayout
import com.gpo.yoin.ui.library.LibrarySort
import com.gpo.yoin.ui.library.LibraryTabChip
import com.gpo.yoin.ui.library.LibraryTabParts
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSystemClock

/**
 * What moves on the album, artist and Library pages, frame by frame (not a check: skipped unless YOIN_RENDER_OUT
 * names a folder): every second frame from the change on, into `<YOIN_RENDER_OUT>/<spot>/<spot>-NN.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersDetail'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h1100dp-notnight-mdpi")
class MotionRendersDetail {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionDetail")

    // ── the artist's releases ───────────────────────────────────────────────────────────────────────────

    @Test
    @Config(qualifiers = "w393dp-h1500dp-notnight-mdpi")
    fun artistFilter() = render(
        "artist-filter",
        change = { rule.onNodeWithText("Albums").performClick() },
    ) {
        ProvidePreviewWindow(widthDp = 393, heightDp = 1500) {
            ArtistDetailScreen(
                uiState = ArtistDetailUiState.Content(
                    artistId = "subsonic:ar",
                    artistName = "Artist",
                    heroCoverArtUrl = null,
                    albums = (1..7).map { n ->
                        ArtistAlbum(
                            id = "subsonic:al-$n",
                            name = "Release $n",
                            coverArtUrl = null,
                            year = 2026 - n / 2,
                            songCount = 10,
                            releaseType = if (n % 2 == 0) ReleaseType.Album else ReleaseType.Single,
                            isExplicit = false,
                        )
                    },
                    listening = ArtistListeningSummary(playCount = 0, mostPlayed = emptyList()),
                ),
                onBackClick = {},
                onAlbumClick = {},
                onRetry = {},
            )
        }
    }

    // ── the scrapbook ───────────────────────────────────────────────────────────────────────────────────

    private var data by mutableStateOf(notes(1, 2, 3))
    private var card by mutableStateOf<ScrapPiece?>(null)
    private var titles = emptyMap<Int, String>()

    private var stickies: StickyEditing? = null

    private fun track(n: Int) = MediaId(MediaId.PROVIDER_SUBSONIC, "t$n")

    private fun notes(vararg tracks: Int) = AlbumScrapbookData(
        notes = tracks.associate { track(it) to listOf(AlbumScrapbookNote("n$it", "A note on song $it", 61_000L, 1L)) },
    )

    private fun scores(vararg tracks: Int) = tracks.associate { track(it) to 5f + it / 2f }

    @Composable
    private fun Page() {
        val content = AlbumDetailUiState.Content(
            albumId = "subsonic:al-1",
            albumName = "Album",
            artistName = "Artist",
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = 2020,
            songCount = 8,
            totalDuration = null,
            songs = (1..8).map { n -> AlbumSong("subsonic:t$n", titles[n] ?: "Song $n", "Artist", n, 200, isStarred = false) },
        )
        val book = buildAlbumScrapbook(content, data, nowMillis = 0L)
        AlbumScrapbookPage(
            state = AlbumScrapbookUiState.Ready(
                AlbumScrapbook(book.pieces.take(1) + listOfNotNull(card) + book.pieces.drop(1)),
            ),
            content = content,
            colors = rememberScrapbookColors(MaterialTheme.colorScheme),
            currentTrackId = null,
            pageOffset = { 0f },
            onSongClick = {},
            onNoteMomentClick = { _, _ -> },
            onEditReview = {},
            stickyEditing = stickies,
            backlinks = emptyList(),
        )
    }

    private fun page(spot: String, change: () -> Unit) = render(spot, change = change) {
        ProvidePreviewWindow(widthDp = 393, heightDp = 1100) { Page() }
    }

    @Test
    fun scrapPieceLeaves() = page("scrap-piece-leaves") { data = notes(1, 3) }

    @Test
    fun scrapFirstNote() {
        data = notes(1).copy(ratings = scores(2, 3, 4))
        page("scrap-first-note") { data = notes(1, 2).copy(ratings = scores(2, 3, 4)) }
    }

    @Test
    fun scrapLastNote() {
        data = notes(1, 2).copy(ratings = scores(2, 3, 4))
        page("scrap-last-note") { data = notes(1).copy(ratings = scores(2, 3, 4)) }
    }

    @Test
    fun scrapScoreCleared() {
        data = notes(1).copy(ratings = scores(1, 2, 3, 4, 5, 6))
        page("scrap-score-cleared") { data = notes(1).copy(ratings = scores(1, 3, 4, 5, 6)) }
    }

    /** The second of a sheet: the ticket that takes its place comes from the sheet under it. */
    @Test
    fun scrapSecondCleared() {
        data = notes(1).copy(ratings = scores(1, 2, 3, 4, 5, 6))
        page("scrap-second-cleared") { data = notes(1).copy(ratings = scores(1, 2, 4, 5, 6)) }
    }

    /** One more at the front: all go on by one, over the ends of those that fade. */
    @Test
    fun scrapScoreGiven() {
        data = notes(1).copy(ratings = scores(1, 3, 4, 5, 6))
        page("scrap-score-given") { data = notes(1).copy(ratings = scores(1, 2, 3, 4, 5, 6)) }
    }

    @Test
    fun scrapTicketScoreCleared() {
        data = notes(1, 2).copy(ratings = scores(1, 2))
        page("scrap-ticket-score-cleared") { data = notes(1, 2).copy(ratings = scores(2)) }
    }

    /** Its best song so far: off the sheet to a place of its own, in other colours. */
    @Test
    fun scrapTicketAlone() {
        titles = mapOf(2 to "Undertow at the long pier")
        val given = scores(2, 3, 4, 5)
        data = notes(1).copy(ratings = given)
        page("scrap-ticket-alone") { data = notes(1, 2).copy(ratings = given) }
    }

    /** From a place of its own on to a sheet, half as wide. */
    @Test
    fun scrapTicketJoins() {
        titles = mapOf(2 to "Undertow at the long pier")
        data = notes(1, 2).copy(ratings = scores(2, 3, 4))
        page("scrap-ticket-joins") { data = notes(1).copy(ratings = scores(2, 3, 4)) }
    }

    /** The best one leaves its sheet: its colours go with it. */
    @Test
    fun scrapTicketBest() {
        titles = mapOf(2 to "Undertow at the long pier")
        data = notes(1).copy(ratings = scores(3, 4, 5) + (track(2) to 7f))
        page("scrap-ticket-best") { data = notes(1).copy(ratings = scores(3, 4, 5) + (track(2) to 9.5f)) }
    }

    @Test
    fun scrapBestGiven() {
        titles = mapOf(2 to "Undertow at the long pier")
        data = notes(1, 2).copy(ratings = scores(3, 4))
        page("scrap-best-given") { data = data.copy(ratings = data.ratings + (track(2) to 9.5f)) }
    }

    @Test
    fun scrapStickyOpens() {
        val editing = StickyEditing(autoFocus = false)
        stickies = editing
        page("scrap-sticky-opens") { editing.startNew() }
    }

    @Test
    fun scrapStickyCancelled() {
        val editing = StickyEditing(autoFocus = false).apply { startNew() }
        stickies = editing
        page("scrap-sticky-cancelled") { editing.close() }
    }

    @Test
    fun scrapAboutFails() {
        card = ScrapPiece.AlbumAbout(text = null, pending = true, tilt = 0f)
        page("scrap-about-fails") { card = null }
    }

    @Test
    fun scrapLinkHint() {
        card = ScrapPiece.LinkHint(AlbumLinkHint("subsonic:al-2", "Album", "Artist", 2021, notes = 3, ratings = 1, plays = 0))
        page("scrap-link-hint") { rule.onNodeWithText("Link them").performClick() }
    }

    @Test
    fun scrapStickySaved() {
        val open = StickyEditing(autoFocus = false).apply { startNew() }
        open.editor?.fieldState?.edit { append("Side B is for 2 a.m.") }
        stickies = open
        page("scrap-sticky-saved") {
            open.saved(StickyEditing.NEW, "Side B is for 2 a.m.", emptyList())
            data = data.copy(albumNotes = listOf(AlbumScrapbookAlbumNote("an-1", "Side B is for 2 a.m.", 1L)))
        }
    }

    @Test
    fun scrapStickyEdited() {
        data = data.copy(albumNotes = listOf(AlbumScrapbookAlbumNote("an-1", "Side B is for 2 a.m.", 1L)))
        stickies = StickyEditing(autoFocus = false)
        page("scrap-sticky-edited") { rule.onNodeWithContentDescription("Side B is for 2 a.m.", substring = true).performClick() }
    }

    // ── the sheets ──────────────────────────────────────────────────────────────────────────────────────

    private val gemini = MutableStateFlow(ScrapGemini())
    private var asks by mutableStateOf(
        listOf(AlbumScrapbookAsk("Who plays?", "The band", "First sentence. Second sentence. Third sentence.", ref = ref("who plays?"))),
    )

    private fun ref(question: String) =
        AlbumScrapbookAboutRef("song 3", "artist", "album", SongAboutEntry.KIND_ASK, question)

    @Composable
    private fun TrackSheet(
        tab: ScrapSheetTab = ScrapSheetTab.About,
        lyrics: ScrapLyrics = ScrapLyrics.None,
        notes: List<ScrapNoteLine> = emptyList(),
    ) = ScrapTrackSheet(
        target = ScrapTrackSheetTarget(
            track = ScrapTrack("subsonic:t3", "t3", 3, "Song 3", 200, 0, 8.5f, starred = false, heartTilt = 0f),
            about = ScrapAboutSheet(3, "Song 3", asks, facts = emptyList()),
            notes = notes,
        ),
        colors = rememberScrapbookColors(MaterialTheme.colorScheme),
        onEdit = {},
        onDismiss = {},
        initialTab = tab,
        feeds = ScrapSheetFeeds(lyrics = { flowOf(lyrics) }, gemini = gemini, events = emptyFlow()),
    )

    @Test
    fun trackSheetScore() = render(
        "track-sheet-score",
        change = { rule.onNodeWithContentDescription("Score 8.5").performClick() },
    ) { TrackSheet() }

    @Test
    fun trackSheetEdit() = render(
        "track-sheet-edit",
        change = { rule.onNodeWithContentDescription("Edit").performClick() },
    ) { TrackSheet() }

    @Test
    fun trackSheetAnswer() {
        gemini.value = ScrapGemini(asking = listOf(ScrapAsking("subsonic:t3", "Who sampled it?")))
        render(
            "track-sheet-answer",
            change = {
                asks = listOf(AlbumScrapbookAsk("Who sampled it?", "Two samples", "One. And another one.", ref = ref("who sampled it?"))) + asks
                gemini.value = ScrapGemini()
            },
        ) { TrackSheet() }
    }

    @Test
    fun trackSheetRewritten() = render(
        "track-sheet-rewritten",
        change = { asks = asks.map { it.copy(answer = List(8) { "Another sentence about them." }.joinToString(" ")) } },
    ) { TrackSheet() }

    @Test
    fun trackSheetLyrics() = render(
        "track-sheet-lyrics",
        change = { rule.onNodeWithText("All lyrics").performClick() },
    ) { TrackSheet(ScrapSheetTab.Notes, ScrapLyrics(List(40) { ScrapLyricLine(it * 4_000L, "Line $it of the song") })) }

    @Test
    fun trackSheetNote() {
        var notes by mutableStateOf(emptyList<ScrapNoteLine>())
        render(
            "track-sheet-note",
            before = {
                rule.onNodeWithText("New note").performClick()
                still()
                rule.onNode(hasSetTextAction()).performTextInput("The organ comes in")
                still()
            },
            change = {
                rule.onNodeWithText("Done").performClick()
                rule.waitForIdle()
                notes = listOf(ScrapNoteLine("n1", "subsonic:t3", null, "The organ comes in"))
            },
        ) { TrackSheet(ScrapSheetTab.Notes, notes = notes) }
    }

    @Test
    fun aboutSheetAnswer() {
        var working by mutableStateOf(ScrapGemini(albumAsking = listOf("Who played the organ?")))
        var about by mutableStateOf(ScrapPiece.AlbumAbout(text = "A record made by the sea.", pending = false, tilt = 0f))
        render(
            "about-sheet-answer",
            change = {
                about = about.copy(asks = listOf(AlbumAboutAsk("Who played the organ?", "The organ", "A borrowed pump organ.")))
                working = ScrapGemini()
            },
        ) {
            AlbumAboutSheetBody(
                albumName = "Harbor Lights",
                about = about,
                credits = emptyList(),
                colors = rememberScrapbookColors(MaterialTheme.colorScheme),
                gemini = working,
                onEdit = {},
            )
        }
    }

    // ── rows and heads ──────────────────────────────────────────────────────────────────────────────────

    @Test
    @Config(qualifiers = "w393dp-h200dp-notnight-mdpi")
    fun trackRowMarks() {
        var on by mutableStateOf(false)
        render("track-row-marks", change = { on = true }) {
            Column {
                repeat(2) { i ->
                    AlbumTrackRow(
                        index = i,
                        song = AlbumSong("s$i", "A song title long enough to run into the marker", "Artist", i + 1, 200, isStarred = false),
                        hasNote = on == (i == 0),
                        isNowPlaying = on == (i == 0),
                        isPlaying = true,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = {},
                        onLongClick = {},
                        onToggleStar = {},
                    )
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h120dp-notnight-mdpi")
    fun libraryHead() {
        var random by mutableStateOf(true)
        render("library-head", change = { random = false }) {
            LibraryCollectionHead(
                sort = LibrarySort.Recents.takeUnless { random },
                options = LibrarySort.entries,
                onSortSelected = {},
                layout = LibraryLayout.Grid,
                onLayoutChange = {},
                onReshuffle = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h120dp-notnight-mdpi")
    fun librarySortName() {
        var sort by mutableStateOf(LibrarySort.RecentlyAdded)
        render("library-sort-name", change = { sort = LibrarySort.Recents }) {
            LibraryCollectionHead(
                sort = sort,
                options = LibrarySort.entries,
                onSortSelected = {},
                layout = LibraryLayout.Grid,
                onLayoutChange = {},
            )
        }
    }

    @Test
    @Config(qualifiers = "w393dp-h100dp-notnight-mdpi")
    fun librarySplitPill() {
        var picked by mutableStateOf(0)
        render("library-split-pill", change = { picked = 2 }) {
            LibraryTabChip(
                label = "Albums",
                selected = true,
                onClick = {},
                parts = LibraryTabParts(listOf("All", "Albums", "Singles"), picked, { picked = it }, tag = "albums"),
            )
        }
    }

    private fun render(spot: String, change: () -> Unit, before: () -> Unit = {}, content: @Composable () -> Unit) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        // Stopped first: the equalizer's bars never come to rest.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = 8.dp)) { content() }
            }
        }
        still()
        before()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1)) // the page has long loaded
        save(spot, 0)
        change()
        repeat(FRAMES) { i ->
            repeat(2) {
                rule.waitForIdle()
                rule.mainClock.advanceTimeByFrame()
            }
            save(spot, i + 1)
        }
    }

    private fun still() = repeat(200) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle() // the clock stands still: this only hands changes over
    }

    private fun save(spot: String, index: Int) {
        // A sheet is a window of its own, which captureToImage does not reach: that one is drawn as it is.
        val sheet = ShadowDialog.getLatestDialog()?.window?.decorView
        val bitmap = if (sheet == null) {
            rule.onRoot().captureToImage().asAndroidBitmap()
        } else {
            rule.waitForIdle()
            Bitmap.createBitmap(sheet.width, sheet.height, Bitmap.Config.ARGB_8888).also { sheet.draw(Canvas(it)) }
        }
        Goldens.saveRender(bitmap, File(out, "$spot/$spot-%02d.png".format(index)), null)
    }

    private companion object {
        const val FRAMES = 27
    }
}
