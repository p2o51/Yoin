package com.gpo.yoin.ui.nowplaying.focusink

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.ceil

/**
 * Not a check: dumps one frame's real uniforms (this package's palette, line timing and uniform
 * builder) and an AWT-drawn glyph atlas for the WebGL harness that runs FocusInkShaders' AGSL
 * outside a device (Robolectric can't run AGSL). Skipped unless FOCUS_INK_DUMP names an output
 * directory and FOCUS_INK_COVERS a directory of the prototype's covers (<key>.png).
 */
class FocusInkRenderDumpTest {

    private val owner = listOf("把今天折成一张薄纸", "颜色从背面慢慢渗过来", "你在第三行停了一下", "像印错位的那一版", "边缘晕开 也很好看", "我们不必对齐", "让墨自己找到去处", "纸会记得它的形状", "下一首之前", "再听一遍这一句")
    private val harbor = listOf("We let the lanterns go", "over the harbor wall", "you said the light would know", "where the tide would fall", "and every paper flame", "drifted out of view", "I never learned its name", "I learned it all from you", "hold the evening still", "let the water glow")

    private val density = 2f

    @Test
    fun dumpScenes() {
        val out = System.getenv("FOCUS_INK_DUMP")
        val covers = System.getenv("FOCUS_INK_COVERS")
        assumeTrue(out != null && covers != null)
        System.setProperty("java.awt.headless", "true")
        val scenes = listOf(
            Scene("lime", false, owner, 11.2),
            Scene("dusk", true, owner, 11.2),
            Scene("harbor", false, harbor, 11.2),
            Scene("snow", false, owner, 11.2),
            Scene("lime", false, owner, 9.3, "exit"),
            Scene("lime", false, owner, 10.2, "exit2"),
            Scene("dusk", true, owner, 9.6, "exit"),
            // the prototype's track-change capture: lime → dusk at t 11.2, stepped at 1/30 s
            Scene("lime", false, owner, 11.2, "track-f015", toKey = "dusk", steps = 16),
            Scene("lime", false, owner, 11.2, "track-f030", toKey = "dusk", steps = 31),
        ) + (0..18).flatMap { k ->
            // round 7c: the entry at 0.05 s steps, and the exit (its own curve) at 0.05 s steps
            val sec = k * 0.05
            val e = (sec / FocusEntrySec).toFloat().coerceAtMost(1f)
            listOf(
                Scene("stvincent", true, owner, 11.2, "entry-phone-%.2f".format(sec), e = e),
                Scene("stvincent", false, owner, 11.2, "entry-phone-%.2f".format(sec), e = e),
                Scene("stvincent", true, owner, 11.2, "entry-square-%.2f".format(sec), e = e, w = 673f, h = 800f),
                Scene("stvincent", true, owner, 11.2, "entry-wide-%.2f".format(sec), e = e, w = 1280f, h = 800f, twoColumn = true),
            )
        } + (0..10).flatMap { k ->
            val sec = k * 0.05
            val e = (1f - (sec / FocusExitSec).toFloat()).coerceAtLeast(0f)
            listOf(
                Scene("stvincent", true, owner, 11.2, "exit-phone-%.2f".format(sec), e = e, outward = true),
                Scene("stvincent", false, owner, 11.2, "exit-phone-%.2f".format(sec), e = e, outward = true),
                Scene("stvincent", true, owner, 11.2, "exit-square-%.2f".format(sec), e = e, w = 673f, h = 800f, outward = true),
                Scene("stvincent", true, owner, 11.2, "exit-wide-%.2f".format(sec), e = e, w = 1280f, h = 800f, twoColumn = true, outward = true),
            )
        } + listOf(
            // a two-column window (tablet landscape) and a near-square one (an unfolded Fold)
            Scene("dusk", true, owner, 11.2, "wide-1280x800", w = 1280f, h = 800f, twoColumn = true),
            Scene("lime", false, owner, 11.2, "square-690x840", w = 690f, h = 840f),
            // round 5: the device's near-square window (1600 × 1900 @ 380) as its layout reports it, the
            // controls showing; the phone with its controls showing; a pure-black cover's exit
            Scene("lime", false, owner, 11.2, "square-673x800-controls", w = 673f, h = 800f, controlsShown = 1f),
            Scene("dusk", true, owner, 11.2, "square-673x800-controls", w = 673f, h = 800f, controlsShown = 1f),
            Scene("lime", false, owner, 11.2, "phone-controls", controlsShown = 1f),
            Scene("black", true, owner, 9.6, "exit"),
            Scene("black", false, owner, 9.6, "exit"),
            // round 5b: the owner's St. Vincent frame (cover cropped from the device screenshot) and a light
            // cover, early (t 1 s) and settled (t 10 s), phone / near-square / two columns
        ) + listOf(1.0, 10.0).flatMap { t ->
            listOf(true, false).flatMap { dark ->
                listOf(
                    Scene("stvincent", dark, owner, t, "phone", controlsShown = 1f),
                    Scene("stvincent", dark, owner, t, "square-673x800", w = 673f, h = 800f, controlsShown = 1f),
                    Scene("stvincent", dark, owner, t, "wide-1280x800", w = 1280f, h = 800f, twoColumn = true),
                )
            }
        } + listOf(
            Scene("lime", false, owner, 10.0, "square-673x800", w = 673f, h = 800f, controlsShown = 1f),
            Scene("lime", true, owner, 10.0, "square-673x800", w = 673f, h = 800f, controlsShown = 1f),
            Scene("lime", false, owner, 10.0, "square-673x800-ease", w = 673f, h = 800f),
            Scene("stvincent", true, owner, 10.0, "square-673x800-ease", w = 673f, h = 800f),
            Scene("stvincent", false, owner, 10.0, "square-673x800-ease", w = 673f, h = 800f),
            Scene("lime", true, owner, 10.0, "square-673x800-ease", w = 673f, h = 800f),
            // round 7c: the line count adapts (portrait tablet: the device's layout, controls hidden / shown)
            Scene("stvincent", true, owner, 10.0, "portrait-800x1280-ease", w = 800f, h = 1280f),
            Scene("stvincent", true, owner, 10.0, "portrait-800x1280", w = 800f, h = 1280f, controlsShown = 1f),
            Scene("lime", false, owner, 10.0, "portrait-800x1280-ease", w = 800f, h = 1280f),
            Scene("stvincent", true, owner, 10.0, "phone-ease"),
            Scene("lime", false, owner, 10.0, "phone-ease"),
        ) + listOf("seek2", "seek6", "pause", "next").flatMap { kind ->
            // focus-interact strips: the interaction at sim 0, frames after it
            val times = if (kind == "next") listOf(0.1, 0.2, 0.3, 0.45, 0.6, 0.8, 1.2) else listOf(0.15, 0.3, 0.5, 0.75, 1.0, 1.4, 2.0)
            times.flatMap { at ->
                listOf(
                    Scene("lime", false, owner, 11.2, "interact-$kind-%.2f".format(at), interact = kind, at = at),
                    Scene("stvincent", true, owner, 11.2, "interact-$kind-%.2f".format(at), interact = kind, at = at),
                )
            }
        } + (0..24).flatMap { k ->
            // YOI-47: a song whose lyrics turn up late — the centred composition (no lyrics), then the layout
            // eases to the lyric one (FocusLyricsShiftMs, FastOutSlowIn) while the lines gather out of the ink
            // (the entry's lines part over FocusEntrySec), at 0.05 s steps from the lyrics' arrival
            val sec = k * 0.05
            val laid = androidx.compose.animation.core.FastOutSlowInEasing.transform((sec * 1000 / 800).toFloat().coerceIn(0f, 1f))
            val arrive = (sec / FocusEntrySec).toFloat().coerceAtMost(1f)
            listOf(
                Scene("stvincent", true, owner, 11.2, "late-wide-%.2f".format(sec), w = 1280f, h = 800f, twoColumn = true, laid = laid, arrive = arrive, floatCover = WideFloat),
                Scene("lime", false, owner, 11.2, "late-wide-%.2f".format(sec), w = 1280f, h = 800f, twoColumn = true, laid = laid, arrive = arrive, floatCover = WideFloat),
                Scene("stvincent", true, owner, 11.2, "late-phone-%.2f".format(sec), laid = laid, arrive = arrive, floatCover = PhoneFloat),
                Scene("stvincent", true, owner, 11.2, "late-portrait-%.2f".format(sec), w = 800f, h = 1280f, laid = laid, arrive = arrive, floatCover = PortraitFloat),
            )
        } + (0..18).flatMap { k ->
            // YOI-47: entering Focus on a song with no lyrics: the card goes to the centred composition
            val sec = k * 0.05
            val e = (sec / FocusEntrySec).toFloat().coerceAtMost(1f)
            listOf(
                Scene("stvincent", true, owner, 11.2, "nolyr-entry-wide-%.2f".format(sec), e = e, w = 1280f, h = 800f, twoColumn = true, laid = 0f, floatCover = WideFloat),
                Scene("stvincent", true, owner, 11.2, "nolyr-entry-phone-%.2f".format(sec), e = e, laid = 0f, floatCover = PhoneFloat),
            )
        } + listOf(0.1, 0.25, 0.45, 0.7, 1.2, 2.0, 2.8, 3.5).flatMap { at ->
            // YOI-47, the like: the heart and its accent ring at [at] s after the double tap (cover at its centre)
            listOf(
                Scene("stvincent", true, owner, 11.2, "like-%.2f".format(at), interact = "like", at = at),
                Scene("lime", false, owner, 11.2, "like-%.2f".format(at), interact = "like", at = at),
                Scene("stvincent", true, owner, 11.2, "like-wide-%.2f".format(at), w = 1280f, h = 800f, twoColumn = true, interact = "like", at = at),
            )
        } + listOf(0.0, 0.08, 0.16, 0.25, 0.35, 0.45, 0.6, 0.8, 1.1).flatMap { at ->
            // YOI-47 round 2: the lyrics' own track change (Now Playing's): the old song's lines drift up and
            // dissolve, the next song's rise in from below
            listOf(
                // (a long song leaving for a long one: every slot is contested — Rebecca's review)
                Scene("stvincent", true, owner + owner + owner, 11.2, "swap-%.2f".format(at), interact = "swap", at = at, controlsShown = 0f),
                Scene("lime", false, owner + owner + owner, 11.2, "swap-%.2f".format(at), interact = "swap", at = at),
                Scene("stvincent", true, owner + owner + owner, 11.2, "swap-wide-%.2f".format(at), w = 1280f, h = 800f, twoColumn = true, interact = "swap", at = at),
            )
        } + listOf(36.0, 37.5, 39.5, 41.6, 42.8, 44.5).flatMap { t ->
            // YOI-47 round 2: the song's end (lines 8, 9 the last): the lines stop, the sung one walks down
            listOf(
                Scene("stvincent", true, owner, t, "end"),
                Scene("stvincent", true, owner, t, "end-portrait", w = 800f, h = 1280f),
                Scene("stvincent", true, owner, t, "end-wide", w = 1280f, h = 800f, twoColumn = true),
            )
        } + listOf(0f, 1f).flatMap { cs ->
            // YOI-47 round 2: the column down to the title, fading; the controls shown dim the lines under them
            val tag = if (cs > 0f) "controls" else "ease"
            listOf(
                Scene("stvincent", true, owner, 11.2, "col-$tag", controlsShown = cs),
                Scene("lime", false, owner, 11.2, "col-$tag", controlsShown = cs),
                Scene("stvincent", true, owner, 11.2, "col-portrait-$tag", w = 800f, h = 1280f, controlsShown = cs),
                Scene("stvincent", true, owner, 11.2, "col-wide-$tag", w = 1280f, h = 800f, twoColumn = true, controlsShown = cs),
            )
        } + listOf(0.1, 0.5, 1.0, 1.3).map { at ->
            Scene("lime", false, owner, 11.2, "like-still-%.2f".format(at), interact = "likeStill", at = at)
        } + listOf(1.0, 6.0, 12.0, 20.0, 33.0, 47.0, 70.0).flatMap { t ->
            // 51's report (YOI-47): a high-key yellow / white cover on the light paper, phone portrait — the
            // pool's spill front; and a track change onto it
            listOf(
                Scene("loveme", false, owner, t, "sq"),
                Scene("loveme", false, owner, t, "sq-l3", poolLevel = 3),
                // saturated pink / cyan along the cover's foot (the spill's band colours on the light paper)
                Scene("pinkcyan", false, owner, t, "sq"),
            )
        } + listOf(8, 16, 24, 31, 45, 75, 105, 150, 210, 260).flatMap { k ->
            // the change onto it, through the old colours' 8 s linger (pockets of them left in the pool)
            listOf(
                Scene("lime", false, owner, 11.2, "sq-track-f%03d".format(k), toKey = "loveme", steps = k),
                Scene("dusk", false, owner, 11.2, "sq-track-f%03d".format(k), toKey = "loveme", steps = k),
            )
        } + listOf(1, 3).flatMap { lvl ->
            // YOI-47 (51's 锯齿感): the pool's band edges on a phone-wide window, at the normal and the lowest
            // pool resolution (0.35 / 0.25 px per dp), light and dark
            listOf(
                Scene("lime", false, owner, 10.0, "jag-l$lvl", poolLevel = lvl),
                Scene("harbor", false, harbor, 10.0, "jag-l$lvl", poolLevel = lvl),
                Scene("stvincent", false, owner, 10.0, "jag-l$lvl", poolLevel = lvl),
                Scene("dusk", true, owner, 10.0, "jag-l$lvl", poolLevel = lvl),
                Scene("lime", false, owner, 10.0, "jag-wide-l$lvl", w = 1280f, h = 800f, twoColumn = true, poolLevel = lvl),
            )
        } + listOf(
            Scene("lime", false, owner, 10.0, "nolyr-square-673x800", w = 673f, h = 800f, laid = 0f, floatCover = floatArrayOf(96f, 40f, 481f, 481f)),
            Scene("stvincent", true, owner, 10.0, "nolyr-square-673x800", w = 673f, h = 800f, laid = 0f, floatCover = floatArrayOf(96f, 40f, 481f, 481f)),
        ) + listOf(
            // round 6c: the landscape flow over time (t 1 / 10 / 20 s)
            Scene("stvincent", true, owner, 20.0, "wide-1280x800", w = 1280f, h = 800f, twoColumn = true),
            Scene("stvincent", false, owner, 20.0, "wide-1280x800", w = 1280f, h = 800f, twoColumn = true),
            Scene("lime", false, owner, 10.0, "wide-1280x800", w = 1280f, h = 800f, twoColumn = true),
        )
        // FOCUS_INK_DUMP_ONLY: a regex on the scene names, to dump a few
        val only = System.getenv("FOCUS_INK_DUMP_ONLY")?.let(::Regex)
        for (s in scenes.filter { only == null || only.containsMatchIn(it.name) }) dump(s, File(out, s.name).apply { mkdirs() }, File(covers, "${s.key}.png"), s.toKey?.let { File(covers, "$it.png") })
    }

    private data class Scene(
        val key: String,
        val dark: Boolean,
        val lines: List<String>,
        val t: Double,
        val tag: String = "still",
        val toKey: String? = null,
        val steps: Int = 0,
        val e: Float = 1f,
        val w: Float = 412f,
        val h: Float = 915f,
        val twoColumn: Boolean = false,
        val controlsShown: Float = 0f,
        val outward: Boolean = false,
        /** focus-interact: "seek2", "seek6", "pause", "next" at sim time 0; the frame at [at] s after it. */
        val interact: String? = null,
        val at: Double = 0.0,
        /** YOI-47: the layout's share of the lyric layout (0: the centred composition at [floatCover]). */
        val laid: Float = 1f,
        /** YOI-47: lyrics turned up this far into their gather (0..1); NaN: they were there all along. */
        val arrive: Float = Float.NaN,
        val floatCover: FloatArray? = null,
        /** The quality ladder's rung for the pool's resolution ([FocusInkLevels]). */
        val poolLevel: Int = FocusInkTier.Normal.startLevel,
    ) {
        val name get() = "$key-${if (dark) "dark" else "light"}-$tag-t$t"
    }

    /**
     * The original Focus lyric faces (round 4): the current line GSF Rounded SemiBold (wght 600, ROND 100 —
     * AWT can't set axes, so FOCUS_INK_FONT_CURRENT points at a static instance of it), the rest GSF 400;
     * CJK in PingFang (Semibold / Regular) standing in for the device's system CJK font.
     */
    private fun fontFor(text: String, bold: Boolean, sizePx: Float): Font {
        val cjk = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        return if (cjk) {
            Font(if (bold) "PingFang SC Semibold" else "PingFang SC", Font.PLAIN, 1).deriveFont(sizePx)
        } else {
            val current = System.getenv("FOCUS_INK_FONT_CURRENT") ?: "src/main/res/font/google_sans_flex_600.ttf"
            Font.createFont(Font.TRUETYPE_FONT, File(if (bold) current else "src/main/res/font/google_sans_flex_400.ttf")).deriveFont(sizePx)
        }
    }

    private fun dump(s: Scene, dir: File, coverFile: File, coverFileB: File?) {
        val img = ImageIO.read(coverFile)
        val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        val source = FocusInkSource.from(px, img.width, img.height)!!
        val palA = focusInkPalette(source, s.dark)
        // a track change: step it like the prototype's __advance(1/30) and take the state at that frame
        val track = if (coverFileB != null) FocusTrackChange().apply { request(1); begin(reducedMotion = false) } else null
        val shown = FocusInkShown(palA)
        var lingering: Triple<List<DoubleArray>, DoubleArray, DoubleArray>? = null
        val imgB = coverFileB?.let { ImageIO.read(it) }
        val palB = imgB?.let { b -> focusInkPalette(FocusInkSource.from(b.getRGB(0, 0, b.width, b.height, null, 0, b.width), b.width, b.height)!!, s.dark) }
        var t = s.t
        var swapClock = 0.0
        repeat(s.steps) {
            t += 1 / 30.0
            if (track!!.step(1 / 30.0)) {
                lingering = shown.inks()
                swapClock = t
            }
            if (track.swapped && palB != null) shown.chase(palB, chase(1 / 30.0, FocusInkParams.TrPal))
        }
        val swapped = track?.swapped == true
        val pal = if (swapped) palB!! else palA
        if (imgB != null) ImageIO.write(imgB, "png", File(dir, "coverB.png"))
        fun smallOf(p: FocusInkPalette) = BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, 32, 32, p.small, 0, 32) }
        ImageIO.write(smallOf(palA), "png", File(dir, "smallB.png"))
        val probe = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB).createGraphics()
        val fsA = FocusInkParams.FsActive.toFloat()
        val measure = FocusTextMeasure { text -> probe.getFontMetrics(fontFor(text, true, fsA * 100)).stringWidth(text) / 100f }
        // the stage's own geometry for this window (the app's positions as the prototype's phone has them)
        val geo = if (s.twoColumn) {
            focusStageGeometry(s.w, s.h, true, 724f, 480f, Float.NaN, Float.NaN, 150f, 716f, 600f, 600f)
        } else if (s.w == 412f) {
            focusStageGeometry(412f, 915f, false, 28f, 356f, 694f, 813f, Float.NaN, Float.NaN, 0f, 0f)
        } else if (s.w == 800f && s.h == 1280f) {
            // the Pixel Tablet in portrait as its layout reports it: column 80 / 640, transport 957, title 1113
            focusStageGeometry(800f, 1280f, false, 80f, 640f, 957f, 1113f, Float.NaN, Float.NaN, 0f, 0f)
        } else if (s.w == 673f) {
            // FocusInkTransportClearanceTest's layout at 673 × 800: transport 596, title 692, list top 368
            focusStageGeometry(673f, 800f, false, 24f, 625f, 596f, 692f, 368f, Float.NaN, 0f, 0f)
        } else {
            focusStageGeometry(s.w, s.h, false, 24f, s.w - 48f, s.h - 200f, s.h - 80f, Float.NaN, Float.NaN, 0f, 0f)
        }
        val frame = geo.frame
        val layouts = focusLayoutLines(s.lines, frame.lyricWidth, fsA, measure)
        val clock = object : FocusSongClock {
            override val lineCount = layouts.size
            override fun startSec(i: Int) = i * 4.6
        }
        val metrics = layouts.map { it.metric }
        // the new song's clock starts 0.8 s in at the hand-over (the prototype's G.t0 = clock − .8)
        val songT = if (swapped) t - swapClock + 0.8 else if (track != null) t else s.t
        // the app's resting card the entry starts from (the prototype's npCard)
        val rest = if (geo.layout.general) {
            val w = minOf(geo.coverFull[2] * 0.62f, minOf(s.w, s.h) * 0.42f)
            floatArrayOf(if (s.w > s.h) 72f else (s.w - w) / 2f, 112f, w, w)
        } else {
            floatArrayOf(24f, 112f, 300f, 300f)
        }
        val en = focusEntry(s.e, outward = s.outward)
        // YOI-47: the centred composition, eased toward the lyric layout by s.laid (as the stage does)
        val absent = 1f - s.laid
        val floating = s.floatCover != null && absent > 0.001f
        val coverFull = if (floating) lerpRect(geo.coverFull, s.floatCover!!, absent) else geo.coverFull
        val layout = if (floating) focusFloatingLayout(geo.layout, absent) else geo.layout
        val coverNow = focusEntryRect(rest, coverFull, en)
        val fronts = focusEntryFronts(en, coverNow, s.w, s.h)
        val lines = when {
            s.laid <= 0f -> emptyList()
            else -> focusEntryLines(
                focusLineStates(clock, metrics, frame, songT, track = track?.phase ?: FocusTrackPhase.None),
                if (s.arrive.isNaN()) en else focusEntry(s.arrive), coverNow, fronts[1], frame.dir,
            )
        }
        // focus-interact: run the interaction from sim 0 to s.at (the pool at 20 Hz, carrying its history)
        val ix = FocusInkInteractions()
        // YOI-47: where the double tap landed: the cover's centre, a little above (stage dp)
        val likeAt = geo.coverFull.let { floatArrayOf(it[0] + it[2] * 0.55f, it[1] + it[3] * 0.45f) }
        var finalLines = lines
        var finalSong = songT
        var flowFt = t
        val seekBy = when (s.interact) {
            "seek2" -> 2
            "seek6" -> 6
            else -> 0
        }
        val idx0 = clock.lineAt(songT)
        if (s.interact != null) {
            when (s.interact) {
                "pause" -> ix.ripple(62f, 720f, "pause")
                "like" -> likeAt.let { ix.ripple(it[0], it[1], "play") }
                "likeStill", "swap" -> Unit
                "next" -> ix.ripple(128f, 720f, "next")
                else -> {
                    val to = idx0 + seekBy
                    val settled = focusLineStates(clock, metrics, frame, clock.startSec(to) + FocusInkParams.ScrollSec + 0.05, true).associate { it.index to it.y }
                    ix.seek(lines, metrics, frame, idx0, to, { settled[it] }, reduced = false)
                }
            }
        }
        val idx = clock.lineAt(songT)
        val regular = if (seekBy > 0) {
            (lines.minOf { it.index })..(idx0 + seekBy + 8).coerceAtMost(clock.lineCount - 1)
        } else if (lines.isEmpty()) {
            0..0
        } else {
            (lines.minOf { it.index })..(lines.maxOf { it.index })
        }
        val bold = if (seekBy > 0) (idx - 1).coerceAtLeast(0)..(idx0 + seekBy + 2).coerceAtMost(clock.lineCount - 1) else focusBoldWindow(idx, clock.lineCount)
        // YOI-47 round 2, a lyric track change: the next song (harbor) is this song's set; the old (owner, frozen
        // at its playhead) the leaving set, each on its own glyph atlas
        val swapOn = s.interact == "swap"
        val inLayouts = if (swapOn) focusLayoutLines(harbor + harbor + harbor, frame.lyricWidth, fsA, measure) else layouts
        val inClock = object : FocusSongClock {
            override val lineCount = inLayouts.size
            override fun startSec(i: Int) = i * 4.6
        }
        val inMetrics = inLayouts.map { it.metric }
        val travel = (frame.winBottom - frame.winTop) * FocusLyricSwap.Travel
        val swapLines = if (!swapOn) {
            emptyList()
        } else {
            val inAt = (s.at - FocusLyricSwap.inStartSec).coerceAtLeast(0.0)
            val drop = travel * FocusLyricSwap.inDropAt(inAt)
            val ina = if (s.at < FocusLyricSwap.inStartSec) 0f else FocusLyricSwap.inAlphaAt(inAt)
            val lift = travel * FocusLyricSwap.outLiftAt(s.at)
            val outa = FocusLyricSwap.outAlphaAt(s.at)
            // packed as the stage packs them (focusSwapLines)
            focusSwapLines(
                focusLineStates(inClock, inMetrics, frame, 0.3 + s.at).map { it.copy(y = it.y + drop, yCenter = it.yCenter + drop, entryOp = ina) },
                lines.map { it.copy(y = it.y - lift, yCenter = it.yCenter - lift, entryOp = it.entryOp * outa, set = 1) },
                FocusInkShaders.MaxLines,
            )
        }
        val curLayouts = if (swapOn) inLayouts else layouts
        val curRegular = if (swapOn) 0..minOf(inLayouts.size - 1, 16) else regular
        val curBold = if (swapOn) 0..2 else bold
        val (regImg, regSlots) = atlas(curLayouts, curRegular, (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat(), false, frame.lyricWidth)
        val (boldImg, boldSlots) = atlas(curLayouts, curBold, 1f, true, frame.lyricWidth)
        ImageIO.write(regImg, "png", File(dir, "atlasR.png"))
        ImageIO.write(boldImg, "png", File(dir, "atlasB.png"))
        val (oldRegImg, oldRegSlots) = atlas(layouts, regular, (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat(), false, frame.lyricWidth)
        val (oldBoldImg, oldBoldSlots) = atlas(layouts, bold, 1f, true, frame.lyricWidth)
        if (swapOn) {
            ImageIO.write(oldRegImg, "png", File(dir, "atlasR2.png"))
            ImageIO.write(oldBoldImg, "png", File(dir, "atlasB2.png"))
        }
        fun small(argb: IntArray) = BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, 32, 32, argb, 0, 32) }
        ImageIO.write(small(pal.small), "png", File(dir, "small.png"))
        ImageIO.write(small(pal.band), "png", File(dir, "band.png"))
        if (track == null) ImageIO.write(small(pal.small), "png", File(dir, "smallB.png"))
        val full = geo.coverFull
        val cover = coverNow
        val poolPx = focusPoolPx(s.w, s.h, FocusInkLevels[s.poolLevel].poolPx)
        fun inputOf(ft: Double, ls: List<FocusLineState>, ixx: FocusInkInteractions?, fk: Float) = FocusInkFrameInput(
            widthDp = s.w, heightDp = s.h, density = density, poolPx = poolPx, dark = s.dark,
            fieldTime = ft, spin = (track?.spin ?: 0.0) + if (en.on) en.spin else 0f, poolSeed = focusPoolSeed(s.key), shown = if (track != null) shown else FocusInkShown(pal),
            lingering = lingering, paletteSpread = track?.paletteSpread ?: 2f, paletteSeed = 7f,
            cover = cover, coverOn = true,
            coverSizeA = img.width.toFloat() to img.height.toFloat(),
            coverSizeB = (imgB ?: img).width.toFloat() to (imgB ?: img).height.toFloat(),
            edge = FocusEdgeShape.of(if (swapped) s.toKey!! else s.key), coverTopLuminance = source.topLuminance, track = track, trackSeed = 11f,
            frame = frame, lines = if (swapOn) swapLines else ls, metrics = if (swapOn) inMetrics else metrics,
            slots = { i -> regSlots[i]?.let { r -> FocusAtlasSlot(r, boldSlots[i]) } },
            metricsOld = metrics,
            slotsOld = { i -> oldRegSlots[i]?.let { r -> FocusAtlasSlot(r, oldBoldSlots[i]) } },
            stirs = focusStirs(ls, metrics, frame, false).let { base ->
                if (!en.on || en.stir <= 0.001f) {
                    base
                } else {
                    base.take(2) + FocusStir(coverNow[0] + coverNow[2] / 2f, coverNow[1] + coverNow[3] * 0.97f, coverNow[2] * 0.45f, 74f, 1.2f * en.stir, sstep(0.35, 1.40, en.tau.toDouble()).toFloat(), 7.7f)
                }
            },
            poolMix = 1f, poolScale = poolPx / density, layout = layout,
            entry = en.takeIf { it.on }, entryFronts = fronts, focusCover = coverFull,
            coverCorner = 16f * density * (1f - en.geo), melt = en.melt, lyricsAlpha = 1f,
            controlsShown = s.controlsShown,
            interactions = ixx, advDt = 0.05f, flowK = fk,
            like = if (s.interact == "like" || s.interact == "likeStill") {
                floatArrayOf(likeAt[0], likeAt[1], s.at.toFloat(), if (s.interact == "likeStill") 1f else 0f)
            } else {
                null
            },
        )
        val poolSeq = ArrayList<String>()
        fun json0(m: Map<String, FloatArray>) = m.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":[${v.joinToString(",")}]" }
        if (s.interact != null) {
            val frames = (s.at * 20).toInt()
            for (k in 0..frames) {
                val ls = if (seekBy > 0) focusSeekLines(focusLineStates(clock, metrics, frame, clock.startSec(idx0 + seekBy) + 1e-3 + ix.seek.let { g -> g?.t ?: (k / 20.0) }), ix.seek) else lines
                poolSeq += json0(focusInkUniforms(inputOf(flowFt, ls, ix, ix.flowK)).pool)
                finalLines = ls
                if (k < frames) {
                    repeat(6) { ix.step(1 / 120.0, playing = s.interact != "pause") }
                    flowFt += 0.05 * ix.flowK
                }
            }
            finalSong = clock.startSec(idx0 + seekBy) + s.at
            if (seekBy > 0) {
                finalLines = focusSeekLines(focusLineStates(clock, metrics, frame, finalSong), ix.seek)
            }
        }
        val input = inputOf(flowFt, finalLines, ix.takeIf { s.interact != null }, ix.flowK)
        val u = focusInkUniforms(input)
        fun tile(argb: IntArray, n: Int, name: String) =
            ImageIO.write(BufferedImage(n, n, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, n, n, argb, 0, n) }, "png", File(dir, name))
        tile(focusGrainTile(), GrainTileSize, "grainTile.png")
        tile(focusGranTile(), GranTileSize, "granTile.png")
        val bg = pal.base
        fun json(m: Map<String, FloatArray>) = m.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":[${v.joinToString(",")}]" }
        val coverB = if (imgB != null) File(dir, "coverB.png").absolutePath else coverFile.absolutePath
        File(dir, "uniforms.json").writeText(
            """{"pool":${json(u.pool)},"composite":${json(u.composite)},"cover":"${coverFile.absolutePath}","coverB":"$coverB",""" +
                """"backdrop":[${bg[0]},${bg[1]},${bg[2]}],"poolSeq":[${poolSeq.joinToString(",")}],"spine":[${geo.spine?.takeIf { s.laid >= 0.999f }?.joinToString(",").orEmpty()}],"about":[${geo.about?.takeIf { s.laid >= 0.999f }?.joinToString(",").orEmpty()}],"density":$density,"lineSets":[${u.lineSets.joinToString(",")}]}""",
        )
    }

    private companion object {
        // YOI-47: where the app's own cover settles in focus with no lyrics (its centred composition), as the
        // layouts' budgets put it: two columns (the left stack centred), the phone column, the portrait tablet
        val WideFloat = floatArrayOf(392f, 48f, 496f, 496f)
        val PhoneFloat = floatArrayOf(24f, 150f, 364f, 364f)
        val PortraitFloat = floatArrayOf(80f, 176f, 640f, 640f)
    }

    /** The device atlas's layout (FocusInkAtlasBuilder), drawn with AWT: R glyphs, G σ 1.6 dp, B σ 5 dp. */
    private fun atlas(
        layouts: List<FocusLineLayout>,
        range: IntRange,
        scale: Float,
        bold: Boolean,
        lyricWidth: Float,
    ): Pair<BufferedImage, Map<Int, FloatArray>> {
        val pad = FocusInkParams.Pad.toFloat()
        val k = density * scale
        val slotW = ceil((lyricWidth + 2 * pad) * k).toInt()
        val heights = range.associateWith { ceil((layouts[it].metric.heightDp + 2 * pad) * k).toInt() + 2 }
        val total = heights.values.sum().coerceAtLeast(1)
        val mask = BufferedImage(slotW, total, BufferedImage.TYPE_INT_ARGB)
        val g = mask.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        g.color = java.awt.Color.WHITE
        val slots = HashMap<Int, FloatArray>()
        var y = 0
        val fsA = FocusInkParams.FsActive.toFloat()
        val lh = fsA * FocusInkParams.LineHeight.toFloat()
        for (i in range) {
            val h = heights.getValue(i)
            layouts[i].rows.forEachIndexed { r, row ->
                if (row.isEmpty()) return@forEachIndexed
                // baselines and glyph origins from the current style, as the device's atlas
                val cur = fontFor(row, true, fsA * k)
                val fm = g.getFontMetrics(cur)
                val baseline = y + (pad + (r + 0.5f) * lh + fsA * 0.02f) * k + (fm.ascent - fm.descent) / 2f
                g.font = fontFor(row, bold, fsA * k)
                // both styles on the mean of their advances, as the device's atlas
                val fmRest = g.getFontMetrics(fontFor(row, false, fsA * k))
                var x = pad * k
                var c = 0
                while (c < row.length) {
                    val n = Character.charCount(row.codePointAt(c))
                    val glyph = row.substring(c, c + n)
                    g.drawString(glyph, x, baseline)
                    val frc = g.fontRenderContext
                    val wCur = fm.font.getStringBounds(glyph, frc).width
                    val wRest = fmRest.font.getStringBounds(glyph, frc).width
                    x += ((wCur + wRest) / 2).toFloat()
                    c += n
                }
            }
            slots[i] = focusAtlasContentRect(y.toFloat(), k, lyricWidth, layouts[i].metric.heightDp)
            y += h
        }
        val w = mask.width
        val hh = mask.height
        val a = IntArray(w * hh) { val p = mask.getRGB(it % w, it / w); val v = (p ushr 24) and 0xFF; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val bs = gaussianBlur(a, w, hh, 1.6 * density)
        val bl = gaussianBlur(a, w, hh, 5.0 * density)
        val outImg = BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB)
        for (j in a.indices) outImg.setRGB(j % w, j / w, ((a[j] and 0xFF) shl 16) or ((bs[j] and 0xFF) shl 8) or (bl[j] and 0xFF))
        return outImg to slots
    }
}
