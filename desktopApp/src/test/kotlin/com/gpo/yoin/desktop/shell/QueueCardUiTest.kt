package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable

/**
 * The queue card driven with the mouse over the silent fake player: Now playing / Next in queue / Next up, drag a
 * row to move it (and a drag is not a click), hover ✕ and Delete to remove, the right-click menu, Clear, and no
 * dragging while shuffled. PNGs of each state go to -Dyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class QueueCardUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    /** The app's background work (lyrics lookups, snackbar text) is dropped: no network in this test. */
    private object Dropped : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = Unit
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun t(id: String, title: String, artist: String = "林间") =
        DesktopTrack(id, DesktopSource.SUBSONIC, title, artist, "夜航", durationMs = 200_000L + id.hashCode() % 60_000, streamUrl = "http://127.0.0.1:9/$id")

    private class Scene(val app: YoinApp, val player: FakeDesktopPlayer)

    /** Playing "灯塔"; the user added three songs (Next in queue); three more from the album (Next up). */
    private fun scene(mode: PlayMode = PlayMode.REPEAT_ALL): Scene {
        val album = listOf(t("a", "灯塔"), t("b", "潮汐表"), t("c", "雾中码头"), t("d", "Night Ferry", "Harbor Lights"))
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = album, index = 0, isPlaying = true, durationMs = 247_000))
        val store = LocalStore(null).apply { settings { it.copy(playMode = mode.name, panelOpen = false) } }
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, player, CoroutineScope(Dropped))
        player.addToQueue(listOf(t("x", "Glass Orchard", "Velvet Rooms"), t("y", "Slow Tide", "Blue Hour"), t("z", "Soda Lights", "Soda")))
        app.popover = com.gpo.yoin.desktop.app.Popover.Queue()
        return Scene(app, player)
    }

    private val Scene.ids: List<String> get() = player.state.value.queue.map { it.id }

    private fun Scene.entry(trackId: String): Long = player.state.value.let { s -> s.entryIds[s.queue.indexOfFirst { it.id == trackId }] }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).popSurface(com.gpo.yoin.desktop.ported.theme.YoinShapeTokens.LargeIncreased)) { QueueCard(app) }
                    MenuHost(app)
                }
            }
        }
    }

    private fun run(block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            block()
        }

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(4)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    private fun DesktopComposeUiTest.rowTop(id: Long): Float = onNodeWithTag(QueueTags.row(id)).getBoundsInRoot().top.value

    private fun DesktopComposeUiTest.hover(id: Long) {
        onNodeWithTag(QueueTags.row(id)).performMouseInput { moveTo(center) }
        frames(400)
    }

    /** Press row [id] and drag it [rows] rows down (negative: up), in small steps, then let go. */
    private fun DesktopComposeUiTest.drag(id: Long, rows: Float, shot: String? = null) {
        val step = ROW_DP * SCALE / 8f
        val n = (kotlin.math.abs(rows) * 8).toInt()
        onNodeWithTag(QueueTags.row(id)).performMouseInput {
            moveTo(Offset(width * 0.4f, height / 2f))
            press()
        }
        frames(100)
        repeat(n) {
            onNodeWithTag(QueueTags.row(id)).performMouseInput { moveBy(Offset(0f, if (rows > 0) step else -step)) }
            frames(50)
        }
        frames(500)
        shot?.let { shoot(it) }
        onNodeWithTag(QueueTags.row(id)).performMouseInput { release() }
        frames(600)
    }

    @Test
    fun sectionsInBothThemes() {
        for (dark in listOf(false, true)) {
            val sc = scene()
            run {
                setContent { Harness(sc.app, dark) }
                frames(1200)
                onNodeWithText("Now playing").assertExists()
                onNodeWithText("Next in queue").assertExists()
                onNodeWithText("Next up").assertExists()
                shoot("queue-card-${if (dark) "dark" else "light"}")
                hover(sc.entry("y"))
                assertNotNull(onNodeWithTag(QueueTags.remove(sc.entry("y"))).getBoundsInRoot())
                shoot("queue-card-hover-${if (dark) "dark" else "light"}")
            }
        }
    }

    /**
     * Android's queue sheet names where the songs come from: "Playing from 夜航" over the queue, "Next from: 夜航" over the
     * album's own songs, with the songs added by hand still under Next in queue; songs from nowhere in particular are
     * "Next up", and once the queue holds songs the album didn't bring (Spotify moved on) it says "Next up" again.
     */
    @Test
    fun theQueueSaysWhereItsSongsComeFrom() {
        for (dark in listOf(false, true)) {
            val sc = scene()
            val album = listOf(t("a", "灯塔"), t("b", "潮汐表"), t("c", "雾中码头")).map { com.gpo.yoin.desktop.data.TrackItem(it) }
            sc.app.play(album, 0, com.gpo.yoin.desktop.player.PlayContext.Album("al-yehang"))
            sc.player.addToQueue(listOf(t("x", "Glass Orchard", "Velvet Rooms")))
            run {
                setContent { Harness(sc.app, dark) }
                frames(1200)
                onNodeWithText("Playing from").assertExists()
                onNodeWithText("Next from: 夜航").assertExists()
                onNodeWithText("Next in queue").assertExists()
                shoot("queue-next-from-${if (dark) "dark" else "light"}")
                // Songs started from no album or playlist (Library's Songs, search): the parts keep their plain names.
                sc.app.play(listOf(t("p", "Paper Moon", "Kiri Ono"), t("q", "Quiet Harbor", "Kiri Ono")).map { com.gpo.yoin.desktop.data.TrackItem(it) })
                frames(600)
                onNodeWithText("Next up").assertExists()
                onNodeWithText("Queue").assertExists()
            }
        }
        val from = QueueFrom("夜航", setOf("a", "b", "c"))
        assertEquals("夜航", from.nameFor(listOf(t("b", "潮汐表"), t("c", "雾中码头"))))
        assertEquals(null, from.nameFor(listOf(t("b", "潮汐表"), t("s", "Spotify's next song"))), "a song the album didn't bring: Next up")
        assertEquals(null, from.nameFor(emptyList()))
    }

    @Test
    fun dragARowDownMovesItAndIsNotAClick() {
        val sc = scene()
        run {
            setContent { Harness(sc.app, dark = true) }
            frames(1200)
            assertEquals(listOf("a", "x", "y", "z", "b", "c", "d"), sc.ids)
            val x = sc.entry("x")
            drag(x, 2f, shot = "queue-dragging-dark")
            assertTrue("move(1,3)" in sc.player.calls, "the player moved it: ${sc.player.calls}")
            assertFalse(sc.player.calls.any { it.startsWith("skipToIndex") }, "a drag doesn't play the row: ${sc.player.calls}")
            assertEquals(listOf("a", "y", "z", "x", "b", "c", "d"), sc.ids)
            assertEquals("a", sc.player.state.value.current?.id, "the song playing stays")
            assertTrue(rowTop(x) > rowTop(sc.entry("z")), "the row sits in its new place")
            shoot("queue-after-drag-dark")
            // Up within Next up; a drag past the part's end stops at its edge (rows don't cross parts).
            drag(sc.entry("d"), -5f)
            assertEquals(listOf("a", "y", "z", "x", "d", "b", "c"), sc.ids)
        }
    }

    @Test
    fun clickAnUpcomingRowPlaysIt() {
        val sc = scene()
        run {
            setContent { Harness(sc.app, dark = false) }
            frames(1200)
            onNodeWithTag(QueueTags.row(sc.entry("c"))).performMouseInput { click(center) }
            frames(400)
            assertEquals("c", sc.player.state.value.current?.id)
        }
    }

    @Test
    fun hoverCrossDeleteKeyAndMenuRemove() {
        val sc = scene()
        run {
            setContent { Harness(sc.app, dark = false) }
            frames(1200)
            // ✕ on hover.
            val y = sc.entry("y")
            hover(y)
            onNodeWithTag(QueueTags.remove(y)).performMouseInput { click(center) }
            frames(600)
            assertEquals(listOf("a", "x", "z", "b", "c", "d"), sc.ids)
            assertFalse(sc.player.calls.any { it.startsWith("skipToIndex") }, "✕ doesn't play the row")
            // Delete with the pointer over a row (the shell's key handling).
            hover(sc.entry("c"))
            assertEquals(sc.entry("c"), sc.app.queueHover)
            assertTrue(handleShortcut(sc.app, key(java.awt.event.KeyEvent.VK_BACK_SPACE)))
            frames(600)
            assertEquals(listOf("a", "x", "z", "b", "d"), sc.ids)
            // Delete over the current song does nothing.
            hover(sc.entry("a"))
            handleShortcut(sc.app, key(java.awt.event.KeyEvent.VK_DELETE))
            frames(300)
            assertEquals(5, sc.ids.size)
            // Right-click → Remove from queue.
            onNodeWithTag(QueueTags.row(sc.entry("b"))).performMouseInput { rightClick(center) }
            frames(600)
            val menu = assertNotNull(sc.app.menu)
            shoot("queue-row-menu-light")
            menu.groups.flatten().first { it.label == "Remove from queue" }.onClick()
            sc.app.menu = null
            frames(600)
            assertEquals(listOf("a", "x", "z", "d"), sc.ids)
            shoot("queue-after-removes-light")
        }
    }

    @Test
    fun clearTakesOutNextInQueueOnly() {
        val sc = scene()
        run {
            setContent { Harness(sc.app, dark = true) }
            frames(1200)
            onNodeWithTag(QueueTags.CLEAR).performMouseInput { click(center) }
            frames(800)
            assertEquals(listOf("a", "b", "c", "d"), sc.ids)
            onNodeWithText("Next in queue").assertDoesNotExist()
            shoot("queue-after-clear-dark")
        }
    }

    @Test
    fun noDraggingWhileShuffledButRemoveWorks() {
        val sc = scene(PlayMode.SHUFFLE)
        run {
            setContent { Harness(sc.app, dark = false) }
            frames(1200)
            onNodeWithText("Shuffle is on: turn it off to reorder songs.").assertExists()
            val before = sc.ids
            val second = sc.player.state.value.entryIds[2]
            drag(second, 1f)
            assertEquals(before, sc.ids)
            assertFalse(sc.player.calls.any { it.startsWith("move") })
            shoot("queue-shuffled-light")
            hover(second)
            onNodeWithTag(QueueTags.remove(second)).performMouseInput { click(center) }
            frames(600)
            assertEquals(before.size - 1, sc.ids.size)
        }
    }

    private fun key(code: Int) = java.awt.event.KeyEvent(
        java.awt.Canvas(), java.awt.event.KeyEvent.KEY_PRESSED, 0L, 0, code, java.awt.event.KeyEvent.CHAR_UNDEFINED,
    )

    private companion object {
        const val SCALE = 2f
        const val W = 520
        const val H = 720
        const val ROW_DP = 56f
        const val SEED = 0xFF2F5D50.toInt()
    }
}
