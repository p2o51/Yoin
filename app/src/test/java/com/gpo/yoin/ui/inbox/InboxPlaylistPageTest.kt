package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistMatchProgress
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The page of a playlist's songs: each can be put in the library by a pull, and what wasn't found is settled there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-mdpi")
class InboxPlaylistPageTest {

    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(content())
    private val added = mutableListOf<Int>()
    private val taken = mutableListOf<Int>()
    private val searched = mutableListOf<Int>()
    private var pill = Color.Unspecified

    private fun content(): InboxPlaylistPageState.Content {
        val titles = listOf("Harbour", "Saltwater", "Northbound", "Afterglow")
        return InboxPlaylistPageState.Content(
            heading = InboxPlaylistHeading("Weekend", artworkUrl = null),
            playlist = InboxPlaylist("list", null, null, null, false, 4, titles.map { InboxPlaylistTrack(it, listOf("Mira Sol"), null, 214) }, 0),
            accounts = listOf(InboxPlaylistAccountTab("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true, canSavePlaylist = true)),
            selectedProfileId = "sp",
            matched = listOf(0, 1).map { InboxPlaylistMatchedRow(it, MediaId.spotify("t$it"), titles[it], "Mira Sol", "Slow Light", 214, picked = false) },
            unmatched = listOf(
                InboxPlaylistUnmatchedRow(2, titles[2], "Mira Sol", null, InboxPlaylistCandidate("Northbound (Live)", "Mira Sol")),
                InboxPlaylistUnmatchedRow(3, titles[3], "Mira Sol", null),
            ),
            checkedCount = 4,
            totalTracks = 4,
            remainingUnchecked = 0,
            activeProgress = null,
            saving = false,
        )
    }

    private fun show() {
        rule.setContent {
            YoinTheme {
                pill = androidx.compose.material3.MaterialTheme.colorScheme.secondaryContainer
                InboxPlaylistScreen(
                    state = state,
                    onBackClick = {},
                    onSelectAccount = {},
                    onPlayAll = {},
                    onPlayTrack = {},
                    onSavePlaylist = {},
                    onContinueMatching = {},
                    onReplaceMissing = { searched += it.position },
                    onRemoveMissing = {},
                    onTakeCandidate = { taken += it.position },
                    onAddSong = { row ->
                        added += row.position
                        state = state.copy(matched = state.matched.map { if (it.position == row.position) it.copy(added = true) else it })
                    },
                )
            }
        }
    }

    @Test
    fun should_putTheSongInTheLibrary_andStayMarked_when_itsRowIsPulledToTheStart() {
        show()
        rule.onNodeWithText("Saltwater").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(listOf(1), added)
        // Back in its place, said to be in the library, and not to be added twice.
        val row = rule.onNodeWithText("Saltwater")
        row.assert(hasStateDescription("In Library"))
        row.assert(SemanticsMatcher("no pull left") { it.config.getOrNull(SemanticsActions.CustomActions).isNullOrEmpty() })
        row.performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(listOf(1), added)
    }

    @Test
    fun should_openAsADropNotALine_when_aSongsRowIsPulled() {
        show()
        rule.waitForIdle()
        val at = rule.onNodeWithText("Harbour").fetchSemanticsNode().boundsInRoot
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(at.center) }
        var looked = 0
        repeat(24) { frame ->
            rule.onRoot().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(-3f, 0f)) }
            rule.mainClock.advanceTimeByFrame()
            val picture = rule.onRoot().captureToImage().asAndroidBitmap()
            var columns = 0
            var tallest = 0
            for (x in at.right.toInt() - 90 until picture.width) {
                val tall = (at.top.toInt() until at.bottom.toInt()).count { y -> picture.getPixel(x, y) == pill.toArgb() }
                if (tall > 0) columns++
                tallest = maxOf(tallest, tall)
            }
            if (columns > 0) looked++
            assertTrue("frame $frame: $columns wide, $tallest tall", tallest <= 4 * columns + 12)
        }
        assertTrue("the pill was seen", looked > 0)
        rule.onRoot().performTouchInput { cancel() }
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun should_takeTheSongOffered_orLookForAnother_when_oneWasNotFound() {
        show()
        rule.onNodeWithContentDescription("Northbound (Live), Mira Sol").performClick()
        assertEquals(listOf(2), taken)
        rule.onNodeWithText("Afterglow").performClick()
        assertEquals(listOf(3), searched)
    }

    @Test
    fun should_sayWhatBecameOfIt_onThePageItself_when_aNoticeIsPosted() {
        val notices = AppNotices()
        rule.setContent {
            YoinTheme {
                InboxPlaylistScreen(
                    state = state,
                    onBackClick = {},
                    onSelectAccount = {},
                    onPlayAll = {},
                    onPlayTrack = {},
                    onSavePlaylist = {},
                    onContinueMatching = {},
                    onReplaceMissing = {},
                    onRemoveMissing = {},
                    notices = notices,
                )
            }
        }
        notices.post(AppNotice(UiText.Res(R.string.inbox_playlist_save_failed)))
        rule.waitForIdle()
        rule.onNodeWithText("Couldn't create playlist").assertIsDisplayed()
    }

    @Test
    fun should_sayItCouldNotConnect_when_theSearchForAnotherSongDoesNotGoThrough() {
        var search by mutableStateOf(InboxPlaylistReplaceSearch(3, "Afterglow", "Mira Sol", query = "Afterglow", failed = true))
        rule.setContent { YoinTheme { InboxPlaylistReplaceSheet(search, onQueryChange = {}, onPick = {}, onDismiss = {}) } }
        rule.onNodeWithText("Couldn't connect. Try again.").assertExists()
        rule.onNodeWithText("No matching songs").assertDoesNotExist()

        search = search.copy(failed = false)
        rule.onNodeWithText("No matching songs").assertExists()
    }

    @Test
    fun should_makeOnlyTheSongsInView_when_aLongShareIsOpened() {
        val songs = List(300) { InboxPlaylistTrack("Song $it", listOf("Mira Sol"), null, 214) }
        val share = InboxOriginalUi(InboxOriginal.Type.NavidromeShare, "music.example.com", "FLAC", songs.size, downloadable = true, expired = false, playable = true)
        state = content().run { copy(playlist = playlist?.copy(tracks = songs), original = share, matched = emptyList(), unmatched = emptyList()) }
        show()
        rule.onNodeWithText("Song 0").assertExists()
        rule.onNodeWithText("Song 299").assertDoesNotExist()
    }

    @Test
    fun should_markEachSongWhereItStandsInTheList() {
        val full = content()
        assertEquals(listOf(1f, 1f, 0f, 0f), playlistStrip(full))
        // One taken out by hand has no mark; one just looked for has half of one.
        assertEquals(listOf(1f, 1f, 0f), playlistStrip(full.copy(unmatched = full.unmatched.take(1))))
        val running = InboxPlaylistMatchProgress("list", "sp", "Spotify", "Weekend", done = 3, total = 4)
        assertEquals(
            listOf(0.5f, 0.5f, 0.5f, 0f),
            playlistStrip(full.copy(matched = emptyList(), unmatched = emptyList(), checkedCount = 3, remainingUnchecked = 1, activeProgress = running)),
        )
    }

    // ── before its songs are here ──

    /** The page as the wall opens it: what the Inbox knew, its songs being read. */
    private fun reading() = content().copy(
        playlist = null,
        matched = emptyList(),
        unmatched = emptyList(),
        checkedCount = 0,
        totalTracks = 0,
    )

    /** Its songs just in, none looked for yet. */
    private fun arrived() = content().copy(matched = emptyList(), unmatched = emptyList(), checkedCount = 0, remainingUnchecked = 4, queued = true)

    private fun placesOfTheHead(): List<androidx.compose.ui.geometry.Offset> =
        rule.onAllNodesWithText("Weekend").fetchSemanticsNodes().map { it.positionInRoot } +
            listOf("Play all", "Save playlist").map { rule.onNode(hasText(it) or hasContentDescription(it)).fetchSemanticsNode().positionInRoot }

    private fun nothingMovesWhenTheSongsCome() {
        state = reading()
        show()
        rule.waitForIdle()
        val before = placesOfTheHead()
        rule.onNodeWithText("Harbour").assertDoesNotExist()

        rule.mainClock.autoAdvance = false
        state = arrived()
        repeat(40) { frame ->
            rule.mainClock.advanceTimeByFrame()
            assertEquals("frame $frame", before, placesOfTheHead())
            rule.onNodeWithText("Match remaining 4 songs").assertDoesNotExist()
        }
        rule.onNodeWithText("Harbour").assertExists()
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun should_moveNothingOfItsHead_when_theSongsCome() = nothingMovesWhenTheSongsCome()

    @Test
    @Config(qualifiers = "w915dp-h412dp-land-notnight-mdpi")
    fun should_moveNothingOfItsHead_when_theSongsCome_besideIt() = nothingMovesWhenTheSongsCome()

    @Test
    fun should_showTheSpinner_onlyOnceTheWaitIsOne() {
        rule.mainClock.autoAdvance = false
        state = reading()
        show()
        rule.mainClock.advanceTimeByFrame()
        rule.onAllNodesWithText("Weekend").onFirst().assertExists()
        assertEquals("on the first frame", 0, spinners())
        rule.mainClock.advanceTimeBy(100)
        assertEquals("what is on the device is here by now", 0, spinners())
        rule.mainClock.advanceTimeBy(400)
        assertEquals("a wait", 1, spinners())
        rule.mainClock.autoAdvance = true
    }

    private fun spinners() =
        rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes().size

    @Test
    fun should_keepItsHead_andSayTheSongsCannotBeRead_when_theReadFails() {
        state = reading()
        show()
        rule.waitForIdle()
        val before = placesOfTheHead()

        state = reading().copy(unreadable = true)
        rule.waitForIdle()
        rule.onNodeWithText(ApplicationProvider.getApplicationContext<android.content.Context>().getString(R.string.inbox_playlist_unreadable)).assertIsDisplayed()
        assertEquals(0, spinners())
        assertEquals(before, placesOfTheHead())
        // Nothing to look for again, or to save.
        rule.onNodeWithContentDescription("More").assertDoesNotExist()
    }

    // ── the page's menu ──

    private var refreshed = 0

    private fun showWithMenu() {
        rule.setContent {
            YoinTheme {
                InboxPlaylistScreen(
                    state = state,
                    onBackClick = {},
                    onSelectAccount = {},
                    onPlayAll = {},
                    onPlayTrack = {},
                    onSavePlaylist = {},
                    onContinueMatching = {},
                    onReplaceMissing = {},
                    onRemoveMissing = {},
                    onRefresh = { refreshed++ },
                )
            }
        }
    }

    @Test
    fun should_lookAgain_when_searchAgainIsPickedInTheMenu() {
        showWithMenu()
        rule.onNodeWithText("Search again").assertDoesNotExist()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Search again").performClick()
        rule.waitForIdle()
        assertEquals(1, refreshed)
        rule.onNodeWithText("Search again").assertDoesNotExist()
    }

    @Test
    fun should_notOfferToLookAgain_when_itIsLookingNow_orEverySongWasFound() {
        state = content().copy(activeProgress = InboxPlaylistMatchProgress("list", "sp", "Spotify", "Weekend", done = 0, total = 2, checked = 4))
        showWithMenu()
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Search again").assertIsNotEnabled()
        // Its rows stay while it looks.
        rule.onNodeWithText("Harbour").assertExists()

        state = content().copy(unmatched = emptyList())
        rule.waitForIdle()
        rule.onNodeWithText("Search again").assertIsNotEnabled()

        state = content()
        rule.waitForIdle()
        rule.onNodeWithText("Search again").assertIsEnabled()
    }

    @Test
    fun should_leaveNoMarkForASongTakenOut_when_lookingAgain() {
        val full = content()
        val looking = InboxPlaylistMatchProgress("list", "sp", "Spotify", "Weekend", done = 0, total = 1, checked = 4)
        val state = full.copy(unmatched = full.unmatched.take(1), removed = setOf(3), activeProgress = looking)
        assertEquals(listOf(1f, 1f, 0f), playlistStrip(state))
    }

    // ── the search for another song ──

    @Test
    fun should_searchInTheAppsOwnField_when_lookingForAnotherSong() {
        var search by mutableStateOf(InboxPlaylistReplaceSearch(3, "Afterglow", "Mira Sol", query = "Afterglow"))
        rule.setContent {
            YoinTheme { InboxPlaylistReplaceSheet(search, onQueryChange = { search = search.copy(query = it) }, onPick = {}, onDismiss = {}) }
        }
        rule.onNode(hasSetTextAction()).performTextReplacement("Afterglow Mira")
        rule.waitForIdle()
        assertEquals("Afterglow Mira", search.query)

        // Its ✕ empties it, and an empty field finds nothing to say.
        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.waitForIdle()
        assertEquals("", search.query)
        rule.onNodeWithText("No matching songs").assertDoesNotExist()
    }
}
