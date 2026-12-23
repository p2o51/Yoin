package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.RatingSlider
import com.gpo.yoin.ui.desktop.DesktopBarActions
import com.gpo.yoin.ui.desktop.DesktopBarTools
import com.gpo.yoin.ui.desktop.DesktopNowPlaying
import com.gpo.yoin.ui.desktop.DesktopPlayerBar
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.library.LibraryFilterRow
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryTabParts
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of four small moves: the play-mode key splitting and merging, the rating bar's first frames, a song
 * change on the desktop bar and a pill opening and its ✕ in Library's chip row (not a check: skipped unless YOIN_RENDER_OUT names a
 * folder). Files are `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`: 00 is the rest before, then every frame at first
 * (what goes wrong for one frame shows), every second one after that, until it rests.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersFilmTail'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionRendersFilmTail {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionFilmTail")

    @Test
    @Config(qualifiers = KeyWindow)
    fun playModeSplit() = playMode("playmode-split", PlayMode.RepeatAll, from = false)

    @Test
    @Config(qualifiers = KeyWindow)
    fun playModeSplitLit() = playMode("playmode-split-lit", PlayMode.ShuffleRepeatOne, from = false)

    @Test
    @Config(qualifiers = KeyWindow)
    fun playModeMerge() = playMode("playmode-merge", PlayMode.RepeatAll, from = true)

    @Test
    @Config(qualifiers = KeyWindow)
    fun playModeMergeLit() = playMode("playmode-merge-lit", PlayMode.ShuffleRepeatOne, from = true)

    private fun playMode(spot: String, mode: PlayMode, from: Boolean) {
        val split = mutableStateOf(from)
        show {
            PlayModeButton(
                playMode = mode,
                onSetPlayMode = {},
                height = 56.dp,
                splitWidth = playModeNaturalWidth(56.dp),
                iconSize = 24.dp,
                modifier = Modifier.align(Alignment.Center),
                splitState = split,
            )
        }
        film(spot) { split.value = !from }
    }

    /** A bar too short to keep its number at rest, and one with room for it, as they first appear. */
    @Test
    @Config(qualifiers = "en-w200dp-h240dp-notnight-xhdpi")
    fun ratingAppears() {
        var shown by mutableStateOf(false)
        show {
            if (shown) {
                Row(Modifier.align(Alignment.Center)) {
                    RatingSlider(8.4f, {}, Modifier.height(140.dp))
                    RatingSlider(8.4f, {}, Modifier.padding(start = 24.dp).height(200.dp))
                }
            }
        }
        film("rating-appears") { shown = true }
    }

    @Test
    @Config(qualifiers = BarWindow)
    fun desktopLongerArtist() =
        songChange("desktop-song-longer", song("Bell", "Ada"), song("Cove", "The Meridians Orchestra"))

    @Test
    @Config(qualifiers = BarWindow)
    fun desktopShorterArtist() =
        songChange("desktop-song-shorter", song("Lantern on the Water", "The Meridians Orchestra"), song("Bell", "Ada"))

    @Test
    @Config(qualifiers = BarWindow)
    fun desktopSameArtist() =
        songChange("desktop-song-same-artist", song("Lantern on the Water", "Ada"), song("Bell", "Ada"))

    @Test
    @Config(qualifiers = BarWindow)
    fun desktopLongerArtistReduced() = songChange(
        "desktop-song-longer-reduced",
        song("Bell", "Ada"),
        song("Cove", "The Meridians Orchestra"),
        MotionProfile.AdaptiveReduced,
    )

    @Test
    @Config(qualifiers = BarWindow)
    fun desktopShorterArtistReduced() = songChange(
        "desktop-song-shorter-reduced",
        song("Lantern on the Water", "The Meridians Orchestra"),
        song("Bell", "Ada"),
        MotionProfile.AdaptiveReduced,
    )

    private fun song(title: String, artist: String) = DesktopNowPlaying(
        songId = title,
        title = title,
        artist = artist,
        coverUrl = null,
        rating = 9.2f,
        isStarred = true,
        canLike = true,
        // Paused: the wave would never let the film end.
        isPlaying = false,
        durationMs = 247_000L,
        canOpenAlbum = true,
    )

    private fun songChange(
        spot: String,
        before: DesktopNowPlaying,
        after: DesktopNowPlaying,
        motion: MotionProfile = MotionProfile.Full,
    ) {
        var playing by mutableStateOf(before)
        show(motion) {
            Box(Modifier.align(Alignment.Center).fillMaxWidth().height(80.dp)) {
                DesktopPlayerBar(
                    playing = playing,
                    positionMs = { 36_000L },
                    bufferedMs = { 120_000L },
                    tools = DesktopBarTools(),
                    actions = DesktopBarActions(),
                )
            }
        }
        film(spot, crop = { Bitmap.createBitmap(it, it.width / 2, 0, it.width / 2, it.height) }) { playing = after }
    }

    @Test
    @Config(qualifiers = RowWindow)
    fun chipClear() = chipClear("chip-clear", LibraryTab.Albums, part = 0)

    @Test
    @Config(qualifiers = RowWindow)
    fun chipClearPart() = chipClear("chip-clear-part", LibraryTab.Albums, part = 2)

    @Test
    @Config(qualifiers = RowWindow)
    fun chipClearFirst() = chipClear("chip-clear-first", LibraryTab.Playlists, part = 1)

    @Test
    @Config(qualifiers = RowWindow)
    fun chipClearReduced() =
        chipClear("chip-clear-reduced", LibraryTab.Albums, part = 0, motion = MotionProfile.AdaptiveReduced)

    /** The ✕ with [tab]'s pill open on [part]. */
    private fun chipClear(spot: String, tab: LibraryTab, part: Int, motion: MotionProfile = MotionProfile.Full) {
        chipRow(tab, part, motion)
        film(spot) { rule.onNodeWithContentDescription("Clear", substring = true).performClick() }
    }

    @Test
    @Config(qualifiers = RowWindow)
    fun chipOpen() = chipOpen("chip-open", MotionProfile.Full)

    @Test
    @Config(qualifiers = RowWindow)
    fun chipOpenReduced() = chipOpen("chip-open-reduced", MotionProfile.AdaptiveReduced)

    private fun chipOpen(spot: String, motion: MotionProfile) {
        val selected = chipRow(LibraryTab.All, part = 0, motion)
        film(spot) { selected.value = LibraryTab.Albums }
    }

    private fun chipRow(
        tab: LibraryTab,
        part: Int,
        motion: MotionProfile = MotionProfile.Full,
    ): MutableState<LibraryTab> {
        val state = mutableStateOf(tab)
        var selected by state
        show(motion) {
            LibraryFilterRow(
                tabs = LibraryTab.Chips,
                selectedTab = selected,
                label = { it.name },
                onTabSelected = { selected = it },
                parts = { of ->
                    when (of) {
                        LibraryTab.Playlists -> LibraryTabParts(listOf("All", "By You"), part, {}, "test")
                        LibraryTab.Albums -> LibraryTabParts(listOf("All", "Albums", "Singles"), part, {}, "test")
                        else -> null
                    }
                },
                modifier = Modifier.align(Alignment.Center),
            )
        }
        return state
    }

    private fun show(motion: MotionProfile = MotionProfile.Full, content: @Composable BoxScope.() -> Unit) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides motion) {
                YoinTheme(darkTheme = false) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), content = content)
                }
            }
        }
        repeat(REST_FRAMES) { frame() }
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle() // the clock stands still: this only hands changes over
    }

    private fun film(spot: String, crop: (Bitmap) -> Bitmap = { it }, act: () -> Unit) {
        val dir = File(out!!, spot)
        dir.deleteRecursively()
        dir.mkdirs()
        fun shot() = crop(rule.onRoot().captureToImage().asAndroidBitmap())
        fun save(index: Int, bitmap: Bitmap) =
            Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, index)), null)
        var last = shot()
        save(0, last)
        act()
        var same = 0
        for (index in 1..MAX_SHOTS) {
            frame()
            if (index > EVERY_FRAME) frame()
            val now = shot()
            save(index, now)
            same = if (now.sameAs(last)) same + 1 else 0
            last = now
            if (same == 6) return
        }
    }

    private companion object {
        const val KeyWindow = "en-w120dp-h72dp-notnight-420dpi"
        const val BarWindow = "en-w1280dp-h96dp-notnight-mdpi"
        const val RowWindow = "en-w400dp-h64dp-notnight-xhdpi"
        const val REST_FRAMES = 60
        const val EVERY_FRAME = 14
        const val MAX_SHOTS = 40
    }
}
