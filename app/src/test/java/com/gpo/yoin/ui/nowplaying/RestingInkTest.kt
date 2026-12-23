@file:OptIn(InternalComposeTracingApi::class)

package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.SideEffect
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

    /** A room of one plain cover colour. */
    private fun room(cover: Int, width: Int, height: Int, colors: ColorScheme = scheme): RestingRoom {
        val field = requireNotNull(buildCoverField(IntArray(24 * 24) { cover }, 24, 24))
        val wash = restWashColors(field, dark = true, fallback = emptyList(), aura = colors.primary)
        return RestingRoom(
            top = colors.surfaceContainer.toArgb(),
            bottom = colors.background.toArgb(),
            k1 = wash.k1.toArgb(),
            k2 = wash.k2.toArgb(),
            k3 = wash.k3.toArgb(),
            width = width,
            height = height,
        )
    }

    private fun grey(level: Double): List<Rgb> = listOf(doubleArrayOf(level, level, level))

    // The wide forms' places (48ths of the window), as the player lays them out.
    private val wide = listOf(914 to 411, 1280 to 800, 832 to 750)
    private val artistCells = IntRect(0, 33, 7, 37)
    private val lyricCells = IntRect(19, 6, 48, 40)
    private val leadCells = lyricCells.copy(bottom = 23)

    @Test
    fun should_keepTheColour_when_theTextReadsAlready() {
        assertEquals(0f, restingShift(quiet, grey(0.1), RestingTextContrast), 0f)
        assertEquals(0f, restingTitleShift(title, quiet, 0f, grey(0.1)), 0f)
        assertArrayEquals(quiet, shifted(quiet, 0f), 0.0)
    }

    @Test
    fun should_goTowardWhiteByTheLeastThatReads_when_theRoomIsALittlePale() {
        val ground = grey(0.42)
        val shift = restingShift(quiet, ground, RestingTextContrast)
        assertTrue("shift $shift", shift > 0f && shift < 1f)
        assertEquals(RestingTextContrast, worstContrast(shifted(quiet, shift), ground), 0.02)
    }

    @Test
    fun should_goTowardBlack_when_whiteCannotReadThere() {
        val ground = grey(0.70)
        val shift = restingShift(quiet, ground, RestingTextContrast)
        assertTrue("shift $shift", shift < 0f)
        assertEquals(RestingTextContrast, worstContrast(shifted(quiet, shift), ground), 0.02)
    }

    @Test
    fun should_keepTheTitleOnTheArtistsSideAndNoFainter_when_theArtistMoves() {
        for (level in listOf(0.40, 0.45, 0.55, 0.70, 0.85)) {
            val ground = grey(level)
            val artist = restingShift(quiet, ground, RestingTextContrast)
            val name = restingTitleShift(title, quiet, artist, ground)
            assertTrue("$level: $artist / $name", artist == 0f || name * artist >= 0f)
            assertTrue(
                "$level",
                worstContrast(shifted(title, name), ground) >= worstContrast(shifted(quiet, artist), ground) - 0.02,
            )
        }
    }

    @Test
    fun should_readTheArtist_when_anyCoverFillsAWideWindow() {
        for ((w, h) in wide) for (cover in Covers) {
            val ground = room(cover, w, h).behind(artistCells)
            val shift = restingShift(quiet, ground, RestingTextContrast)
            val got = worstContrast(shifted(quiet, shift), ground)
            assertTrue("${w}x$h ${cover.toUInt().toString(16)}: $got", got >= RestingTextContrast - 0.02)
        }
    }

    @Test
    fun should_leaveTheLyricsAlone_when_theCoverIsDark() {
        for ((w, h) in wide) for (cover in listOf(0xFF000000.toInt(), 0xFF1B1F2A.toInt(), 0xFF3A2430.toInt())) {
            val room = room(cover, w, h)
            assertEquals("${w}x$h", 0, restingLyricSide(quiet, room.behind(lyricCells), room.behind(leadCells)))
        }
    }

    @Test
    fun should_keepTheFadeAndTheLeadOfTheCurrentLine_when_theRoomIsPale() {
        for ((w, h) in wide) {
            val room = room(0xFFFFFFFF.toInt(), w, h)
            val side = restingLyricSide(quiet, room.behind(lyricCells), room.behind(leadCells))
            assertEquals("${w}x$h", -1, side)
            val row = room.behind(IntRect(20, 20, 32, 22))
            val middle = listOf(DoubleArray(3) { c -> row.sumOf { it[c] } / row.size })
            fun shown(fade: Float) = restingFadedLine(quiet, room.behind(lyricCells), row, side, fade).let {
                worstContrast(argbToRgb(it.color.toArgb()), middle, it.alpha.toDouble())
            }
            // (never under a dark cover's, and over it by no more than a step of the ink)
            assertTrue("${shown(0.62f)}", shown(0.62f) in 3.15..3.6)
            assertTrue("${shown(0.5f)}", shown(0.5f) in 2.5..2.85)
            assertTrue("${shown(0.4f)}", shown(0.4f) in 1.95..2.35)
            val sung = worstContrast(argbToRgb(restingCurrentLine(current, row, side).toArgb()), row)
            assertTrue("${w}x$h: $sung", sung >= 4.45)
        }
    }

    /** The top row's place: over the lyrics' column alone in the dense form (with the tabs in it), else the whole width. */
    private fun RestingRoom.bar() = if (height < 480) IntRect(19, 1, 48, 6) else IntRect(1, 1, 47, 4)

    private fun barShift(room: RestingRoom, side: Int) =
        restingRoomShift(title, quiet, current, room.behind(room.bar()), side, RestingLargeContrast)

    @Test
    fun should_leaveTheTopRowAlone_when_theCoverIsDark() {
        for ((w, h) in wide) for (cover in listOf(0xFF000000.toInt(), 0xFF1B1F2A.toInt(), 0xFF3A2430.toInt())) {
            assertEquals("${w}x$h", RoomShift(), barShift(room(cover, w, h), side = 0))
        }
    }

    @Test
    fun should_takeTheWholeTopRowToTheLyricsSide_when_theRoomIsPale() {
        for ((w, h) in wide) {
            val room = room(0xFFFFFFFF.toInt(), w, h)
            val ground = room.behind(room.bar())
            val shift = barShift(room, side = -1)
            assertTrue("$shift", shift.strong < 0f && shift.quiet < 0f && shift.accent < 0f)
            val chosen = shifted(title, shift.strong)
            assertTrue("name", worstContrast(chosen, ground) >= RestingTextContrast)
            assertTrue("label", worstContrast(shifted(quiet, shift.quiet), ground) >= RestingTextContrast - 0.02)
            if (h < 480) assertTrue("tabs", worstContrast(chosen, ground, shift.rest.toDouble()) >= RestingTextContrast - 0.02)
        }
    }

    @Test
    fun should_keepTheChosenTabAheadOfTheOthers_when_theRowTurns() {
        for ((w, h) in wide) for (cover in Covers) {
            val room = room(cover, w, h)
            val ground = room.behind(room.bar())
            val shift = barShift(room, restingLyricSide(quiet, room.behind(lyricCells), room.behind(leadCells)))
            if (shift.turned == 0f) continue
            val chosen = shifted(title, shift.strong)
            val lead = worstContrast(chosen, ground) / worstContrast(chosen, ground, shift.rest.toDouble())
            assertTrue("${w}x$h ${cover.toUInt().toString(16)}: $lead", lead >= 1.45)
        }
    }

    @Test
    fun should_turnAwayFromTheLyricsSide_when_itCannotBeReadThere() {
        val shift = restingRoomShift(title, quiet, current, grey(0.30), lyricSide = -1, quietReads = RestingTextContrast)
        assertTrue("$shift", shift.strong >= 0f && shift.quiet >= 0f)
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
                        RestingInkRegion(column = column, spot = column) {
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
        assertTrue("dark ink on a pale room", pale.luminance() < 0.1f)
        // (at most the frame it is placed in, never a crossing at the start)
        assertTrue("${shown.size}", shown.distinct().size <= 2)

        shown.clear()
        rule.runOnIdle { host.room = room(0xFF000000.toInt(), 1280, 800) }
        frames(120)
        assertEquals("its own colour again, exactly", scheme.onSurfaceVariant, shown.last())
        assertTrue("it crosses over: ${shown.distinct().size}", shown.distinct().size > 4)
    }

    @Test
    @Config(qualifiers = "w914dp-h411dp-land-night")
    fun should_matchThePaintedRoom_when_readBehindTheText() {
        val cover = 0xFFF3E3CF.toInt()
        val field = requireNotNull(buildCoverField(IntArray(24 * 24) { cover }, 24, 24))
        rule.setContent {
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
                    ),
                )
            }
        }
        val painted = rule.onRoot().captureToImage().asAndroidBitmap()
        val room = room(cover, painted.width, painted.height)
        for (ix in 1..9) for (iy in 1..9) {
            val x = ix / 10f
            val y = iy / 10f
            val want = argbToRgb(painted.getPixel((x * painted.width).toInt(), (y * painted.height).toInt()))
            val got = room.at(x, y)
            for (c in 0..2) assertTrue("($x, $y) $c: ${got[c]} / ${want[c]}", abs(got[c] - want[c]) < 0.012)
        }
    }

    private companion object {
        /** Rows entering the list on that way, composed once each. */
        const val NewRows = 6

        val Covers = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFFF3E3CF.toInt(), 0xFFC9DCE8.toInt(), 0xFF808080.toInt(), 0xFF1B1F2A.toInt(),
            0xFFFF7A00.toInt(), 0xFFFFEB3B.toInt(), 0xFF00E676.toInt(), 0xFF2979FF.toInt(), 0xFFE0115F.toInt(),
        )
    }
}
