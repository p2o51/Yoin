package com.gpo.yoin.data.recognition

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** [length] meaningful bytes of PCM in [bytes], read at [timestampMs] (wall clock). */
class AudioChunk(val bytes: ByteArray, val length: Int, val timestampMs: Long)

/** Where a listen's audio comes from: the microphone in the app, scripted chunks in tests. */
fun interface AudioCapture {
    /** Audio until the collector stops; throws [RecognitionException] when there is none to give. */
    fun chunks(): Flow<AudioChunk>
}

/**
 * The microphone, read with [AudioRecord] in the format ShazamKit's streaming session takes: PCM 16-bit mono at
 * 48 000 Hz. Apple's Android docs ("Record from Microphone", developer.apple.com/shazamkit/android) accept 48 000,
 * 44 100, 32 000 or 16 000 Hz; Apple's own example records 48 000 Hz from the UNPROCESSED source, and so does this
 * (falling back to MIC where the device has no unprocessed source). The audio is only handed to the session,
 * never written anywhere.
 */
class MicrophoneCapture(private val context: Context) : AudioCapture {

    override fun chunks(): Flow<AudioChunk> = flow {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw RecognitionException(RecognitionError.PermissionMissing)
        }
        val size = readBufferSize()
        val record = try {
            AudioRecord.Builder()
                .setAudioSource(audioSource())
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE_HZ)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setBufferSizeInBytes(size * 2)
                .build()
        } catch (e: SecurityException) {
            throw RecognitionException(RecognitionError.PermissionMissing, e)
        } catch (e: UnsupportedOperationException) {
            throw RecognitionException(RecognitionError.Microphone, e)
        }
        val priority = Process.getThreadPriority(Process.myTid())
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) throw RecognitionException(RecognitionError.Microphone)
            // Apple's example: read on a thread of its own at audio priority (put back after, the thread is pooled).
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw RecognitionException(RecognitionError.Microphone)
            val buffer = ByteArray(size)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = record.read(buffer, 0, size)
                if (read < 0) throw RecognitionException(RecognitionError.Microphone)
                if (read > 0) emit(AudioChunk(buffer.copyOf(read), read, System.currentTimeMillis()))
            }
        } finally {
            record.release()
            Process.setThreadPriority(priority)
        }
    }.flowOn(Dispatchers.IO)

    private fun audioSource(): Int {
        val audio = context.getSystemService(AudioManager::class.java)
        val unprocessed = audio?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        return if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.MIC
    }

    companion object {
        /** The rate the session is told (ShazamKit's AudioSampleRateInHz.SAMPLE_RATE_48000) and the microphone reads. */
        const val SAMPLE_RATE_HZ: Int = 48_000

        /** One read's bytes: also what ShazamKit's streaming session is created with (audioRecordReadBufferSize). */
        fun readBufferSize(): Int = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).takeIf { it > 0 } ?: FALLBACK_READ_BYTES

        /** 100 ms of 48 kHz 16-bit mono, for a device that won't say its minimum. */
        private const val FALLBACK_READ_BYTES = SAMPLE_RATE_HZ / 10 * 2
    }
}
