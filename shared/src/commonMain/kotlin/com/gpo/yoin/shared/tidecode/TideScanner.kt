package com.gpo.yoin.shared.tidecode

/**
 * How hard [TideReader] looks. [STILL] (a picture someone shared or a screenshot): every place, codes from 14 px
 * tall, both formats, the 12 likeliest mark candidates per polarity. [FRAME] (a camera frame, many a second): codes
 * from 28 px tall (a photo needs ~32 px to read anyway, docs/tidecode-prototype.md), v2 only, a coarser search and
 * the 3 likeliest candidates (the real mark ranked first in every photo of the real-image bench, 2026-12-21);
 * [FRAME_V1]: the old v1 codes alone, which [TideScanner] looks for every few frames.
 */
internal data class TideReadOptions(
    val minCodePx: Double,
    val v1: Boolean,
    val v2: Boolean,
    val maxMarks: Int = 12,
    val coarseStride: Double = 0.12,
) {
    companion object {
        val STILL = TideReadOptions(minCodePx = 14.0, v1 = true, v2 = true)
        val FRAME = TideReadOptions(minCodePx = 28.0, v1 = false, v2 = true, maxMarks = 3, coarseStride = 0.18)
        val FRAME_V1 = FRAME.copy(v1 = true, v2 = false)
    }
}

/**
 * Reads codes from a camera's frames. Only the frame's middle [reticle] (a band, full width, that share of the
 * height: what the viewfinder's guide frames; 1: all of it) is read; a code counts once two of the last [WINDOW] frames read the
 * same ID (a single frame's misread can't get through); every [V1_EVERY]th frame looks for the old v1 codes instead
 * (v1's ring search runs over the whole band, so it gets a frame of its own and never more than the middle
 * [V1_RETICLE]), and two v1 reads still fit the window.
 *
 * [middleToo]: of every [V1_EVERY] frames the first reads the middle half, which is quicker and finds smaller codes there
 * (fewer other marks compete), and only the second all of [reticle]; two of those still fit the window.
 * One scanner per camera session; not thread-safe.
 */
class TideScanner(private val reticle: Double = 0.5, private val middleToo: Boolean = false) {
    private val recent = ArrayDeque<Long?>()
    private var frames = 0

    init {
        require(reticle > 0 && reticle <= 1)
    }

    /** The code in [frame] once a second frame agrees; null until then (and for frames without a code). */
    fun offer(frame: TideGray): TideCodeReading? {
        val turn = frames++ % V1_EVERY
        val v1 = turn == V1_EVERY - 1
        val options = if (v1) TideReadOptions.FRAME_V1 else TideReadOptions.FRAME
        val share = if (v1 || (middleToo && turn == 0)) minOf(reticle, V1_RETICLE) else reticle
        val bandHeight = (frame.height * share).toInt().coerceIn(1, frame.height)
        val top = (frame.height - bandHeight) / 2
        val band = if (bandHeight == frame.height) {
            frame
        } else {
            TideGray(frame.width, bandHeight, frame.luma.copyOfRange(top * frame.width, (top + bandHeight) * frame.width))
        }
        val reading = TideReader(band, options).read()
            ?.let { r -> r.copy(corners = r.corners.mapIndexed { i, v -> if (i % 2 == 1) v + top else v }) }
        recent.addLast(reading?.id)
        if (recent.size > WINDOW) recent.removeFirst()
        val id = reading?.id ?: return null
        return if (recent.count { it == id } >= 2) reading else null
    }

    /** Forgets earlier frames (the camera moved to another picture). */
    fun reset() {
        recent.clear()
        frames = 0
    }

    companion object {
        const val WINDOW = 4
        const val V1_EVERY = 3
        const val V1_RETICLE = 0.5
    }
}
