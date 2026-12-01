package com.gpo.yoin.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeText
import com.gpo.yoin.shared.wear.WatchReadiness
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearNote
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearOutputKind
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.wear.data.ContinueCard
import com.gpo.yoin.wear.data.MemoryCard
import com.gpo.yoin.wear.data.NowPlayingCard
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WatchProblem
import com.gpo.yoin.wear.data.WatchUi
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.ui.VolumeLevel
import com.gpo.yoin.wear.ui.home.HomeActions
import com.gpo.yoin.wear.ui.home.HomePages
import com.gpo.yoin.wear.ui.home.HomeScreen
import com.gpo.yoin.wear.ui.place.HeadsetScreen
import com.gpo.yoin.wear.ui.place.PlaceScreen
import com.gpo.yoin.wear.ui.theme.ScaledToLargeRound
import com.gpo.yoin.wear.ui.theme.YoinWearTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * P2's new watch states (docs/wear.md) — the play-location choice, playing on the watch, the connect-headphones
 * prompt, offline — in Chinese and English, on a dark and a light cover (Wear OS has no light theme: the cover
 * sets the colours, so "light" is a bright cover and its seed), on the large round watch (227 dp at 2× = 454 px)
 * and the 41 mm one (192 dp). PNGs go to -PyoinWearShotsDir/p2 when given; without it each screen still has to
 * compose and draw.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class WearP2ScreenshotTest(
    private val scene: String,
    private val zh: Boolean,
    private val light: Boolean,
    private val small: Boolean,
) {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun render() {
        // Language first, then the size (Android's qualifier order).
        val qualifiers = (if (zh) "+zh-rCN" else "+en-rUS") + if (small) "-w192dp-h192dp" else ""
        RuntimeEnvironment.setQualifiers(qualifiers)
        compose.setContent { ScaledToLargeRound { Scene() } }
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = System.getProperty("yoin.wear.shotsDir") ?: return
        val name = "$scene-${if (light) "lightcover" else "darkcover"}-${if (small) "192dp" else "454px"}-" +
            (if (zh) "zh" else "en") + ".png"
        val out = File(dir, "p2").apply { mkdirs() }.resolve(name)
        FileOutputStream(out).use { round(bitmap).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Scene() {
        when (scene) {
            "p2-1-player-on-watch" -> Home(watchState(), HomePages.PLAYER)
            "p2-2-place-choice" -> Place(phoneState())
            "p2-2b-place-choice-on-watch" -> Place(watchState())
            "p2-3-no-headphones" -> Headset()
            "p2-4-offline-on-watch" -> Home(watchState(problem = WatchProblem.OFFLINE, headset = false), HomePages.PLAYER)
            "p2-5-continue-play-location" -> Home(idleState(), HomePages.PLAYER)
            "p2-6-library-play-location" -> Home(idleState(next = WearPlace.WATCH), HomePages.LIBRARY)
            "p2-7-song-on-watch" -> Home(watchState(), HomePages.SONG)
            else -> error("unknown scene $scene")
        }
    }

    // ── Scenes ────────────────────────────────────────────────────────

    @Composable
    private fun Home(state: WearUiState, page: Int) {
        AppScaffold(timeText = { TimeText(timeSource = FixedTime) }) {
            HomeScreen(
                state = state,
                volume = VolumeLevel(9, 15),
                actions = HomeActions(),
                pagerState = rememberPagerState(initialPage = page) { HomePages.COUNT },
                libraryState = rememberTransformingLazyColumnState(),
                crownEnabled = false,
                nowMs = { NOW },
            )
        }
    }

    @Composable
    private fun Place(state: WearUiState) {
        AppScaffold(timeText = { TimeText(timeSource = FixedTime) }) {
            YoinWearTheme(seed) { PlaceScreen(state = state, onChoose = {}, onChooseOutput = {}) }
        }
    }

    @Composable
    private fun Headset() {
        AppScaffold(timeText = { TimeText(timeSource = FixedTime) }) {
            YoinWearTheme(seed) {
                HeadsetScreen(phoneReachable = true, onConnect = {}, onPlayOnPhone = {}, onUseSpeaker = {})
            }
        }
    }

    private val covers by lazy { DemoCovers() }
    private val cover: ImageBitmap get() = if (light) covers.paper else covers.glass
    private val seed: Int get() = if (light) SEED_PAPER else SEED_GLASS

    private val song: WearNowPlaying
        get() = WearNowPlaying(
            trackId = if (light) "subsonic:tr-plane" else "subsonic:tr-satellites",
            profileId = "p1",
            title = if (light) "纸飞机" else "Satellites",
            artist = if (light) "林间" else "The Meridians",
            album = if (light) "纸飞机" else "Glass Orchard",
            playing = true,
            positionMs = 92_000,
            durationMs = 214_000,
            snapshotAtMs = NOW,
            rating = 8.6f,
            canRate = true,
            favorite = true,
            canFavorite = true,
            seedArgb = seed,
            outputKind = WearOutputKind.HEADPHONES,
            outputName = "Pixel Buds Pro",
            notes = listOf(WearNote("副歌进来那一下，像夜里突然看见卫星划过。", positionMs = 61_000, createdAtMs = NOW - DAY)),
            noteCount = 2,
            albumId = "subsonic:al-1",
        )

    private fun watchState(problem: WatchProblem? = null, headset: Boolean = true) = WearUiState(
        status = PhoneStatus.CONNECTED,
        nowPlaying = NowPlayingCard(
            if (headset) {
                song
            } else {
                song.copy(outputKind = WearOutputKind.SPEAKER, outputName = null, playing = false)
            },
            cover,
        ),
        library = library,
        memories = memories,
        profiles = profiles,
        readiness = if (problem == WatchProblem.OFFLINE) WatchReadiness.OFFLINE else WatchReadiness.READY,
        playingOn = WearPlace.WATCH,
        nextPlace = WearPlace.WATCH,
        watch = WatchUi(
            headsetName = "Pixel Buds Pro".takeIf { headset },
            headsetConnected = headset,
            problem = problem,
        ),
        headsetName = "Pixel Buds Pro".takeIf { headset },
        headsetConnected = headset,
    )

    private fun phoneState() = WearUiState(
        status = PhoneStatus.CONNECTED,
        nowPlaying = NowPlayingCard(song.copy(outputKind = WearOutputKind.PHONE, outputName = null), cover),
        library = library,
        memories = memories,
        profiles = profiles,
        readiness = WatchReadiness.READY,
        headsetName = "Pixel Buds Pro",
        headsetConnected = true,
    )

    private fun idleState(next: WearPlace = WearPlace.PHONE) = WearUiState(
        status = PhoneStatus.CONNECTED,
        library = library,
        memories = memories,
        profiles = profiles,
        readiness = WatchReadiness.NEEDS_GRANT,
        nextPlace = next,
    )

    private val library: List<ContinueCard>
        get() = listOf(
            ContinueCard(
                WearContinue(WearEntity.ALBUM, "subsonic:al-1", if (light) "纸飞机" else "Glass Orchard", if (light) "林间" else "The Meridians", seed),
                cover,
            ),
            ContinueCard(WearContinue(WearEntity.ALBUM, "subsonic:al-north", "Northern Field Recordings", "Ada Vale"), covers.north),
            ContinueCard(WearContinue(WearEntity.PLAYLIST, "subsonic:pl-rain", "雨天通勤", "gpo"), covers.yehang),
        )

    private val memories: List<MemoryCard>
        get() = listOf(
            MemoryCard(WearMemory(1, "subsonic:al-yehang", "夜航", "林间", "雾里说话的人", 9.2f, NOW - 5 * DAY), covers.yehang),
        )

    private val profiles = listOf(
        WearProfile("p1", "gpo", "music.example.net", "subsonic", active = true, watchPlayable = true, loginStamp = "s"),
        WearProfile("p2", "Chen", null, "spotify"),
    )

    /** The watch's round glass: black outside the circle. */
    private fun round(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(src.width / 2f, src.height / 2f, src.width / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private object FixedTime : TimeSource {
        @Composable
        override fun currentTime(): String = "10:09"
    }

    companion object {
        private const val NOW = 1_764_500_000_000L
        private const val DAY = 86_400_000L
        private const val SEED_GLASS = 0xFFC8423F.toInt()
        private const val SEED_PAPER = 0xFFD6A63C.toInt()

        private val SCENES = listOf(
            "p2-1-player-on-watch",
            "p2-2-place-choice",
            "p2-2b-place-choice-on-watch",
            "p2-3-no-headphones",
            "p2-4-offline-on-watch",
            "p2-5-continue-play-location",
            "p2-6-library-play-location",
            "p2-7-song-on-watch",
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} zh={1} light={2} small={3}")
        fun scenes(): List<Array<Any>> = SCENES.flatMap { scene ->
            listOf(true, false).flatMap { zh ->
                listOf(false, true).flatMap { light ->
                    listOf(false, true).map { small -> arrayOf<Any>(scene, zh, light, small) }
                }
            }
        }
    }
}
