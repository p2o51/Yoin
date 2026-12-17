package com.gpo.yoin.desktop.player.sing

import com.gpo.yoin.desktop.player.ComPtr
import com.gpo.yoin.desktop.player.WinRt
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI

/**
 * Sing's decoder on Windows (YOI-139, groundwork: nothing opens it yet): Media Foundation's source reader, the OS
 * decoder, as AVAssetReader is the Mac's (SingDecoder.swift). It reads a local file many times faster than real time
 * — libVLC can't, its callbacks come at the playing pace — as 32-bit float at the file's own rate, from any position:
 * the first buffer at the frame its timestamp gives, the rest following on ([SingDecoderHandle.read]). A seek may land
 * early — in a FLAC file without a SEEKTABLE Media Foundation starts from the beginning, or can't seek at all — but
 * never misplaced.
 *
 * Formats are Windows': MP3, AAC / ALAC (MP4), FLAC and WAV everywhere; Ogg / Opus only with the Store's codec
 * extensions installed (otherwise [open] fails and the song can't be sung, as on the Mac).
 *
 * Over JNA, as [com.gpo.yoin.desktop.player.WindowsMediaControls] does WinRT: mfplat / mfreadwrite exports and vtable
 * calls by slot. Slots from the Windows SDK's mfobjects.h / mfreadwrite.h (IUnknown 0–2; IMFAttributes 3–32;
 * IMFSample's own from 33). Windows x64 only.
 */
class MediaFoundationDecoder private constructor(
    private val reader: ComPtr,
    override val sampleRate: Int,
    private val channels: Int,
    /** Bytes per sample: 4 = 32-bit float; 2, 3 = 16-, 24-bit integer PCM (a decoder that offers no float). */
    private val sampleBytes: Int,
    private val isFloat: Boolean,
    override val estimatedFrames: Long,
) : SingDecoderHandle {
    private val actualStream = IntByReference()
    private val streamFlags = IntByReference()
    private val timestamp = LongByReference()
    private val sampleOut = PointerByReference()
    private val bufferOut = PointerByReference()
    private val locked = PointerByReference()
    private val maxLength = IntByReference()
    private val curLength = IntByReference()

    /** Decoded frames not handed out yet: [pendingCount] interleaved frames from [pendingOffset], at song frame [pendingStart]. */
    private var pending = FloatArray(0)
    private var pendingOffset = 0
    private var pendingCount = 0
    private var pendingStart = 0L

    /** Where the last buffer handed out ended (−1: none yet): the next one follows on from here. */
    private var cursor = -1L
    private var ended = false
    private var closed = false

    override fun read(left: FloatArray, right: FloatArray, max: Int): Pair<Long, Int> {
        check(!closed) { "decoder closed" }
        while (pendingCount == 0) {
            if (ended) return (if (cursor >= 0) cursor else estimatedFrames.coerceAtLeast(0L)) to 0
            fill()
        }
        val n = minOf(max, left.size, right.size, pendingCount)
        var p = pendingOffset * channels
        for (i in 0 until n) {
            val l = pending[p]
            left[i] = l
            right[i] = if (channels >= 2) pending[p + 1] else l
            p += channels
        }
        val start = pendingStart
        pendingStart += n
        pendingOffset += n
        pendingCount -= n
        cursor = pendingStart
        return start to n
    }

    /** One ReadSample: its frames into [pending], or [ended]. */
    private fun fill() {
        sampleOut.value = null
        val hr = reader.call(
            SLOT_READ_SAMPLE, FIRST_AUDIO_STREAM, 0, actualStream, streamFlags, timestamp, sampleOut,
        )
        if (hr < 0) throw IOException("Media Foundation couldn't read the song (0x%08X)".format(hr))
        val flags = streamFlags.value
        if (flags and FLAG_ERROR != 0) throw IOException("Media Foundation stopped reading the song")
        if (flags and FLAG_TYPE_CHANGED != 0) throw IOException("the song's format changed mid-file")
        val sample = sampleOut.value?.let(::ComPtr)
        try {
            if (sample != null) take(sample, timestamp.value)
        } finally {
            sample?.release()
        }
        if (flags and FLAG_END_OF_STREAM != 0) ended = true
    }

    private fun take(sample: ComPtr, hns: Long) {
        bufferOut.value = null
        WinRt.check(sample.call(SLOT_CONVERT_TO_CONTIGUOUS_BUFFER, bufferOut), "IMFSample.ConvertToContiguousBuffer")
        val buffer = ComPtr(bufferOut.value ?: throw IOException("no buffer in the sample"))
        try {
            WinRt.check(buffer.call(SLOT_LOCK, locked, maxLength, curLength), "IMFMediaBuffer.Lock")
            try {
                val frames = curLength.value / (sampleBytes * channels)
                if (frames <= 0) return
                val samples = frames * channels
                if (pending.size < samples) pending = FloatArray(samples)
                val data = locked.value
                when {
                    isFloat -> data.read(0, pending, 0, samples)
                    sampleBytes == 2 -> {
                        val shorts = ShortArray(samples)
                        data.read(0, shorts, 0, samples)
                        for (i in 0 until samples) pending[i] = shorts[i] / 32768f
                    }
                    else -> {
                        val bytes = data.getByteArray(0, samples * sampleBytes)
                        for (i in 0 until samples) pending[i] = pcmSample(bytes, i * sampleBytes, sampleBytes)
                    }
                }
                pendingOffset = 0
                pendingCount = frames
                pendingStart = placeFrame(hns)
                // Priming before the song's first frame (an MP4 edit list's negative start): not part of the song.
                if (pendingStart < 0) {
                    val skip = minOf(frames.toLong(), -pendingStart).toInt()
                    pendingOffset = skip
                    pendingCount = frames - skip
                    pendingStart += skip
                }
            } finally {
                buffer.call(SLOT_UNLOCK)
            }
        } finally {
            buffer.release()
        }
    }

    /**
     * The song frame of a buffer at [hns] (100 ns units). Only a run's first buffer is placed by its timestamp (where the
     * seek landed: sample-exact for WAV and FLAC); the rest follow on from the last one. Media Foundation hands out
     * every decoded sample in order, but its MP3 timestamps don't count the decoder delay it trims (a 528-frame jump
     * part-way in on the Windows runner), so a timestamp there would open a gap that isn't in the audio.
     */
    private fun placeFrame(hns: Long): Long =
        if (cursor >= 0) cursor else Math.round(hns.toDouble() * sampleRate / HNS_PER_SECOND)

    override fun close() {
        if (closed) return
        closed = true
        reader.release()
    }

    @Suppress("FunctionName")
    private interface MfPlat : Library {
        fun MFStartup(version: Int, flags: Int): Int
        fun MFCreateMediaType(type: PointerByReference): Int
    }

    @Suppress("FunctionName")
    private interface MfReadWrite : Library {
        fun MFCreateSourceReaderFromURL(url: WString, attributes: Pointer?, reader: PointerByReference): Int
    }

    @Suppress("FunctionName")
    private interface Ole32 : Library {
        fun CoInitializeEx(reserved: Pointer?, coInit: Int): Int
    }

    companion object {
        private const val HNS_PER_SECOND = 10_000_000.0

        private const val MF_VERSION = 0x00020070
        private const val MFSTARTUP_LITE = 1
        private const val COINIT_MULTITHREADED = 0

        private const val FIRST_AUDIO_STREAM = 0xFFFFFFFD.toInt()
        private const val ALL_STREAMS = 0xFFFFFFFE.toInt()
        private const val MEDIA_SOURCE = 0xFFFFFFFF.toInt()

        private const val FLAG_ERROR = 0x1
        private const val FLAG_END_OF_STREAM = 0x2
        private const val FLAG_TYPE_CHANGED = 0x20

        // IMFSourceReader
        private const val SLOT_SET_STREAM_SELECTION = 4
        private const val SLOT_GET_CURRENT_MEDIA_TYPE = 6
        private const val SLOT_SET_CURRENT_MEDIA_TYPE = 7
        private const val SLOT_SET_CURRENT_POSITION = 8
        private const val SLOT_READ_SAMPLE = 9
        private const val SLOT_GET_PRESENTATION_ATTRIBUTE = 12

        // IMFAttributes (IMFMediaType)
        private const val SLOT_GET_UINT32 = 7
        private const val SLOT_GET_GUID = 10
        private const val SLOT_SET_GUID = 24

        // IMFSample, IMFMediaBuffer
        private const val SLOT_CONVERT_TO_CONTIGUOUS_BUFFER = 41
        private const val SLOT_LOCK = 3
        private const val SLOT_UNLOCK = 4

        private const val MF_MT_MAJOR_TYPE = "48eba18e-f8c9-4687-bf11-0a74c9f96a8f"
        private const val MF_MT_SUBTYPE = "f7e34c9a-42e8-4714-b74b-cb29d72c35e5"
        private const val MF_MT_AUDIO_NUM_CHANNELS = "37e48bf5-645e-4c5b-89de-ada9e29b696a"
        private const val MF_MT_AUDIO_SAMPLES_PER_SECOND = "5faeeae7-0290-4c31-9e8a-c534f68d9dba"
        private const val MF_PD_DURATION = "6c990d33-bb8e-477a-8598-0d5d96fcd88a"
        private const val MF_MEDIA_TYPE_AUDIO = "73647561-0000-0010-8000-00aa00389b71"
        private const val MF_AUDIO_FORMAT_FLOAT = "00000003-0000-0010-8000-00aa00389b71"
        private const val MF_AUDIO_FORMAT_PCM = "00000001-0000-0010-8000-00aa00389b71"
        private const val MF_MT_AUDIO_BITS_PER_SAMPLE = "f2deb57f-40fa-4764-aa33-ed4f2d1ff669"

        private const val VT_I8: Short = 20
        private const val VT_UI8: Short = 21

        private val mfplat: MfPlat by lazy { Native.load("mfplat", MfPlat::class.java) }
        private val mfreadwrite: MfReadWrite by lazy { Native.load("mfreadwrite", MfReadWrite::class.java) }
        private val ole32: Ole32 by lazy { Native.load("ole32", Ole32::class.java) }

        /** MFStartup's answer, once for the process. */
        private val started: Int by lazy { mfplat.MFStartup(MF_VERSION, MFSTARTUP_LITE) }

        /** Whether this is Windows with Media Foundation (false elsewhere, or a Windows N without the Media Feature Pack). */
        val isAvailable: Boolean by lazy {
            System.getProperty("os.name").orEmpty().startsWith("Windows") && runCatching { started >= 0 }.getOrDefault(false)
        }

        /**
         * A decoder for [fileUri] (a `file:` URI, as the engine passes it, or a plain path) from [startMs] on. Throws
         * [IOException] when Media Foundation can't read it.
         */
        fun open(fileUri: String, startMs: Long): MediaFoundationDecoder {
            if (!isAvailable) throw IOException("Media Foundation isn't available")
            val path = if (fileUri.startsWith("file:", ignoreCase = true)) File(URI(fileUri)).path else fileUri
            // The calling thread joins the process's MTA (already in one, or an STA: fine either way without callbacks).
            ole32.CoInitializeEx(null, COINIT_MULTITHREADED)
            val out = PointerByReference()
            val hr = mfreadwrite.MFCreateSourceReaderFromURL(WString(path), null, out)
            if (hr < 0 || out.value == null) throw IOException("Media Foundation can't open the song (0x%08X)".format(hr))
            val reader = ComPtr(out.value)
            try {
                WinRt.check(reader.call(SLOT_SET_STREAM_SELECTION, ALL_STREAMS, 0), "SetStreamSelection(all, off)")
                WinRt.check(reader.call(SLOT_SET_STREAM_SELECTION, FIRST_AUDIO_STREAM, 1), "SetStreamSelection(audio, on)")
                val typeOut = PointerByReference()
                WinRt.check(mfplat.MFCreateMediaType(typeOut), "MFCreateMediaType")
                val wanted = ComPtr(typeOut.value)
                try {
                    WinRt.check(wanted.call(SLOT_SET_GUID, WinRt.guid(MF_MT_MAJOR_TYPE), WinRt.guid(MF_MEDIA_TYPE_AUDIO)), "SetGUID(major)")
                    // Float when the decoder gives it; else integer PCM (converted here).
                    var r = 0
                    for (subtype in listOf(MF_AUDIO_FORMAT_FLOAT, MF_AUDIO_FORMAT_PCM)) {
                        WinRt.check(wanted.call(SLOT_SET_GUID, WinRt.guid(MF_MT_SUBTYPE), WinRt.guid(subtype)), "SetGUID(subtype)")
                        r = reader.call(SLOT_SET_CURRENT_MEDIA_TYPE, FIRST_AUDIO_STREAM, null, wanted.pointer)
                        if (r >= 0) break
                    }
                    if (r < 0) throw IOException("Media Foundation can't decode the song (0x%08X)".format(r))
                } finally {
                    wanted.release()
                }
                val currentOut = PointerByReference()
                WinRt.check(reader.call(SLOT_GET_CURRENT_MEDIA_TYPE, FIRST_AUDIO_STREAM, currentOut), "GetCurrentMediaType")
                val current = ComPtr(currentOut.value)
                val rate: Int
                val channels: Int
                val bits: Int
                val isFloat: Boolean
                try {
                    rate = uint32(current, MF_MT_AUDIO_SAMPLES_PER_SECOND)
                    channels = uint32(current, MF_MT_AUDIO_NUM_CHANNELS)
                    bits = uint32(current, MF_MT_AUDIO_BITS_PER_SAMPLE)
                    isFloat = guid(current, MF_MT_SUBTYPE) == MF_AUDIO_FORMAT_FLOAT
                } finally {
                    current.release()
                }
                if (rate <= 0 || channels <= 0) throw IOException("no sample rate")
                if (if (isFloat) bits != 32 else bits !in setOf(16, 24, 32)) throw IOException("unexpected sample size: $bits bits")
                // FLAC's own count first: Media Foundation's FLAC source can state a wrong length (1 s for a 1.5 s
                // file on Windows Server 2025), and a short estimate leaves the buffer too small for the song.
                val estimated = flacFrames(File(path), rate)
                    ?: duration(reader)?.let { Math.round(it.toDouble() * rate / HNS_PER_SECOND) }
                    ?: -1L
                if (startMs > 0) {
                    val position = Memory(24).apply {
                        clear()
                        setShort(0, VT_I8)
                        setLong(8, startMs * 10_000)
                    }
                    // A source that can't seek there (MF's FLAC source refuses past the length it wrongly states:
                    // MF_E_OUT_OF_RANGE) decodes from the top instead; its buffers are still placed exactly.
                    reader.call(SLOT_SET_CURRENT_POSITION, Memory(16).apply { clear() }, position)
                }
                return MediaFoundationDecoder(reader, rate, channels, bits / 8, isFloat, estimated)
            } catch (e: Exception) {
                reader.release()
                throw if (e is IOException) e else IOException("Media Foundation: ${e.message}", e)
            }
        }

        /**
         * The frame count a FLAC file's STREAMINFO states (at [rate]), or null: not FLAC, no count, another rate, or
         * unreadable. Skips a leading ID3v2 tag.
         */
        internal fun flacFrames(file: File, rate: Int): Long? = runCatching {
            RandomAccessFile(file, "r").use { f ->
                val head = ByteArray(10)
                f.readFully(head)
                var at = 0L
                if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
                    // Syncsafe size, plus the 10-byte header (and a 10-byte footer when flagged).
                    val size = (6..9).fold(0L) { acc, i -> (acc shl 7) or (head[i].toLong() and 0x7F) }
                    at = 10 + size + if (head[5].toInt() and 0x10 != 0) 10 else 0
                }
                f.seek(at)
                val b = ByteArray(4 + 4 + 18)
                f.readFully(b)
                if (String(b, 0, 4, Charsets.ISO_8859_1) != "fLaC" || b[4].toInt() and 0x7F != 0) return@use null
                // STREAMINFO bytes 10..17: rate (20 bits), channels − 1 (3), bits − 1 (5), total samples (36).
                val packed = (0 until 8).fold(0L) { acc, i -> (acc shl 8) or (b[8 + 10 + i].toLong() and 0xFF) }
                val streamRate = (packed ushr 44).toInt()
                val total = packed and ((1L shl 36) - 1)
                total.takeIf { it > 0 && streamRate == rate }
            }
        }.getOrNull()

        /** Little-endian signed integer PCM of [bytes] bytes at [at], as a float in −1..1. */
        internal fun pcmSample(data: ByteArray, at: Int, bytes: Int): Float {
            var v = 0
            for (b in 0 until bytes) v = v or ((data[at + b].toInt() and 0xFF) shl (8 * b))
            val shift = 32 - 8 * bytes
            v = (v shl shift) shr shift
            return (v.toDouble() / (1L shl (8 * bytes - 1))).toFloat()
        }

        /** The GUID [attributes] holds under [key], as a lowercase string. */
        private fun guid(attributes: ComPtr, key: String): String {
            val m = Memory(16).apply { clear() }
            WinRt.check(attributes.call(SLOT_GET_GUID, WinRt.guid(key), m), "GetGUID")
            val b = m.getByteArray(0, 16)
            fun le(from: Int, n: Int) = (from + n - 1 downTo from).joinToString("") { "%02x".format(b[it]) }
            val tail = (8 until 16).joinToString("") { "%02x".format(b[it]) }
            return "${le(0, 4)}-${le(4, 2)}-${le(6, 2)}-${tail.substring(0, 4)}-${tail.substring(4)}"
        }

        private fun uint32(attributes: ComPtr, key: String): Int {
            val v = IntByReference()
            WinRt.check(attributes.call(SLOT_GET_UINT32, WinRt.guid(key), v), "GetUINT32")
            return v.value
        }

        /** The file's stated length (100 ns units), when it states one. */
        private fun duration(reader: ComPtr): Long? {
            val pv = Memory(24).apply { clear() }
            if (reader.call(SLOT_GET_PRESENTATION_ATTRIBUTE, MEDIA_SOURCE, WinRt.guid(MF_PD_DURATION), pv) < 0) return null
            return if (pv.getShort(0) == VT_UI8) pv.getLong(8).takeIf { it > 0 } else null
        }
    }
}
