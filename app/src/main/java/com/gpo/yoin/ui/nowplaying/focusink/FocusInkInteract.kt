package com.gpo.yoin.ui.nowplaying.focusink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * The Focus interaction layer's knobs, at the focus-interact prototype's defaults (its 调参 panel; 51
 * hasn't tuned them). Change them here, in one place.
 */
object FocusInteractParams {
    // 点歌词：跳过去，池子被搅动 (a lyric tap seeks; the pool is stirred)
    /** How far the ink goes with the lyrics (1 = as far as they do). */
    const val SeekStir = 1.0

    /** The stirred band's width / the eddy's size (× 118 dp). */
    const val SeekBand = 1.0

    /** How long stirred ink takes to go back into the pool (s). */
    const val Relax = 1.6

    // 播放 / 暂停：涟漪 (play / pause: a ripple)
    /** How far the ripple swings the ink (dp). */
    const val RipAmp = 7.0

    /** The ripple's speed (dp/s). */
    const val RipSpeed = 240.0

    /** Its wavelength (dp). */
    const val RipLen = 46.0

    /** Its decay (s; larger goes further). */
    const val RipDamp = 1.0

    /** Ink density: denser where the ring squeezes, thinner where it stretches. */
    const val RipInk = 0.55

    // 下一首 / 上一首：横扫 (next / previous: a sweep)
    /** How far the sweep's front carries the ink (dp). */
    const val Sweep = 48.0

    /** Its speed (× the ripple's). */
    const val SweepSpeed = 2.2

    // 点屏幕呼出控件 (a tap summons the controls)
    /** How far the ink parts from the finger (dp). */
    const val Summon = 24.0

    // 暂停时的池子 (the pool while paused)
    /** The pool's flow rate while paused (1 = unchanged, 0 = still). */
    const val PauseFlow = 0.25

    /** How long it takes to slow down / come back (s). */
    const val PauseEase = 1.2

    // the seek glide (the app's own viscous scroll; the prototype's is 0.75 s + 0.07 s a line, ≤ 1.1 s)
    const val SeekPerLine = 0.07
    const val SeekMaxSec = 1.45

    /** Reduced motion: a seek is a cut, the lyrics fading in over this (s). */
    const val ReducedFade = 0.35

    /** At most this many impulses at once (the pool's uniform arrays). */
    const val MaxImpulses = 6
}

/** One impulse: a short-lived velocity field in the pool (dp, s). */
class FocusImpulse(
    /** 1 seek, 2 ripple, 3 push. */
    val type: Int,
    val x: Float,
    val y: Float,
    val seed: Float,
    val life: Double,
    // seek
    val a: Float = 0f,
    val b: Float = 0f,
    val dist: Float = 0f,
    val th: Float = 0f,
    val period: Double = 1.0,
    val pushAt: Double = 0.0,
    // ripple
    val c: Double = 0.0,
    val lam: Double = 0.0,
    val swing: Double = 0.0,
    val damp: Double = 1.0,
    val net: Double = 0.0,
    val carryX: Double = 0.0,
    val carryY: Double = 0.0,
    // push
    val sg: Float = 0f,
    val total: Double = 0.0,
) {
    var t = 0.0
}

/** A tap on lyric line [line] at ([xDp], [yDp]) in the stage: the song goes to [startMs]. */
class FocusLyricTap(val line: Int, val startMs: Long, val xDp: Float, val yDp: Float, val onText: Boolean)

/** Below this a line is as good as gone, and a tap there isn't meant for it. */
private const val FocusTapSeen = 0.35f

/** A tap this far (dp) above the first line in sight or under the last one still means that line. */
private const val FocusTapReach = 24f

/** The lyric column's own margin (dp) on both sides. */
internal const val FocusLyricMargin = 12f

/**
 * The lyric line a tap at ([x], [y]) (stage dp) means, from the lines as they are drawn this frame: the whole
 * width of the column, every row, and the gaps between lines (each half belongs to the line beside it), so the
 * column has no dead spots. Null where no line shows: outside the column, or on a line that has faded
 * ([FocusTapSeen]) into the ink, the edge or the controls. [startMs] gives a line's start.
 */
fun focusLyricTap(
    lines: List<FocusLineState>,
    metrics: List<FocusLineMetric>,
    frame: FocusLyricFrame,
    x: Float,
    y: Float,
    startMs: (Int) -> Long,
): FocusLyricTap? {
    if (x < frame.lyricX - FocusLyricMargin || x > frame.lyricX + frame.lyricWidth + FocusLyricMargin) return null
    fun bottom(l: FocusLineState) = l.y + metrics[l.index].heightDp * l.scale
    fun gap(l: FocusLineState) = max(max(l.y - y, y - bottom(l)), 0f)
    fun shown(l: FocusLineState) =
        l.opacityIn * l.entryOp * (1f - l.soak) * focusLyricCut(y.coerceIn(l.y, bottom(l)), frame)
    val (seen, gone) = lines.filter { it.set == 0 && it.index in metrics.indices }.partition { shown(it) >= FocusTapSeen }
    val nearest = seen.minByOrNull { gap(it) } ?: return null
    if (gap(nearest) > (if (gone.any { gap(it) == 0f }) 0f else FocusTapReach)) return null
    val onText = gap(nearest) == 0f && x >= frame.lyricX && x <= frame.lyricX + metrics[nearest.index].widthDp * nearest.scale
    return FocusLyricTap(nearest.index, startMs(nearest.index), x, y, onText)
}

/** What a seek did to the lyric lines: where they were, how far they go, and its own clock. */
class FocusSeekGlide(
    val from: Map<Int, Float>,
    val fromCenter: Map<Int, Float>,
    val dist: Float,
    val period: Double,
    val ghosts: List<FocusLineState>,
) {
    var t = 0.0
    val done: Boolean get() = t >= period + 0.05
}

/**
 * The interactions (the focus-interact prototype): every one is a short-lived velocity field in the
 * pool; the pool as drawn last frame is carried along it and let go back into the pool's own flow
 * ([FocusInkShaders] POOL `impulses`). Plus the pool's pace while paused, and the seek's glide.
 */
class FocusInkInteractions {
    private val impulses = ArrayList<FocusImpulse>(FocusInteractParams.MaxImpulses + 1)
    private var rnd = java.util.Random(7)

    /** The pool's flow rate: 1 playing, [FocusInteractParams.PauseFlow] paused, eased between. */
    var flowK = 1f
        private set

    var seek: FocusSeekGlide? = null
        private set

    /** Reduced motion: the lyrics' fade-in after a seek (1 = shown). */
    var reducedFade = 1f
        private set

    val active: Boolean get() = impulses.isNotEmpty()
    val count: Int get() = impulses.size

    private fun add(m: FocusImpulse) {
        impulses += m
        while (impulses.size > FocusInteractParams.MaxImpulses) impulses.removeAt(0)
    }

    private fun seed() = rnd.nextFloat() * 50f

    fun clear() {
        impulses.clear()
        seek = null
    }

    /** The song goes elsewhere (a drag on the progress bar): the tapped line's glide gives way to it. */
    fun dropSeek() {
        seek = null
        reducedFade = 1f
    }

    /**
     * A ring from a transport key: "play" pushes outward, "pause" draws in a little, "next" / "prev" sweep
     * the ink right / left on a faster front.
     */
    fun ripple(x: Float, y: Float, kind: String) {
        val p = FocusInteractParams
        val sweep = kind == "next" || kind == "prev"
        val dir = if (kind == "prev") -1.0 else 1.0
        val c = p.RipSpeed * if (sweep) p.SweepSpeed else if (kind == "pause") 0.8 else 1.0
        val d = p.RipAmp * if (kind == "pause") 0.8 else 1.0
        val net = when (kind) {
            "play" -> 1.4 * d
            "pause" -> -1.1 * d
            else -> 0.6 * d
        }
        val damp = p.RipDamp * if (sweep) 1.5 else 1.0
        add(
            FocusImpulse(
                type = 2, x = x, y = y, seed = seed(), life = damp * 4 + 3 * p.Relax,
                c = c, lam = p.RipLen, swing = d, damp = damp, net = net,
                carryX = if (sweep) dir * p.Sweep else 0.0,
            ),
        )
    }

    /** Ink parted from a point over [period] s ([total] dp; negative gathers it in). */
    fun push(x: Float, y: Float, total: Double, sg: Float, period: Double) {
        if (total == 0.0) return
        add(FocusImpulse(type = 3, x = x, y = y, seed = seed(), life = period + 4 * FocusInteractParams.Relax, sg = sg, total = total, period = period))
    }

    /**
     * A lyric tap seeks from line [fromIdx] to [toIdx]: the lines glide from where they are ([lines], this
     * frame) to their new places; the ink between the tapped line's old place and the current slot is
     * dragged with them. [settledY] gives line i's top once [toIdx] is current (dp).
     */
    fun seek(
        lines: List<FocusLineState>,
        metrics: List<FocusLineMetric>,
        frame: FocusLyricFrame,
        fromIdx: Int,
        toIdx: Int,
        settledY: (Int) -> Float?,
        reduced: Boolean,
    ) {
        val p = FocusInteractParams
        val n = abs(toIdx - fromIdx)
        if (n == 0) return
        val period = min(p.SeekMaxSec, FocusInkParams.ScrollSec + p.SeekPerLine * max(0, n - 1))
        val from = HashMap<Int, Float>()
        val fromC = HashMap<Int, Float>()
        val ghosts = ArrayList<FocusLineState>()
        for (l in lines) {
            from[l.index] = l.y
            fromC[l.index] = l.yCenter
        }
        val sR = (FocusInkParams.FsRest / FocusInkParams.FsActive).toFloat()
        val y1 = settledY(toIdx) ?: frame.winTop
        val y0 = from[toIdx] ?: (y1 + 220f * sign((toIdx - fromIdx).toFloat()))
        val dist = y1 - y0
        for (l in lines) if (settledY(l.index) == null && !l.exitOn) ghosts += l
        if (reduced) {
            reducedFade = 0f
            seek = null
            return
        }
        seek = FocusSeekGlide(from, fromC, dist, period, ghosts)
        if (p.SeekStir <= 0.0) return
        val h = metrics.getOrNull(toIdx)?.heightDp ?: 38f
        val ycF = y0 + h * sR / 2f
        val ycT = y1 + h / 2f
        val d = ycT - ycF
        val th = (if (d < 0) 1.0 else -1.0) * p.SeekStir * min(2.6, max(0.4, abs(d) / 90.0))
        val w = min(frame.lyricWidth, metrics.getOrNull(toIdx)?.widthDp ?: frame.lyricWidth)
        add(
            FocusImpulse(
                type = 1, x = frame.lyricX + w / 2f, y = (ycF + ycT) / 2f, seed = seed(),
                life = period + 0.55 + 4.5 * p.Relax,
                a = (118 * p.SeekBand).toFloat(),
                b = (max(34.0, abs(d) / 2.0 + 16.0) * (0.7 + 0.3 * p.SeekBand)).toFloat(),
                dist = d, th = th.toFloat(), period = period, pushAt = period + 0.55,
            ),
        )
    }

    fun step(dt: Double, playing: Boolean) {
        val p = FocusInteractParams
        val kT = if (playing) 1f else p.PauseFlow.toFloat()
        flowK += (kT - flowK) * (1f - exp(-dt * 3 / p.PauseEase).toFloat())
        if (abs(flowK - kT) < 1e-4f) flowK = kT
        for (m in impulses) m.t += dt
        impulses.removeAll { it.t >= it.life }
        seek?.let {
            it.t += dt
            if (it.done) seek = null
        }
        if (reducedFade < 1f) reducedFade = min(1f, reducedFade + (dt / p.ReducedFade).toFloat())
    }

    /**
     * The impulses' uniforms (prototype impUniforms): uImpA origin x, y, size a, size b (dp); uImpB type and
     * this instant's speeds; uImpC carry x, y (dp/s), relax rate (1/s), seed.
     */
    fun fill(a: FloatArray, b: FloatArray, c: FloatArray) {
        a.fill(0f)
        b.fill(0f)
        c.fill(0f)
        val relax = FocusInteractParams.Relax
        for ((j, m) in impulses.withIndex()) {
            val o = j * 4
            val t = m.t
            when (m.type) {
                1 -> {
                    // the jet follows the lyrics' own ease (cubic out), the eddy turns a little longer
                    val u = t / m.period
                    val te = m.period + 0.6
                    val ue = t / te
                    val jet = if (u < 1) m.dist * FocusInteractParams.SeekStir * 3 * (1 - u) * (1 - u) / m.period else 0.0
                    val eddy = if (ue < 1) m.th * 2 * (1 - ue) / te else 0.0
                    val churn = FocusInteractParams.SeekStir * abs(m.dist) * 0.9 / m.period * exp(-t / (m.period * 0.8))
                    val rate = if (t < m.pushAt) 0.0 else sstep(m.pushAt, m.pushAt + 0.35, t) / relax
                    set(a, o, m.x, m.y, m.a, m.b)
                    set(b, o, 1f, jet.toFloat(), eddy.toFloat(), churn.toFloat())
                    set(c, o, 0f, 0f, rate.toFloat(), m.seed)
                }
                2 -> {
                    val r = m.c * t
                    val dec = exp(-t / m.damp)
                    val amp = m.swing * 2 * PI / m.lam * m.c * dec
                    val net = m.net * m.c / (m.lam * sqrt(PI)) * dec
                    val cv = m.c / (m.lam * 1.3 * sqrt(PI)) * sqrt(dec)
                    set(a, o, m.x, m.y, r.toFloat(), m.lam.toFloat())
                    set(b, o, 2f, amp.toFloat(), net.toFloat(), m.c.toFloat())
                    set(c, o, (m.carryX * cv).toFloat(), (m.carryY * cv).toFloat(), (1 / relax).toFloat(), m.seed)
                }
                else -> {
                    val u = t / m.period
                    val v = if (u < 1) m.total * 2 * (1 - u) / m.period else 0.0
                    val dn = m.total / m.sg * 1.5 * if (u < 1) 1 - (1 - u) * (1 - u) else exp(-(t - m.period) / relax)
                    set(a, o, m.x, m.y, m.sg, 0f)
                    set(b, o, 3f, v.toFloat(), dn.toFloat(), 0f)
                    set(c, o, 0f, 0f, if (t < m.period) 0f else (1 / relax).toFloat(), m.seed)
                }
            }
        }
    }

    private fun set(arr: FloatArray, o: Int, x: Float, y: Float, z: Float, w: Float) {
        arr[o] = x
        arr[o + 1] = y
        arr[o + 2] = z
        arr[o + 3] = w
    }
}

/**
 * The seek's glide over the lines of this frame: each line goes from where it was at the tap to its new
 * place on the scroll's ease (cubic out); a line that wasn't there comes in from the side the lyrics come
 * from, gathering out of the ink; lines the seek pushed out of the window go with the lyrics, fading.
 */
fun focusSeekLines(lines: List<FocusLineState>, glide: FocusSeekGlide?, enDur: Double = FocusInkParams.EnDur): List<FocusLineState> {
    if (glide == null) return lines
    val u = (glide.t / glide.period).coerceIn(0.0, 1.0)
    val eS = (1 - (1 - u) * (1 - u) * (1 - u)).toFloat()
    val present = HashSet<Int>()
    val out = ArrayList<FocusLineState>(lines.size + glide.ghosts.size)
    for (l in lines) {
        present += l.index
        val y0 = glide.from[l.index]
        if (y0 != null) {
            val y = y0 + (l.y - y0) * eS
            out += l.copy(y = y, yCenter = y + (l.yCenter - l.y), moving = true)
        } else {
            val y = l.y - glide.dist * (1 - eS)
            val a = glide.t / enDur
            val enP = (1 - sstep(0.0, 1.0, a)).let { Math.pow(it, 1.3) }.toFloat()
            out += l.copy(
                y = y,
                yCenter = y + (l.yCenter - l.y),
                entry = max(l.entry, enP),
                opacityIn = min(l.opacityIn, sstep(0.0, 0.25, a).toFloat()),
                moving = true,
            )
        }
    }
    val fade = 1f - u.toFloat()
    for (g in glide.ghosts) {
        if (g.index in present) continue
        val y = g.y + glide.dist * eS
        // (no longer the line being sung: it has no room of its own, and no ground)
        out += g.copy(
            rel = if (g.rel == 0) -1 else g.rel, cur = g.cur * fade,
            y = y, yCenter = y + (g.yCenter - g.y), entryOp = g.entryOp * fade, moving = true,
        )
    }
    return out
}
