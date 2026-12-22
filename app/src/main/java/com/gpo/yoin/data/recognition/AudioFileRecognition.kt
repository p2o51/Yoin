package com.gpo.yoin.data.recognition

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * 识别 on an audio file in the Inbox (YOI-146: a file picked from the "+" sheet's 文件, or one shared in): which song
 * a short excerpt of it is. Answers [RecognitionState.Match], [RecognitionState.NoMatch] or [RecognitionState.Error]
 * ([RecognitionError.Microphone] there means the file couldn't be decoded).
 */
fun interface AudioFileRecognizer {
    suspend fun recognize(file: File): RecognitionState
}

/** An excerpt of a file as 16-bit little-endian mono PCM at [sampleRate]. */
class PcmExcerpt(val bytes: ByteArray, val sampleRate: Int) {
    val durationMs: Long get() = bytes.size / 2 * 1000L / sampleRate
}

/**
 * Decodes up to [lengthMs] of [file] from [startMs] (or from the start when the file is shorter) with the platform's
 * decoders, mixed down to mono and resampled to [sampleRate] (ShazamKit's signatures take 48 kHz). Null when the
 * file has no audio track Android can decode.
 */
suspend fun decodeAudioExcerpt(
    file: File,
    sampleRate: Int = MicrophoneCapture.SAMPLE_RATE_HZ,
    startMs: Long = FILE_EXCERPT_START_MS,
    lengthMs: Long = SongRecognizer.MAX_LISTEN_MS,
): PcmExcerpt? = withContext(Dispatchers.IO) {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(file.absolutePath)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return@withContext null
        val format = extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
        // A song's opening is often quiet: from [startMs] in when there is that much after it, else from the start.
        val fromUs = if (durationUs > (startMs + lengthMs) * 1000) startMs * 1000 else 0L
        if (fromUs > 0) extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext null
        val decoder = MediaCodec.createDecoderByType(mime).also { codec = it }
        decoder.configure(format, null, null, 0)
        decoder.start()
        var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val mono = ShortArrayBuilder()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        while (!outputDone) {
            ensureActive()
            if (!inputDone) {
                val inIndex = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inIndex >= 0) {
                    val buffer = decoder.getInputBuffer(inIndex) ?: error("no input buffer")
                    val read = extractor.readSampleData(buffer, 0)
                    if (read < 0) {
                        decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIndex, 0, read, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outIndex = decoder.dequeueOutputBuffer(info, CODEC_TIMEOUT_US)
            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val out = decoder.outputFormat
                    rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                outIndex >= 0 -> {
                    val buffer = decoder.getOutputBuffer(outIndex)
                    if (buffer != null && info.size > 0 && info.presentationTimeUs >= fromUs) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val samples = buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val frames = samples.remaining() / channels.coerceAtLeast(1)
                        for (f in 0 until frames) {
                            var sum = 0
                            for (c in 0 until channels) sum += samples.get(f * channels + c)
                            mono.add((sum / channels.coerceAtLeast(1)).toShort())
                        }
                    }
                    decoder.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            if (mono.size >= lengthMs * rate / 1000) break
        }
        if (mono.size == 0) return@withContext null
        PcmExcerpt(resamplePcm16(mono.toArray(), rate, sampleRate), sampleRate)
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        extractor.release()
    }
}

/** [samples] at [from] Hz as 16-bit little-endian PCM at [to] Hz (linear interpolation: plenty for a signature). */
internal fun resamplePcm16(samples: ShortArray, from: Int, to: Int): ByteArray {
    if (samples.isEmpty() || from <= 0 || to <= 0) return ByteArray(0)
    val outCount = (samples.size.toLong() * to / from).toInt().coerceAtLeast(1)
    val out = ByteArray(outCount * 2)
    for (i in 0 until outCount) {
        val pos = i.toDouble() * from / to
        val a = pos.toInt().coerceAtMost(samples.size - 1)
        val b = (a + 1).coerceAtMost(samples.size - 1)
        val v = (samples[a] + (samples[b] - samples[a]) * (pos - a)).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        out[2 * i] = (v and 0xFF).toByte()
        out[2 * i + 1] = (v shr 8 and 0xFF).toByte()
    }
    return out
}

private class ShortArrayBuilder {
    private var data = ShortArray(1 shl 16)
    var size = 0
        private set

    fun add(value: Short) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = value
    }

    fun toArray(): ShortArray = data.copyOf(size)
}

/** Where in a file its excerpt starts, when the file is long enough (past most intros). */
const val FILE_EXCERPT_START_MS: Long = 30_000L

private const val CODEC_TIMEOUT_US = 10_000L
