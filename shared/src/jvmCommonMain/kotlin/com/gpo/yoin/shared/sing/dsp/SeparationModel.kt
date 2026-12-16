package com.gpo.yoin.shared.sing.dsp

/**
 * One call of Lyra-Sing-Lite: a normalised mix spectrogram chunk in, the vocal spectrogram out, both
 * `[1, 4, 512, 256]` floats (NCHW, channels [L_re, L_im, R_re, R_im], bins 1..512).
 * Android runs it on LiteRT (the app's LiteRtSeparationModel), the Mac on Core ML (the desktop's
 * MacSeparationModel); tests pass their own.
 */
interface SeparationModel : AutoCloseable {
    fun run(input: FloatArray, output: FloatArray)

    override fun close() {}
}
