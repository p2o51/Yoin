package com.gpo.yoin.ui.nowplaying

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.FocusSoloAboutHeight
import com.gpo.yoin.ui.theme.YoinTheme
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
 * Two-column Focus without lyrics (51): the cover full height and flush with the side of the window that has no
 * camera cutout; title, artist, About and controls in one column on the other side, never under the cover.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusSoloLayoutTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_keepTheColumnClearOfTheCover_inEveryWindow() {
        for ((w, h) in listOf(640 to 360, 800 to 360, 914 to 411, 921 to 528, 841 to 701, 960 to 600, 1280 to 800, 1000 to 460)) {
            for ((l, r) in listOf(0 to 0, 48 to 0, 0 to 48, 32 to 32)) {
                val dense = h < 480
                val min = if (dense) FocusSoloDenseColumnMin else FocusSoloColumnMin
                val mirrored = focusSoloCoverLeft(l, r)
                val at = focusSoloLayout(w.toFloat(), h.toFloat(), l + 24f, r + 24f, min, mirrored)
                val name = "$w x $h, cutout $l/$r"
                val (x, y, side) = at.cover
                assertEquals(name, 0f, y, 0f)
                assertEquals(name, if (mirrored) 0f else w - side, x, 0.01f)
                assertTrue("$name: column ${at.columnWidth}", at.columnWidth >= min - 0.01f)
                if (mirrored) {
                    assertTrue(name, at.columnX >= x + side)
                    assertTrue(name, at.columnX + at.columnWidth <= w - r - 24f + 0.01f)
                } else {
                    assertEquals(name, l + 24f, at.columnX, 0.01f)
                    assertTrue(name, at.columnX + at.columnWidth <= x)
                }
                assertTrue(name, side <= h)
            }
        }
    }

    @Test
    fun should_standOnTheSideWithoutTheCutout() {
        assertFalse(focusSoloCoverLeft(0, 0))
        assertFalse(focusSoloCoverLeft(100, 0))
        assertTrue(focusSoloCoverLeft(0, 100))
        assertFalse(focusSoloCoverLeft(80, 80))
    }

    @Test
    fun should_hideTheColumnWhileItChangesSides() {
        val right = focusSoloLayout(914f, 411f, 64f, 24f, 272f, coverLeft = false)
        val left = focusSoloLayout(914f, 411f, 24f, 64f, 272f, coverLeft = true)
        assertEquals(1f, FocusSolo(right, left, 0f).shown(1f), 0f)
        assertEquals(0f, FocusSolo(right, left, 0.5f).shown(1f), 0f)
        assertEquals(1f, FocusSolo(right, left, 1f).shown(1f), 0f)
        // beside the lyrics the window turning over hides nothing
        assertEquals(1f, FocusSolo(right, left, 0.5f).shown(0f), 0f)
        // into the mirrored column: never seen on its way across
        assertEquals(0f, FocusSolo(right, left, 1f).shown(0.5f), 0f)
    }

    @Test @Config(qualifiers = "w914dp-h411dp-mdpi")
    fun should_stackTheColumn_onAPhoneOnItsSide() = check(914, 411, NowPlayingPresentation.Landscape)

    @Test @Config(qualifiers = "w914dp-h411dp-mdpi")
    fun should_mirror_whenTheCutoutIsOnTheRight() = check(914, 411, NowPlayingPresentation.Landscape, right = 48)

    @Test @Config(qualifiers = "w914dp-h411dp-mdpi")
    fun should_keepClearOfACutoutOnTheLeft() = check(914, 411, NowPlayingPresentation.Landscape, left = 48)

    @Test @Config(qualifiers = "w640dp-h360dp-mdpi")
    fun should_stackTheColumn_onASmallPhoneOnItsSide() = check(640, 360, NowPlayingPresentation.Landscape)

    @Test @Config(qualifiers = "w841dp-h701dp-mdpi")
    fun should_stackTheColumn_onAnUnfoldedPhone() = check(841, 701, NowPlayingPresentation.DualPane)

    @Test @Config(qualifiers = "w921dp-h528dp-mdpi")
    fun should_stackTheColumn_inADesktopWindow() = check(921, 528, NowPlayingPresentation.DualPane)

    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun should_stackTheColumn_onATabletOnItsSide() = check(1280, 800, NowPlayingPresentation.DualPane)

    @Test @Config(qualifiers = "w1280dp-h800dp-mdpi")
    fun should_mirrorOnATablet_whenTheCutoutIsOnTheRight() = check(1280, 800, NowPlayingPresentation.DualPane, right = 48)

    private val host = FocusInkHost()
    private lateinit var view: View

    private fun check(w: Int, h: Int, presentation: NowPlayingPresentation, left: Int = 0, right: Int = 0) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            view = LocalView.current
            YoinTheme {
                ProvidePreviewWindow(widthDp = w, heightDp = h) {
                    Box(Modifier.fillMaxSize()) {
                        CompositionLocalProvider(LocalFocusInkHost provides host) { Player(presentation) }
                    }
                }
            }
        }
        rule.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(left, 0, right, 0))
                .build()
            ViewCompat.dispatchApplyWindowInsets(view.rootView, insets)
        }
        rule.mainClock.advanceTimeBy(4_000L)
        val node = rule.onNodeWithTag(TwoColumnCoverTag, useUnmergedTree = true).fetchSemanticsNode()
        val art = Rect(node.positionInRoot, node.size.toSize())
        rule.runOnIdle {
            assertEquals(0f, host.lyricsLaid, 0f)
            val (x, y, side) = requireNotNull(host.soloCover)
            assertEquals(0f, y, 0f)
            assertEquals(if (right > 0) 0f else w - side, x, 0.5f)
            // the app's own cover (what a tap or a back gesture takes) stands on the same place
            assertEquals(x, art.left, 1.5f)
            assertEquals(y, art.top, 1.5f)
            assertEquals(side, art.width, 1.5f)
            // one column, from the keys down to the title, its left edges on one line
            val keys = requireNotNull(host.controlsRect)
            val column = Rect(host.titleLeft, keys.top, host.titleLeft + host.columnWidth, h.toFloat())
            assertEquals("the keys start with the title", host.titleLeft, keys.left, 1.5f)
            assertTrue("keys $keys over the About facts, title ${host.titleTop}", keys.bottom <= host.titleTop - 8f - FocusSoloAboutHeight + 1f)
            assertTrue("keys $keys in the window", keys.top >= 0f)
            assertTrue("title ${host.titleTop}", host.titleTop < h - 40f)
            assertFalse("column $column, cover $art", column.overlaps(art))
            assertTrue("clear of the cutout: $column", column.left >= left && column.right <= w - right)
        }
    }

    @Composable
    private fun Player(presentation: NowPlayingPresentation) = NowPlayingScreen(
        uiState = playing(),
        positionMs = { 147_000L },
        bufferedMs = { 180_000L },
        hasAudioSpectrum = false,
        onTogglePlayPause = {},
        onSkipNext = {},
        onSkipPrevious = {},
        onSeek = {},
        onRatingChange = {},
        onToggleFavorite = {},
        onAddCurrentToPlaylist = {},
        onSkipToQueueItem = {},
        aboutUiState = AboutUiState.Ready(emptyList()),
        stageMode = NowPlayingStageMode.Immersive,
        detailPage = NowPlayingDetailPage.Lyrics,
        presentation = presentation,
    )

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
