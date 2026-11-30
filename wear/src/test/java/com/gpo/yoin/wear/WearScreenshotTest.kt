package com.gpo.yoin.wear

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.TimeSource
import androidx.wear.compose.material3.TimeText
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearNote
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearOutputKind
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.wear.data.ContinueCard
import com.gpo.yoin.wear.data.MemoryCard
import com.gpo.yoin.wear.data.NowPlayingCard
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.ui.VolumeLevel
import com.gpo.yoin.wear.ui.home.HomeActions
import com.gpo.yoin.wear.ui.home.HomePages
import com.gpo.yoin.wear.ui.home.HomeScreen
import com.gpo.yoin.wear.ui.library.ProfilesScreen
import com.gpo.yoin.wear.ui.rating.RatingScreen
import com.gpo.yoin.wear.ui.theme.ScaledToLargeRound
import com.gpo.yoin.wear.ui.theme.YoinWearTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every watch screen on a large round watch (227 dp at 2× = 454 px, the A′ mocks' size), in Chinese
 * and English, and writes the PNGs (masked round) to -PyoinWearShotsDir when given. Without it the screens
 * still have to compose and draw: a render that throws fails the test.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class WearScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test fun song_zh() = shot("0-song-note-rating", zh = true) { Home(playingState(), HomePages.SONG) }

    @Test fun song_en() = shot("0-song-note-rating", zh = false) { Home(playingState(), HomePages.SONG) }

    @Test fun song_no_notes_zh() = shot("0b-song-no-notes-unrated", zh = true) {
        Home(playingState(np = playing.copy(notes = emptyList(), noteCount = 0, rating = null)), HomePages.SONG)
    }

    @Test fun player_zh() = shot("1-player", zh = true) { Home(playingState(), HomePages.PLAYER) }

    @Test fun player_en() = shot("1-player", zh = false) { Home(playingState(), HomePages.PLAYER) }

    @Test fun player_volume_zh() = shot("1b-player-volume", zh = true) {
        Home(playingState(), HomePages.PLAYER, volumeShown = true)
    }

    @Test fun player_disconnected_zh() = shot("1c-player-disconnected", zh = true) {
        Home(playingState(status = PhoneStatus.DISCONNECTED), HomePages.PLAYER)
    }

    @Test fun player_apple_music_zh() = shot("1d-player-paused-no-heart", zh = true) {
        Home(playingState(np = applePlaying, cover = covers.north), HomePages.PLAYER)
    }

    @Test fun continue_zh() = shot("1e-continue-playing", zh = true) { Home(idleState(), HomePages.PLAYER) }

    @Test fun continue_en() = shot("1e-continue-playing", zh = false) { Home(idleState(), HomePages.PLAYER) }

    @Test fun continue_open_phone_zh() = shot("1f-continue-open-phone", zh = true) {
        Home(idleState(notice = WearNotice.OPEN_PHONE), HomePages.PLAYER)
    }

    @Test fun library_zh() = shot("2-library", zh = true) { Home(playingState(), HomePages.LIBRARY) }

    @Test fun library_en() = shot("2-library", zh = false) { Home(playingState(), HomePages.LIBRARY) }

    @Test fun library_memories_zh() = shot("2b-library-memories", zh = true) {
        Home(playingState(), HomePages.LIBRARY, libraryAnchor = 7)
    }

    @Test fun profiles_zh() = shot("3-accounts", zh = true) { Profiles() }

    @Test fun profiles_en() = shot("3-accounts", zh = false) { Profiles() }

    @Test fun profiles_confirm_zh() = shot("3b-accounts-confirm-switch", zh = true) { Profiles(confirm = profiles[1]) }

    @Test fun rating_zh() = shot("4-rating", zh = true) { Rating(86) }

    @Test fun rating_en() = shot("4-rating", zh = false) { Rating(86) }

    @Test fun rating_unrated_zh() = shot("4b-rating-unrated", zh = true) { Rating(WearRatingSteps.UNRATED) }

    @Test fun home_empty_zh() = shot("5-empty-no-phone-app", zh = true) {
        Home(WearUiState(status = PhoneStatus.NO_PHONE_APP), HomePages.PLAYER)
    }

    @Test
    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    fun player_small_zh() = shot("1s-player-small-192dp", zh = true) { Home(playingState(), HomePages.PLAYER) }

    @Test
    @Config(qualifiers = "w192dp-h192dp-round-watch-xhdpi")
    fun library_small_zh() = shot("2s-library-small-192dp", zh = true) { Home(playingState(), HomePages.LIBRARY) }

    // ── Scenes ────────────────────────────────────────────────────────

    @Composable
    private fun Home(state: WearUiState, page: Int, volumeShown: Boolean = false, libraryAnchor: Int = 0) {
        AppScaffold(timeText = { TimeText(timeSource = FixedTime) }) {
            HomeScreen(
                state = state,
                volume = VolumeLevel(9, 15),
                actions = HomeActions(),
                pagerState = rememberPagerState(initialPage = page) { HomePages.COUNT },
                libraryState = rememberTransformingLazyColumnState(initialAnchorItemIndex = libraryAnchor),
                crownEnabled = false,
                volumeShownInitially = volumeShown,
                nowMs = { NOW },
            )
        }
    }

    private fun playingState(
        np: WearNowPlaying = playing,
        cover: ImageBitmap? = covers.glass,
        status: PhoneStatus = PhoneStatus.CONNECTED,
    ) = WearUiState(
        status = status,
        nowPlaying = NowPlayingCard(np, cover),
        library = library,
        memories = memories,
        profiles = profiles,
    )

    private fun idleState(notice: WearNotice? = null) = WearUiState(
        status = PhoneStatus.CONNECTED,
        library = library,
        memories = memories,
        profiles = profiles,
        notice = notice,
    )

    @Composable
    private fun Profiles(confirm: WearProfile? = null) {
        AppScaffold(timeText = { TimeText(timeSource = FixedTime) }) {
            YoinWearTheme(SEED_GLASS) {
                ProfilesScreen(
                    profiles = profiles,
                    switchingTo = null,
                    connected = true,
                    onSwitch = {},
                    confirmInitially = confirm,
                )
            }
        }
    }

    @Composable
    private fun Rating(tenths: Int) {
        AppScaffold(timeText = { TimeText(timeSource = FixedTime) }) {
            ScreenScaffold {
                YoinWearTheme(playing.seedArgb) {
                    RatingScreen(
                        title = playing.title,
                        initialTenths = tenths,
                        onDone = {},
                        crownEnabled = false,
                    )
                }
            }
        }
    }

    // ── Rendering ─────────────────────────────────────────────────────

    private fun shot(name: String, zh: Boolean, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(if (zh) "+zh-rCN" else "+en-rUS")
        compose.setContent { ScaledToLargeRound(content) }
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = System.getProperty("yoin.wear.shotsDir") ?: return
        val out = File(dir).apply { mkdirs() }.resolve("$name-${if (zh) "zh" else "en"}.png")
        FileOutputStream(out).use { round(bitmap).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The watch's round glass: black outside the circle, as the mocks show it. */
    private fun round(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(src.width / 2f, src.height / 2f, src.width / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(src, 0f, 0f, paint)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = 0xFF2A2A2A.toInt()
        }
        canvas.drawCircle(src.width / 2f, src.height / 2f, src.width / 2f - 1f, ring)
        return out
    }

    // ── Demo catalogue (the app's demo account, design/hifi/src/base/covers.js) ──

    private val playing = WearNowPlaying(
        trackId = "subsonic:tr-satellites",
        profileId = "demo",
        title = "Satellites",
        artist = "The Meridians",
        album = "Glass Orchard",
        playing = true,
        positionMs = 132_000,
        durationMs = 214_000,
        snapshotAtMs = NOW,
        rating = 8.6f,
        canRate = true,
        favorite = true,
        canFavorite = true,
        seedArgb = SEED_GLASS,
        outputKind = WearOutputKind.HEADPHONES,
        outputName = "Pixel Buds Pro",
        volume = 9,
        maxVolume = 15,
        notes = listOf(
            WearNote("副歌进来那一下，像夜里突然看见卫星划过。", positionMs = 61_000, createdAtMs = NOW - DAY),
            WearNote("bass line", positionMs = 12_000, createdAtMs = NOW - 3 * DAY),
        ),
        noteCount = 3,
    )

    /** Apple Music: the heart isn't Yoin's to set there; the song isn't rated yet. */
    private val applePlaying = playing.copy(
        trackId = "applemusic:1",
        title = "IV. Snowfield",
        artist = "Ada Vale",
        rating = null,
        favorite = false,
        canFavorite = false,
        playing = false,
        seedArgb = SEED_NORTH,
        outputKind = WearOutputKind.PHONE,
        outputName = null,
    )

    private val memories by lazy {
        listOf(
            MemoryCard(
                WearMemory(1, "subsonic:al-yehang", "夜航", "林间", "雾里说话的人", 9.2f, NOW - 5 * DAY, SEED_YEHANG),
                covers.yehang,
            ),
            MemoryCard(
                WearMemory(2, "subsonic:al-paper", "纸飞机", "林间", null, 7.4f, NOW - 95 * DAY, SEED_PAPER),
                covers.paper,
            ),
        )
    }

    private val covers by lazy { DemoCovers() }

    private val library by lazy {
        listOf(
            ContinueCard(
                WearContinue(
                    WearEntity.ALBUM,
                    "subsonic:al-north",
                    "Northern Field Recordings",
                    "Ada Vale",
                    SEED_NORTH
                ),
                covers.north,
            ),
            ContinueCard(
                WearContinue(WearEntity.ALBUM, "subsonic:al-glass", "Glass Orchard", "The Meridians", SEED_GLASS),
                covers.glass
            ),
            ContinueCard(
                WearContinue(WearEntity.PLAYLIST, "subsonic:pl-rain", "雨天通勤", "demo", SEED_NORTH),
                covers.yehang
            ),
            ContinueCard(WearContinue(WearEntity.ALBUM, "subsonic:al-paper", "纸飞机", "林间", SEED_PAPER), covers.paper),
        )
    }

    private val profiles = listOf(
        WearProfile("p1", "gpo", "music.example.net", "subsonic", active = true),
        WearProfile("p2", "Chen", null, "spotify"),
        WearProfile("p3", "Apple Music", null, "applemusic"),
    )

    private class DemoCovers {
        /** Glass Orchard: the 6×6 dots and tiles. */
        val glass: ImageBitmap = draw(0xFF2A0E1D.toInt()) { canvas, size, paint ->
            val rows =
                listOf(
                    "rc dc ds Cs dc Os",
                    "rc rc rc Cc Oc rc",
                    "dc rc ds rs rs ds",
                    "dc ds ds ds dc ds",
                    "Os ds rc ds ds Os",
                    "ds dc Cc ds ds rc"
                )
            val fill =
                mapOf(
                    'r' to 0xFFD8404A.toInt(),
                    'd' to 0xFF5B1A2D.toInt(),
                    'C' to 0xFFF6DCC8.toInt(),
                    'O' to 0xFFF0923A.toInt()
                )
            val cell = size / 6.17f
            rows.forEachIndexed { y, row ->
                row.split(' ').forEachIndexed { x, c ->
                    paint.color = fill.getValue(c[0])
                    val left = size * 0.02f + x * cell
                    val top = size * 0.02f + y * cell
                    if (c[1] == 'c') {
                        canvas.drawCircle(left + cell * 0.47f, top + cell * 0.47f, cell * 0.46f, paint)
                    } else {
                        canvas.drawRect(left, top, left + cell * 0.94f, top + cell * 0.94f, paint)
                    }
                }
            }
        }

        /** Northern Field Recordings: a night sky over snow. */
        val north: ImageBitmap = draw(0xFF1B2440.toInt()) { canvas, size, paint ->
            paint.shader = verticalGradient(size, 0xFF1B2440.toInt(), 0xFF3F5079.toInt())
            canvas.drawRect(0f, 0f, size, size, paint)
            paint.shader = null
            paint.color = 0xFFAEBBE0.toInt()
            canvas.drawCircle(size * 0.72f, size * 0.28f, size * 0.09f, paint)
            paint.color = 0xFFE8EDF8.toInt()
            canvas.drawPath(
                Path().apply {
                    moveTo(0f, size * 0.78f)
                    lineTo(size * 0.35f, size * 0.55f)
                    lineTo(size * 0.6f, size * 0.7f)
                    lineTo(size, size * 0.5f)
                    lineTo(size, size)
                    lineTo(0f, size)
                    close()
                },
                paint,
            )
        }

        /** 夜航: a boat light on dark green water. */
        val yehang: ImageBitmap = draw(0xFF12302C.toInt()) { canvas, size, paint ->
            paint.shader = verticalGradient(size, 0xFF0E2421.toInt(), 0xFF3F7D74.toInt())
            canvas.drawRect(0f, 0f, size, size, paint)
            paint.shader = null
            paint.color = 0xFF93D3C4.toInt()
            for (i in 0 until 7) {
                val y = size * (0.62f + i * 0.055f)
                canvas.drawRect(size * (0.1f + i * 0.03f), y, size * (0.9f - i * 0.04f), y + size * 0.012f, paint)
            }
            paint.color = 0xFFF3D07C.toInt()
            canvas.drawCircle(size * 0.5f, size * 0.42f, size * 0.05f, paint)
        }

        /** 纸飞机: a paper plane on yellow. */
        val paper: ImageBitmap = draw(0xFFD6A63C.toInt()) { canvas, size, paint ->
            paint.color = 0xFFF8F1DE.toInt()
            canvas.drawPath(
                Path().apply {
                    moveTo(size * 0.15f, size * 0.55f)
                    lineTo(size * 0.85f, size * 0.25f)
                    lineTo(size * 0.55f, size * 0.8f)
                    lineTo(size * 0.45f, size * 0.6f)
                    close()
                },
                paint,
            )
        }

        private fun verticalGradient(size: Float, top: Int, bottom: Int) =
            LinearGradient(0f, 0f, 0f, size, top, bottom, Shader.TileMode.CLAMP)

        private fun draw(background: Int, art: (Canvas, Float, Paint) -> Unit): ImageBitmap {
            val px = 256
            val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(background)
            art(canvas, px.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG))
            return bitmap.asImageBitmap()
        }
    }

    /** The mocks' 10:09, so renders don't change with the clock. */
    private object FixedTime : TimeSource {
        @Composable
        override fun currentTime(): String = "10:09"
    }

    private companion object {
        const val NOW = 1_764_500_000_000L
        const val DAY = 86_400_000L
        const val SEED_GLASS = 0xFFC8423F.toInt()
        const val SEED_NORTH = 0xFF3F5079.toInt()
        const val SEED_YEHANG = 0xFF3F7D74.toInt()
        const val SEED_PAPER = 0xFFD6A63C.toInt()
    }
}
