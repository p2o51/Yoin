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
        // the pool and the layer route's single composite: exactly the declared uniforms
        for ((name, src, values) in listOf(
            Triple("pool", FocusInkShaders.POOL, u.pool),
            Triple("composite (layer route)", FocusInkShaders.COMPOSITE_LAYER, u.composite),
        )) {
            val decl = declared(src)
            for ((k, v) in values) {
                val size = decl[k]
                assertTrue("$name sets undeclared uniform $k", size != null)
                assertEquals("$name uniform $k size", size, v.size)
                assertTrue("$name uniform $k is finite", v.all { it.isFinite() })
            }
            for (k in decl.keys) assertTrue("$name never sets $k", k in values)
        }
        // the texture route's passes: everything each declares comes from the composite's uniforms (only
        // declared names are sent), per-line ones from that line's slice of the line arrays
        for ((name, src) in listOf("base" to FocusInkShaders.BASE, "cover" to FocusInkShaders.COVER, "line" to FocusInkShaders.LINE)) {
            for ((k, size) in declared(src)) {
                val array = FocusInkShaders.LinePerLine[k]
                if (array != null) {
                    assertEquals("$name per-line $k", 4, size)
                    assertEquals("$name per-line source $array", 4 * FocusInkShaders.MaxLines, u.composite.getValue(array).size)
                } else {
                    assertEquals("$name uniform $k", size, u.composite[k]?.size)
                }
            }
            assertTrue(FocusInkDecl(src).floats == declared(src))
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
            previousPoolScale = 0.42f, previousPoolScaleY = 0.41f,
            layout = FocusInkLayout.wide(724f, 1280f, 800f),
            entry = focusEntry(0.4f), entryFronts = floatArrayOf(200f, 120f), focusCover = floatArrayOf(0f, 0f, 600f, 600f),
            coverCorner = 20f, melt = 0.3f, lyricsAlpha = 0.2f,
        )
        val u = FocusInkUniforms()
        check(focusInkUniforms(wide, u))
        assertTrue(u.composite.getValue("uPoolScale").contentEquals(floatArrayOf(0.42f, 0.41f, 0.25f, 0.25f)))
        // the same buffers are reused frame to frame
        val before = u.composite.getValue("uLBox")
        focusInkUniforms(i, u)
        check(u)
        assertTrue(before === u.composite.getValue("uLBox"))
        // settled: no entry (the pool everywhere)
        assertEquals(0f, u.composite.getValue("uEntA")[0], 0f)
    }

    @Test
    fun should_endThePoolsSpillAtTheLyrics_inTwoColumns() {
        val i = input()
        val layout = focusStageGeometry(914f, 411f, true, 326f, 564f, Float.NaN, Float.NaN, 40f, 321f, 247f, 247f).layout
        fun end(l: FocusInkLayout) = focusInkUniforms(
            FocusInkFrameInput(
                widthDp = 914f, heightDp = 411f, density = 2.625f, poolPx = 0.5f, dark = false,
                fieldTime = 5.0, spin = 0.0, poolSeed = 1f to 2f, shown = i.shown, lingering = null,
                paletteSpread = 2f, paletteSeed = 0f, cover = floatArrayOf(0f, 0f, 278f, 278f), coverOn = true,
                coverSizeA = 1080f to 1080f, coverSizeB = 1080f to 1080f, edge = i.edge, coverTopLuminance = 0.6f,
                track = null, trackSeed = 0f, frame = i.frame, lines = i.lines, metrics = i.metrics, slots = i.slots,
                stirs = i.stirs, layout = l,
            ),
        ).pool.getValue("uBleedEnd")[0]
        assertEquals(layout.inkEnd * 0.5f, end(layout), 0.01f)
        // the phone upright has its lyrics under the cover: nothing to end at beside it
        assertTrue(end(FocusInkLayout.phone(412f, 915f)) > 914f)
    }

    /**
     * The dark square of 841 x 701 and 1280 x 800: at (18, 35) of the 31 dp noise the hash comes out at the very
     * edge of fract's wrap, and the GPU rounded it to 1 for one cell and to 0 for the next.
     */
    @Test
    fun should_keepTheNoiseWhole_when_aLatticePointsHashIsRoundedOverTheWrap() {
        val wraps = Regex("""float lat\(vec2 i\) \{\s*float h = hash12\(i\);\s*return min\(h / \.9, \(1\. - h\) \* 10\.\);""")
        assertTrue(wraps.containsMatchIn(FocusInkShaders.POOL) && wraps.containsMatchIn(FocusInkShaders.BASE))
        for (src in listOf(FocusInkShaders.POOL, FocusInkShaders.BASE, FocusInkShaders.COVER, FocusInkShaders.LINE, FocusInkShaders.COMPOSITE_LAYER)) {
            val noise = src.substringAfter("float vn(vec2 p) {").substringBefore("\n}")
            assertTrue("the lattice noise reads its points through lat()", "lat(i)" in noise && "hash12" !in noise)
        }
        fun lat(h: Float) = minOf(h / 0.9f, (1f - h) * 10f)
        val hash = latticeHash(18f, 35f)
        assertTrue("the point this is about: $hash", hash > 0.99f)
        for (error in listOf(-0.005f, 0.005f, 0.01f)) {
            val rounded = (hash + error).let { it - kotlin.math.floor(it) }
            assertEquals(lat(hash), lat(rounded), 0.06f)
        }
    }

    /** hash12 of FocusInkShaders, in the GPU's precision. */
    private fun latticeHash(x: Float, y: Float): Float {
        fun fract(v: Float) = v - kotlin.math.floor(v)
        val a = floatArrayOf(fract(x * 0.1031f), fract(y * 0.1031f), fract(x * 0.1031f))
        val d = a[0] * (a[1] + 33.33f) + a[1] * (a[2] + 33.33f) + a[2] * (a[0] + 33.33f)
        return fract((a[0] + d + a[1] + d) * (a[2] + d))
    }

    @Test
    fun should_drawEveryLineOnScreen_when_theAtlasHoldsThem() {
        val i = input()
        val u = focusInkUniforms(i)
        assertEquals(minOf(i.lines.size, FocusInkShaders.MaxLines).toFloat(), u.composite.getValue("uLineCount")[0], 0f)
        assertTrue(i.lines.any { it.exitOn })
    }
}
