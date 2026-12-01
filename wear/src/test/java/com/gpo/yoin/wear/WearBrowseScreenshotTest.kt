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
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeText
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearTrackList
import com.gpo.yoin.shared.wear.WearTrackRow
import com.gpo.yoin.wear.data.BrowseProblem
import com.gpo.yoin.wear.data.BrowseState
import com.gpo.yoin.wear.ui.library.TrackListScreen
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
 * The track list (docs/wear.md, "Album and playlist songs") in its states — an album and a playlist, scrolled
 * into the songs, loading, empty, the phone away, a failure, playing on the watch with a start under way — in
 * Chinese and English on the large round watch (227 dp at 2× = 454 px) and the 41 mm one (192 dp). PNGs go to
 * -PyoinWearShotsDir/browse when given; without it each screen still has to compose and draw.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class WearBrowseScreenshotTest(private val scene: String, private val zh: Boolean, private val small: Boolean) {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun render() {
        val qualifiers = (if (zh) "+zh-rCN" else "+en-rUS") + if (small) "-w192dp-h192dp" else ""
        RuntimeEnvironment.setQualifiers(qualifiers)
        compose.setContent { ScaledToLargeRound { Scene() } }
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = System.getProperty("yoin.wear.shotsDir") ?: return
        val name = "$scene-${if (small) "192dp" else "454px"}-${if (zh) "zh" else "en"}.png"
        val out = File(dir, "browse").apply { mkdirs() }.resolve(name)
        FileOutputStream(out).use { round(bitmap).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Scene() {
        when (scene) {
            "b1-album" -> Tracks(BrowseState(album, covers.glass, albumList), current = "subsonic:tr-2")
            "b2-album-songs" -> Tracks(BrowseState(album, covers.glass, albumList), current = "subsonic:tr-2", anchor = 4)
            "b3-playlist-songs" -> Tracks(BrowseState(playlist, covers.yehang, playlistList), anchor = 3, seed = SEED_RAIN)
            "b4-playlist-more" -> Tracks(BrowseState(playlist, covers.yehang, playlistList), anchor = 15, seed = SEED_RAIN)
            "b5-loading" -> Tracks(BrowseState(album, covers.glass, loading = true))
            "b6-empty" -> Tracks(BrowseState(playlist, covers.yehang, problem = BrowseProblem.EMPTY), seed = SEED_RAIN)
            "b7-phone-away" -> Tracks(BrowseState(album, covers.glass, problem = BrowseProblem.PHONE_UNREACHABLE))
            "b8-failed" -> Tracks(BrowseState(album, covers.glass, problem = BrowseProblem.FAILED))
            "b9-on-watch-starting" -> Tracks(
                BrowseState(paperAlbum, covers.paper, paperList),
                place = WearPlace.WATCH,
                starting = true,
                seed = SEED_PAPER,
                anchor = 3,
            )
            "b10-phone-place" -> Tracks(BrowseState(album, covers.glass, albumList), place = WearPlace.PHONE)
            else -> error("unknown scene $scene")
        }
    }

    @Composable
    private fun Tracks(
        browse: BrowseState,
        current: String? = null,
        anchor: Int = 0,
        place: WearPlace? = null,
        starting: Boolean = false,
        seed: Int = SEED_GLASS,
    ) {
        AppScaffold(timeText = { TimeText(timeSource = FixedTime) }) {
            YoinWearTheme(seed) {
                TrackListScreen(
                    browse = browse,
                    starting = starting,
                    onPlay = { _, _ -> },
                    onRetry = {},
                    place = place,
                    currentTrackId = current,
                    listState = rememberTransformingLazyColumnState(initialAnchorItemIndex = anchor),
                )
            }
        }
    }

    private val covers by lazy { DemoCovers() }

    private val album = WearContinue(WearEntity.ALBUM, "subsonic:al-1", "Glass Orchard", "The Meridians", SEED_GLASS)
    private val albumList = WearTrackList(
        entity = WearEntity.ALBUM,
        id = album.id,
        title = album.title,
        subtitle = album.subtitle,
        tracks = listOf(
            WearTrackRow("subsonic:tr-1", "Orchard Lights", durationMs = 201_000, number = 1, rating = 7.4f),
            WearTrackRow("subsonic:tr-2", "Satellites", durationMs = 214_000, number = 2, rating = 8.6f),
            WearTrackRow("subsonic:tr-3", "Paper Moon (Extended Night Version)", durationMs = 412_000, number = 3, explicit = true),
            WearTrackRow("subsonic:tr-4", "Glass", durationMs = 187_000, number = 4, rating = 10f),
            WearTrackRow("subsonic:tr-5", "Low Tide", durationMs = 245_000, number = 5),
            WearTrackRow("subsonic:tr-6", "Bloom", durationMs = 1_000, number = 6, rating = 0f),
            WearTrackRow("subsonic:tr-7", "Northern Field", durationMs = 3_723_000, number = 7),
        ),
        total = 7,
    )

    private val playlist = WearContinue(WearEntity.PLAYLIST, "spotify:pl-rain", "雨天通勤", "gpo", SEED_RAIN)
    private val playlistList = WearTrackList(
        entity = WearEntity.PLAYLIST,
        id = playlist.id,
        title = playlist.title,
        subtitle = "gpo",
        tracks = List(14) { i ->
            val (title, artist) = PLAYLIST_SONGS[i % PLAYLIST_SONGS.size]
            WearTrackRow(
                id = "spotify:t$i",
                title = title,
                artist = artist,
                durationMs = 180_000L + i * 7_000L,
                explicit = i == 2,
                rating = if (i % 3 == 0) 6f + i * 0.3f else null,
            )
        },
        total = 342,
    )

    private val paperAlbum = WearContinue(WearEntity.ALBUM, "subsonic:al-plane", "纸飞机", "林间", SEED_PAPER)
    private val paperList = WearTrackList(
        entity = WearEntity.ALBUM,
        id = paperAlbum.id,
        title = "纸飞机",
        subtitle = "林间",
        tracks = listOf(
            WearTrackRow("subsonic:p1", "纸飞机", durationMs = 236_000, number = 1, rating = 9.2f),
            WearTrackRow("subsonic:p2", "雾里说话的人", durationMs = 251_000, number = 2),
            WearTrackRow("subsonic:p3", "夜航", durationMs = 199_000, number = 3, rating = 8f),
        ),
        total = 3,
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
        private const val SEED_GLASS = 0xFFC8423F.toInt()
        private const val SEED_PAPER = 0xFFD6A63C.toInt()
        private const val SEED_RAIN = 0xFF2F6F68.toInt()

        private val PLAYLIST_SONGS = listOf(
            "Andromeda" to "Weyes Blood",
            "晴天" to "周杰伦",
            "Motion Sickness" to "Phoebe Bridgers",
            "夜航" to "林间",
            "Cellophane" to "FKA twigs",
            "Pink + White" to "Frank Ocean",
            "雨天通勤" to "gpo",
        )

        private val SCENES = listOf(
            "b1-album",
            "b2-album-songs",
            "b3-playlist-songs",
            "b4-playlist-more",
            "b5-loading",
            "b6-empty",
            "b7-phone-away",
            "b8-failed",
            "b9-on-watch-starting",
            "b10-phone-place",
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} zh={1} small={2}")
        fun scenes(): List<Array<Any>> = SCENES.flatMap { scene ->
            listOf(true, false).flatMap { zh -> listOf(false, true).map { small -> arrayOf<Any>(scene, zh, small) } }
        }
    }
}
