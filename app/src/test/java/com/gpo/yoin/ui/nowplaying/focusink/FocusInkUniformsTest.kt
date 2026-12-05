package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The uniform contract between [focusInkUniforms] and the AGSL in [FocusInkShaders]: on device,
 * `RuntimeShader.setFloatUniform` throws for a name the shader doesn't declare or a value of the
 * wrong length, so every key must be declared, with exactly its size, and every declared float
 * uniform set.
 */
class FocusInkUniformsTest {

    private fun declared(src: String): Map<String, Int> {
        val re = Regex("""uniform\s+(float|vec2|vec3|vec4)\s+(\w+)(\[(\d+)])?\s*;""")
        return re.findAll(src).associate { m ->
            val n = when (m.groupValues[1]) {
                "float" -> 1
                "vec2" -> 2
                "vec3" -> 3
                else -> 4
            }
            m.groupValues[2] to n * (m.groupValues[4].toIntOrNull() ?: 1)
        }
    }

    private fun input(track: FocusTrackChange? = null): FocusInkFrameInput {
        val source = FocusInkSource(IntArray(1600) { if (it % 40 < 20) 0xFF2E8B57.toInt() else 0xFFE0C060.toInt() }, IntArray(1024) { 0xFF557766.toInt() }, 0.3f)
        val pal = focusInkPalette(source, dark = false)
        val clock = object : FocusSongClock {
            override val lineCount = 10
            override fun startSec(i: Int) = i * 3.0
        }
        val metrics = List(10) { FocusLineMetric(33.5f, 220f) }
        val frame = FocusLyricFrame(495f, 808f, 694f, 28f, 356f)
        val lines = focusLineStates(clock, metrics, frame, 13.2)
        return FocusInkFrameInput(
            widthDp = 412f, heightDp = 915f, density = 2.625f, poolPx = 1f, dark = false,
            fieldTime = 20.0, spin = 0.0, poolSeed = 1f to 2f, shown = FocusInkShown(pal),
            lingering = null, paletteSpread = 2f, paletteSeed = 0f,
            cover = floatArrayOf(0f, 0f, 412f, 412f), coverOn = true, coverSizeA = 1080f to 1080f, coverSizeB = 1080f to 1080f,
            edge = FocusEdgeShape.of("x"), coverTopLuminance = 0.3f, track = track, trackSeed = 3f,
            frame = frame, lines = lines, metrics = metrics,
            slots = { FocusAtlasSlot(floatArrayOf(0f, it * 100f, 900f, 100f), if (it in 3..5) floatArrayOf(0f, 0f, 1100f, 120f) else null) },
            stirs = focusStirs(lines, metrics, frame, false),
        )
    }

    private fun check(u: FocusInkUniforms) {
        val passes = listOf(
            Triple("pool", FocusInkShaders.POOL, u.pool),
            Triple("composite", FocusInkShaders.COMPOSITE, u.composite),
            Triple("composite (layer route)", FocusInkShaders.COMPOSITE_LAYER, u.composite),
        )
        for ((name, src, values) in passes) {
            val decl = declared(src)
            for ((k, v) in values) {
                val size = decl[k]
                assertTrue("$name sets undeclared uniform $k", size != null)
                assertEquals("$name uniform $k size", size, v.size)
                assertTrue("$name uniform $k is finite", v.all { it.isFinite() })
            }
            for (k in decl.keys) assertTrue("$name never sets $k", k in values)
        }
    }

    @Test
    fun should_setExactlyTheDeclaredUniforms_when_atRest() = check(focusInkUniforms(input()))

    @Test
    fun should_setExactlyTheDeclaredUniforms_when_aTrackChanges() {
        val tc = FocusTrackChange()
        tc.begin(reducedMotion = false)
        repeat(20) { tc.step(1 / 30.0) }
        check(focusInkUniforms(input(tc)))
    }

    @Test
    fun should_setExactlyTheDeclaredUniforms_when_laidOutWideAndMidTransition() {
        val i = input()
        val wide = FocusInkFrameInput(
            widthDp = 1280f, heightDp = 800f, density = 2f, poolPx = 0.5f, dark = true,
            fieldTime = 5.0, spin = 0.0, poolSeed = 1f to 2f, shown = i.shown, lingering = null,
            paletteSpread = 2f, paletteSeed = 0f, cover = floatArrayOf(0f, 0f, 600f, 600f), coverOn = true,
            coverSizeA = 1080f to 1080f, coverSizeB = 1080f to 1080f, edge = i.edge, coverTopLuminance = 0.6f,
            track = null, trackSeed = 0f, frame = i.frame, lines = i.lines, metrics = i.metrics, slots = i.slots,
            stirs = i.stirs, poolMix = 0.4f, poolScale = 0.25f, quality = 0f,
            layout = FocusInkLayout.wide(724f, 1280f, 800f), reveal = floatArrayOf(300f, 100f, 80f),
            coverCorner = 20f, melt = 0.3f, lyricsAlpha = 0.2f,
        )
        val u = FocusInkUniforms()
        check(focusInkUniforms(wide, u))
        // the same buffers are reused frame to frame
        val before = u.composite.getValue("uLBox")
        focusInkUniforms(i, u)
        check(u)
        assertTrue(before === u.composite.getValue("uLBox"))
        assertEquals(1e6f, u.composite.getValue("uReveal")[0], 0f)
    }

    @Test
    fun should_drawEveryLineOnScreen_when_theAtlasHoldsThem() {
        val i = input()
        val u = focusInkUniforms(i)
        assertEquals(minOf(i.lines.size, FocusInkShaders.MaxLines).toFloat(), u.composite.getValue("uLineCount")[0], 0f)
        assertTrue(i.lines.any { it.exitOn })
    }
}
