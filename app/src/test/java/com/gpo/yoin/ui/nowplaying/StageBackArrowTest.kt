package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * YOI-62 (owner 51, 2026-12-07): on the expanded page (lyrics, About, Note) the back arrow and the docked cover
 * are one back button; the arrow's preview turn follows the owner's 20% rule and a commit finishes it; the
 * docked cover never enters Focus, the resting cover still does.
 */
@RunWith(RobolectricTestRunner::class)
class StageBackArrowTest {

    @get:Rule
    val rule = createComposeRule()

    private val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources

    // ── progress → arrow rotation ─────────────────────────────────────────

    @Test
    fun arrow_pointsLeftExpanded_andDownAtRest() {
        assertEquals(90f, stageBackArrowRotation(dismiss = 0f, dock = 1f, preview = 0f), 0.001f)
        assertEquals(0f, stageBackArrowRotation(dismiss = 0f, dock = 0f, preview = 0f), 0.001f)
        // The resting player's close still flips it up as Now Playing is pulled away.
        assertEquals(180f, stageBackArrowRotation(dismiss = 1f, dock = 0f, preview = 0f), 0.001f)
    }

    @Test
    fun preview_turnsOnlyAFifthTowardDown() {
        assertEquals(0.2f, StageBackArrowPreviewDepth, 0f)
        // A full preview (the finger all the way, or a tap's preview) turns 18° of the 90°: still mostly left.
        assertEquals(72f, stageBackArrowRotation(dismiss = 0f, dock = 1f, preview = 1f), 0.001f)
        assertEquals(81f, stageBackArrowRotation(dismiss = 0f, dock = 1f, preview = 0.5f), 0.001f)
        // Out-of-range input never over-turns.
        assertEquals(72f, stageBackArrowRotation(dismiss = 0f, dock = 1f, preview = 1.6f), 0.001f)
        assertEquals(90f, stageBackArrowRotation(dismiss = 0f, dock = 1f, preview = -0.3f), 0.001f)
    }

    @Test
    fun commit_holdsThePreview_andTheCollapseTurnsTheArrowDownWithoutSwingingBack() {
        // After release the preview holds while the page's detail spring runs 1 → 0: the angle only falls,
        // from the previewed pose straight to pointing down.
        var last = stageBackArrowRotation(dismiss = 0f, dock = 1f, preview = 0.7f)
        for (step in 1..20) {
            val dock = 1f - step / 20f
            val angle = stageBackArrowRotation(dismiss = 0f, dock = dock, preview = 0.7f)
            assertTrue("angle rose to $angle at dock $dock", angle <= last + 1e-4f)
            last = angle
        }
        assertEquals(0f, last, 0.001f)
    }

    // ── tap routing ───────────────────────────────────────────────────────

    @Test
    fun coverTap_onTheExpandedPageIsBack_onTheRestingPlayerIsFocus() {
        assertEquals(StageCoverTap.Collapse, stageCoverTap(NowPlayingStageMode.Expanded, focusOffered = true))
        assertEquals(StageCoverTap.Collapse, stageCoverTap(NowPlayingStageMode.Expanded, focusOffered = false))
        assertEquals(StageCoverTap.EnterFocus, stageCoverTap(NowPlayingStageMode.Compact, focusOffered = true))
        assertNull(stageCoverTap(NowPlayingStageMode.Compact, focusOffered = false))
        assertEquals(StageCoverTap.LeaveFocus, stageCoverTap(NowPlayingStageMode.Immersive, focusOffered = true))
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun dockedCover_andArrow_areOneBackButton() {
        val backs = mutableIntStateOf(0)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(411, 891) {
                    StageTopBar(
                        state = playing(),
                        stageMode = NowPlayingStageMode.Expanded,
                        detailProgress = { 1f },
                        dismissFraction = { 0f },
                        onBack = { backs.intValue++ },
                        onAlbumClick = {},
                        onArtistClick = {},
                        onPlaylistClick = {},
                    )
                }
            }
        }
        rule.onNodeWithTag(StageDockedCoverTag, useUnmergedTree = true).performClick()
        rule.runOnIdle { assertEquals("the cover tap is the back button's", 1, backs.intValue) }
        rule.onNodeWithTag(StageBackTargetTag).performClick()
        rule.runOnIdle { assertEquals(2, backs.intValue) }

        // One clear description for the merged target, none left on the cover or the arrow.
        val back = res.getString(R.string.np_cd_stage_back_now_playing)
        val described = rule.onAllNodesWithContentDescription(back).fetchSemanticsNodes()
        assertEquals(1, described.size)
        val target = rule.onNodeWithTag(StageBackTargetTag).fetchSemanticsNode()
        assertEquals(listOf(back), target.config.getOrNull(SemanticsProperties.ContentDescription))
        assertTrue(
            rule.onAllNodesWithContentDescription(res.getString(R.string.np_cd_plain_album_cover))
                .fetchSemanticsNodes().isEmpty(),
        )
        // The target spans the arrow and the cover and keeps the 48dp minimum.
        val bounds = rule.onNodeWithTag(StageBackTargetTag).getBoundsInRoot()
        val cover = rule.onNodeWithTag(StageDockedCoverTag, useUnmergedTree = true).getBoundsInRoot()
        assertTrue("target ${bounds.height} under 48dp", bounds.height >= 48.dp - 0.5.dp)
        assertTrue("target ${bounds.width} doesn't reach the cover", bounds.right >= cover.right - 0.5.dp)
        assertTrue(bounds.width >= 48.dp + 44.dp)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun restingBar_keepsTheCloseArrowAlone() {
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(411, 891) {
                    StageTopBar(
                        state = playing(),
                        stageMode = NowPlayingStageMode.Compact,
                        detailProgress = { 0f },
                        dismissFraction = { 0f },
                        onBack = {},
                        onAlbumClick = {},
                        onArtistClick = {},
                        onPlaylistClick = {},
                    )
                }
            }
        }
        val target = rule.onNodeWithTag(StageBackTargetTag).fetchSemanticsNode()
        assertEquals(
            listOf(res.getString(R.string.np_cd_stage_close_now_playing)),
            target.config.getOrNull(SemanticsProperties.ContentDescription),
        )
        val bounds = rule.onNodeWithTag(StageBackTargetTag).getBoundsInRoot()
        assertTrue(bounds.width >= 48.dp - 0.5.dp && bounds.height >= 48.dp - 0.5.dp)
        assertTrue("the hidden cover's slot widens the close target", bounds.width <= 52.dp + 0.5.dp)
    }

    private fun playing() = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = emptyList(),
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
}
