package com.gpo.yoin.shared.sing

/** Per-sample gain interpolation shape of Sing's vocal level ([SingLiveMixCore]; Android's mixer, the Mac's tap). */
enum class SingRampCurve {
    /** Click-free 20 ms linear ramp for live vocal slider moves. */
    Linear,

    /** ~0.95 s ease-out cubic cut-in: vocals recede immediately and settle softly into the backing track. */
    EaseOutCubic,

    /** ~0.75 s ease-in-out exit: vocals rise smoothly back to 1.0 before swapping back to original stereo. */
    EaseInOut,
    ;

    fun evaluate(t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        return when (this) {
            Linear -> u
            EaseOutCubic -> {
                val inv = 1f - u
                1f - inv * inv * inv
            }
            EaseInOut -> {
                if (u < 0.5f) {
                    2f * u * u
                } else {
                    val k = -2f * u + 2f
                    1f - (k * k) * 0.5f
                }
            }
        }
    }
}
