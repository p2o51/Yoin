package com.gpo.yoin.shared.sing

import kotlin.math.roundToInt

/**
 * The arithmetic of live Sing, frame by frame, with no audio framework around it: the vocal gain g and
 * its glides, the availability a and its ramp, and what a frame plays — the original X untouched, or
 *
 *     out = X − a·(1 − g)·V
 *
 * Android's Media3 mixer (SingMixerAudioProcessor) runs it on its audio thread; the Mac's Core Audio tap
 * runs a Swift port of it, checked against the golden vectors this file's rules produce
 * (shared/src/commonTest/resources/golden/sing-mix.json, `SingMixGoldenTest`). Windows will run it in
 * its PCM pump.
 *
 * - **g, the vocal gain** (the slider): [startRamp] heads for a new value sample by sample along a
 *   [SingRampCurve] — [SLIDER_RAMP_MS] linear for slider moves, [CUT_IN_GLIDE_MS] ease-out cubic from 1.0
 *   when Sing cuts in ([cutIn]), [CUT_OUT_GLIDE_MS] ease-in-out back to 1.0 when it turns off.
 * - **a, availability**: 0 where V isn't in (or the stream isn't placed on the song yet), 1 where it is,
 *   gliding linearly over [AVAILABILITY_RAMP_MS]. A caller looks [availabilityRampFrames] ahead, so a gap
 *   in V is the original vocal fading back in and out, never a step.
 *
 * One thread (the audio thread); allocates nothing.
 */
class SingLiveMixCore {
    /** The stream's rate: glides and the availability ramp are counted in its frames. */
    var sampleRate: Int = 0
        private set

    /** The gain applied to the last frame (g). */
    var gain: Float = 1f
        private set

    private var rampStartGain = 1f
    private var rampTarget = 1f
    private var rampTotal = 0
    private var rampElapsed = 0
    private var rampCurve = SingRampCurve.Linear

    /** a after the last frame, 0..1. */
    var availability: Float = 0f

    /** Frames a's ramp takes (≥ 1): where V ends within this many frames, a starts down now. */
    var availabilityRampFrames: Int = 1
        private set
    private var availabilityStep = 1f

    /** Whether g is still gliding. */
    val isRamping: Boolean get() = rampTotal > 0 && rampElapsed < rampTotal

    /** Counts glides and the availability ramp at [rate] from now on (a rate ≤ 0 changes nothing). */
    fun configure(rate: Int) {
        if (rate <= 0) return
        sampleRate = rate
        availabilityRampFrames = maxOf(1, AVAILABILITY_RAMP_MS * rate / 1000)
        availabilityStep = 1f / availabilityRampFrames
    }

    /** Sets the stream's rate for glides only, as Android's quad mode does (a is not used there). */
    fun configureGainOnly(rate: Int) {
        sampleRate = rate
    }

    /** g is [value] at once, no glide. */
    fun setGain(value: Float) {
        gain = value
        rampStartGain = value
        rampTarget = value
        rampTotal = 0
        rampElapsed = 0
    }

    /** g at once, leaving the glide's other state (start, curve) as it was (Android's first-buffer rule). */
    fun jumpGain(value: Float) {
        gain = value
        rampTotal = 0
    }

    /**
     * g heads for [target] over [ms] along [curve], from where it is now. A glide too short for one frame
     * at this rate lands at once.
     */
    fun startRamp(target: Float, ms: Int, curve: SingRampCurve) {
        val samples = (ms.toLong() * sampleRate / 1000L).toInt()
        if (samples <= 0) {
            gain = target
            rampStartGain = target
            rampTarget = target
            rampTotal = 0
            rampElapsed = 0
            rampCurve = curve
            return
        }
        rampStartGain = gain
        rampTarget = target
        rampTotal = samples
        rampElapsed = 0
        rampCurve = curve
    }

    /** Sing cuts in: g from 1.0 (the mix itself, so the switch is inaudible) down to [target]. */
    fun cutIn(target: Float) {
        gain = 1f
        startRamp(target, CUT_IN_GLIDE_MS, SingRampCurve.EaseOutCubic)
    }

    /** g for the next frame (one step along the glide). */
    fun nextGain(): Float {
        if (rampTotal > 0 && rampElapsed < rampTotal) {
            rampElapsed++
            gain = if (rampElapsed >= rampTotal) {
                rampTotal = 0
                rampTarget
            } else {
                val progress = rampCurve.evaluate(rampElapsed.toFloat() / rampTotal.toFloat())
                rampStartGain + (rampTarget - rampStartGain) * progress
            }
        }
        return gain
    }

    /** Moves the glide on by [frames] frames that pass through untouched. */
    fun advanceGain(frames: Int) {
        if (rampTotal == 0) return
        repeat(frames) { nextGain() }
    }

    /** Resets g to 1.0 with no glide, and a to 0 (a new stream, nothing heard yet). */
    fun reset() {
        gain = 1f
        rampStartGain = 1f
        rampTarget = 1f
        rampTotal = 0
        rampElapsed = 0
        rampCurve = SingRampCurve.Linear
        availability = 0f
    }

    /**
     * One frame of live Sing: g moves one step, a one step towards [want] (V wanted here: placed, bound,
     * and in for at least the ramp ahead), and the answer is the scale s = a·(1 − g) to take V out with
     * — or [PASS] when the frame plays X untouched: a is 0, or V isn't readable here ([inVocal]: placed
     * and V in at this frame; [inSong]: the frame is within the song). Where V isn't readable a falls to
     * 0 at once: never subtract what isn't there.
     */
    fun step(want: Boolean, inVocal: Boolean, inSong: Boolean): Float {
        val g = nextGain()
        availability = if (want) minOf(1f, availability + availabilityStep) else maxOf(0f, availability - availabilityStep)
        if (availability > 0f && inVocal && inSong) return availability * (1f - g)
        if (availability > 0f && !inVocal) availability = 0f
        return PASS
    }

    companion object {
        /** [step]'s answer for a frame that plays the original untouched. */
        const val PASS = -1f

        /** Availability (V in or not) glides over this long. */
        const val AVAILABILITY_RAMP_MS = 120

        /** Every slider move ramps linearly over this long, so nothing clicks. */
        const val SLIDER_RAMP_MS = 20

        /** Sing on (1.0 → the vocal level) eases out over ~0.95 s. */
        const val CUT_IN_GLIDE_MS = 950

        /** Sing off (the vocal level → 1.0) eases in-out over ~0.75 s before the original plays alone. */
        const val CUT_OUT_GLIDE_MS = 750

        /** X − s·V, clipped to full scale (float output). */
        fun mixFloat(x: Float, scale: Float, vocal: Float): Float = (x - scale * vocal).coerceIn(-1f, 1f)

        /** X − s·V at 16 bits: [x] and [vocal] in −1..1, the result rounded and clipped to a 16-bit sample. */
        fun mix16(x: Float, scale: Float, vocal: Float): Short = clip16((x - scale * vocal) * 32768f)

        /** A float at 16-bit scale, rounded and clipped to a 16-bit sample. */
        fun clip16(v: Float): Short = v.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
}
