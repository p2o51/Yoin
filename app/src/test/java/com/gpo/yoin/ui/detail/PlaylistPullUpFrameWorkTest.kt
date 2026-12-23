@file:OptIn(InternalComposeTracingApi::class)

package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.rememberStagedReveal
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.RevealState
import com.gpo.yoin.ui.experience.rememberRevealState
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What a frame of the playlist page's pull-up may cost: the page is placed and drawn again, never composed or
 * measured, but for the frames on which a layer comes or goes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w400dp-h800dp-mdpi")
class PlaylistPullUpFrameWorkTest {

    @get:Rule
    val rule = createComposeRule()

    private val recomposed = mutableListOf<String>()
    private var tracing = false
    private var expanded by mutableStateOf(false)
    private var landscape by mutableStateOf(false)
    private lateinit var reveal: RevealState

    @After
    fun stopTracing() = Composer.setTracer(null)

    @Test
    fun should_composeOnlyWhereALayerComesOrGoes_when_pulledUp() {
        traceComposition()
        show(songs = 30)
        val list = rule.onNode(hasScrollToIndexAction())

        val busy = mutableListOf<Float>()
        val heights = mutableSetOf<Int>()
        for (step in 1..20) {
            val fraction = 1f - step / 20f
            rule.runOnIdle { reveal.snapTo(fraction) }
            recomposed.clear()
            tracing = true
            // The idle wait hands the write to the recomposer, the frame then runs it.
            rule.waitForIdle()
            frames(2)
            tracing = false
            if (recomposed.isNotEmpty()) busy += fraction
            if (step == 1) {
                // The list comes in: the tracer sees it, so the empty frames below are really empty.
                assertTrue("$recomposed", recomposed.any { "PlaylistTrackRow" in it })
            }
            heights += list.getUnclippedBoundsInRoot().let { (it.bottom - it.top).value.roundToInt() }
        }
        // In at the first step, the hero's links off at half way, the hero gone at the end.
        assertTrue("composed at $busy", busy.size <= 3 && busy.containsAll(listOf(0.95f, 0f)))
        assertEquals("one height all the way", setOf(800), heights)
    }

    @Test
    fun should_restWhereItDid_when_atEitherEnd() {
        show(songs = 30)
        // The hero's meta: the cover's 0.74 × 400 and the 56dp band above it, 8dp of its own.
        assertEquals(296f + 56f + 8f, rule.onNodeWithText("LENGTH", ignoreCase = true).getUnclippedBoundsInRoot().top.value, 1f)

        rule.runOnIdle { reveal.snapTo(0f) }
        frames(4)
        // The list fills the page from its top, 16dp in from the sides.
        val list = rule.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
        assertEquals(listOf(16f, 0f, 384f, 800f), listOf(list.left, list.top, list.right, list.bottom).map { it.value })
    }

    @Test
    fun should_scrollToTheLastRowAndCloseFromTheTop_when_expanded() {
        expanded = true
        show(songs = 30)
        val list = rule.onNode(hasScrollToIndexAction())
        // The count, thirty songs, then the liner notes.
        list.performSemanticsAction(SemanticsActions.ScrollToIndex) { it(31) }
        frames(8)
        val page = rule.onNodeWithTag(PAGE).getUnclippedBoundsInRoot()
        assertTrue(row("Song 29").getUnclippedBoundsInRoot().bottom < page.bottom)

        list.performSemanticsAction(SemanticsActions.ScrollToIndex) { it(0) }
        frames(8)
        list.performTouchInput { swipeDown(startY = 40f, endY = 340f, durationMillis = 120) }
        frames(80)
        assertFalse(expanded)
        assertEquals(1f, reveal.fraction, 0f)
    }

    @Test
    fun should_openAgain_when_theFingerPulledTheListAllTheWayDown() = pullAllTheWayDownAndOpenAgain()

    @Test
    fun should_openAgain_when_theFingerPulledTheLandscapeListAllTheWayDown() {
        landscape = true
        pullAllTheWayDownAndOpenAgain()
    }

    /** The travel is 0.55 of the page, 440px: the finger goes well past it, slowly, before it lets go. */
    private fun pullAllTheWayDownAndOpenAgain() {
        expanded = true
        show(songs = 30)
        val page = rule.onNodeWithTag(PAGE)
        page.performTouchInput { down(Offset(centerX, 40f)) }
        repeat(60) {
            page.performTouchInput { moveBy(Offset(0f, 10f)) }
            frames(1)
        }
        // The list is off the page with the finger still on it, so its release can't be what commits.
        rule.onNode(hasScrollToIndexAction()).assertDoesNotExist()
        assertFalse(expanded)
        page.performTouchInput { up() }
        frames(80)
        assertFalse(expanded)
        assertEquals(1f, reveal.fraction, 0f)

        page.performTouchInput { swipeUp(startY = 600f, endY = 300f, durationMillis = 120) }
        frames(80)
        assertTrue(expanded)
        assertEquals(0f, reveal.fraction, 0f)
        rule.onNode(hasScrollToIndexAction()).assertExists()
    }

    /** The window turns while the page is still flying: the other overview takes over and the page still lands. */
    @Test
    fun should_landOnTheList_when_theWindowTurnsRightAfterAThrow() {
        show(songs = 30)
        rule.onNodeWithTag(PAGE).performTouchInput { swipeUp(startY = 600f, endY = 420f, durationMillis = 80) }
        frames(2)
        assertTrue(expanded)
        assertTrue("${reveal.fraction}", reveal.fraction > 0.05f && reveal.fraction < 0.95f)
        rule.runOnIdle { landscape = true }
        frames(80)
        assertEquals(0f, reveal.fraction, 0f)
    }

    private fun row(title: String): SemanticsNodeInteraction = rule.onNodeWithText(title, useUnmergedTree = true)

    private fun frames(count: Int) = repeat(count) {
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
    }

    private fun traceComposition() = Composer.setTracer(
        object : CompositionTracer {
            override fun isTraceInProgress() = tracing

            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                recomposed += info
            }

            override fun traceEventEnd() = Unit
        },
    )

    private fun show(songs: Int) {
        val content = PlaylistDetailUiState.Content(
            playlistId = "subsonic:pl",
            playlistName = "Playlist",
            owner = "owner",
            comment = null,
            isPublic = null,
            songCount = songs,
            totalDuration = 600,
            coverArtUrl = null,
            songs = List(songs) { index ->
                PlaylistSong(
                    id = "subsonic:s$index",
                    title = "Song $index",
                    artist = "Artist",
                    album = "Album",
                    duration = 200,
                    coverArtUrl = null,
                    rowKey = "row-$index",
                )
            },
        )
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 400, heightDp = 800) {
                    reveal = rememberRevealState(initialFraction = if (expanded) 0f else 1f)
                    DetailPullUpReconcile(reveal, expanded)
                    val staged = rememberStagedReveal("test")
                    Box(Modifier.fillMaxSize().testTag(PAGE)) {
                        // Portrait and landscape are two call sites on the page too.
                        key(landscape) {
                            PlaylistPullUpOverview(
                                content = content,
                                sleeveReveal = rememberPlaylistSleeveReveal(staged),
                                rowMarks = Marks,
                                onSongClick = {},
                                revealState = reveal,
                                expanded = expanded,
                                onExpandedCommit = { expanded = it },
                                stagedReveal = staged,
                                landscape = landscape,
                            )
                        }
                    }
                }
            }
        }
        frames(120)
    }

    private companion object {
        const val PAGE = "page"
        val Marks = PlaylistRowMarks(notedSongIds = emptySet(), accent = { Color(0xFF6750A4) })
    }
}
