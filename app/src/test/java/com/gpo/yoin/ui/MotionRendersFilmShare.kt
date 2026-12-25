package com.gpo.yoin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.HomeLyricHighlight
import com.gpo.yoin.ui.home.LyricHighlightSection
import com.gpo.yoin.ui.nowplaying.AlbumAboutShare
import com.gpo.yoin.ui.nowplaying.AlbumReviewShare
import com.gpo.yoin.ui.nowplaying.AlbumShareAlbum
import com.gpo.yoin.ui.nowplaying.AlbumShareContent
import com.gpo.yoin.ui.nowplaying.AlbumShareSheetBody
import com.gpo.yoin.ui.nowplaying.AlbumShareTab
import com.gpo.yoin.ui.nowplaying.LyricsShareFormat
import com.gpo.yoin.ui.nowplaying.SaveStatus
import com.gpo.yoin.ui.nowplaying.ShareCredit
import com.gpo.yoin.ui.nowplaying.ShareLayout
import com.gpo.yoin.ui.nowplaying.ShareSheetHarness
import com.gpo.yoin.ui.nowplaying.ShareTab
import com.gpo.yoin.ui.nowplaying.ShareTone
import com.gpo.yoin.ui.settings.ScreenCornersPageContent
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
 * Review renders of the share sheets', the Home lyric card's and the Screen corners examples' changes, as frame
 * sequences (not a check: skipped unless YOIN_RENDER_OUT names a folder): every second frame from the pick on.
 * Files are `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersFilmShare'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-mdpi")
class MotionRendersFilmShare {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionFilmShare")

    // The song sheet: layout, format, tab.
    @Test fun layoutBigToTimeline() = song("layout-card") { layout = ShareLayout.NoteTimeline }

    @Test fun cardToStory() = song("card-to-story") { format = LyricsShareFormat.Story }

    @Test fun storyToCard() = song("story-to-card", { format = LyricsShareFormat.Story }) { format = LyricsShareFormat.Card }

    @Test fun posterStory() = song("poster-story", { layout = ShareLayout.NoteClipping }) { format = LyricsShareFormat.Story }

    @Test fun tabNoteToLyrics() = song("tab-note-lyrics", { layout = ShareLayout.NoteClipping }) {
        tab = ShareTab.Lyrics
        layout = ShareLayout.LyricsPoster
    }

    @Test fun tabNoteToAbout() = song("tab-note-about") {
        tab = ShareTab.About
        layout = ShareLayout.AboutReceipt
    }

    @Test fun tabLyricsToNoteRtl() =
        song("tab-lyrics-note-rtl", { tab = ShareTab.Lyrics; layout = ShareLayout.LyricsClassic }, rtl = true) {
            tab = ShareTab.Note
            layout = ShareLayout.NoteBig
        }

    @Test fun saveQuickRtl() = song("save-quick-rtl", then = { status = SaveStatus.Saved }, thenAtFrame = 6, rtl = true) {
        status = SaveStatus.Saving
    }

    @Test fun cardToStoryTurnedBack() = song(
        "card-to-story-turned-back",
        then = { format = LyricsShareFormat.Card },
        thenAtFrame = 7,
    ) { format = LyricsShareFormat.Story }

    // The layout whose Story takes a search; turned back before it has landed.
    @Test fun timelineStoryTwice() = song(
        "timeline-story-twice",
        { layout = ShareLayout.NoteTimeline },
        then = { format = LyricsShareFormat.Card },
        thenAtFrame = 20,
    ) { format = LyricsShareFormat.Story }

    @Test fun layoutTimelineToBig() = song("layout-timeline-big", { layout = ShareLayout.NoteTimeline }) { layout = ShareLayout.NoteBig }

    // Tones.
    @Test fun toneCard() = song("tone-card") { tone = ShareTone.Deep }

    @Test fun toneStory() = song("tone-story", { format = LyricsShareFormat.Story }) { tone = ShareTone.Vivid }

    @Test fun toneTurnedBack() = song("tone-turned-back", then = { tone = ShareTone.Soft }, thenAtFrame = 5) {
        tone = ShareTone.Deep
    }

    // Save.
    @Test fun saveQuick() = song("save-quick", then = { status = SaveStatus.Saved }, thenAtFrame = 6) {
        status = SaveStatus.Saving
    }

    @Test fun saveSlow() = song("save-slow", then = { status = SaveStatus.Failed }, thenAtFrame = 44, frames = 36) {
        status = SaveStatus.Saving
    }

    private fun song(
        spot: String,
        before: ShareSheetHarness.() -> Unit = {},
        then: (ShareSheetHarness.() -> Unit)? = null,
        thenAtFrame: Int = 0,
        frames: Int = 18,
        rtl: Boolean = false,
        change: ShareSheetHarness.() -> Unit,
    ) {
        val dir = outDir(spot)
        val sheet = ShareSheetHarness().apply(before)
        val direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        rule.setContent { CompositionLocalProvider(LocalLayoutDirection provides direction) { sheet.Content() } }
        shoot(dir, spot, frames, then?.let { { sheet.it() } }, thenAtFrame) { sheet.change() }
    }

    @Test fun albumTab() = album("album-tab") { it.copy(first = AlbumShareTab.Review) }

    @Test fun albumStory() = album("album-story") { it.copy(second = LyricsShareFormat.Story) }

    private fun album(
        spot: String,
        change: (Pair<AlbumShareTab, LyricsShareFormat>) -> Pair<AlbumShareTab, LyricsShareFormat>,
    ) {
        val dir = outDir(spot)
        var shown by mutableStateOf(AlbumShareTab.About to LyricsShareFormat.Card)
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).padding(top = 22.dp)) {
                    AlbumShareSheetBody(
                        content = AlbumContent,
                        tabs = AlbumContent.tabs,
                        tab = shown.first,
                        format = shown.second,
                        tone = YoinShareCards.albumTone(shown.first, null),
                        layers = remember { mutableMapOf() },
                        wide = false,
                        windowHeight = 915.dp,
                        navBottom = 0.dp,
                        title = "",
                        canSave = true,
                        saveStatus = SaveStatus.Idle,
                        sharing = false,
                        onTab = {},
                        onFormat = {},
                        onTone = {},
                        onSave = {},
                        onShare = {},
                    )
                }
            }
        }
        shoot(dir, spot, frames = 18) { shown = change(shown) }
    }

    // Home's lyric card.
    @Config(qualifiers = "w412dp-h260dp-notnight-mdpi")
    @Test fun lyricAnotherLine() {
        val dir = outDir("lyric-another-line")
        var cards by mutableStateOf(listOf(FirstLine))
        rule.setContent {
            YoinTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                    LyricHighlightSection(
                        cards = cards,
                        count = 1,
                        frame = null,
                        buildCoverArtUrl = { it },
                        extractBackdropColors = false,
                        onPlay = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        shoot(dir, "lyric-another-line", frames = 14) { cards = listOf(SecondLine) }
    }

    // Screen corners.
    @Test fun cornersTapHalfWay() {
        val dir = outDir("corners-tap-half-way")
        rule.mainClock.autoAdvance = false
        rule.setContent { Corners() }
        rule.mainClock.advanceTimeByFrame()
        tapPhone()
        rule.mainClock.advanceTimeBy(560)
        shoot(dir, "corners-tap-half-way", frames = 16, settleFirst = false) { tapPhone() }
    }

    @Test fun cornersByItself() {
        val dir = outDir("corners-by-itself")
        rule.mainClock.autoAdvance = false
        rule.setContent { Corners() }
        rule.mainClock.advanceTimeByFrame()
        tapPhone()
        rule.mainClock.advanceTimeBy(400)
        shoot(dir, "corners-by-itself", frames = 120, settleFirst = false) {}
    }

    private fun tapPhone() = rule.onRoot().performTouchInput { click(Offset(206f, 440f)) }

    @Composable
    private fun Corners() {
        YoinTheme {
            ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                ScreenCornersPageContent(
                    value = 40f,
                    following = false,
                    reported = null,
                    onValueChange = {},
                    onInteractionChange = {},
                    onFollow = {},
                    onBackClick = {},
                )
            }
        }
    }

    private fun outDir(spot: String): File {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        return File(dir!!, spot).also {
            it.deleteRecursively()
            it.mkdirs()
        }
    }

    /** Frame 00 at rest, then [change] and every second frame; [then] at [thenAtFrame] frames after it. */
    private fun shoot(
        dir: File,
        spot: String,
        frames: Int,
        then: (() -> Unit)? = null,
        thenAtFrame: Int = 0,
        settleFirst: Boolean = true,
        change: () -> Unit,
    ) {
        if (settleFirst) {
            rule.waitForIdle()
            // The sheet looks for its Story sizes once it stands.
            rule.mainClock.advanceTimeBy(2_000L)
            rule.waitForIdle()
        }
        rule.mainClock.autoAdvance = false
        var index = 0
        fun shot() {
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(spot, index++)), golden = null)
        }
        shot()
        change()
        for (frame in 1..frames * 2) {
            if (then != null && frame == thenAtFrame) then()
            rule.mainClock.advanceTimeByFrame()
            if (frame % 2 == 0) shot()
        }
    }

    private companion object {
        private val Album = AlbumShareAlbum(title = "Glass Orchard", artist = "The Meridians", year = 2023, coverArtUrl = null)
        val AlbumContent = AlbumShareContent(
            about = AlbumAboutShare(
                album = Album,
                credits = listOf(ShareCredit("Label", "Night Boat"), ShareCredit("Producer", "Haruka Takashima")),
                paragraph = "Four people spent two months in an old inn by the sea and turned its rooms into studios. " +
                    "Most of what you hear was recorded in the corridors and on the stairs.",
            ),
            review = AlbumReviewShare(
                album = Album,
                score = 8.5,
                scoreKind = ScoreEmblemKind.Album,
                trackRated = List(10) { it % 3 != 0 },
                review = "It stops just before it has said everything.",
                writtenAt = 1_784_390_400_000L,
            ),
        )

        val FirstLine = HomeLyricHighlight(
            songId = MediaId.subsonic("s1"),
            title = "Paper Lanterns",
            artist = "Mira Hale",
            album = "",
            albumId = null,
            coverKey = null,
            durationMs = 200_000L,
            text = "Hold the night a little longer,\nthe morning can wait",
            startMs = 30_000L,
            kind = LyricHighlightSelector.Bucket.HEAVY,
        )
        val SecondLine = FirstLine.copy(
            songId = MediaId.subsonic("s2"),
            title = "Glass Coast",
            artist = "Night Office",
            text = "We left the lights on all summer\nso the sea would know the way",
            kind = LyricHighlightSelector.Bucket.REDISCOVER,
        )
    }
}
