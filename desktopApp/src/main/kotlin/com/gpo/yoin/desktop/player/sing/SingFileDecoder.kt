package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.shared.sing.SingProgressivePcm
import com.gpo.yoin.shared.sing.SingVocalTrack
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred

/**
 * Decodes a song's file into a [SingProgressivePcm] as the separation needs it (Android's SingStreamDecoder, over the
 * Swift decoder: AVAssetReader, the same decode AVPlayer plays). A lossless file ([seekable]) is decoded from where the
 * listener is ([wantFrame], moved as they seek), then on to the end, then the start; other formats in one pass from
 * the start (a lossy decode from another place needn't give the same samples). On a local file this runs far faster
 * than the song (hundreds of times), so the separation hardly ever waits for it.
 */
class SingFileDecoder(
    private val native: SingNative,
    private val fileUri: String,
    private val seekable: Boolean,
    private val work: SingWorkFiles,
) {
    /** The PCM, once the file's format is known. */
    val format = CompletableDeferred<SingProgressivePcm>()

    /** The first frame the separation waits for (−1: none yet); a seekable decode jumps there. */
    @Volatile var wantFrame: Long = -1

    /** Before the format is known: where the listener is, so the first segment starts there. */
    @Volatile var wantMs: Long = 0

    /** Segments decoded (a seekable file decoded from the listener's place is 2: there to the end, then the start). */
    @Volatile var segments = 0
        private set

    /** Decodes until the song is all in or [cancelled]. Throws [SingProgressivePcm.Misplaced] when a segment didn't line up. */
    fun run(cancelled: () -> Boolean) {
        val left = FloatArray(BUFFER_FRAMES)
        val right = FloatArray(BUFFER_FRAMES)
        var pcm: SingProgressivePcm? = null
        try {
            var startMs = if (seekable) wantMs.coerceAtLeast(0L) else 0L
            var target = 0
            while (!cancelled()) {
                native.openDecoder(fileUri, startMs).use { d ->
                    val p = pcm ?: newPcm(d).also {
                        pcm = it
                        target = (startMs * it.sampleRate / 1000).toInt()
                        format.complete(it)
                    }
                    segments++
                    decodeSegment(d, p, target, left, right, cancelled)
                }
                val p = pcm ?: break
                if (p.isComplete || cancelled()) break
                val want = wantFrame.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                val next = p.nextSegmentStart(if (seekable) want else 0)
                if (next < 0) break
                if (!seekable && next > 0) throw IOException("decoding stopped before the song's end")
                target = next
                startMs = next.toLong() * 1000 / p.sampleRate
            }
        } catch (e: Throwable) {
            if (!format.isCompleted) format.completeExceptionally(e)
            throw e
        }
    }

    private fun newPcm(d: SingDecoderHandle): SingProgressivePcm {
        val rate = d.sampleRate
        if (rate <= 0) throw IOException("no sample rate")
        val estimate = d.estimatedFrames.takeIf { it > 0 }?.coerceAtMost(SingVocalTrack.MAX_FRAMES.toLong())?.toInt()
        val capacity = (if (estimate != null) estimate + estimate / 20L + 10L * rate else MAX_UNKNOWN_SECONDS * rate)
            .coerceAtMost(SingVocalTrack.MAX_FRAMES.toLong()).toInt()
        return SingProgressivePcm(work.floats(capacity), work.floats(capacity), capacity, rate, estimate)
    }

    /**
     * One decoder's run, each buffer at the frame the decoder places it: until it joins frames already in, reaches the
     * end of the stream, or (seekable) the listener jumped somewhere this segment won't get to soon.
     */
    private fun decodeSegment(
        d: SingDecoderHandle,
        p: SingProgressivePcm,
        target: Int,
        left: FloatArray,
        right: FloatArray,
        cancelled: () -> Boolean,
    ) {
        var begun = false
        var segmentStart = 0
        while (!cancelled()) {
            val (start, count) = try {
                d.read(left, right, BUFFER_FRAMES)
            } catch (e: IOException) {
                // A file that breaks off near its end (AVFoundation stops there too): the song ends where it broke.
                val estimate = p.estimatedFrames ?: throw e
                if (!begun || p.segmentCursor < estimate - BROKEN_END_SECONDS * p.sampleRate) throw e
                p.endOfStream()
                return
            }
            if (start < 0 || start > p.capacity) throw IOException("segment placed at $start")
            if (count == 0) {
                if (!begun) p.beginSegment(start.toInt(), target)
                // Where the decoder says the song ends: what was written past it is padding.
                p.endOfStream((p.segmentCursor - start.toInt()).coerceAtLeast(0))
                return
            }
            if (!begun || start.toInt() != p.segmentCursor) {
                if (begun) p.endSegment()
                p.beginSegment(start.toInt(), target)
                if (!begun) segmentStart = start.toInt()
                begun = true
            }
            if (!p.write(left, right, count)) {
                p.endSegment()
                return
            }
            if (seekable) {
                val want = wantFrame
                if (want >= 0 && !p.isDecoded(want.toInt(), want.toInt() + 1) &&
                    (want < segmentStart || want > p.segmentCursor + RETARGET_FRAMES_SECONDS * p.sampleRate)
                ) {
                    p.endSegment()
                    return
                }
            }
        }
        if (begun) p.endSegment()
    }

    companion object {
        private const val BUFFER_FRAMES = 1 shl 15

        /** A file that doesn't say how long it is: room for this much. */
        private const val MAX_UNKNOWN_SECONDS = 20L * 60

        /** A read that fails this close to the file's stated end is taken as the end. */
        private const val BROKEN_END_SECONDS = 30

        /** A seekable decode jumps to a wanted frame this far past where it is. */
        private const val RETARGET_FRAMES_SECONDS = 30

        /** Formats decoded sample-exactly from any place (the others go from the start). */
        private val LOSSLESS = setOf("flac", "wav", "wave", "aif", "aiff", "aifc", "caf")

        fun seekable(suffix: String?): Boolean = suffix?.lowercase()?.removePrefix(".") in LOSSLESS
    }
}
