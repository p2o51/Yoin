package com.gpo.yoin.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.MpegAudioUtil
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp3.Mp3Extractor

/*
 * The mp3 a Plex server makes on the way has a variable bit rate whatever rate was asked for (LAME by quality; its
 * first frames are often 32 kbit/s), no length and no seek table. Its bytes say nothing about time, so here the server
 * tells how long the song is, a seek asks it to begin at a time, and the frames heard say where a lost connection
 * goes on.
 */

/** A position in such an mp3: the time the server was asked to begin at, and how many bytes have come since. */
internal object PlexMp3Position {
    private const val BYTES = 32

    fun at(ms: Long): Long = ms shl BYTES

    fun startMs(position: Long): Long = position ushr BYTES

    fun bytes(position: Long): Long = position and 0xFFFF_FFFFL
}

/** What time each of the last frames of an mp3 begins at, by reading along. */
@OptIn(UnstableApi::class)
internal class PlexMp3Clock(
    /** [PlexMp3Position.startMs] of the reads this follows. */
    val seekMs: Long,
    private var bytes: Long,
    atMs: Long,
) {
    private class Frame(val at: Long, val us: Long)

    private val header = MpegAudioUtil.Header()
    private var us = atMs * 1_000
    private val frames = ArrayDeque(listOf(Frame(bytes, us)))
    private var last4 = 0
    private var fresh = 0
    private var left = 0

    fun read(data: ByteArray, offset: Int, length: Int) {
        var i = offset
        val end = offset + length
        while (i < end) {
            if (left > 0) {
                val step = minOf(left, end - i)
                left -= step
                bytes += step
                i += step
                continue
            }
            last4 = (last4 shl Byte.SIZE_BITS) or (data[i].toInt() and 0xFF)
            i++
            bytes++
            fresh++
            if (fresh < HEADER || !header.setForHeaderData(last4)) continue
            frames.addLast(Frame(bytes - HEADER, us))
            if (frames.size > KEPT) frames.removeFirst()
            us += header.samplesPerFrame * C.MICROS_PER_SECOND / header.sampleRate
            left = header.frameSize - HEADER
            fresh = 0
        }
    }

    /** The time of the frame that byte [at] is in; null when it hasn't been read, or long ago. */
    fun msAt(at: Long): Long? = if (at > bytes) null else frames.lastOrNull { it.at <= at }?.let { it.us / 1_000 }

    private companion object {
        const val HEADER = 4

        /** Far more than the extractor ever reads ahead. */
        const val KEPT = 512
    }
}

/** Opens a song that says [DURATION_HEADER] with [PlexMp3Extractor], and everything else as [others] does. */
@OptIn(UnstableApi::class)
internal class PlexMp3ExtractorsFactory(private val others: ExtractorsFactory) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = others.createExtractors()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> {
        val duration = responseHeaders[DURATION_HEADER]?.firstOrNull() ?: return others.createExtractors(uri, responseHeaders)
        return arrayOf(PlexMp3Extractor(duration.toLongOrNull()))
    }

    companion object {
        /** From [PlexSongDataSource]: this is a converted mp3, this many milliseconds long. Empty when nobody knows. */
        const val DURATION_HEADER = "X-Yoin-Plex-Mp3-Ms"
    }
}

/** Media3's own mp3 reader, begun anew at every seek with the time the server begins at. */
@OptIn(UnstableApi::class)
internal class PlexMp3Extractor(durationMs: Long?) : Extractor {
    private val seekMap: SeekMap =
        if (durationMs == null || durationMs <= 0) SeekMap.Unseekable(C.TIME_UNSET) else ByTime(durationMs)
    private lateinit var output: ExtractorOutput
    private var frames = framesFrom(0)

    override fun sniff(input: ExtractorInput): Boolean = true

    override fun init(output: ExtractorOutput) {
        val track = output.track(0, C.TRACK_TYPE_AUDIO)
        output.endTracks()
        output.seekMap(seekMap)
        this.output = OneTrack(track)
        frames.init(this.output)
    }

    override fun seek(position: Long, timeUs: Long) {
        frames = framesFrom(PlexMp3Position.startMs(position)).also { it.init(output) }
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = frames.read(input, seekPosition)

    override fun release() = Unit

    private fun framesFrom(ms: Long) =
        Mp3Extractor(Mp3Extractor.FLAG_DISABLE_ID3_METADATA, ms * 1_000).apply { disableSeeking() }

    /** The track stays when the reader is replaced; the reader's own idea of seeking is not passed on. */
    private class OneTrack(private val track: TrackOutput) : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput = track

        override fun endTracks() = Unit

        override fun seekMap(seekMap: SeekMap) = Unit
    }

    private class ByTime(private val durationMs: Long) : SeekMap {
        override fun isSeekable(): Boolean = true

        override fun getDurationUs(): Long = durationMs * 1_000

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            // At the very end the server has nothing to send: the player skips what comes before.
            val ms = (timeUs / 1_000).coerceIn(0, (durationMs - LAST_MS).coerceAtLeast(0))
            return SeekMap.SeekPoints(SeekPoint(ms * 1_000, PlexMp3Position.at(ms)))
        }
    }

    private companion object {
        const val LAST_MS = 1_000L
    }
}
