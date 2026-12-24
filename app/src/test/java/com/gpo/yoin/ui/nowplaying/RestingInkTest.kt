@file:OptIn(InternalComposeTracingApi::class)

package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.nowplaying.focusink.Rgb
import com.gpo.yoin.ui.nowplaying.focusink.argbToRgb
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The resting player's ink over the dark room (RestingInk.kt). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RestingInkTest {

    @get:Rule
    val rule = createComposeRule()

    private val scheme = ExpressiveColorSchemeFactory.fromSeed(0xFF6750A4.toInt(), isDark = true)
    private val quiet = argbToRgb(scheme.onSurfaceVariant.toArgb())
    private val title = argbToRgb(scheme.onSurface.toArgb())
    private val current = argbToRgb(scheme.primary.toArgb())

    private fun fieldOf(cover: Int): CoverField =
        requireNotNull(buildCoverField(IntArray(24 * 24) { cover }, 24, 24))

    /** A room of one plain cover colour. */
    private fun room(cover: Int, width: Int, height: Int, colors: ColorScheme = scheme): RestingRoom =
        restWashColors(fieldOf(cover), dark = true, fallback = emptyList(), aura = colors.primary)
            .room(colors.surfaceContainer, colors.background, width, height)

    private fun grey(level: Double): List<Rgb> = listOf(doubleArrayOf(level, level, level))

    // The two-column forms' places (48ths of the window), as the player lays them out.
    private val wide = listOf(914 to 411, 1280 to 800, 832 to 750)
    private val artistCells = IntRect(0, 33, 7, 37)
    private val lyricCells = IntRect(19, 6, 48, 40)

    /** The top row's place: over the lyrics' column alone in the dense form (with the tabs in it), else the whole width. */
    private fun RestingRoom.bar() = if (height < 480) IntRect(19, 1, 48, 6) else IntRect(1, 1, 47, 4)

    private fun everyRoom(covers: IntArray, check: (String, RestingRoom) -> Unit) {
        for ((w, h) in wide) for (cover in covers) check("${w}x$h ${cover.toUInt().toString(16)}", room(cover, w, h))
    }

    @Test
    fun should_keepTheColour_when_theTextReadsAlready() {
        assertEquals(0f, restingShift(quiet, grey(0.1), RestingTextContrast), 0f)
        assertArrayEquals(quiet, whitened(quiet, 0f), 0.0)
    }

    @Test
    fun should_goTowardWhiteByTheLeastThatReads_when_theRoomIsALittlePale() {
        val ground = grey(0.42)
        val shift = restingShift(quiet, ground, RestingTextContrast)
        assertTrue("shift $shift", shift > 0f && shift < 1f)
        assertEquals(RestingTextContrast, worstContrast(whitened(quiet, shift), ground), 0.02)
    }

    @Test
    fun should_beWhite_when_nothingReadsThere() {
        assertEquals(1f, restingShift(quiet, grey(0.70), RestingTextContrast), 0f)
    }

    @Test
    fun should_letWhiteReadOnThePalestSpotAndNoMore_when_theRoomIsTooPale() {
        everyRoom(Covers) { name, room ->
            val worst = (0..40).minOf { x ->
                (0..40).minOf { y -> worstContrast(White, listOf(room.at(x / 40f, y / 40f))) }
            }
            assertTrue("$name: $worst", worst >= RestingTextContrast - 0.02)
            if (room.light < 1f) assertEquals("$name at ${room.light}", RestingTextContrast, worst, 0.02)
        }
        assertTrue("white", room(0xFFFFFFFF.toInt(), 1280, 800).light in 0.4f..0.6f)
        assertTrue("grey", room(0xFF808080.toInt(), 1280, 800).light in 0.65f..0.85f)
    }

    @Test
    fun should_leaveTheRoomAndItsTextAlone_when_theCoverIsDark() {
        everyRoom(DarkCovers) { name, room ->
            assertEquals(name, 1f, room.light, 0f)
            assertEquals(name, 0f, restingShift(quiet, room.behind(artistCells), RestingTextContrast), 0f)
            for (cells in listOf(room.bar(), lyricCells)) {
                assertEquals(name, RoomShift(), restingRoomShift(title, quiet, current, room.behind(cells)))
            }
        }
    }

    @Test
    fun should_readEveryTextAndNeverDarkenOne_when_anyCoverFillsAWideWindow() {
        fun check(name: String, ink: Rgb, shift: Float, ground: List<Rgb>, target: Double) {
            val shown = whitened(ink, shift)
            assertTrue("$name goes toward white", ink.indices.all { shown[it] >= ink[it] })
            val got = worstContrast(shown, ground)
            assertTrue("$name: $got", got >= target - 0.02)
        }
        everyRoom(Covers) { name, room ->
            val left = room.behind(artistCells)
            check("$name artist", quiet, restingShift(quiet, left, RestingTextContrast), left, RestingTextContrast)
            for (cells in listOf(room.bar(), lyricCells)) {
                val ground = room.behind(cells)
                val shift = restingRoomShift(title, quiet, current, ground)
                check("$name strong", title, shift.strong, ground, RestingTextContrast)
                // (where the region keeps its inks, the quiet one is the scheme's own choice, as on a dark cover)
                check("$name quiet", quiet, shift.quiet, ground, if (shift.turned > 0f) RestingTextContrast else RestingLargeContrast)
                check("$name accent", current, shift.accent, ground, if (shift.turned > 0f) RestingTextContrast else RestingLargeContrast)
                check("$name lines", quiet, shift.lines, ground, RestingLargeContrast)
            }
        }
    }

    @Test
    fun should_keepTheTitleNoFainterThanTheArtist_when_bothGoTowardWhite() {
        for (level in listOf(0.1, 0.35, 0.40, 0.46, 0.55)) {
            val ground = grey(level)
            fun shown(ink: Rgb) = worstContrast(whitened(ink, restingShift(ink, ground, RestingTextContrast)), ground)
            assertTrue("$level", shown(title) >= shown(quiet) - 0.02)
        }
    }

    @Test
    fun should_keepTheFadeAndTheLeadOfTheCurrentLine_when_theRoomIsPale() {
        for ((w, h) in wide) {
            val room = room(0xFFFFFFFF.toInt(), w, h)
            val ink = whitened(quiet, restingShift(quiet, room.behind(lyricCells), RestingLargeContrast))
            val row = room.behind(IntRect(20, 20, 32, 22))
            val middle = listOf(DoubleArray(3) { c -> row.sumOf { it[c] } / row.size })
            fun shown(fade: Float) = worstContrast(ink, middle, restingLineStrength(ink, row, fade).toDouble())
            // (never under a dark cover's, and over it by no more than a step of the ink)
            assertTrue("${shown(0.62f)}", shown(0.62f) in 2.95..3.6)
            assertTrue("${shown(0.5f)}", shown(0.5f) in 2.5..2.85)
            assertTrue("${shown(0.4f)}", shown(0.4f) in 1.95..2.35)
            val sung = worstContrast(restingCurrentLine(current, row), row)
            assertTrue("${w}x$h: $sung", sung >= RestingTextContrast - 0.02)
        }
    }

    @Test
    fun should_keepTheChosenTabAheadOfTheOthers_when_theRowGoesTowardWhite() {
        everyRoom(Covers) { name, room ->
            val ground = room.behind(room.bar())
            val shift = restingRoomShift(title, quiet, current, ground)
            if (shift.turned == 0f) return@everyRoom
            val chosen = whitened(title, shift.strong)
            val others = worstContrast(chosen, ground, shift.rest.toDouble())
            assertTrue("$name: $others", others >= RestingLargeContrast - 0.02)
            assertTrue(name, worstContrast(chosen, ground) / others >= 1.45)
        }
    }

    /** A list slowly scrolled by a finger: rows composed again on the way (YOI-160's tracer). */
    private fun rowsRecomposedWhileScrolling(cover: Int): Pair<Int, Int> {
        var rows = 0
        var tracing = false
        Composer.setTracer(
            object : CompositionTracer {
                override fun isTraceInProgress() = tracing

                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    if (".LyricRow " in info) rows++
                }

                override fun traceEventEnd() = Unit
            },
        )
        val host = RestingInkHost()
        host.room = room(cover, 1280, 800)
        var placed: InkSpot? = null
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalRestingInk provides host) {
                    val column = rememberInkSpot()
                    placed = column
                    Box(Modifier.fillMaxSize().restingInkBox(host).inkSpot(column, host)) {
                        RestingInkRegion(column) {
                            LyricsFullscreenPane(
                                lyrics = List(60) { LyricLine(startMs = it * 4_000L, text = "Line number $it") },
                                positionMs = { 9_000L },
                                loading = false,
                                showTranslation = false,
                                autoScrollEnabled = false,
                                recenterRequestKey = 0,
                                onUserScroll = {},
                                onSeekToMs = {},
                                modifier = Modifier.testTag("lyrics"),
                            )
                        }
                    }
                }
            }
        }
        fun frame() {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        repeat(180) { frame() }
        assertTrue("the list has its place", placed?.cells != null)
        // Half a row a second or so: every line crosses cell after cell, no new one comes near the current.
        val lyrics = rule.onNodeWithTag("lyrics")
        lyrics.performTouchInput {
            down(center)
            moveBy(Offset(0f, -viewConfiguration.touchSlop - 1f))
        }
        repeat(60) { frame() }
        rows = 0
        tracing = true
        val frames = 60
        repeat(frames) {
            lyrics.performTouchInput { moveBy(Offset(0f, -2f)) }
            frame()
        }
        tracing = false
        lyrics.performTouchInput { up() }
        return rows to frames
    }

    @After
    fun stopTracing() = Composer.setTracer(null)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun should_composeNoRowForItsInk_when_scrolledOverAnOrdinaryRoom() {
        val (rows, _) = rowsRecomposedWhileScrolling(0xFF1B1F2A.toInt())
        assertTrue("$rows rows", rows <= NewRows)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-mdpi")
    fun should_composeARowOnlyWhenItsInkChanges_when_scrolledOverAPaleRoom() {
        val (rows, frames) = rowsRecomposedWhileScrolling(0xFFFFFFFF.toInt())
        // (each of the 14 rows on screen takes a step or two, and the current line glides through its own)
        assertTrue("$rows rows in $frames frames", rows <= NewRows + 30)
    }

    @Test
    fun should_startInItsInkAndCrossOver_when_theSongChanges() {
        val host = RestingInkHost()
        val shown = mutableListOf<Color>()
        rule.mainClock.autoAdvance = false
        host.room = room(0xFFFFFFFF.toInt(), 1280, 800)
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalRestingInk provides host) {
                    Box(Modifier.fillMaxSize().restingInkBox(host)) {
                        val spot = rememberInkSpot()
                        val ink = rememberRestingInk(spot, scheme.onSurfaceVariant)
                        SideEffect { if (spot.cells != null) shown += ink }
                        Box(Modifier.align(Alignment.TopEnd).size(40.dp).inkSpot(spot, host))
                    }
                }
            }
        }
        fun frames(count: Int) = repeat(count) {
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        frames(6)
        val pale = shown.last()
        assertTrue("a paler ink on a pale room", pale.luminance() > scheme.onSurfaceVariant.luminance())
        // (at most the frame it is placed in, never a crossing at the start)
        assertTrue("${shown.size}", shown.distinct().size <= 2)

        shown.clear()
        rule.runOnIdle { host.room = room(0xFF000000.toInt(), 1280, 800) }
        frames(120)
        assertEquals("its own colour again, exactly", scheme.onSurfaceVariant, shown.last())
        assertTrue("it crosses over: ${shown.distinct().size}", shown.distinct().size > 4)
    }

    /** The background as painted for [cover] (a state: the song may change). */
    private fun showRoom(forText: () -> Boolean = { true }, cover: () -> Int) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val shown = cover()
            val field = remember(shown) { fieldOf(shown) }
            YoinTheme {
                Box(
                    Modifier.fillMaxSize().nowPlayingAuroraBackground(
                        background = scheme.background,
                        darkTop = scheme.surfaceContainer,
                        accentColors = listOf(scheme.primary, scheme.secondary, scheme.tertiary),
                        neighbourTop = scheme.secondaryContainer,
                        neighbourBottom = scheme.tertiaryContainer,
                        auroraActive = false,
                        pulseTrigger = null,
                        isPlaying = false,
                        pressActive = false,
                        gatherFocalRoot = { null },
                        burstFocalRoot = null,
                        coverField = field,
                        lightsForText = forText(),
                    ),
                )
            }
        }
        rule.mainClock.advanceTimeByFrame()
    }

    /** Past a song change's flow. */
    private fun settle() = repeat(3) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000L)
    }

    private fun painted(): Bitmap = rule.onRoot().captureToImage().asAndroidBitmap()

    private fun Bitmap.at(x: Float, y: Float): Rgb = argbToRgb(getPixel((x * width).toInt(), (y * height).toInt()))

    @Test
    @Config(qualifiers = "w914dp-h411dp-land-night")
    fun should_matchThePaintedRoom_when_readBehindTheText() {
        var cover by mutableIntStateOf(Covers.first())
        showRoom { cover }
        for (next in Covers) {
            rule.runOnIdle { cover = next }
            settle()
            val painted = painted()
            val room = room(next, painted.width, painted.height)
            for (ix in 1..9) for (iy in 1..9) {
                val x = ix / 10f
                val y = iy / 10f
                val want = painted.at(x, y)
                val got = room.at(x, y)
                for (c in 0..2) {
                    // (four lights laid one over another, each rounded to a 255th)
                    assertTrue(
                        "${next.toUInt().toString(16)} ($x, $y) $c: ${got[c]} / ${want[c]}",
                        abs(got[c] - want[c]) < 4.0 / 255,
                    )
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land-night")
    fun should_paintTheSamePixels_when_theCoverIsDark() {
        var cover by mutableIntStateOf(DarkCovers.first())
        var forText by mutableStateOf(false)
        showRoom(forText = { forText }) { cover }
        for (next in DarkCovers) {
            rule.runOnIdle {
                cover = next
                forText = false
            }
            settle()
            val plain = painted()
            rule.runOnIdle { forText = true }
            settle()
            assertTrue(next.toUInt().toString(16), plain.sameAs(painted()))
        }
    }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land-night")
    fun should_crossOverWithoutAJump_when_theSongChanges() {
        var cover by mutableIntStateOf(0xFFFFFFFF.toInt())
        showRoom { cover }
        settle()
        fun level() = painted().at(0.83f, 0.2f).average()
        val seen = mutableListOf(level())
        for (next in intArrayOf(0xFF1B1F2A.toInt(), 0xFFFFFFFF.toInt())) {
            rule.runOnIdle { cover = next }
            repeat(90) {
                rule.waitForIdle()
                rule.mainClock.advanceTimeByFrame()
                seen += level()
            }
        }
        val step = seen.zipWithNext { a, b -> abs(a - b) }.max()
        assertTrue("the room changes: ${seen.min()} to ${seen.max()}", seen.max() - seen.min() > 0.1)
        assertTrue("largest step $step", step < 0.03)
    }

    private companion object {
        /** Rows entering the list on that way, composed once each. */
        const val NewRows = 6

        val White: Rgb = doubleArrayOf(1.0, 1.0, 1.0)

        val DarkCovers = intArrayOf(0xFF000000.toInt(), 0xFF1B1F2A.toInt(), 0xFF3A2430.toInt())

        val Covers = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFF3E3CF.toInt(), 0xFFC9DCE8.toInt(), 0xFF808080.toInt(), 0xFF1B1F2A.toInt(),
            0xFFFF7A00.toInt(), 0xFFFFEB3B.toInt(), 0xFF00E676.toInt(), 0xFF2979FF.toInt(), 0xFFE0115F.toInt(),
        )
    }
}
