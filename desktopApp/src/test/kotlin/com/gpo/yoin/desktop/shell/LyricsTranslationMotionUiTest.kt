@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.gpo.yoin.desktop.shell

import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.ported.component.LyricsTags
import com.gpo.yoin.desktop.theme.ReduceMotion
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred

/**
 * YOI-250, opening and closing the translation in Focus (the panel has the same list), read frame by frame: the line being sung stays
 * within a pixel, its neighbours make room in one movement (never back and forth, never two at once), nothing re-wraps;
 * the same while the song moves on, with words that arrive late and when it is turned round halfway.
 */
class LyricsTranslationMotionUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots")
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        ReduceMotion.setForTest(false)
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
    }

    @AfterTest
    fun tearDown() {
        ReduceMotion.setForTest(false)
        Locale.setDefault(savedLocale)
    }

    /** One frame: each line's top and height in px, by index. */
    private class Frame(val lines: Map<Int, Pair<Float, Float>>)

    private class Film(private val w: RoomsAndFocusStage.Window, private val dir: File?) {
        val frames = mutableListOf<Frame>()

        fun run(count: Int, each: (Int) -> Unit = {}) = repeat(count) { i ->
            each(i)
            w.test.mainClock.advanceTimeByFrame()
            frames += Frame(w.lines())
            dir?.let { ImageIO.write(w.image(), "png", File(it.apply { mkdirs() }, "%03d.png".format(frames.size - 1))) }
        }

        fun top(line: Int) = frames.mapNotNull { it.lines[line]?.first }

        fun log(name: String, sung: Int) {
            val y = top(sung)
            println("MOTION $name sung line $sung: moved ${y.max() - y.min()} px over ${y.size} frames: " + y.take(45).joinToString(" ") { "%.1f".format(it) })
        }
    }

    private fun RoomsAndFocusStage.Window.film(name: String) = Film(this, File(shots, "motion-$name").takeIf { System.getProperty("yoin.shots") != null && name in RECORDED })

    private fun focus(name: String, gate: CompletableDeferred<Unit>? = null, w: Int = 1440, h: Int = 900, steps: RoomsAndFocusStage.Window.(Film) -> Unit) {
        RoomsAndFocusStage().use { stage ->
            stage.run(stage.app(words = RoomsAndFocusStage.Words(RoomsAndFocusStage.LINES, gate)), w, h, dark = true, scale = 1f) {
                app.focusMode = true
                until("the lines") { exists(LyricsTags.line(4)) }
                settle(1_200)
                steps(film(name))
            }
        }
    }

    private fun YoinApp.show(on: Boolean) {
        lyricTools.showTranslation = on
    }

    private fun Film.still(name: String, line: Int) {
        log(name, line)
        val y = top(line)
        assertTrue(y.max() - y.min() <= 1f, "$name: the sung line moved ${y.max() - y.min()} px")
    }

    /** Every other line goes one way only and ends where it stays (no overshoot back, no second move). */
    private fun Film.oneMovement(name: String, lines: IntRange) = lines.forEach { l ->
        val y = top(l)
        if (y.size < 2) return@forEach
        val way = y.last() - y.first()
        y.zipWithNext { a, b -> b - a }.forEachIndexed { i, step -> assertTrue(step * way >= 0f || abs(step) <= 1f, "$name: line $l turned back at frame $i by $step px") }
    }

    /** The translation fetched once and hidden again. */
    private fun RoomsAndFocusStage.Window.fetched() {
        app.translateLyrics()
        until("the translation") { app.lyricTools.translated && app.showTranslation }
        settle(1_200)
        app.show(false)
        settle(1_200)
    }

    @Test
    fun opensAndClosesAroundTheSungLine() = focus("open") { film ->
        fetched()
        app.show(true)
        film.run(45)
        film.still("open", 4)
        film.oneMovement("open", 1..9)
        val closing = film("close")
        app.show(false)
        closing.run(45)
        closing.still("close", 4)
        closing.oneMovement("close", 1..9)
    }

    @Test
    fun wordsThatArriveLateUnrollWhereTheyBelong() {
        val gate = CompletableDeferred<Unit>()
        focus("late", gate) { film ->
            app.translateLyrics()
            film.run(6)
            gate.complete(Unit)
            until("the words") { film.run(1); app.showTranslation }
            film.run(45)
            film.still("late", 4)
            film.oneMovement("late", 1..9)
        }
    }

    @Test
    fun turnedRoundHalfway() = focus("turned") { film ->
        fetched()
        app.show(true)
        film.run(6)
        app.show(false)
        film.run(5)
        app.show(true)
        film.run(45)
        film.still("turned", 4)
    }

    @Test
    fun theSongMovesOnWhileItOpens() = focus("moveson") { film ->
        fetched()
        app.show(true)
        film.run(50) { if (it == 5) app.player.seekTo(27_000) }
        film.log("moveson line 4", 4)
        film.log("moveson line 5", 5)
        // No frame jumps: what a line does between two frames changes little from frame to frame.
        for (l in 3..7) {
            val step = film.top(l).zipWithNext { a, b -> b - a }
            step.zipWithNext { a, b -> b - a }.forEachIndexed { i, d -> assertTrue(abs(d) <= 14f, "line $l jerks by $d px at frame $i: $step") }
        }
    }
}

/** Each composed lyric line's top and height in px. */
internal fun RoomsAndFocusStage.Window.lines(): Map<Int, Pair<Float, Float>> = (0 until RoomsAndFocusStage.LINES.size).mapNotNull { i ->
    place(LyricsTags.line(i))?.let { i to it }
}.toMap()

private val RECORDED = setOf("open", "close", "late", "turned", "moveson")
