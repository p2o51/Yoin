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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The bottom bar (bar v3e, YOI-18; gestures after YOI-43) with a fake player and an in-memory store: the score
 * ring's hold-to-rate driven by the mouse (rate, clear + Undo once the pointer left the ring and came back, a hold released in place cancels, cancel, unrated, a click
 * only hints), the heart's click (like) and long press (the playlist picker: add, create; someone else's
 * playlist left out; Apple Music's library key has none), the ring and heart that never move, the play pill's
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
                    PopupLayer(app)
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

    private fun DesktopComposeUiTest.boundsOf(tag: String): Rect = onNodeWithTag(tag).getBoundsInRoot().let {
        Rect(it.left.value, it.top.value, it.right.value, it.bottom.value)
    }

    private fun DesktopComposeUiTest.ring(): Rect = boundsOf(BarTags.RING)

    private fun DesktopComposeUiTest.heart(): Rect = boundsOf(BarTags.HEART)

    /** Press the score ring and hold past the long-press. */
    private fun DesktopComposeUiTest.holdRing() {
        onNodeWithTag(BarTags.RING).performMouseInput {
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

    /** Move the held pointer to ([x], [y]) dp from the ring's top-left corner. */
    private fun DesktopComposeUiTest.dragTo(x: Float, y: Float) {
        onNodeWithTag(BarTags.RING).performMouseInput { moveTo(Offset(x * SCALE, y * SCALE)) }
        frames(500)
    }

    private fun DesktopComposeUiTest.releaseHeld() {
        onNodeWithTag(BarTags.RING).performMouseInput { release() }
        frames(600)
    }

    private fun assertSameRect(a: Rect, b: Rect, what: String) {
        assertTrue(abs(a.left - b.left) < 0.5f && abs(a.top - b.top) < 0.5f && abs(a.width - b.width) < 0.5f, "$what: moved ($a → $b)")
    }

    private fun DesktopComposeUiTest.barShown(): Boolean = runCatching { onNodeWithTag(BarTags.RATE_BAR).getBoundsInRoot() }.isSuccess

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
    fun holdingTheRingRaisesTheBarAndDraggingUpRates() {
        val sc = scene(rating = 9.2f)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            val ringBefore = ring()
            val heartBefore = heart()
            holdRing()
            assertSameRect(ringBefore, ring(), "the ring, held")
            assertTrue(barShown(), "the bar rose")
            // 16 dp right of the ring's centre, at 8.6 on the bar (prototype demo=rate).
            dragTo(14f + 16f, RateGeometry.BAR_BOTTOM - 0.86f * RateGeometry.BAR_HEIGHT)
            assertSameRect(ringBefore, ring(), "the ring, dragging")
            assertSameRect(heartBefore, heart(), "the heart, dragging")
            shoot("bar-ring-hold-rate-8.6-dark-1280")
            assertEquals(9.2f, sc.app.ratingOf(sc.item), "nothing written until release")
            releaseHeld()
            assertEquals(8.6f, sc.app.ratingOf(sc.item))
            // D8: the toast is the score badge and the title, no "Rated".
            assertEquals(com.gpo.yoin.desktop.app.ScoreBadge(8.6f), sc.app.snack?.badge, "snack: ${sc.app.snack}")
            assertEquals(sc.item.track.title, sc.app.snack?.text)
            assertEquals(Heart.Favorite(true), sc.app.heartOf(sc.item), "a hold doesn't toggle the heart")
            eventually("the score reached the server") { subsonic.ratings[sc.item.track.id] == 4 }
            assertTrue(subsonic.writes.none { it.endpoint == "star" || it.endpoint == "unstar" }, "no heart write: ${subsonic.writes}")
            assertTrue(sc.app.overlay == null, "no picker from the ring")
            assertSameRect(ringBefore, ring(), "after")
            shoot("bar-after-rate-snack-dark-1280")
        }
    }

    @Test
    fun releasingOnTheHeldRingClearsAndUndoRestores() {
        for (dark in listOf(true, false)) {
            val sc = scene(rating = 8.6f)
            run {
                setContent { Harness(sc.app, 1280, dark) }
                frames(1500)
                val before = ring()
                holdRing()
                // Held: the ring turns into the clear button (not hot yet: the pointer hasn't left it).
                shoot("bar-ring-held-${if (dark) "dark" else "light"}-1280")
                // Up into the bar and back down onto the ring.
                dragTo(14f, RateGeometry.BAR_BOTTOM - 0.5f * RateGeometry.BAR_HEIGHT)
                dragTo(14f + 3f, 14f + 3f)
                assertSameRect(before, ring(), "over clear")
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
                assertSameRect(before, ring(), "after undo")
            }
        }
    }

    @Test
    fun holdAndReleaseInPlaceDoesNotClear() {
        val sc = scene(rating = 7.4f)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            holdRing()
            assertTrue(barShown(), "the bar rose")
            shoot("bar-ring-held-in-place-dark-1280")
            releaseHeld()
            assertEquals(7.4f, sc.app.ratingOf(sc.item), "a long click that never left the ring only cancels")
            assertNull(sc.app.snack)
            assertTrue(subsonic.writes.isEmpty(), "nothing sent: ${subsonic.writes}")
        }
    }

    @Test
    fun releasingElsewhereCancels() {
        val sc = scene(rating = 9.2f)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            holdRing()
            dragTo(14f + 16f, RateGeometry.BAR_BOTTOM - 0.3f * RateGeometry.BAR_HEIGHT)
            dragTo(-220f, -60f)
            releaseHeld()
            assertEquals(9.2f, sc.app.ratingOf(sc.item), "unchanged")
            assertEquals(Heart.Favorite(true), sc.app.heartOf(sc.item), "still liked")
            assertTrue(subsonic.writes.isEmpty(), "nothing sent: ${subsonic.writes}")
            assertNull(sc.app.snack)
            assertTrue(!barShown(), "the bar went away")
            // Released on the heart (below the ring): also a cancel.
            holdRing()
            dragTo(14f, RateGeometry.HEART_TOP + 14f)
            releaseHeld()
            assertEquals(9.2f, sc.app.ratingOf(sc.item), "unchanged on the heart")
            assertTrue(sc.app.overlay == null && subsonic.writes.isEmpty(), "the heart took nothing")
        }
    }

    @Test
    fun unratedSongHasNothingToClear() {
        val sc = scene(rating = null, liked = false)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            shoot("bar-idle-unrated-dark-1280")
            holdRing()
            // On the ring: it stays a ring (no clear button), so releasing there cancels.
            dragTo(14f + 3f, 14f + 3f)
            shoot("bar-unrated-ring-held-dark-1280")
            releaseHeld()
            assertNull(sc.app.ratingOf(sc.item))
            assertNull(sc.app.snack)
            // And rating it from scratch works.
            holdRing()
            dragTo(14f + 16f, RateGeometry.BAR_BOTTOM - 0.86f * RateGeometry.BAR_HEIGHT)
            shoot("bar-unrated-ring-hold-rate-dark-1280")
            releaseHeld()
            assertEquals(8.6f, sc.app.ratingOf(sc.item))
        }
    }

    @Test
    fun aClickOnTheRingOnlyTellsHow() {
        val sc = scene(rating = 9.2f)
        run {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            onNodeWithTag(BarTags.RING).performMouseInput { click(center) }
            frames(400)
            assertEquals(9.2f, sc.app.ratingOf(sc.item))
            assertTrue(sc.app.snack?.text == "Long-press the ring, then drag up into the bar to rate", "the hint: ${sc.app.snack}")
            assertTrue(!barShown())
        }
    }

    @Test
    fun aClickOnTheHeartLikesWithoutRating() {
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
            assertTrue(!barShown(), "no bar on a click")
            assertTrue(sc.app.overlay == null, "no picker on a click")
        }
    }

    /** YOI-61: Add to playlist is the heart's right-click menu (it was the heart's hold); a click only likes. */
    @Test
    fun rightClickingTheHeartOffersAddToPlaylistAndAdds() {
        subsonic.playlists["pl-rain"] = FakeSubsonicServer.Playlist("Rainy commute", "demo")
        subsonic.playlists["pl-late"] = FakeSubsonicServer.Playlist("Late Night Drive", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("x1", "x2")))
        subsonic.playlists["pl-shared"] = FakeSubsonicServer.Playlist("Shared by Mika", "mika")
        val sc = scene(rating = 9.2f, liked = true)
        run(heightDp = 720) {
            setContent { Harness(sc.app, 1280, dark = false) }
            frames(1500)
            val heartBefore = heart()
            onNodeWithTag(BarTags.HEART).performMouseInput { moveTo(center); press(MouseButton.Secondary); release(MouseButton.Secondary) }
            frames(300)
            assertNotNull(sc.app.menu, "the heart's menu opened")
            assertSameRect(heartBefore, heart(), "the heart")
            assertEquals(Heart.Favorite(true), sc.app.heartOf(sc.item), "a right-click doesn't unlike")
            assertTrue(subsonic.writes.isEmpty(), "no heart or score write: ${subsonic.writes}")
            assertTrue(!barShown(), "no rating bar from the heart")
            // Add to playlist › cascades the picker, as in the track menus.
            onNodeWithTag(MenuTags.row("Add to playlist")).performMouseInput { moveTo(center) }
            frames(400)
            eventually("the writable playlists listed") { runCatching { onNodeWithTag(PlaylistTags.row("pl-late")).getBoundsInRoot() }.isSuccess }
            assertTrue(runCatching { onNodeWithTag(PlaylistTags.row("pl-shared")).getBoundsInRoot() }.isFailure, "someone else's playlist is left out")
            frames(400)
            shoot("picker-light-1280")
            // A click toggles (staged, nothing written yet); leaving the menu commits.
            onNodeWithTag(PlaylistTags.row("pl-late")).performMouseInput { click(center) }
            frames(400)
            assertTrue(subsonic.playlistWrites.isEmpty(), "a toggle writes nothing until the menu closes")
            onNodeWithTag(PopupTags.OUTSIDE).performMouseInput { click(Offset(20f, 20f)) }
            eventually("added on the server") { subsonic.playlists["pl-late"]?.songs?.lastOrNull() == sc.item.track.id }
            eventually("the menu closed") { sc.app.menu == null }
            assertEquals(listOf(FakeSubsonicServer.PlaylistWrite("updatePlaylist", "pl-late", null, listOf(sc.item.track.id))), subsonic.playlistWrites)
            assertEquals(Heart.Favorite(true), sc.app.heartOf(sc.item), "still liked")
        }
    }

    @Test
    fun thePickerCreatesANewPlaylistWithTheSong() {
        val sc = scene(rating = null, liked = false)
        run(heightDp = 720) {
            setContent { Harness(sc.app, 1280, dark = true) }
            frames(1500)
            sc.app.requestAddToPlaylist(sc.item)
            frames(600)
            eventually("the New playlist row") { runCatching { onNodeWithTag(PlaylistTags.NEW).getBoundsInRoot() }.isSuccess }
            onNodeWithTag(PlaylistTags.NEW).performMouseInput { click(center) }
            frames(400)
            onNodeWithTag(PlaylistTags.NAME).performTextInput("Mac picks")
            frames(300)
            shoot("picker-create-dark-1280")
            runOnUiThread { handleShortcut(sc.app, java.awt.event.KeyEvent(java.awt.Canvas(), java.awt.event.KeyEvent.KEY_PRESSED, 0L, 0, java.awt.event.KeyEvent.VK_ENTER, '\n')) }
            frames(400)
            onNodeWithTag(PlaylistTags.created("Mac picks")).assertExists()
            onNodeWithTag(PlaylistTags.DONE).performMouseInput { click(center) }
            eventually("created and filled") { subsonic.playlists.values.any { it.name == "Mac picks" && it.songs == listOf(sc.item.track.id) } }
            eventually("the snack") { sc.app.snack?.text == "Added to Mac picks" }
            assertEquals(listOf("createPlaylist", "updatePlaylist"), subsonic.playlistWrites.map { it.endpoint }, "created, then the song added (as Android)")
        }
    }

    /** YOI-61: the heart acts on the press (no hold to wait for); with no playlists its right-click does nothing. */
    @Test
    fun theHeartActsOnThePressAndHasNoMenuWhereThereAreNoPlaylists() {
        val stack = RateHoldState()
        var toggled = 0
        var opened = 0
        run {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                    YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            RateStack(
                                8f, Heart.Library(com.gpo.yoin.desktop.data.LibraryMembership.NOT_ADDED, false), stack, { toggled++ }, {},
                                heartMenu = null, onOpenMenu = { opened++ },
                            )
                        }
                    }
                }
            }
            frames(600)
            onNodeWithTag(BarTags.HEART).performMouseInput { moveTo(center); press(MouseButton.Secondary); release(MouseButton.Secondary) }
            frames(300)
            assertEquals(0, toggled, "a right-click never toggles")
            assertEquals(0, opened, "no menu where the account can't add to playlists")
            onNodeWithTag(BarTags.HEART).performMouseInput { press() }
            assertEquals(1, toggled, "the press adds to the library at once, before the release and before any frame")
            onNodeWithTag(BarTags.HEART).performMouseInput { release() }
            frames(300)
            assertEquals(1, toggled, "the release adds nothing more")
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

    /** The bar room alone (PNG), cut out of the window. */
    private fun DesktopComposeUiTest.shootBar(name: String) {
        val img = onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()
        val b = boundsOf(BarTags.BAR)
        val pad = 8 * SCALE
        val x = ((b.left * SCALE) - pad).toInt().coerceAtLeast(0)
        val y = ((b.top * SCALE) - pad).toInt().coerceAtLeast(0)
        val w = ((b.width * SCALE) + 2 * pad).toInt().coerceAtMost(img.width - x)
        val h = ((b.height * SCALE) + 2 * pad).toInt().coerceAtMost(img.height - y)
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        out.createGraphics().apply { drawImage(img, -x, -y, null); dispose() }
        ImageIO.write(out, "png", File(shots, "$name.png"))
    }

    /** YOI-153: the bar in every play mode, light and dark, at 1280 and the window's least width (PNGs). */
    @Test
    fun theBarInEveryPlayMode() {
        for (dark in listOf(false, true)) for (w in listOf(1280, ShellLayout.MIN_WINDOW_W.toInt())) {
            val sc = scene(rating = 9.2f)
            run(w) {
                setContent { Harness(sc.app, w, dark) }
                frames(1200)
                for (mode in PlayMode.entries) {
                    sc.app.setPlayMode(mode)
                    frames(900)
                    onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(1f, 1f)) }
                    frames(200)
                    shootBar("bar-mode-${mode.name.lowercase()}-${if (dark) "dark" else "light"}-$w")
                }
            }
        }
    }

    /** YOI-153: two keys, each stepping its own axis; shuffle is a switch, repeat names its state. */
    @Test
    fun theShuffleAndRepeatKeysEachStepOneAxis() {
        val sc = scene(rating = 9.2f)
        run(ShellLayout.MIN_WINDOW_W.toInt()) {
            setContent { Harness(sc.app, ShellLayout.MIN_WINDOW_W.toInt(), dark = false) }
            frames(1200)
            val shuffle = boundsOf(BarTags.SHUFFLE)
            val repeat = boundsOf(BarTags.REPEAT)
            val bar = boundsOf(BarTags.BAR)
            assertEquals(32f, shuffle.width, 0.5f, "shuffle's 32 dp key")
            assertEquals(32f, repeat.width, 0.5f, "repeat's 32 dp key")
            assertTrue(shuffle.right <= repeat.left, "shuffle, then repeat: $shuffle $repeat")
            assertTrue(abs(shuffle.top - repeat.top) < 0.5f, "one row")
            assertTrue(bar.left < shuffle.left && repeat.right < bar.right, "inside the bar at the least width")
            onNodeWithTag(BarTags.SHUFFLE).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
            onNodeWithTag(BarTags.REPEAT).assertContentDescriptionContains("Repeat all")

            onNodeWithTag(BarTags.SHUFFLE).performMouseInput { click(center) }
            frames(600)
            assertEquals(PlayMode.SHUFFLE, sc.app.playback.value.playMode)
            onNodeWithTag(BarTags.SHUFFLE).assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))

            onNodeWithTag(BarTags.REPEAT).performMouseInput { click(center) }
            frames(600)
            assertEquals(PlayMode.SHUFFLE_REPEAT_ONE, sc.app.playback.value.playMode)
            onNodeWithTag(BarTags.REPEAT).assertContentDescriptionContains("Repeat one")
            // Shuffled, repeat one steps back to all (shuffle always loops).
            onNodeWithTag(BarTags.REPEAT).performMouseInput { click(center) }
            frames(600)
            assertEquals(PlayMode.SHUFFLE, sc.app.playback.value.playMode)

            onNodeWithTag(BarTags.SHUFFLE).performMouseInput { click(center) }
            frames(600)
            assertEquals(PlayMode.REPEAT_ALL, sc.app.playback.value.playMode)
            onNodeWithTag(BarTags.REPEAT).performMouseInput { click(center) }
            frames(600)
            onNodeWithTag(BarTags.REPEAT).performMouseInput { click(center) }
            frames(600)
            assertEquals(PlayMode.REPEAT_OFF, sc.app.playback.value.playMode)
            onNodeWithTag(BarTags.REPEAT).assertContentDescriptionContains("Repeat off")
            assertEquals("REPEAT_OFF", sc.app.store.data.value.settings.playMode, "kept in settings")
        }
    }

    /** Repeat off draws the phone's line through the loop, in the resting colour; all and one have none. */
    @Test
    fun repeatOffStrikesTheRepeatKeyThrough() {
        for (dark in listOf(true, false)) {
            val sc = scene(rating = 9.2f)
            run(1000) {
                setContent { Harness(sc.app, 1000, dark) }
                frames(1200)
                assertFalse(struck(), "repeat all: no line")
                onNodeWithTag(BarTags.REPEAT).performMouseInput { click(center) }
                frames(600)
                assertFalse(struck(), "repeat one: no line")
                onNodeWithTag(BarTags.REPEAT).performMouseInput { click(center) }
                onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(1f, 1f)) }
                frames(600)
                assertEquals(PlayMode.REPEAT_OFF, sc.app.playback.value.playMode)
                assertTrue(struck(), "repeat off: struck through")
                onNodeWithTag(BarTags.REPEAT).assertContentDescriptionContains("Repeat off")
                shoot("bar-repeat-off-${if (dark) "dark" else "light"}-1000")
                onNodeWithTag(BarTags.REPEAT).performMouseInput { click(center) }
                frames(600)
                assertFalse(struck(), "back to repeat all: the line is gone")
            }
        }
    }

    /** Ink 7.5 dp down and right of the repeat key's centre: past the loop, only the line is there. */
    private fun DesktopComposeUiTest.struck(): Boolean {
        val px = onNodeWithTag(BarTags.REPEAT).captureToImage().toPixelMap()
        val at = (px.width * (0.5f + 7.5f / 32f)).toInt()
        return abs(px[at, at].luminance() - px[px.width / 2, 2].luminance()) > 0.1f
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
