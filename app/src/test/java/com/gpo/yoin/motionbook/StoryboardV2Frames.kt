package com.gpo.yoin.motionbook

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import com.gpo.yoin.R
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.component.YoinChromeGroup
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.ShellChromeForm
import com.gpo.yoin.ui.home.HomeWidgetCard
import com.gpo.yoin.ui.home.HomeWidgetGridSection
import com.gpo.yoin.ui.home.HomeWidgetTarget
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.FavoriteButton
import com.gpo.yoin.ui.nowplaying.LyricsFullscreenPane
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingPresentation
import com.gpo.yoin.ui.nowplaying.NowPlayingRatingBar
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.RatingClearSlot
import com.gpo.yoin.ui.nowplaying.rememberNowPlayingStageProgress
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
 * Motion book storyboard v2: one still keyframe per shot, composed from the app's real components on a
 * 960×540 dp stage at 4× (3840×2160 px — twice the 1920×1080 frame; scripts downscale it), so every
 * rounded corner is the component's own vector clip, antialiased, never a cropped device frame.
 * Real songs from YOIN_MOTION_FIXTURES; the lyrics shot uses the book's own lines (no real lyrics).
 * Not a check: skipped unless YOIN_MOTION_OUT is set. Output: `<YOIN_MOTION_OUT>/storyboard-v2/raw/`.
 *
 * `YOIN_MOTION_OUT=… YOIN_MOTION_FIXTURES=… ./gradlew :app:testDebugUnitTest --tests '*StoryboardV2Frames'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w960dp-h540dp-land-notnight-xxxhdpi")
class StoryboardV2Frames {

    @get:Rule
    val rule = createComposeRule()

    private fun song(key: String) = MotionSong.fixtures.firstOrNull { it.key == key } ?: MotionSong.Book

    private fun shot(name: String, settleMs: Long = 4_000L, content: @Composable () -> Unit) {
        val root = MotionStage.outRoot
        assumeTrue("YOIN_MOTION_OUT not set", root != null)
        assumeTrue("YOIN_MOTION_FIXTURES not set", MotionSong.fixtures.isNotEmpty())
        MotionSong.useLead()
        val (original, loader) = MotionStage.serveCovers()
        try {
            rule.mainClock.autoAdvance = false
            rule.setContent {
                MotionStage.TransparentWindow()
                Box(Modifier.fillMaxSize().testTag(MotionStage.StageTag)) { content() }
            }
            repeat((settleMs / 100).toInt()) {
                rule.mainClock.advanceTimeBy(100L)
                Thread.sleep(15) // palette extraction runs off the main thread
            }
            val bitmap = rule.onNodeWithTag(MotionStage.StageTag).captureToImage().asAndroidBitmap()
            val dir = File(root!!, "storyboard-v2/raw").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            SingletonImageLoader.setUnsafe(original)
            loader.shutdown()
        }
    }

    /** A fixture song's own colour world: its scheme and its room. */
    @Composable
    private fun SongTheme(key: String, content: @Composable () -> Unit) {
        val s = song(key)
        val cover = remember(key) { s.cover() }
        val scheme = remember(key) { MotionStage.coverScheme(cover) }
        YoinTheme(colorSchemeOverride = scheme) {
            MotionStage.ProvideCoverRoom(cover) { content() }
        }
    }

    /** A phone screen at [scale], clipped by the screen's rounded corners (a vector clip). */
    @Composable
    private fun Phone(scale: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
        Box(modifier.size((412 * scale).dp, (915 * scale).dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .requiredSize(412.dp, 915.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        shape = RoundedCornerShape(36.dp)
                        clip = true
                    },
            ) {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) { content() }
            }
        }
    }

    @Composable
    private fun NowPlaying(key: String, mode: NowPlayingStageMode = NowPlayingStageMode.Compact) {
        val s = song(key)
        NowPlayingScreen(
            uiState = MotionSong.playing(song = s, lyrics = emptyList()),
            positionMs = { 47_000L },
            bufferedMs = { 120_000L },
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
            stageMode = mode,
            stageProgress = rememberNowPlayingStageProgress(mode),
            presentation = NowPlayingPresentation.Phone,
            modifier = Modifier.padding(top = 28.dp, bottom = 16.dp),
        )
    }

    private fun card(key: String, type: MemoryEntityType, expanded: Boolean = false): HomeWidgetCard {
        val s = song(key)
        return HomeWidgetCard(
            stableId = "sb:$key",
            entityType = type,
            title = if (type == MemoryEntityType.SONG) s.title else s.album,
            subtitle = s.artist,
            coverArtUrl = s.coverUrl,
            ratingText = if (expanded) "9.0" else null,
            ratingBasis = if (expanded) "Based on 6/10 tracks" else null,
            comment = if (expanded) "Rain on the window, the whole record at once" else null,
            commentIsHeadline = expanded,
            expanded = expanded,
            target = if (type == MemoryEntityType.PLAYLIST) {
                HomeWidgetTarget.PlaylistDetail("pl:$key")
            } else {
                HomeWidgetTarget.AlbumDetail("subsonic:$key")
            },
        )
    }

    private val jumpBackIn
        get() = listOf(
            card("cocteau", MemoryEntityType.ALBUM, expanded = true),
            card("brat", MemoryEntityType.SONG),
            card("joni", MemoryEntityType.ALBUM),
            card("mla", MemoryEntityType.PLAYLIST),
            card("nujabes", MemoryEntityType.ALBUM),
            card("anri", MemoryEntityType.SONG),
            card("illit", MemoryEntityType.ALBUM),
            card("ringo", MemoryEntityType.PLAYLIST),
        )

    @Composable
    private fun Field(color: Color, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(color), contentAlignment = Alignment.Center) { content() }
    }

    // 01 The cover on its shape: an album (Bun) about to become a single (Circle), then a playlist.
    @Test fun s01_coverOnShape() = shot("s01") {
        SongTheme("cocteau") {
            Field(MaterialTheme.colorScheme.primaryContainer) {
                WidgetBackdropArtwork(
                    model = song("cocteau").coverUrl,
                    kind = WidgetShapeKind.Album,
                    contentDescription = "",
                    extractBackdropColors = true,
                    modifier = Modifier.size(430.dp),
                )
            }
        }
    }

    // 02 It lands in Jump Back In: the real shelf, 1×1 covers and a 1×2 card.
    @Test fun s02_jumpBackIn() = shot("s02") {
        YoinTheme(colorSchemeOverride = MotionStage.coverScheme(song("cocteau").cover())) {
            Field(MaterialTheme.colorScheme.surface) {
                Box(Modifier.padding(top = 24.dp).size(412.dp, 516.dp)) {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        HomeWidgetGridSection(
                            title = "Jump Back In",
                            cards = jumpBackIn,
                            extractBackdropColors = true,
                            onCardClick = {},
                        )
                    }
                }
            }
        }
    }

    // 03 The rating bar, dragged, with the cover it rates beside it.
    @Test fun s03_ratingWithCover() = shot("s03") {
        SongTheme("joni") {
            Field(MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WidgetBackdropArtwork(
                        model = song("joni").coverUrl,
                        kind = WidgetShapeKind.Album,
                        contentDescription = "",
                        extractBackdropColors = true,
                        modifier = Modifier.size(380.dp),
                    )
                    Spacer(Modifier.width(48.dp))
                    val clear = remember { RatingClearTarget() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(YoinTokens.NowPlaying.PHONE_RATING_COLUMN.dp).height(440.dp),
                    ) {
                        NowPlayingRatingBar(
                            songId = "sb-joni",
                            rating = 7.6f,
                            onRatingCommit = {},
                            clear = clear,
                            onRatingClear = {},
                            modifier = Modifier.weight(1f).fillMaxSize(),
                        )
                        Spacer(Modifier.height(YoinTokens.NowPlaying.RATING_TO_HEART_GAP.dp))
                        RatingClearSlot(target = clear, starred = true) {
                            FavoriteButton(isStarred = true, onClick = {})
                        }
                    }
                }
            }
        }
    }

    // 04 Zoomed out: Now Playing among its neighbours — the shelf, the bar.
    @Test fun s04_together() = shot("s04") {
        SongTheme("joni") {
            Field(MaterialTheme.colorScheme.surfaceContainerLowest) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                    Box(Modifier.size(310.dp, 390.dp).graphicsLayer { alpha = 0.55f }, contentAlignment = Alignment.Center) {
                        ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                            Box(Modifier.requiredSize(412.dp, 516.dp).graphicsLayer { scaleX = 0.75f; scaleY = 0.75f }) {
                                HomeWidgetGridSection(title = "Jump Back In", cards = jumpBackIn, extractBackdropColors = true, onCardClick = {})
                            }
                        }
                    }
                    Phone(0.53f) { NowPlaying("joni") }
                    Column(Modifier.graphicsLayer { alpha = 0.55f }, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        Box(Modifier.width(300.dp)) {
                            ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                                Box(Modifier.requiredSize(412.dp, 92.dp).graphicsLayer { scaleX = 0.72f; scaleY = 0.72f }) {
                                    Bar(YoinSection.HOME, "joni")
                                }
                            }
                        }
                        WidgetBackdropArtwork(
                            model = song("nujabes").coverUrl,
                            kind = WidgetShapeKind.Playlist,
                            contentDescription = "",
                            extractBackdropColors = true,
                            modifier = Modifier.size(200.dp).offset(x = 50.dp),
                        )
                    }
                }
            }
        }
    }

    // 05 One Now Playing per song: the colour world follows each cover.
    @Test fun s05_rooms() = shot("s05") {
        Field(Color(0xFF0A0A0E)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                for (key in listOf("cocteau", "brat", "joni", "nujabes")) {
                    SongTheme(key) { Phone(0.5f) { NowPlaying(key) } }
                }
            }
        }
    }

    @Composable
    private fun Bar(section: YoinSection, key: String) {
        val s = song(key)
        YoinChromeGroup(
            form = ShellChromeForm.PortraitBar,
            selectedSection = section,
            currentTrackId = "motion-$key",
            currentTrackTitle = s.title,
            currentTrackArtist = s.artist,
            currentTrackCoverArtUrl = s.coverUrl,
            isPlaybackReady = true,
            connectionErrorMessage = null,
            playbackProgress = 0.38f,
            isPlaying = true,
            onHomeClick = {},
            onNowPlayingClick = {},
            onLibraryClick = {},
        )
    }

    // 06 The bar, very close: Library pressed, the pill giving way.
    @Test fun s06_navBar() = shot("s06") {
        SongTheme("nujabes") {
            Field(MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(900.dp, 202.dp), contentAlignment = Alignment.Center) {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        Box(Modifier.requiredSize(412.dp, 92.dp).graphicsLayer { scaleX = 2.18f; scaleY = 2.18f }) {
                            Bar(YoinSection.LIBRARY, "nujabes")
                        }
                    }
                }
            }
        }
    }

    // 07 Lyrics with their translation (the book's own song — its lines, written for the book).
    @Test fun s07_lyrics() = shot("s07") {
        MotionSong.use(MotionSong.Book)
        val cover = MotionSong.Book.cover()
        YoinTheme(colorSchemeOverride = MotionStage.coverScheme(cover)) {
            Field(MaterialTheme.colorScheme.surfaceContainerLow) {
                Box(Modifier.size(640.dp, 540.dp).graphicsLayer { scaleX = 1.0f; scaleY = 1.0f }) {
                    ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                        LyricsFullscreenPane(
                            lyrics = MotionSong.lyrics(),
                            positionMs = { MotionSong.LineStartMs(5) + 800L },
                            loading = false,
                            showTranslation = true,
                            autoScrollEnabled = true,
                            recenterRequestKey = 0,
                            onUserScroll = {},
                            onSeekToMs = {},
                            trackKey = "book",
                            songTitle = MotionSong.Book.title,
                            artist = MotionSong.Book.artist,
                            durationMs = MotionSong.Book.durationMs,
                        )
                    }
                }
            }
        }
    }

    // 08 Focus: the cover grows, the room's dot field comes up around it.
    @Test fun s08_focus() = shot("s08", settleMs = 6_000L) {
        SongTheme("joni") {
            Field(Color(0xFF0A0A0E)) {
                Phone(0.56f) { NowPlaying("joni", NowPlayingStageMode.Immersive) }
            }
        }
    }

    // 09 The end: the Yoin mark, still, on cream.
    @Test fun s09_mark() = shot("s09") {
        Field(Color(0xFFF7F2EA)) {
            Image(painterResource(R.drawable.ic_yoin_launcher_foreground), contentDescription = null, modifier = Modifier.size(420.dp))
        }
    }

}
