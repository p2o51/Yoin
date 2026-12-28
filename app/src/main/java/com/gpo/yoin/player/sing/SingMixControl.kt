package com.gpo.yoin.player.sing

import com.gpo.yoin.shared.sing.SingLiveMixCore
import com.gpo.yoin.shared.sing.SingRampCurve
import com.gpo.yoin.shared.sing.SingVocalTrack

/**
 * What the audio thread's [SingMixerAudioProcessor] reads from the rest of the app: whether a 4-channel
 * Sing stream is expected, the gain to head for, how fast, and along which curve. Written from any
 * thread; the processor picks a change up at its next buffer through [generation].
 */
class SingMixControl {
    /**
     * While true a 4-channel PCM stream is a Sing stream [I_L, I_R, V_L, V_R] and is mixed to stereo.
     * False (the default): every format passes through untouched, a genuine quad file included.
     */
    @Volatile var expectQuad: Boolean = false

    /**
     * Where each logical channel sits in the decoded stream: [channelMap][0] is I_L's index, then I_R,
     * V_L, V_R. Identity unless a decoder was found to reorder (see QuadChannelOrderProbe).
     */
    @Volatile var channelMap: IntArray = IDENTITY

    @Volatile var targetGain: Float = 1f
        private set

    @Volatile var rampMs: Int = DEFAULT_RAMP_MS
        private set

    @Volatile var rampCurve: SingRampCurve = SingRampCurve.Linear
        private set

    /** Bumped by every [setTarget]; the processor starts a new ramp when it sees a new value. */
    @Volatile var generation: Int = 0
        private set

    /**
     * The song the live mixer takes the vocal out of (on-device Sing), set by [SingPlaybackSwitcher];
     * null: the original passes through. See [SingMixerAudioProcessor].
     */
    @Volatile var liveBinding: SingLiveBinding? = null

    /**
     * Set when Sing turns on: the next Sing stream starts at gain 1.0 — the mix, so swapping the
     * original stream for the 4-channel one is inaudible — and glides from there to [targetGain]
     * along [SingRampCurve.EaseOutCubic].
     */
    @Volatile var startAtUnity: Boolean = false

    @Synchronized
    fun setTarget(
        gain: Float,
        rampMs: Int = DEFAULT_RAMP_MS,
        curve: SingRampCurve = SingRampCurve.Linear,
    ) {
        targetGain = gain.coerceIn(0f, 1f)
        this.rampMs = rampMs.coerceAtLeast(0)
        this.rampCurve = curve
        generation++
    }

    companion object {
        /** Every live slider move ramps linearly over this long to prevent clicks. */
        const val DEFAULT_RAMP_MS = SingLiveMixCore.SLIDER_RAMP_MS

        /** Sing on (1.0 → vocal level) eases out smoothly over ~0.95 s. */
        const val CUT_IN_GLIDE_MS = SingLiveMixCore.CUT_IN_GLIDE_MS

        /** Sing off (vocal level → 1.0) eases in-out smoothly over ~0.75 s before restoring stereo. */
        const val CUT_OUT_GLIDE_MS = SingLiveMixCore.CUT_OUT_GLIDE_MS

        /** Alias kept for callers referencing the default Sing transition duration. */
        const val GLIDE_MS = CUT_IN_GLIDE_MS

        val IDENTITY = intArrayOf(0, 1, 2, 3)
    }
}

/**
 * A song's [track] bound to the live mixer, for the request [requestKey], and the player's period it
 * plays as ([periodUid], from the player's timeline; null: not checked). The mixer sets [engaged] the
 * first time V applies — the moment Sing audibly cuts in, which [SingPlaybackSwitcher] hands to
 * [SingController.onStreamHandedOver]. [reencoded]: as [SingSource.Live.reencoded].
 */
class SingLiveBinding(
    val track: SingVocalTrack,
    val requestKey: String,
    val periodUid: Any?,
    val reencoded: Boolean = false,
) {
    @Volatile var engaged: Boolean = false
}
