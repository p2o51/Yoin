package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkInteractions
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkParams
import com.gpo.yoin.ui.nowplaying.focusink.FocusLineMetric
import com.gpo.yoin.ui.nowplaying.focusink.FocusLineState
import com.gpo.yoin.ui.nowplaying.focusink.FocusLyricFrame
import com.gpo.yoin.ui.nowplaying.focusink.FocusSongClock
import com.gpo.yoin.ui.nowplaying.focusink.FocusSpineMinWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusTextMeasure
import com.gpo.yoin.ui.nowplaying.focusink.focusActiveSize
import com.gpo.yoin.ui.nowplaying.focusink.focusCoverGiving
import com.gpo.yoin.ui.nowplaying.focusink.focusLayoutLines
import com.gpo.yoin.ui.nowplaying.focusink.focusLineBox
import com.gpo.yoin.ui.nowplaying.focusink.focusLineRoom
import com.gpo.yoin.ui.nowplaying.focusink.focusLineStates
import com.gpo.yoin.ui.nowplaying.focusink.focusLyricCut
import com.gpo.yoin.ui.nowplaying.focusink.focusLyricTap
import com.gpo.yoin.ui.nowplaying.focusink.focusSeekLines
import com.gpo.yoin.ui.nowplaying.focusink.focusStageGeometry
import com.gpo.yoin.ui.nowplaying.focusink.focusWholeLines
import com.gpo.yoin.ui.nowplaying.focusink.focusWideLyricWidth
import com.gpo.yoin.ui.nowplaying.focusink.withRoom
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Device check of 554548bdc (1600 × 1900 @ 380, ~673 × 800 dp): the ink lyric block ran over the
 * transport while it showed. Like on the phone, the lyrics must end above the PAUSE row while the
 * controls are visible. Composes the real layout with a stage host, takes what it reports (where the
 * transport starts, the title, the list's top) and runs the stage's own line layout against it, over a
 * stretch of the song with wrapping lines.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusInkTransportClearanceTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w673dp-h800dp")
    fun should_endTheInkLyricsAboveTheTransport_when_aNearSquareWindowShowsTheControls() {
        // the big-cover square (owner, round 6): its two lines may give way to the controls while they show
        check(673, 800, NowPlayingPresentation.Enlarged, enlarged = true, twoLinesWithControls = false)
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun should_endTheInkLyricsAboveTheTransport_when_aTabletInPortraitShowsTheControls() {
        check(800, 1280, NowPlayingPresentation.Enlarged, enlarged = true)
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun should_endTheInkLyricsAboveTheTransport_when_aPhoneShowsTheControls() {
        check(411, 914, NowPlayingPresentation.Phone, enlarged = false)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun should_keepTheCurrentLineWhole_when_aSmallPhone() = checkCurrentLine(360, 640, NowPlayingPresentation.Phone)

    @Test
    @Config(qualifiers = "w411dp-h914dp")
    fun should_keepTheCurrentLineWhole_when_aPhone() = checkCurrentLine(411, 914, NowPlayingPresentation.Phone)

    @Test
    @Config(qualifiers = "w448dp-h997dp")
    fun should_keepTheCurrentLineWhole_when_aLargePhone() = checkCurrentLine(448, 997, NowPlayingPresentation.Phone)

    @Test
    @Config(qualifiers = "w417dp-h800dp")
    fun should_keepTheCurrentLineWhole_when_aThirdOfATablet() = checkCurrentLine(417, 800, NowPlayingPresentation.Phone)

    @Test
    @Config(qualifiers = "w600dp-h960dp")
    fun should_keepTheCurrentLineWhole_when_aSmallTablet() = checkCurrentLine(600, 960, NowPlayingPresentation.Enlarged)

    @Test
    @Config(qualifiers = "w635dp-h800dp")
    fun should_keepTheCurrentLineWhole_when_halfATablet() = checkCurrentLine(635, 800, NowPlayingPresentation.Enlarged)

    @Test
    @Config(qualifiers = "w673dp-h800dp")
    fun should_keepTheCurrentLineWhole_when_aNearSquareWindow() = checkCurrentLine(673, 800, NowPlayingPresentation.Enlarged)

    @Test
    @Config(qualifiers = "w701dp-h841dp")
    fun should_keepTheCurrentLineWhole_when_aFoldable() = checkCurrentLine(701, 841, NowPlayingPresentation.Enlarged)

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun should_keepTheCurrentLineWhole_when_aTabletInPortrait() = checkCurrentLine(800, 1280, NowPlayingPresentation.Enlarged)

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun should_keepTheCurrentLineWhole_when_aSmallPhoneOnItsSide() = checkCurrentLine(640, 360, NowPlayingPresentation.Landscape)

    @Test
    @Config(qualifiers = "w914dp-h411dp-land")
    fun should_keepTheCurrentLineWhole_when_aPhoneOnItsSide() = checkCurrentLine(914, 411, NowPlayingPresentation.Landscape)

    @Test
    @Config(qualifiers = "w690dp-h720dp")
    fun should_keepTheCurrentLineWhole_when_aSquareWindow() = checkCurrentLine(690, 720, NowPlayingPresentation.DualPane)

    @Test
    @Config(qualifiers = "w841dp-h701dp-land")
    fun should_keepTheCurrentLineWhole_when_aFoldableOnItsSide() = checkCurrentLine(841, 701, NowPlayingPresentation.DualPane)

    @Test
    @Config(qualifiers = "w800dp-h840dp")
    fun should_keepTheCurrentLineWhole_when_twoThirdsOfATablet() = checkCurrentLine(800, 840, NowPlayingPresentation.DualPane)

    @Test
    @Config(qualifiers = "w921dp-h528dp-land")
    fun should_keepTheCurrentLineWhole_when_aDesktopWindow() = checkCurrentLine(921, 528, NowPlayingPresentation.DualPane)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun should_keepTheCurrentLineWhole_when_aTabletInLandscape() = checkCurrentLine(1280, 800, NowPlayingPresentation.DualPane)

    /**
     * Every row of the current line is whole, with long lines before and after it: over the title at ease, and
     * clear of the controls (and off the cover) while they show.
     */
    private fun checkCurrentLine(width: Int, height: Int, presentation: NowPlayingPresentation) {
        val (host, density) = compose(width, height, presentation, presentation == NowPlayingPresentation.Enlarged, longLines, bottomBar = if (width >= 600) 32.dp else 16.dp)
        val twoColumn = host.twoColumn
        val titleTop = host.titleTop / density
        val controls = checkNotNull(host.controlsRect)
        val inset = host.portraitInsetFraction * height
        val col = host.lyricColumn
        val columnWidth = if (twoColumn) focusWideLyricWidth(width.toFloat(), height.toFloat(), col.second) else col.second
        val typeColumn = host.lyricTypeColumn.takeIf { it.isFinite() } ?: columnWidth
        val size = focusActiveSize(
            typeColumn,
            portraitPhone = !twoColumn && width < FocusSpineMinWindow && height > width,
            twoColumnHeightDp = if (twoColumn) height.toFloat() else Float.NaN,
        ).toFloat()
        val laid = focusLayoutLines(longLines, columnWidth, size) { it.length * size * 0.5f }
        val metrics = laid.map { it.metric }
        // One left edge: the title starts where the lyrics do (a phone's lyrics stand 6 dp further out).
        if (!twoColumn) {
            val out = if (width < FocusSpineMinWindow && height > width) 6f else 0f
            assertEquals("$width x $height: the title on the lyrics' left edge", col.first + out, host.titleLeft / density, 1f)
        }
        val geo = focusStageGeometry(
            widthDp = width.toFloat(),
            heightDp = height.toFloat(),
            twoColumn = twoColumn,
            lyricLeftDp = col.first,
            lyricWidthDp = columnWidth,
            controlsTopDp = host.controlsTop / density,
            titleTopDp = titleTop,
            lyricsTopDp = host.lyricsTop / density,
            lyricsBottomDp = if (twoColumn) host.lyricsBottom / density else Float.NaN,
            appCoverRightDp = 0f,
            appCoverBottomDp = 0f,
            coverInsetDp = inset,
        )
        val clock = clockOf(longLines.size)
        if (!twoColumn) {
            assertNoSlicedLine("$width x $height", clock, metrics, geo.frame)
            assertNoSlicedLineWhileMoving("$width x $height", clock, metrics, geo.frame)
        } else {
            for (rows in listOf(1, 2, 3, 4)) {
                // (every line as long, and long ones among short ones)
                val row = metrics.minOf { it.heightDp }
                val tall = metrics.mapIndexed { i, m -> m.copy(heightDp = row * if (i % 3 == 1) 1 else rows) }
                assertColumnEndsBetweenLines("$width x $height, $rows rows", clock, tall, geo.frame, height.toFloat())
            }
            assertColumnEndsBetweenLines("$width x $height", clock, metrics, geo.frame, height.toFloat())
        }
        val pad = FocusInkParams.Pad.toFloat()
        for (shown in listOf(0f, 1f)) for (i in longLines.indices) {
            val t = i * 5.0 + 4.5
            val room = focusLineRoom(clock, metrics, geo.frame, t, shown)
            val line = focusLineStates(clock, metrics, geo.frame, t, controlsShown = shown).single { it.rel == 0 }
            val box = focusLineBox(line, metrics[i], geo.frame, density)
            val top = box[1] + pad
            val bottom = box[1] + box[3] - pad
            val what = "$width × $height, controls $shown, line $i (${laid[i].rows.size} rows, $top..$bottom)"
            assertEquals("$what is settled", 1f, line.cur, 0.001f)
            val right = geo.frame.lyricX + metrics[i].widthDp
            val overControls = geo.frame.lyricX < controls.right / density && right > controls.left / density &&
                top < controls.bottom / density && bottom > controls.top / density
            if (shown == 1f) assertFalse("$what runs into the controls ${controls.top / density}", overControls)
            assertTrue("$what passes the lyric area ${geo.frame.winBottom}", bottom <= geo.frame.winBottom)
            if (width == 701) assertTrue("$what: the lines have the window's width", laid[i].rows.size <= 2)
            assertEveryLineTakesItsTap(what, focusLineStates(clock, metrics, geo.frame, t, controlsShown = shown), metrics, geo.frame)
            if (twoColumn) continue
            if (shown == 1f) {
                // the lines round it are above the controls whole, or not there: never sliced through their glyphs
                val limit = geo.frame.row1 - FocusInkParams.LyricCutGap.toFloat()
                for (other in focusLineStates(clock, metrics, geo.frame, t, controlsShown = 1f)) {
                    if (other.rel == 0 || other.opacityIn < 0.01f) continue
                    val foot = other.y + metrics[other.index].heightDp * other.scale
                    assertTrue("$what: line ${other.index} shows (${other.opacityIn}) down to $foot, the controls' mask is at $limit", foot <= limit)
                }
            }
            val frame = geo.frame.withRoom(room)
            var y = top
            while (y <= bottom) {
                val a = focusLyricCut(y, frame)
                assertTrue("$what fades to $a at $y", a >= 0.84f)
                y += 1f
            }
            val foot = focusCoverGiving(geo.coverFull, inset, room.coverGive).let { it[1] + it[3] }
            assertTrue("$what runs onto the cover, whose foot is at $foot", top >= minOf(foot, geo.frame.winTop - room.coverGive) - 0.5f)
            assertTrue("$what starts in the leaving lines' fade (${frame.winTop})", top >= frame.winTop - 0.5f)
        }
    }

    /** A tap anywhere on a line in sight (any row, the column's far end, the gap to its neighbour) goes to that line. */
    private fun assertEveryLineTakesItsTap(what: String, lines: List<FocusLineState>, metrics: List<FocusLineMetric>, frame: FocusLyricFrame) {
        fun tap(x: Float, y: Float) = focusLyricTap(lines, metrics, frame, x, y) { it * 5_000L }
        fun foot(l: FocusLineState) = l.y + metrics[l.index].heightDp * l.scale
        fun seen(l: FocusLineState, y: Float) = l.opacityIn * l.edge * (1f - l.soak) * focusLyricCut(y, frame)
        val inSight = lines.filter { seen(it, it.y) > 0.5f }
        assertTrue("$what: the current line is in sight", inSight.any { it.rel == 0 })
        for (l in inSight) {
            var y = l.y + 0.5f
            while (y < foot(l) && seen(l, y) > 0.5f) {
                for (x in listOf(frame.lyricX - 8f, frame.lyricX + 2f, frame.lyricX + frame.lyricWidth / 2, frame.lyricX + frame.lyricWidth)) {
                    val hit = tap(x, y)
                    assertEquals("$what: a tap at $x, $y on line ${l.index}", l.index, hit?.line)
                    assertEquals(l.index * 5_000L, hit?.startMs)
                }
                y += 4f
            }
        }
        for ((a, b) in inSight.zipWithNext()) {
            val mid = (foot(a) + b.y) / 2
            if (seen(a, foot(a)) < 0.5f) continue
            assertEquals("$what: the gap under line ${a.index}", a.index, tap(frame.lyricX, mid - 0.5f)?.line)
            assertEquals("$what: the gap over line ${b.index}", b.index, tap(frame.lyricX, mid + 0.5f)?.line)
        }
        for (l in lines) if (seen(l, l.y) < 0.2f && seen(l, foot(l)) < 0.2f) {
            assertNotEquals("$what: line ${l.index} has faded", l.index, tap(frame.lyricX, (l.y + foot(l)) / 2)?.line)
        }
        assertEquals("$what: beside the column", null, tap(frame.lyricX + frame.lyricWidth + 20f, inSight.first().y + 4f))
    }

    /** The same while the next line comes up to be sung, frame by frame: it shows once it is off the keys, whole. */
    private fun assertNoSlicedLine(what: String, clock: FocusSongClock, metrics: List<FocusLineMetric>, frame: FocusLyricFrame) {
        val limit = frame.row1 - FocusInkParams.LyricCutGap.toFloat()
        val keys = frame.row1 - 2f
        for (tick in 0 until clock.lineCount * 5 * 30) {
            val t = tick / 30.0
            for (line in focusLineStates(clock, metrics, frame, t, controlsShown = 1f)) {
                if (line.exitOn || line.opacityIn < 0.02f) continue
                val foot = line.y + metrics[line.index].heightDp * line.scale
                assertTrue("$what at $t: line ${line.index} (${line.cur}) shows (${line.opacityIn}) down to $foot, past $limit", foot <= if (line.cur > 0f) keys else limit)
            }
        }
    }

    /**
     * The same while the lines glide to a tapped line or slide under a finger on the progress bar, the controls
     * coming in or going meanwhile: a line is whole or gone at the controls' edge, at every frame.
     */
    private fun assertNoSlicedLineWhileMoving(what: String, clock: FocusSongClock, metrics: List<FocusLineMetric>, frame: FocusLyricFrame) {
        val limit = frame.row1 - FocusInkParams.LyricCutGap.toFloat()
        val keys = frame.row1 - 2f
        // (a tall line with the controls up: the cover's foot gives way by this much)
        val give = metrics.indices.maxOf { focusLineRoom(clock, metrics, frame, clock.startSec(it) + 2.5, 1f).coverGive }
        fun check(at: String, lines: List<FocusLineState>, shown: Float) {
            for (l in lines) {
                if (!frame.topGone.isFinite() || l.rel == 0 || l.opacityIn * l.entryOp < 0.02f) continue
                assertTrue("$what, $at: line ${l.index} (${l.opacityIn}) runs onto the cover, ${l.y}", l.y >= frame.topGone - give - 0.5f || frame.edgeFade > 0f)
            }
            if (shown < 0.3f) return
            for (l in lines) {
                if (l.exitOn || l.opacityIn * l.entryOp < 0.02f) continue
                // (the line sung thins as it passes them, and is clear by the time they are in)
                if (l.cur > 0f && shown < 0.7f) continue
                val foot = l.y + metrics[l.index].heightDp * l.scale
                assertTrue("$what, $at, controls $shown: line ${l.index} (${l.cur}) shows (${l.opacityIn}) down to $foot, past $limit", foot <= if (l.cur > 0f) keys else limit)
            }
        }
        val from = 4
        val sung = clock.startSec(from) + 2.5
        for (rising in listOf(true, false)) for (to in listOf(from - 1, from + 1, from + 2, from + 3)) {
            fun shownAt(t: Double) = (t / 0.2).coerceIn(0.0, 1.0).toFloat().let { if (rising) it else 1f - it }
            val before = focusLineStates(clock, metrics, frame, sung, controlsShown = shownAt(0.0))
            val settled = focusLineStates(clock, metrics, frame, clock.startSec(to) + 2.5, true, controlsShown = 1f).associate { it.index to it.y }
            val ix = FocusInkInteractions()
            ix.seek(before, metrics, frame, from, to, { settled[it] }, false)
            for (tick in 0..60) {
                val t = tick / 60.0
                val shown = shownAt(t)
                val lines = focusLineStates(clock, metrics, frame, clock.startSec(to) + t, controlsShown = shown, whole = false)
                check("tapped $to at $t", focusWholeLines(focusSeekLines(lines, ix.seek), metrics, frame, shown), shown)
                ix.step(1 / 60.0, true)
            }
        }
        // a track change carries the song's lines up onto the cover: each goes whole at its foot, the one sung too
        for (lift in 0..160 step 4) {
            val leaving = focusLineStates(clock, metrics, frame, sung, whole = false).map { it.copy(y = it.y - lift, set = 1) }
            for (l in focusWholeLines(leaving, metrics, frame, 0f)) {
                if (!frame.topGone.isFinite() || l.shown < 0.02f) continue
                assertTrue("$what, leaving by $lift: line ${l.index} (${l.shown}) runs onto the cover, ${l.y}", l.y >= frame.topGone)
            }
        }
        // the controls coming in over a line at rest: the one sung is never away
        for (k in 0 until clock.lineCount) for (tick in 0..20) {
            val current = focusLineStates(clock, metrics, frame, clock.startSec(k) + 2.5, controlsShown = tick / 20f).first { it.rel == 0 }
            assertTrue("$what: line $k thins to ${current.opacityIn} at ${tick / 20f}", current.opacityIn > 0.25f)
        }
        var at = 1f
        while (at < clock.lineCount - 1f) {
            for (shown in listOf(0.3f, 0.6f, 1f)) check("dragged to $at", focusLineStates(clock, metrics, frame, at.toDouble(), controlsShown = shown, scroll = at), shown)
            at += 0.03f
        }
    }

    /**
     * Beside a cover the column ends between lines: no pixel mask is left there, and whatever shows of a line, all
     * its rows show alike and stand inside the column — at rest, through every scroll, a tap's glide, a drag of the
     * progress bar, and lines carried on by a track change. The rule reads only the frame it draws in, so a turn keeps it.
     */
    private fun assertColumnEndsBetweenLines(what: String, clock: FocusSongClock, metrics: List<FocusLineMetric>, frame: FocusLyricFrame, height: Float) {
        assertTrue("$what: a window ${frame.winTop}..${frame.winBottom} in $height", frame.winTop > 0f && frame.winBottom <= height)
        var y = 0f
        while (y < height) {
            assertEquals("$what: a mask across the rows at $y", 1f, focusLyricCut(y, frame), 0f)
            y += 2f
        }
        val room = frame.winBottom - frame.winTop
        fun check(at: String, lines: List<FocusLineState>, settled: Boolean = false) {
            for (l in lines) {
                val h = metrics[l.index].heightDp * l.scale
                if (l.rel == 0 && settled && metrics[l.index].heightDp < room) {
                    assertEquals("$what, $at: the current line ${l.index} is whole", 1f, l.shown, 0.001f)
                }
                if (l.shown * (1f - l.soak) < 0.02f || metrics[l.index].heightDp > room) continue
                assertTrue("$what, $at: line ${l.index} (${l.shown}) runs to ${l.y + h}, past ${frame.winBottom}", l.y + h <= frame.winBottom + 0.01f)
                assertTrue("$what, $at: line ${l.index} (${l.shown}) starts at ${l.y}, over the window's top", l.y >= 0f)
            }
        }
        for (tick in 0 until clock.lineCount * 5 * 30) {
            val t = tick / 30.0
            check("$t", focusLineStates(clock, metrics, frame, t), settled = t % 5.0 > 3.0)
        }
        val from = 4
        for (to in listOf(1, from - 1, from + 1, from + 3)) {
            val before = focusLineStates(clock, metrics, frame, clock.startSec(from) + 2.5)
            val settled = focusLineStates(clock, metrics, frame, clock.startSec(to) + 2.5, true).associate { it.index to it.y }
            val ix = FocusInkInteractions()
            ix.seek(before, metrics, frame, from, to, { settled[it] }, false)
            for (tick in 0..60) {
                val lines = focusLineStates(clock, metrics, frame, clock.startSec(to) + tick / 60.0, whole = false)
                check("tapped $to, frame $tick", focusWholeLines(focusSeekLines(lines, ix.seek), metrics, frame, 0f))
                ix.step(1 / 60.0, true)
            }
        }
        var at = 0f
        while (at < clock.lineCount - 1f) {
            check("dragged to $at", focusLineStates(clock, metrics, frame, at.toDouble(), scroll = at))
            at += 0.03f
        }
        for (carried in listOf(-120f, -40f, 40f, 120f)) {
            val lines = focusLineStates(clock, metrics, frame, clock.startSec(from) + 2.5, whole = false).map { it.copy(y = it.y + carried) }
            check("carried by $carried", focusWholeLines(lines, metrics, frame, 0f))
        }
    }

    /** The mock song's longest lines, long ones back to back. */
    private val longLines = listOf(
        "The harbour lights are coming on",
        "We fold the evening into boats and send them all the way down where the river goes",
        "I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships",
        "We fold the evening into boats and send them all the way down where the river goes",
        "Your name is written on the sail",
        "Somebody is singing on the other shore, I can almost hear the words",
        "I watch it drift beyond the bridge, past the cranes and the sleeping cargo ships",
        "The tide comes in, the tide goes out",
        "Paper lanterns, paper lanterns",
        "Hold the light a little longer",
        "I don't want the night to end before you finish the line",
        "We fold the evening into boats and send them all the way down where the river goes",
    )

    private fun clockOf(lines: Int) = object : FocusSongClock {
        override val lineCount = lines
        override fun startSec(i: Int) = i * 5.0
    }

    private fun check(
        width: Int,
        height: Int,
        presentation: NowPlayingPresentation,
        enlarged: Boolean,
        twoLinesWithControls: Boolean = true,
    ) {
        val (host, density) = compose(width, height, presentation, enlarged, texts)
        checkLines(width, height, host, density, twoLinesWithControls)
    }

    private fun compose(
        width: Int,
        height: Int,
        presentation: NowPlayingPresentation,
        enlarged: Boolean,
        lyrics: List<String>,
        bottomBar: Dp = 16.dp,
    ): Pair<FocusInkHost, Float> {
        val host = FocusInkHost()
        var density = 1f
        rule.mainClock.autoAdvance = false
        rule.setContent {
            density = LocalDensity.current.density
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = 24.dp, bottom = bottomBar)) {
                        CompositionLocalProvider(LocalFocusInkHost provides host) {
                            NowPlayingScreen(
                                uiState = playing(lyrics),
                                positionMs = { 20_000L },
                                bufferedMs = { 0L },
                                hasAudioSpectrum = false,
                                onTogglePlayPause = {},
                                onSkipNext = {},
                                onSkipPrevious = {},
                                onSeek = {},
                                onRatingChange = {},
                                onToggleFavorite = {},
                                onAddCurrentToPlaylist = {},
                                onSkipToQueueItem = {},
                                aboutUiState = AboutUiState.Ready(emptyList()),
                                stageMode = NowPlayingStageMode.Immersive,
                                detailPage = NowPlayingDetailPage.Lyrics,
                                presentation = presentation,
                                enlarged = if (enlarged) nowPlayingEnlargedSpec(width.dp) else null,
                            )
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000L)
        assertTrue("the stage takes this layout", host.eligible)
        assertEquals("the controls show (no idle count runs on Robolectric's still clock)", 1f, host.controlsShown, 0f)
        return host to density
    }

    private fun checkLines(width: Int, height: Int, host: FocusInkHost, density: Float, twoLinesWithControls: Boolean) {
        val play = rule.onAllNodesWithTag(TransportPlayTag, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(play.isNotEmpty())
        val playTop = play.minOf { it.boundsInRoot.top } / density
        // root dp throughout (the stage's own origin cancels out of every comparison here)
        val controlsTop = host.controlsTop / density
        assertTrue("reported transport top $controlsTop is not below the PAUSE row's top $playTop", controlsTop <= playTop + 0.5f)

        val col = host.lyricColumn
        val geo = focusStageGeometry(
            widthDp = width.toFloat(),
            heightDp = height.toFloat(),
            twoColumn = false,
            lyricLeftDp = col.first,
            lyricWidthDp = col.second,
            controlsTopDp = controlsTop,
            titleTopDp = host.titleTop / density,
            lyricsTopDp = host.lyricsTop / density,
            lyricsBottomDp = Float.NaN,
            appCoverRightDp = 0f,
            appCoverBottomDp = 0f,
            coverInsetDp = host.portraitInsetFraction * height,
        )
        val frame = geo.frame
        // the size the stage sets there (a portrait phone's is smaller)
        val size = focusActiveSize(frame.lyricWidth, portraitPhone = width < FocusSpineMinWindow && height > width).toFloat()
        val measure = FocusTextMeasure { it.length * size * 0.5f }
        val laid = focusLayoutLines(texts, frame.lyricWidth, size, measure)
        assertTrue("some lines wrap to two rows", laid.any { it.rows.size >= 2 })
        val metrics = laid.map { it.metric }
        val clock = clockOf(texts.size)
        val pad = FocusInkParams.Pad.toFloat()
        var t = 0.0
        while (t < texts.size * 5.0) {
            var fullyShown = 0
            // where the lines may give way to the controls, count them as the controls hide (and above the title)
            for (line in focusLineStates(clock, metrics, frame, t, controlsShown = if (twoLinesWithControls) host.controlsShown else 0f)) {
                if (line.rel <= -2) continue
                val box = focusLineBox(line, metrics[line.index], frame, density)
                val top = box[1] + pad * line.scale
                val bottom = box[1] + box[3] - pad * line.scale
                var y = top
                var whole = true
                while (y <= bottom) {
                    val a = focusLyricCut(y, frame) * line.opacityIn
                    // YOI-47 (51): no line under the shown controls, so the keys read clearly
                    if (twoLinesWithControls && a > 0.01f) {
                        assertTrue(
                            "t=$t line ${line.index}: ink at y=$y with alpha $a, ${playTop - y} dp above the PAUSE row",
                            y <= playTop - FocusInkParams.LyricCutGap.toFloat() + 0.5f,
                        )
                    }
                    // a long current line's last row may reach into the fade's soft start
                    if (a < 0.85f || y > host.titleTop / density) whole = false
                    y += 1f
                }
                if (whole) fullyShown++
            }
            // settled (a second into a line, past the first): the line just sung and the current one shown
            if (t >= 5.0 && t % 5.0 >= 4.0) {
                assertTrue("t=$t: the window still shows two lines in full ($fullyShown)", fullyShown >= 2)
            }
            t += 0.25
        }
    }

    private val texts = (0 until 16).map {
        if (it % 3 == 1) "Letters records and ash on linoleum, the beginning of every road $it" else "Letters records and ash $it"
    }

    private fun playing(texts: List<String>) = NowPlayingUiState.Playing(
        songTitle = "Goodnight, Tokyo",
        artist = "The Meridians",
        albumName = "Glass Orchard",
        coverArtUrl = null,
        isPlaying = true,
        durationMs = 240_000L,
        songId = "subsonic:1",
        rating = 8.4f,
        isStarred = true,
        lyrics = texts.mapIndexed { i, text -> LyricLine(startMs = i * 5_000L, text = text) },
        showLyricsTranslation = false,
        lyricsActionInFlight = null,
        lyricsLoading = false,
        queue = listOf(QueueItem("1", "Goodnight, Tokyo", "The Meridians", null)),
        currentQueueIndex = 0,
        playMode = PlayMode.RepeatAll,
        albumId = "a1",
        artistId = "ar1",
        activityContext = ActivityContext.None,
    )
}
