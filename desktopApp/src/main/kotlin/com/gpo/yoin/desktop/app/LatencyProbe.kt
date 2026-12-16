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
                is java.awt.event.MouseWheelEvent -> input("wheel", e.`when`)
                is MouseEvent -> if (e.id == MouseEvent.MOUSE_PRESSED) input("mouse", e.`when`)
                is KeyEvent -> if (e.id == KeyEvent.KEY_PRESSED) input("key:" + KeyEvent.getKeyText(e.keyCode), e.`when`)
            }
        }, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK or AWTEvent.KEY_EVENT_MASK)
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

    /** The last value each live slot drew ([latencyLive]): the scripted run reads scroll positions from here. */
    private val notes = ConcurrentHashMap<String, String>()

    /**
     * Dev hook for the navigation run (`auto,nav`, YOI-61 phase 2): forgets the app's page caches so each round opens
     * cold. The app sets it; a build without caches leaves it a no-op.
     */
    @Volatile var resetCaches: () -> Unit = {}

    fun note(slot: String, value: String) {
        notes[slot] = value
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
        if (auto) {
            LaunchedEffect(Unit) {
                val parts = setting.orEmpty().split(",")
                when {
                    parts.contains("nav") -> navAutopilot(app)
                    parts.contains("feel3") -> feel3Autopilot(app)
                    parts.contains("perf4") -> perf4Autopilot(app)
                    else -> autopilot(app)
                }
            }
        }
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

    /**
     * `auto,nav` (YOI-61 phase 2): the navigation run. Each round starts cold ([resetCaches], Home), then: open an
     * album card with no dwell (`open.cold`), Back, the same album again (`open.again`), Back, another card after
     * resting on it 500 ms (`open.hovered`), scroll its songs, Back, ⌘] Forward (`forward`, scroll put back?), ⌘[ Back,
     * one wheel notch on Home (`wheel`), scroll Home, open a card, Back (`back.scrolled`, Home's scroll put back?).
     * `phase <name>` lines group what follows; `restore <slot> <before> <after>` says whether a scroll came back.
     */
    private suspend fun navAutopilot(app: YoinApp) {
        val parts = setting.orEmpty().split(",")
        val rounds = parts.firstOrNull { it.startsWith("rounds=") }?.removePrefix("rounds=")?.toIntOrNull() ?: 6
        delay(2_000)
        window?.let { w -> System.err.println("yoin.dev.latency: window ${w.x},${w.y},${w.width},${w.height}") }
        delay(parts.firstOrNull { it.startsWith("wait=") }?.removePrefix("wait=")?.toLongOrNull() ?: 4_000)
        System.err.println("yoin.dev.latency: nav autopilot, $rounds rounds")
        fun phase(name: String) = System.err.println("yoin.dev.latency: phase $name")
        fun cards() = targets.keys.filter { it.startsWith("item:") && ":album:" in it }
            .filter { (targets[it]?.top ?: -1f) > 0f }
            .sortedWith(compareBy({ targets[it]?.top ?: 0f }, { targets[it]?.left ?: 0f }))
        fun sameItem(name: String) = targets.keys.firstOrNull { it.substringBefore('#') == name.substringBefore('#') } ?: name
        repeat(rounds) { round ->
            inputNanos = 0L
            resetCaches()
            // Through Settings, so Home is composed (and read) afresh after the reset.
            app.nav.root(Route.Settings)
            delay(800)
            app.nav.root(Route.Home)
            delay(1_500)
            val all = cards().map { it.substringBefore('#') }.distinct()
            if (all.size < 2) {
                System.err.println("yoin.dev.latency: fewer than two album cards on Home")
                return
            }
            val a = all[(2 * round) % all.size]
            val b = all[(2 * round + 1) % all.size]
            phase("open.cold")
            click(sameItem(a), hoverMs = 0)
            delay(1_500)
            phase("back")
            click(first("back"))
            delay(1_500)
            phase("open.again")
            click(sameItem(a), hoverMs = 0)
            delay(1_500)
            phase("back")
            click(first("back"))
            delay(1_500)
            phase("open.hovered")
            click(sameItem(b), hoverMs = 500)
            delay(1_500)
            phase("scroll")
            wheel(first("album.list"), notches = 3)
            delay(800)
            val albumBefore = notes["album.scroll"]
            phase("back")
            click(first("back"))
            delay(1_500)
            phase("forward")
            key(KeyEvent.VK_CLOSE_BRACKET, KeyEvent.CHAR_UNDEFINED, app, InputEvent.META_DOWN_MASK)
            delay(1_500)
            System.err.println("yoin.dev.latency: restore album.scroll $albumBefore ${notes["album.scroll"]}")
            phase("back")
            key(KeyEvent.VK_OPEN_BRACKET, KeyEvent.CHAR_UNDEFINED, app, InputEvent.META_DOWN_MASK)
            delay(1_500)
            phase("wheel")
            wheel(first("home.list"), notches = 1)
            delay(800)
            phase("scroll")
            wheel(first("home.list"), notches = 4)
            delay(800)
            val homeBefore = notes["home.scroll"]
            phase("open.scrolled")
            cards().firstOrNull()?.let { click(it, hoverMs = 0) }
            delay(1_500)
            phase("back.scrolled")
            click(first("back"))
            delay(1_500)
            System.err.println("yoin.dev.latency: restore home.scroll $homeBefore ${notes["home.scroll"]}")
            System.err.println("yoin.dev.latency: round ${round + 1} done")
        }
        System.err.println("yoin.dev.latency: autopilot done")
        if (parts.contains("quit")) {
            delay(500)
            app.shutdown()
            kotlin.system.exitProcess(0)
        }
    }

    /** [notches] wheel notches (down) at [name]'s centre, 40 ms apart, as a mouse wheel sends them. */
    private suspend fun wheel(name: String, notches: Int) {
        val b = targets[name] ?: run { System.err.println("yoin.dev.latency: no target $name"); return }
        val w = window ?: return
        val scale = w.graphicsConfiguration?.defaultTransform?.scaleX ?: 2.0
        val root = (w as? javax.swing.RootPaneContainer)?.contentPane ?: return
        val x = (b.center.x / scale).toInt()
        val y = (b.center.y / scale).toInt()
        val c = SwingUtilities.getDeepestComponentAt(root, x, y) ?: return
        val p = SwingUtilities.convertPoint(root, x, y, c)
        val screen = java.awt.Point(p).also { SwingUtilities.convertPointToScreen(it, c) }
        Toolkit.getDefaultToolkit().systemEventQueue.postEvent(MouseEvent(c, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, p.x, p.y, 0, false))
        delay(100)
        repeat(notches) { i ->
            if (i > 0) delay(40)
            val now = System.currentTimeMillis()
            val e = java.awt.event.MouseWheelEvent(
                c, java.awt.event.MouseEvent.MOUSE_WHEEL, now, 0, p.x, p.y, screen.x, screen.y, 0, false,
                java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 1, 1.0,
            )
            Toolkit.getDefaultToolkit().systemEventQueue.postEvent(e)
        }
    }

    private fun first(prefix: String) = targets.keys.firstOrNull { it.startsWith("$prefix#") } ?: prefix

    // ------------------------------------------------------------------ recomposition counts (YOI-61 phase 3)

    private val counts = ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()

    /** One recomposition of [slot] (a `SideEffect` in the composable's own body calls it). */
    fun count(slot: String) {
        counts.getOrPut(slot) { java.util.concurrent.atomic.AtomicInteger() }.incrementAndGet()
    }

    /** How many times [slot] has recomposed so far. */
    fun countOf(slot: String): Int = counts[slot]?.get() ?: 0

    /**
     * `auto,feel3` (YOI-61 phase 3). Each round: Focus with the pointer still for 2 s, then moving for 2 s
     * (`rate focus still|moving <per s>`); press on the paused wave at 75 % and hold 300 ms (`phase seek.press`, the
     * `wave` slot is the shown fraction ×1000); press at 25 % and drag 30 px in 6 px steps (`phase seek.drag`, each step
     * an input); open an album card's menu and move over four rows (`phase menu.hover`, slot `menu.hl`); a toast for 2 s
     * (`rate toast <recompositions per s>`).
     */
    private suspend fun feel3Autopilot(app: YoinApp) {
        val parts = setting.orEmpty().split(",")
        val rounds = parts.firstOrNull { it.startsWith("rounds=") }?.removePrefix("rounds=")?.toIntOrNull() ?: 6
        delay(2_000)
        window?.let { w -> System.err.println("yoin.dev.latency: window ${w.x},${w.y},${w.width},${w.height}") }
        delay(parts.firstOrNull { it.startsWith("wait=") }?.removePrefix("wait=")?.toLongOrNull() ?: 4_000)
        System.err.println("yoin.dev.latency: feel3 autopilot, $rounds rounds")
        fun phase(name: String) = System.err.println("yoin.dev.latency: phase $name")
        fun rate(name: String, n: Int, ms: Long) = System.err.println("yoin.dev.latency: rate $name ${"%.1f".format(n * 1000.0 / ms)}")
        repeat(rounds) { round ->
            inputNanos = 0L
            app.nav.root(Route.Home)
            delay(1_000)
            // 1. Focus: still, then the pointer moving.
            app.focusMode = true
            delay(1_500)
            var c0 = countOf("focus")
            delay(2_000)
            rate("focus still", countOf("focus") - c0, 2_000)
            c0 = countOf("focus")
            val t0 = System.currentTimeMillis()
            var i = 0
            while (System.currentTimeMillis() - t0 < 2_000) {
                moveTo(0.3f + 0.4f * ((i % 50) / 50f), 0.4f + 0.1f * ((i / 50) % 2))
                i++
                delay(8)
            }
            rate("focus moving", countOf("focus") - c0, System.currentTimeMillis() - t0)
            app.focusMode = false
            delay(1_200)
            // 2. Seek: press and hold on the paused wave.
            if (app.playback.value.isPlaying) app.player.pause()
            delay(600)
            phase("seek.press")
            press(first("wave"), 0.75f, holdMs = 300)
            delay(800)
            phase("seek.drag")
            drag(first("wave"), 0.25f, steps = 5, stepPx = 6)
            delay(800)
            // 3. Menu rows: right-click a card, then move over rows.
            phase("menu.open")
            val card = targets.keys.filter { it.startsWith("item:") && ":album:" in it && (targets[it]?.top ?: -1f) > 0f }
                .minByOrNull { targets[it]?.top ?: 0f }
            if (card != null) press(card, 0.5f, holdMs = 60, button = 3)
            delay(700)
            phase("menu.hover")
            val rows = targets.keys.filter { it.startsWith("menu:") }.sortedBy { targets[it]?.top ?: 0f }.take(5)
            for (r in rows.drop(1)) {
                hover(r)
                delay(180)
            }
            key(KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED, app)
            delay(600)
            // 4. A toast left alone.
            moveTo(0.9f, 0.1f)
            app.showSnack("Latency probe ${round + 1}", holdMs = 6_000)
            delay(800)
            c0 = countOf("toast")
            delay(2_000)
            rate("toast", countOf("toast") - c0, 2_000)
            app.toasts.toList().forEach { app.dismissToast(it.id) }
            delay(800)
            System.err.println("yoin.dev.latency: round ${round + 1} done")
        }
        System.err.println("yoin.dev.latency: autopilot done")
        if (parts.contains("quit")) {
            delay(500)
            app.shutdown()
            kotlin.system.exitProcess(0)
        }
    }

    /**
     * `auto,perf4` (YOI-61 phase 4): measures idle-playback BottomBar / root / rail recompositions/s, click-frame
     * recompositions on `libraryOpens`, and 0 ms local Search latency on keystroke.
     */
    private suspend fun perf4Autopilot(app: YoinApp) {
        val parts = setting.orEmpty().split(",")
        val rounds = parts.firstOrNull { it.startsWith("rounds=") }?.removePrefix("rounds=")?.toIntOrNull() ?: 4
        delay(2_000)
        window?.let { w -> System.err.println("yoin.dev.latency: window ${w.x},${w.y},${w.width},${w.height}") }
        delay(parts.firstOrNull { it.startsWith("wait=") }?.removePrefix("wait=")?.toLongOrNull() ?: 4_000)
        System.err.println("yoin.dev.latency: perf4 autopilot, $rounds rounds")
        fun phase(name: String) = System.err.println("yoin.dev.latency: phase $name")
        fun rate(name: String, n: Int, ms: Long) = System.err.println("yoin.dev.latency: rate $name ${"%.1f".format(n * 1000.0 / ms)}")
        val queries = listOf("Harbor", "Glass", "Kiri", "Lights")
        repeat(rounds) { round ->
            inputNanos = 0L
            app.nav.root(Route.Home)
            delay(1_200)
            // 1. BottomBar, window root & rail recompositions while playing (2 s window).
            if (!app.playback.value.isPlaying) app.togglePlay()
            delay(600)
            val bar0 = countOf("bar")
            val root0 = countOf("shell.root")
            val rail0 = countOf("rail")
            delay(2_000)
            rate("bar playing", countOf("bar") - bar0, 2_000)
            rate("root playing", countOf("shell.root") - root0, 2_000)
            rate("rail playing", countOf("rail") - rail0, 2_000)
            // 2. Click an album card (writes libraryOpens): check root & bar recompositions on click.
            val card = targets.keys.filter { it.startsWith("item:") && ":album:" in it && (targets[it]?.top ?: -1f) > 0f }
                .sortedWith(compareBy({ targets[it]?.top ?: 0f }, { targets[it]?.left ?: 0f }))
                .firstOrNull()
            val rootClick0 = countOf("shell.root")
            val barClick0 = countOf("bar")
            val railClick0 = countOf("rail")
            phase("click.open")
            if (card != null) click(card, hoverMs = 0)
            delay(1_000)
            System.err.println("yoin.dev.latency: click.recomp root=${countOf("shell.root") - rootClick0} bar=${countOf("bar") - barClick0} rail=${countOf("rail") - railClick0}")
            phase("click.back")
            click(first("back"))
            delay(1_000)
            // 3. Instant local Search: stamp input and set query as typing does.
            val q = queries[round % queries.size]
            phase("search.instant")
            SwingUtilities.invokeLater {
                input("search", System.currentTimeMillis())
                app.search(q)
            }
            delay(800)
            app.searchQuery = ""
            app.nav.root(Route.Home)
            delay(600)
            System.err.println("yoin.dev.latency: round ${round + 1} done")
        }
        System.err.println("yoin.dev.latency: autopilot done")
        if (parts.contains("quit")) {
            delay(500)
            app.shutdown()
            kotlin.system.exitProcess(0)
        }
    }

    private fun component(xPx: Float, yPx: Float): Pair<java.awt.Component, java.awt.Point>? {
        val w = window ?: return null
        val scale = w.graphicsConfiguration?.defaultTransform?.scaleX ?: 2.0
        val root = (w as? javax.swing.RootPaneContainer)?.contentPane ?: return null
        val x = (xPx / scale).toInt()
        val y = (yPx / scale).toInt()
        val c = SwingUtilities.getDeepestComponentAt(root, x, y) ?: return null
        return c to SwingUtilities.convertPoint(root, x, y, c)
    }

    private fun post(at: Pair<java.awt.Component, java.awt.Point>, id: Int, mods: Int, count: Int, button: Int = MouseEvent.NOBUTTON) {
        val (c, p) = at
        Toolkit.getDefaultToolkit().systemEventQueue.postEvent(MouseEvent(c, id, System.currentTimeMillis(), mods, p.x, p.y, count, false, button))
    }

    /** The pointer to a fraction of the window (no input stamp: a plain move). */
    private fun moveTo(fx: Float, fy: Float) {
        val w = window ?: return
        val scale = w.graphicsConfiguration?.defaultTransform?.scaleX ?: 2.0
        val root = (w as? javax.swing.RootPaneContainer)?.contentPane ?: return
        val at = component((root.width * fx * scale).toFloat(), (root.height * fy * scale).toFloat()) ?: return
        post(at, MouseEvent.MOUSE_MOVED, 0, 0)
    }

    /** The pointer onto [name]'s centre, stamped as an input (a hover is the interaction). */
    private fun hover(name: String) {
        val b = targets[name] ?: return
        val at = component(b.center.x, b.center.y) ?: return
        input("hover", System.currentTimeMillis())
        post(at, MouseEvent.MOUSE_MOVED, 0, 0)
    }

    /** Press at [fx] across [name] (mid height), hold [holdMs], release. */
    private suspend fun press(name: String, fx: Float, holdMs: Long, button: Int = 1) {
        val b = targets[name] ?: run { System.err.println("yoin.dev.latency: no target $name"); return }
        val at = component(b.left + b.width * fx, b.center.y) ?: return
        val (down, btn) = if (button == 3) InputEvent.BUTTON3_DOWN_MASK to MouseEvent.BUTTON3 else InputEvent.BUTTON1_DOWN_MASK to MouseEvent.BUTTON1
        post(at, MouseEvent.MOUSE_MOVED, 0, 0)
        delay(120)
        ring = Offset(b.left + b.width * fx, b.center.y) to System.nanoTime()
        post(at, MouseEvent.MOUSE_PRESSED, down, 1, btn)
        delay(holdMs)
        post(at, MouseEvent.MOUSE_RELEASED, 0, 1, btn)
        post(at, MouseEvent.MOUSE_CLICKED, 0, 1, btn)
    }

    /** Press at [fx] across [name], then [steps] moves of [stepPx] (window px, each stamped), then release. */
    private suspend fun drag(name: String, fx: Float, steps: Int, stepPx: Int) {
        val b = targets[name] ?: run { System.err.println("yoin.dev.latency: no target $name"); return }
        val x0 = b.left + b.width * fx
        val start = component(x0, b.center.y) ?: return
        post(start, MouseEvent.MOUSE_MOVED, 0, 0)
        delay(120)
        post(start, MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, 1, MouseEvent.BUTTON1)
        delay(150)
        for (s in 1..steps) {
            val at = component(x0 + s * stepPx, b.center.y) ?: return
            input("drag", System.currentTimeMillis())
            post(at, MouseEvent.MOUSE_DRAGGED, InputEvent.BUTTON1_DOWN_MASK, 0, MouseEvent.NOBUTTON)
            delay(120)
        }
        val end = component(x0 + steps * stepPx, b.center.y) ?: return
        post(end, MouseEvent.MOUSE_RELEASED, 0, 1, MouseEvent.BUTTON1)
    }

    /** Hover ([hoverMs] before the press), then press and (a mouse click's usual 90 ms later) release at [name]'s centre. */
    private suspend fun click(name: String, hoverMs: Long = 150) {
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
        delay(hoverMs.coerceAtLeast(16))
        ring = b.center to System.nanoTime()
        post(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, 1)
        delay(90)
        post(MouseEvent.MOUSE_RELEASED, 0, 1)
        post(MouseEvent.MOUSE_CLICKED, 0, 1)
    }

    /** A key press through the window's AWT shortcut handler (the path a real key takes when the window has focus). */
    private fun key(code: Int, ch: Char, app: YoinApp, mods: Int = 0) {
        val w = window ?: return
        SwingUtilities.invokeLater {
            val e = KeyEvent(w, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), mods, code, ch)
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

/**
 * Marks [slot] with a value read **while drawing** ([value], e.g. a scroll offset): the mark redraws whenever it
 * changes, so a scroll that moves content without recomposing is still timed; the scripted run reads the last value.
 */
fun Modifier.latencyLive(slot: String, value: () -> Any?): Modifier =
    if (!LatencyProbe.enabled) {
        this
    } else {
        this.drawWithContent {
            drawContent()
            val v = value().toString()
            LatencyProbe.note(slot, v)
            LatencyProbe.drawn(slot, v, 1f, true)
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
