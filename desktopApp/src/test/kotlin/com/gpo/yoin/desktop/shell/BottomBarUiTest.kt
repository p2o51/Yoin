package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.TrackRatingScale
import com.sun.net.httpserver.HttpServer
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The bottom bar (bar v3e, YOI-18) with a fake player and an in-memory store: the hold-to-rate gesture
 * driven by the mouse (rate, clear + Undo, cancel, unrated), the heart that never moves, the play pill's
 * morph, and PNGs of each state (light / dark, 1280 and 1000 wide) into -Dyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class BottomBarUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var server: HttpServer
    private lateinit var subsonic: FakeSubsonicServer
    private lateinit var coverUrl: String
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            val png = coverPng()
            createContext("/cover.png") { ex ->
                ex.sendResponseHeaders(200, png.size.toLong())
                ex.responseBody.use { it.write(png) }
            }
            start()
        }
        coverUrl = "http://127.0.0.1:${server.address.port}/cover.png"
        subsonic = FakeSubsonicServer()
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
        subsonic.close()
        Locale.setDefault(savedLocale)
    }

    private class Scene(val app: YoinApp, val player: FakeDesktopPlayer, val item: TrackItem)

    /**
     * The bar over a Subsonic account on [subsonic] (the fake server keeps the heart and takes the scores):
     * the song rated [rating] (already on the server) and starred there when [liked].
     */
    private fun scene(rating: Float?, liked: Boolean = true, playing: Boolean = true): Scene {
        val track = DesktopTrack("al-yehang-t1", DesktopSource.SUBSONIC, "灯塔", "林间", "夜航", coverUrl, 247_000)
        val item = TrackItem(track, albumId = "al-yehang", starred = liked)
        if (liked) subsonic.starred += track.id
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav") }
        store.settings { it.copy(volume = 0.64f, playMode = PlayMode.REPEAT_ALL.name, panelOpen = false) }
        if (rating != null) store.putRating(LocalRating("nav", "subsonic", track.id, rating, TrackRatingScale.serverStars(rating)))
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(
                queue = listOf(track), index = 0, isPlaying = playing, positionMs = 36_000,
                positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000,
            ),
        )
        val app = YoinApp(store, secrets, NoTokens, player)
        app.knowItems(listOf(item))
        return Scene(app, player, item)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    /** The bar at the bottom of a window [widthDp] wide, a page room above it (2× pixels). */
    @Composable
    private fun Harness(app: YoinApp, widthDp: Int, dark: Boolean) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                val m = ShellLayout.compute(widthDp.toFloat(), false, app.panelOpen)
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.weight(1f).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp)
                                .clip(YoinShapeTokens.ExtraLarge)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            lerpTo(MaterialTheme.colorScheme.surfaceContainerLowest, MaterialTheme.colorScheme.primaryContainer, 0.42f),
                                            MaterialTheme.colorScheme.surfaceContainerLowest,
                                        ),
                                    ),
                                ),
                        )
                        BottomBar(app, m)
                    }
                    SnackHost(app, Modifier.align(Alignment.BottomCenter).padding(bottom = (ShellLayout.BAR_BAND + 12f).dp))
                }
            }
        }
    }

    private fun run(widthDp: Int = 1280, heightDp: Int = 340, block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest((widthDp * SCALE).toInt(), (heightDp * SCALE).toInt()) {
            mainClock.autoAdvance = false
            block()
        }

    /** Frames for [ms] (the wave animates forever, so the clock is stepped by hand); real time for the cover. */
    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(8)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        val img = onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()
        ImageIO.write(img, "png", File(shots, "$name.png"))
    }

    private fun DesktopComposeUiTest.heart(): Rect = onNodeWithTag(BarTags.HEART).getBoundsInRoot().let {
        Rect(it.left.value, it.top.value, it.right.value, it.bottom.value)
    }

    /** Press the heart and hold past the long-press. */
    private fun DesktopComposeUiTest.holdHeart() {
        onNodeWithTag(BarTags.HEART).performMouseInput {
            moveTo(center)
            press()
        }
        frames(RateGeometry.HOLD_MS + 150)
    }

    /** Waits (on the clock, frames going) until [ok]: writes go to the fake server off the UI thread. */
    private fun DesktopComposeUiTest.eventually(what: String, ok: () -> Boolean) {
        repeat(100) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    /** Move the held pointer to ([x], [y]) dp from the heart's top-left corner. */
    private fun DesktopComposeUiTest.dragTo(x: Float, y: Float) {
        onNodeWithTag(BarTags.HEART).performMouseInput { moveTo(Offset(x * SCALE, y * SCALE)) }
        frames(500)
    }

    private fun DesktopComposeUiTest.releaseHeld() {
        onNodeWithTag(BarTags.HEART).performMouseInput { release() }
        frames(600)
    }

    private fun assertSameRect(a: Rect, b: Rect, what: String) {
        assertTrue(abs(a.left - b.left) < 0.5f && abs(a.top - b.top) < 0.5f && abs(a.width - b.width) < 0.5f, "$what: heart moved ($a → $b)")
    }

    // ------------------------------------------------------------------------------------- tests

    @Test
    fun idleAndPausedStatesInBothThemesAndWidths() {
        for (dark in listOf(true, false)) for (w in listOf(1280, 1000)) {
            val sc = scene(rating = 9.2f)
            run(w) {
                setContent { Harness(sc.app, w, dark) }
                frames(1500)
                shoot("bar-idle-playing-${if (dark) "dark" else "light"}-$w")
                val pill = onNodeWithTag(BarTags.PLAY).getBoundsInRoot()
                assertEquals(PlayPillWidth.value, (pill.right - pill.left).value, 1f, "a pill while playing ")
                // Pause from the key: the player hears it, the pill shortens to a circle.
                onNodeWithTag(BarTags.PLAY).performMouseInput { click(center) }
                frames(1200)
                assertTrue(sc.player.calls.contains("pause"), "play key pauses: ${sc.player.calls}")
                val circle = onNodeWithTag(BarTags.PLAY).getBoundsInRoot()
                assertEquals(PlayKeySize.value, (circle.right - circle.left).value, 1f, "short while paused")
                onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(1f, 1f)) }
                frames(400)
                shoot("bar-paused-${if (dark) "dark" else "light"}-$w")
            }
        }
    }

    @Test
    fun longPressDragIntoTheBarRatesAndTheHeartStaysPut() {
        val sc = scene(rating = 9.2f)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            val before = heart()
            holdHeart()
            assertSameRect(before, heart(), "held")
            assertNotNull(runCatching { onNodeWithTag(BarTags.RATE_BAR).getBoundsInRoot() }.getOrNull(), "the bar rose")
            // 16 dp right of the ring's centre, at 8.6 on the bar (prototype demo=rate).
            dragTo(14f + 16f, RateGeometry.BAR_BOTTOM - 0.86f * RateGeometry.BAR_HEIGHT)
            assertSameRect(before, heart(), "dragging")
            shoot("bar-long-press-rate-8.6-dark-1280")
            assertEquals(9.2f, sc.app.ratingOf(sc.item), "nothing written until release")
            releaseHeld()
            assertEquals(8.6f, sc.app.ratingOf(sc.item))
            assertTrue(sc.app.snack?.text?.contains("8.6") == true, "snack: ${sc.app.snack}")
            assertEquals(Heart.Favorite(true), sc.app.heartOf(sc.item), "a hold doesn't toggle the heart")
            eventually("the score reached the server") { subsonic.ratings[sc.item.track.id] == 4 }
            assertTrue(subsonic.writes.none { it.endpoint == "star" || it.endpoint == "unstar" }, "no heart write: ${subsonic.writes}")
            assertSameRect(before, heart(), "after")
            shoot("bar-after-rate-snack-dark-1280")
        }
    }

    @Test
    fun releaseOnTheMorphedRingClearsAndUndoRestores() {
        for (dark in listOf(true, false)) {
            val sc = scene(rating = 8.6f)
            run {
                setContent { Harness(sc.app, 1280, dark) }
                frames(1500)
                val before = heart()
                holdHeart()
                shoot("bar-long-press-held-${if (dark) "dark" else "light"}-1280")
                dragTo(14f + 3f, RateGeometry.RING_TOP + 14f + 3f)
                assertSameRect(before, heart(), "over clear")
                shoot("bar-pointer-over-clear-${if (dark) "dark" else "light"}-1280")
                releaseHeld()
                assertNull(sc.app.ratingOf(sc.item), "cleared")
                eventually("the server's rating removed") { subsonic.writes.lastOrNull() == FakeSubsonicServer.Write("setRating", sc.item.track.id, 0) }
                val snack = assertNotNull(sc.app.snack)
                assertNotNull(snack.action, "Undo offered")
                shoot("bar-cleared-undo-snack-${if (dark) "dark" else "light"}-1280")
                onNodeWithTag("snack.action").performMouseInput { click(center) }
                frames(400)
                assertEquals(8.6f, sc.app.ratingOf(sc.item), "Undo restores")
                assertSameRect(before, heart(), "after undo")
            }
        }
    }

    @Test
    fun releasingElsewhereCancels() {
        val sc = scene(rating = 9.2f)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            holdHeart()
            dragTo(14f + 16f, RateGeometry.BAR_BOTTOM - 0.3f * RateGeometry.BAR_HEIGHT)
            dragTo(-220f, -60f)
            releaseHeld()
            assertEquals(9.2f, sc.app.ratingOf(sc.item), "unchanged")
            assertEquals(Heart.Favorite(true), sc.app.heartOf(sc.item), "still liked")
            assertTrue(subsonic.writes.isEmpty(), "nothing sent: ${subsonic.writes}")
            assertNull(sc.app.snack)
            assertTrue(runCatching { onNodeWithTag(BarTags.RATE_BAR).getBoundsInRoot() }.isFailure, "the bar went away")
        }
    }

    @Test
    fun unratedSongHasNothingToClear() {
        val sc = scene(rating = null, liked = false)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            shoot("bar-idle-unrated-dark-1280")
            holdHeart()
            // Over the ring: it stays a ring (no clear button), so releasing there cancels.
            dragTo(14f + 3f, RateGeometry.RING_TOP + 14f + 3f)
            shoot("bar-unrated-pointer-on-ring-dark-1280")
            releaseHeld()
            assertNull(sc.app.ratingOf(sc.item))
            assertNull(sc.app.snack)
            // And rating it from scratch works.
            holdHeart()
            dragTo(14f + 16f, RateGeometry.BAR_BOTTOM - 0.86f * RateGeometry.BAR_HEIGHT)
            shoot("bar-unrated-long-press-rate-dark-1280")
            releaseHeld()
            assertEquals(8.6f, sc.app.ratingOf(sc.item))
        }
    }

    @Test
    fun aClickLikesWithoutRating() {
        val sc = scene(rating = 9.2f, liked = false)
        run {
            setContent { Harness(sc.app, 1280, dark = false) }
            frames(1500)
            onNodeWithTag(BarTags.HEART).performMouseInput { click(center) }
            eventually("starred on the server") { sc.item.track.id in subsonic.starred }
            eventually("the heart follows the server") { sc.app.heartOf(sc.item) == Heart.Favorite(true) }
            frames(600)
            shoot("bar-liked-from-click-light-1280")
            assertEquals(9.2f, sc.app.ratingOf(sc.item))
            assertTrue(subsonic.writes.none { it.endpoint == "setRating" }, "a click doesn't rate")
            assertTrue(runCatching { onNodeWithTag(BarTags.RATE_BAR).getBoundsInRoot() }.isFailure, "no bar on a click")
        }
    }

    @Test
    fun theCoverOpensAndClosesThePanel() {
        val sc = scene(rating = 9.2f)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(800)
            assertTrue(!sc.app.panelOpen)
            onNodeWithTag(BarTags.COVER).performMouseInput { click(center) }
            frames(800)
            assertTrue(sc.app.panelOpen)
            shoot("bar-panel-open-arrow-dark-1280")
            onNodeWithTag(BarTags.COVER).performMouseInput { click(center) }
            frames(400)
            assertTrue(!sc.app.panelOpen)
        }
    }

    private companion object {
        const val SCALE = 2f
        /** 夜航's green (the prototype's cover seed). */
        const val SEED = 0xFF2F5D50.toInt()

        /** A stand-in for 夜航's cover: a teal dusk with a lamp. */
        fun coverPng(): ByteArray {
            val n = 224
            val img = BufferedImage(n, n, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.paint = GradientPaint(0f, 0f, Color(0x2F, 0x5D, 0x50), 0f, n.toFloat(), Color(0x9C, 0xC9, 0xB0))
            g.fillRect(0, 0, n, n)
            g.color = Color(0xF6, 0xEB, 0xC8)
            g.fillRect(n / 2 - 3, n / 3, 6, n / 2)
            g.fillOval(n / 2 - 10, n / 3 - 18, 20, 20)
            g.dispose()
            return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        }
    }
}
