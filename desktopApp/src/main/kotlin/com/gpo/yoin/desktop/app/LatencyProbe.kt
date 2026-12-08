package com.gpo.yoin.desktop.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap
import javax.swing.SwingUtilities
import kotlinx.coroutines.delay

/**
 * `-Dyoin.dev.latency=1` (`-Pyoin.dev.latency=1` under `gradle run`; development only, YOI-61): input → first changed
 * frame. An AWT listener stamps every mouse press and key press when it reaches the event thread ([System.nanoTime],
 * plus the OS → EDT lag from the event's own time). Elements that show the result of an interaction carry
 * [latencyMark] (a slot — the page, the bar's title, the play key, the popover — and the value they show now); the
 * first frame that draws a new value in a slot after an input is the change. Each change logs one line to stderr and
 * to `latency.csv` in the data dir:
 * `slot,value,input,firstFrameMs,visibleMs,settledMs` — first frame that draws it; the frame its opacity first reaches
 * 0.5 (when the site knows it); the frame it is fully there (no animation left on it).
 *
 * `-Dyoin.dev.latency=auto[,rounds=N][,quit]` also drives a fixed set of interactions with synthetic AWT events posted
 * to the window (no OS permission, nothing moves the real pointer): open an album from Home, Back, Space
 * (play / pause), Next, open the Queue popover (Esc after), switch rail item; [latencyTarget] marks where to click.
 * A red ring is drawn where each synthetic press lands (screen recordings).
 */
object LatencyProbe {
    private val setting: String? = DevHooks.setting("yoin.dev.latency")
    val enabled: Boolean = setting != null
    private val auto: Boolean = setting?.split(",")?.contains("auto") == true

    @Volatile private var inputNanos = 0L
    @Volatile private var inputLagMs = 0L
    @Volatile private var inputKind = ""

    /** The value each slot showed once settled (before the input being measured). */
    private val stable = ConcurrentHashMap<String, String>()
    private val pending = ConcurrentHashMap<String, Rec>()
    private val targets = ConcurrentHashMap<String, Rect>()
    private val results = ArrayList<String>()

    @Volatile var window: Window? = null
    private var ring by mutableStateOf<Pair<Offset, Long>?>(null)

    private class Rec(val t0: Long, val lag: Long, val input: String) {
        var first = 0L
        var visible = 0L
    }

    /** Installs the AWT listener (no-op unless the probe is on). */
    fun install() {
        if (!enabled) return
        Toolkit.getDefaultToolkit().addAWTEventListener({ e ->
            when (e) {
                is MouseEvent -> if (e.id == MouseEvent.MOUSE_PRESSED) input("mouse", e.`when`)
                is KeyEvent -> if (e.id == KeyEvent.KEY_PRESSED) input("key:" + KeyEvent.getKeyText(e.keyCode), e.`when`)
            }
        }, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.KEY_EVENT_MASK)
        System.err.println("yoin.dev.latency: on (slot,value,input,osToEdtMs,firstFrameMs,visibleMs,settledMs)")
    }

    private fun input(kind: String, whenMs: Long) {
        inputNanos = System.nanoTime()
        inputLagMs = (System.currentTimeMillis() - whenMs).coerceAtLeast(0)
        inputKind = kind
    }

    /** Called from a mark's draw: [value] is what [slot] shows in this frame. */
    fun drawn(slot: String, value: String, alpha: Float, settled: Boolean) {
        if (stable[slot] == value) return
        val now = System.nanoTime()
        val key = "$slot\u0000$value"
        val t0 = inputNanos
        // A value with no input in the last 3 s (launch, ambient change): just learn it.
        if (t0 == 0L || now - t0 > 3_000_000_000L) {
            if (settled) stable[slot] = value
            pending.remove(key)
            return
        }
        val r = pending.getOrPut(key) { Rec(t0, inputLagMs, inputKind) }
        if (r.first == 0L) r.first = now
        if (r.visible == 0L && alpha >= 0.5f) r.visible = now
        if (settled) {
            stable[slot] = value
            pending.remove(key)
            fun ms(t: Long) = if (t == 0L) "" else "%.1f".format((t - r.t0) / 1e6)
            val line = "$slot,$value,${r.input},${r.lag},${ms(r.first)},${ms(r.visible)},${ms(now)}"
            System.err.println("yoin.dev.latency: $line")
            synchronized(results) { results += line }
            runCatching {
                val dir = System.getProperty("yoin.desktop.dataDir")?.let { Paths.get(it) } ?: return@runCatching
                Files.writeString(dir.resolve("latency.csv"), line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            }
        }
    }

    fun target(name: String, bounds: Rect) {
        if (bounds.width > 1f && bounds.height > 1f) targets[name] = bounds else targets.remove(name)
    }

    /** The ring where synthetic presses land, and (auto) the scripted run. */
    @Composable
    fun Overlay(app: YoinApp) {
        if (!enabled) return
        val r = ring
        if (r != null) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Color.Red, 14f * density, r.first, style = Stroke(3f * density))
            }
            LaunchedEffect(r) { delay(300); if (ring == r) ring = null }
        }
        if (auto) LaunchedEffect(Unit) { autopilot(app) }
    }


    // ------------------------------------------------------------------ the scripted run

    private suspend fun autopilot(app: YoinApp) {
        val parts = setting.orEmpty().split(",")
        val rounds = parts.firstOrNull { it.startsWith("rounds=") }?.removePrefix("rounds=")?.toIntOrNull() ?: 8
        delay(2_000)
        window?.let { w -> System.err.println("yoin.dev.latency: window ${w.x},${w.y},${w.width},${w.height}") }
        delay(parts.firstOrNull { it.startsWith("wait=") }?.removePrefix("wait=")?.toLongOrNull() ?: 4_000)
        System.err.println("yoin.dev.latency: autopilot, $rounds rounds")
        var railFlip = 0
        repeat(rounds) { round ->
            // 1. Open an album from Home.
            inputNanos = 0L // a programmatic step, not an input to time
            app.nav.root(Route.Home)
            delay(1_200)
            val card = targets.keys.filter { it.startsWith("item:") && ":album:" in it }.sortedWith(compareBy({ targets[it]?.top ?: 0f }, { targets[it]?.left ?: 0f })).firstOrNull()
            if (card != null) click(card) else System.err.println("yoin.dev.latency: no Home card on screen")
            delay(1_500)
            // 2. Back (the title row's key).
            click(first("back"))
            delay(1_500)
            // 3. Space: play / pause (the window's shortcut, as AWT hands it over).
            key(KeyEvent.VK_SPACE, ' ', app)
            delay(1_200)
            key(KeyEvent.VK_SPACE, ' ', app)
            delay(1_200)
            // 4. Next.
            click(first("next"))
            delay(1_500)
            // 5. The Queue popover, then Esc.
            click(first("queue"))
            delay(1_200)
            key(KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED, app)
            delay(1_000)
            // 6. Switch rail item (two albums in turn, so each click changes the page).
            val rail = targets.keys.filter { it.startsWith("rail:") && ":album:" in it }.sortedBy { targets[it]?.top ?: 0f }
            if (rail.size >= 2) {
                click(rail[railFlip++ % 2])
                delay(1_500)
                click(rail[railFlip++ % 2])
                delay(1_500)
            }
            System.err.println("yoin.dev.latency: round ${round + 1} done")
        }
        System.err.println("yoin.dev.latency: autopilot done")
        if (parts.contains("quit")) {
            delay(500)
            app.shutdown()
            kotlin.system.exitProcess(0)
        }
    }

    private fun first(prefix: String) = targets.keys.firstOrNull { it.startsWith("$prefix#") } ?: prefix

    /** Hover, then press and (a mouse click's usual 90 ms later) release at [name]'s centre. */
    private suspend fun click(name: String) {
        val b = targets[name] ?: run { System.err.println("yoin.dev.latency: no target $name"); return }
        val w = window ?: return
        val scale = w.graphicsConfiguration?.defaultTransform?.scaleX ?: 2.0
        val root = (w as? javax.swing.RootPaneContainer)?.contentPane ?: return
        val x = (b.center.x / scale).toInt()
        val y = (b.center.y / scale).toInt()
        val c = SwingUtilities.getDeepestComponentAt(root, x, y) ?: return
        val p = SwingUtilities.convertPoint(root, x, y, c)
        fun post(id: Int, mods: Int, count: Int) {
            val e = MouseEvent(c, id, System.currentTimeMillis(), mods, p.x, p.y, count, false, MouseEvent.BUTTON1)
            Toolkit.getDefaultToolkit().systemEventQueue.postEvent(e)
        }
        post(MouseEvent.MOUSE_MOVED, 0, 0)
        delay(150)
        ring = b.center to System.nanoTime()
        post(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, 1)
        delay(90)
        post(MouseEvent.MOUSE_RELEASED, 0, 1)
        post(MouseEvent.MOUSE_CLICKED, 0, 1)
    }

    /** A key press through the window's AWT shortcut handler (the path a real key takes when the window has focus). */
    private fun key(code: Int, ch: Char, app: YoinApp) {
        val w = window ?: return
        SwingUtilities.invokeLater {
            val e = KeyEvent(w, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, ch)
            input("key:" + KeyEvent.getKeyText(code), e.`when`)
            com.gpo.yoin.desktop.shell.handleShortcut(app, e)
        }
    }
}

/** The page's own progress in (alpha, settled) for marks inside it (YoinShell provides it). */
val LocalProbePage = androidx.compose.runtime.compositionLocalOf<Pair<() -> Float, () -> Boolean>> { Pair({ 1f }, { true }) }

/** Marks what [slot] shows ([value]); [alpha] / [settled] say how far in it is (see [LatencyProbe]). */
fun Modifier.latencyMark(slot: String, value: Any?, alpha: () -> Float = { 1f }, settled: () -> Boolean = { alpha() >= 0.99f }): Modifier =
    if (!LatencyProbe.enabled) {
        this
    } else {
        this.drawWithContent {
            drawContent()
            val a = alpha()
            LatencyProbe.drawn(slot, value.toString(), a, settled())
        }
    }

/** Where the scripted run clicks [name] (window px); forgotten when it leaves the composition. */
@Composable
fun Modifier.latencyTarget(name: String): Modifier {
    if (!LatencyProbe.enabled) return this
    // The same item can show twice on a page: each place is its own target.
    val id = androidx.compose.runtime.remember(name) { "$name#" + System.identityHashCode(Any()) }
    androidx.compose.runtime.DisposableEffect(id) { onDispose { LatencyProbe.target(id, Rect.Zero) } }
    return this.onGloballyPositioned { LatencyProbe.target(id, it.boundsInWindow()) }
}
