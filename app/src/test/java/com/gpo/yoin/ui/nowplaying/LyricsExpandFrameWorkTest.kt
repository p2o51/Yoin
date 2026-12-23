@file:OptIn(InternalComposeTracingApi::class)

package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.height
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.LyricsDisplay
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * YOI-160: what one frame of the lyrics expanding may cost. The stage's progress is read where it is laid out
 * and drawn, so a frame between the two ends recomposes none of the player, and what cannot be seen changing is
 * not laid out again. Read once in the player's composition, it took the frame past 8 ms.
 */
@RunWith(RobolectricTestRunner::class)
class LyricsExpandFrameWorkTest {

    @get:Rule
    val rule = createComposeRule()

    private val recomposed = mutableListOf<String>()
    private var tracing = false

    @After
    fun stopTracing() = Composer.setTracer(null)

    @Test
    fun midReshape_recomposesNoneOfThePlayer() = checkMidReshape(412, 915)

    /** An unfolded phone: Focus's title leaves the column for the window's width there. */
    @Test
    fun midReshape_recomposesNoneOfThePlayer_inANearSquareWindow() = checkMidReshape(701, 841)

    private fun checkMidReshape(width: Int, height: Int) {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-mdpi")
        Composer.setTracer(
            object : CompositionTracer {
                override fun isTraceInProgress() = tracing

                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    recomposed += info
                }

                override fun traceEventEnd() = Unit
            },
        )
        var mode by mutableStateOf(NowPlayingStageMode.Compact)
        var detail by mutableFloatStateOf(0f)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val stage = rememberNowPlayingStageProgress(NowPlayingStageMode.Compact)
            LaunchedEffect(stage) { snapshotFlow { detail }.collect(stage::snapDetail) }
            Player(mode, stage, width, height)
        }
        rule.mainClock.advanceTimeBy(3_008L)

        fun frame(at: Float): List<String> {
            rule.runOnIdle { detail = at }
            recomposed.clear()
            tracing = true
            rule.mainClock.advanceTimeByFrame()
            tracing = false
            return recomposed.toList()
        }
        mode = NowPlayingStageMode.Expanded
        val start = List(3) { frame(0.02f) }.flatten()
        assertTrue("the tracer sees the player: $start", start.any { ".CompactPlayingContent " in it })
        // The entries that belong to the start (pages mounting, the tools arriving) are over by here.
        repeat(40) { frame(0.2f) }
        val midway = listOf(0.24f, 0.28f, 0.32f, 0.36f, 0.40f, 0.44f).flatMap(::frame)
        assertEquals("recomposed mid-reshape", emptyList<String>(), midway.distinct())
    }

    @Test
    fun heldContent_isNotLaidOut_whileItsSlotChanges() {
        var height by mutableStateOf(100.dp)
        var held by mutableStateOf(false)
        var measured = 0
        rule.setContent {
            Box(Modifier.width(80.dp).liveHeight { height }.testTag("slot").holdHeight(alignment = Alignment.Bottom) { held }) {
                Box(
                    Modifier.fillMaxSize().testTag("content").layout { measurable, constraints ->
                        measured++
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    },
                )
            }
        }
        rule.waitForIdle()
        held = true
        rule.waitForIdle()
        measured = 0
        listOf(90.dp, 70.dp, 40.dp).forEach {
            height = it
            rule.waitForIdle()
            assertEquals(it, rule.onNodeWithTag("slot").getBoundsInRoot().height)
            assertEquals(100.dp, rule.onNodeWithTag("content").getBoundsInRoot().height)
            // On the slot's foot, where the tools row sits.
            assertEquals(it, rule.onNodeWithTag("content").getBoundsInRoot().bottom)
        }
        assertEquals(0, measured)
        held = false
        rule.waitForIdle()
        assertEquals(40.dp, rule.onNodeWithTag("content").getBoundsInRoot().height)
    }

    /** A rotation, a resized window: the lengths come from a new composition, not from the stage moving. */
    @Test
    fun liveSizes_followAWindowThatChanges_withTheStageAtRest() {
        val pages = mutableStateOf(400.dp to 800.dp)
        var density by mutableFloatStateOf(1f)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density)) {
                Box(Modifier.requiredSize(pages.value.first, pages.value.second)) {
                    BoxWithConstraints {
                        val short = maxHeight < 500.dp
                        val height: () -> Dp = { if (short) 100.dp else 300.dp }
                        val width: () -> Dp = { if (short) 80.dp else 200.dp }
                        Box(Modifier.liveWidth(width).liveHeight(height).testTag("slot")) {
                            Box(Modifier.fillMaxSize().holdHeight { !short }.testTag("held"))
                        }
                    }
                }
            }
        }
        fun assertSlot(width: Int, height: Int) {
            rule.waitForIdle()
            val size = rule.onNodeWithTag("slot").fetchSemanticsNode().size
            assertEquals(IntSize((width * density).toInt(), (height * density).toInt()), size)
        }
        assertSlot(200, 300)
        pages.value = 800.dp to 400.dp
        assertSlot(80, 100)
        pages.value = 400.dp to 800.dp
        assertSlot(200, 300)
        density = 0.5f
        assertSlot(200, 300)
    }

    /** The list that only moves shows what a list laid out at every height would, at both ends of the song too. */
    @Test
    fun movedList_keepsTheLineWhereALaidOutListHasIt() {
        listOf(0, 1, 9, LineCount - 4, LineCount - 1).forEach { currentLine = it; compareLists(it) }
    }

    private var currentLine by mutableStateOf(0)
    private var window by mutableFloatStateOf(RestWindow)
    private var listsShown = false

    private fun compareLists(line: Int) {
        if (!listsShown) {
            listsShown = true
            rule.setContent { YoinTheme { TwoLists() } }
        }
        window = RestWindow
        rule.mainClock.advanceTimeBy(1_500L)
        val path = listOf(142f, 150f, 200f, 320f, 450f, 540f, ExpandedWindow)
        (path + path.reversed() + RestWindow).forEach { height ->
            window = height
            rule.mainClock.advanceTimeBy(if (height == ExpandedWindow) 1_000L else 48L)
            val laidOut = row("laidOut", line).getBoundsInRoot().top
            val moved = row("moved", line).getBoundsInRoot().top
            assertEquals("line $line, window $height", laidOut.value, moved.value, 1f)
        }
    }

    private fun row(list: String, line: Int): SemanticsNodeInteraction =
        rule.onNode(hasText("Line number $line") and hasAnyAncestor(hasTestTag(list)), useUnmergedTree = true)

    @Composable
    private fun TwoLists() {
        val reshape = remember {
            LyricsWindowReshape(active = { window > RestWindow }, growthPx = { (ExpandedWindow - window).toInt() })
        }
        val lyrics = remember { List(LineCount) { LyricLine(startMs = it * 10_000L + 1_000L, text = "Line number $it") } }
        Row(Modifier.fillMaxWidth()) {
            listOf("laidOut" to null, "moved" to reshape).forEach { (tag, listReshape) ->
                Box(Modifier.width(150.dp).liveHeight { window.dp }.testTag(tag)) {
                    LyricsDisplay(
                        lyrics = lyrics,
                        positionMs = { currentLine * 10_000L + 5_000L },
                        reshape = listReshape,
                    )
                }
            }
        }
    }

    @Composable
    private fun Player(mode: NowPlayingStageMode, stage: NowPlayingStageProgress, width: Int, height: Int) {
        YoinTheme {
            ProvidePreviewWindow(widthDp = width, heightDp = height) {
                NowPlayingScreen(
                    uiState = remember { playing() },
                    positionMs = { 125_000L },
                    bufferedMs = { 125_000L },
                    hasAudioSpectrum = false,
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeek = {},
                    onRatingChange = {},
                    onToggleFavorite = {},
                    onAddCurrentToPlaylist = {},
                    onSkipToQueueItem = {},
                    stageMode = mode,
                    stageProgress = stage,
                    presentation = if (width >= 600) NowPlayingPresentation.Enlarged else NowPlayingPresentation.Phone,
                    enlarged = if (width >= 600) nowPlayingEnlargedSpec(width.dp) else null,
                )
            }
        }
    }

    private fun playing() = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = false,
        durationMs = LineCount * 10_000L + 20_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = List(LineCount) { LyricLine(startMs = it * 10_000L + 1_000L, text = "Paper lanterns, carry me home $it") },
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "Goodnight, Tokyo", "The Meridians", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.None,
    )

    private companion object {
        const val LineCount = 24
        const val RestWindow = 139f
        const val ExpandedWindow = 561f
    }
}
