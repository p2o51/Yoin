package com.gpo.yoin.data.recognition.shazam

import android.content.Context
import com.gpo.yoin.data.recognition.AudioChunk
import com.gpo.yoin.data.recognition.AudioFileRecognizer
import com.gpo.yoin.data.recognition.MicrophoneCapture
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.RecognitionException
import com.gpo.yoin.data.recognition.RecognitionState
import com.gpo.yoin.data.recognition.RecognizeLog
import com.gpo.yoin.data.recognition.RecognizedTrack
import com.gpo.yoin.data.recognition.SongRecognizer
import com.gpo.yoin.data.recognition.StreamResult
import com.gpo.yoin.data.recognition.StreamingMatcher
import com.gpo.yoin.data.recognition.StreamingSongRecognizer
import com.gpo.yoin.data.recognition.decodeAudioExcerpt
import com.shazam.shazamkit.AudioSampleRateInHz
import com.shazam.shazamkit.DeveloperToken
import com.shazam.shazamkit.DeveloperTokenProvider
import com.shazam.shazamkit.MatchError
import com.shazam.shazamkit.MatchResult
import com.shazam.shazamkit.MatchedMediaItem
import com.shazam.shazamkit.ShazamKit
import com.shazam.shazamkit.ShazamKitResult
import com.shazam.shazamkit.StreamingSession
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

/**
 * Song recognition on Apple's ShazamKit Android SDK (2.1.1; built in only with its AAR in app/libs, see
 * app/libs/README-shazamkit.md). The microphone ([MicrophoneCapture], 48 kHz 16-bit mono PCM) feeds a
 * [StreamingSession] on the Shazam catalogue, which Apple authorizes with the same ES256 developer token as
 * MusicKit (Yoin's token service: the key behind it has ShazamKit enabled on media.com.gpo.yoin). Audio goes to
 * the SDK, which sends Apple signatures of it to match; Yoin keeps none of it.
 */
object ShazamKitRecognizers {
    const val COMPILED: Boolean = true

    /** [developerToken]: Yoin's MusicKit developer JWT (AppleMusicDeveloperTokenProvider.token). */
    fun create(context: Context, developerToken: suspend () -> String): SongRecognizer? =
        StreamingSongRecognizer(MicrophoneCapture(context.applicationContext)) { openSession(developerToken) }

    /**
     * 识别 on a file (YOI-146): a 12 s excerpt decoded on the device ([decodeAudioExcerpt]), signed by the SDK's
     * [com.shazam.shazamkit.SignatureGenerator] and matched once on the Shazam catalogue. The file never leaves the
     * device; only the signature goes to Apple, as with the microphone.
     */
    fun createFile(context: Context, developerToken: suspend () -> String): AudioFileRecognizer? = AudioFileRecognizer { file ->
        val excerpt = decodeAudioExcerpt(file) ?: return@AudioFileRecognizer RecognitionState.Error(RecognitionError.Microphone)
        try {
            developerToken()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            return@AudioFileRecognizer RecognitionState.Error(RecognitionError.Unavailable)
        }
        val catalog = ShazamKit.createShazamCatalog(
            DeveloperTokenProvider { DeveloperToken(runBlocking(Dispatchers.IO) { developerToken() }) },
        )
        val generator = when (val made = ShazamKit.createSignatureGenerator(AudioSampleRateInHz.SAMPLE_RATE_48000)) {
            is ShazamKitResult.Success -> made.data
            is ShazamKitResult.Failure -> return@AudioFileRecognizer RecognitionState.Error(RecognitionError.Unavailable)
        }
        val session = when (val made = ShazamKit.createSession(catalog)) {
            is ShazamKitResult.Success -> made.data
            is ShazamKitResult.Failure -> return@AudioFileRecognizer RecognitionState.Error(RecognitionError.Unavailable)
        }
        val signature = try {
            // In chunks as the microphone's would come, each stamped where it sits in the excerpt.
            var offset = 0
            while (offset < excerpt.bytes.size) {
                val length = minOf(FILE_CHUNK_BYTES, excerpt.bytes.size - offset)
                generator.append(excerpt.bytes.copyOfRange(offset, offset + length), length, offset / 2 * 1000L / excerpt.sampleRate)
                offset += length
            }
            generator.generateSignature()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            return@AudioFileRecognizer RecognitionState.NoMatch
        }
        RecognizeLog.d { "file: ${excerpt.durationMs} ms signed, matching" }
        when (val answer = session.match(signature).toStreamResult()) {
            is StreamResult.Match -> RecognitionState.Match(answer.track)
            StreamResult.NoMatch -> RecognitionState.NoMatch
            is StreamResult.Failed -> RecognitionState.Error(answer.error)
        }
    }

    private suspend fun openSession(developerToken: suspend () -> String): StreamingMatcher {
        // Fetched up front, so the SDK's blocking provideDeveloperToken() below reads the provider's cache (it
        // keeps a token until a minute before expiry) instead of waiting on the network.
        try {
            developerToken()
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            throw RecognitionException(RecognitionError.Unavailable, e)
        }
        val catalog = ShazamKit.createShazamCatalog(
            DeveloperTokenProvider { DeveloperToken(runBlocking(Dispatchers.IO) { developerToken() }) },
        )
        return when (
            val session = ShazamKit.createStreamingSession(
                catalog,
                AudioSampleRateInHz.SAMPLE_RATE_48000, // MicrophoneCapture.SAMPLE_RATE_HZ
                MicrophoneCapture.readBufferSize(),
            )
        ) {
            is ShazamKitResult.Success -> ShazamKitMatcher(session.data)
            is ShazamKitResult.Failure -> throw RecognitionException(RecognitionError.Unavailable, session.reason)
        }
    }
}

private class ShazamKitMatcher(private val session: StreamingSession) : StreamingMatcher {
    override fun feed(chunk: AudioChunk) = session.matchStream(chunk.bytes, chunk.length, chunk.timestampMs)

    override fun results(): Flow<StreamResult> = session.recognitionResults().map { it.toStreamResult() }
}

/**
 * A ShazamKit answer as the listen reads it. A failed request ([MatchError.MATCH_ATTEMPT_FAILED]) may pass, so the
 * stream goes on; a refused token ([MatchError.UNAUTHORIZED]) won't. A signature the SDK couldn't make or use
 * (empty audio, too short, invalid) is a moment of nothing heard yet, not a failure.
 */
internal fun MatchResult.toStreamResult(): StreamResult = when (this) {
    is MatchResult.Match -> {
        RecognizeLog.d {
            "ShazamKit match, ${matchedMediaItems.size} item(s): " + matchedMediaItems.joinToString(" | ") { item ->
                "\"${item.title}\" — ${item.artist}; isrc=${item.isrc}; appleMusicID=${item.appleMusicID}; " +
                    "artwork=${item.artworkURL}; shazamID=${item.shazamID}; matchOffsetMs=${item.matchOffsetInMs}; " +
                    "predictedOffset=${item.predictedCurrentMatchOffset}; frequencySkew=${item.frequencySkew}"
            }
        }
        // ShazamKit gives no confidence score. Its closest signal is the frequency skew: a song matched only
        // pitch-shifted (|skew| well above 0) is more often a different recording or a wrong guess, so the
        // least-skewed item is taken, and a skewed one has to be heard again before it counts.
        matchedMediaItems
            .mapNotNull { item -> item.toRecognizedTrack()?.let { it to abs(item.frequencySkew ?: 0f) } }
            .minByOrNull { it.second }
            ?.let { (track, skew) -> StreamResult.Match(track, confident = skew <= MaxConfidentSkew) }
            ?: StreamResult.NoMatch
    }
    is MatchResult.NoMatch -> StreamResult.NoMatch
    is MatchResult.Error -> when (exception.matchError) {
        MatchError.UNAUTHORIZED -> StreamResult.Failed(RecognitionError.Unauthorized, retryable = false)
        MatchError.MATCH_ATTEMPT_FAILED -> StreamResult.Failed(RecognitionError.Network, retryable = true)
        MatchError.PROVIDED_EMPTY_AUDIO_DATA,
        MatchError.INVALID_SIGNATURE,
        MatchError.INVALID_SIGNATURE_DURATION,
        -> StreamResult.NoMatch
    }
}

/** What one append to the signature generator takes: a tenth of a second of 48 kHz 16-bit mono. */
private const val FILE_CHUNK_BYTES = 48_000 / 10 * 2

/** Above this |frequencySkew| (a 2% pitch shift) a match waits to be heard again. */
private const val MaxConfidentSkew = .02f

/** Title and artist are what the Inbox needs; an item missing either is skipped. */
private fun MatchedMediaItem.toRecognizedTrack(): RecognizedTrack? {
    val title = title?.takeIf(String::isNotBlank) ?: return null
    val artist = artist?.takeIf(String::isNotBlank) ?: return null
    return RecognizedTrack(
        title = title,
        artist = artist,
        isrc = isrc?.takeIf(String::isNotBlank),
        appleMusicId = appleMusicID?.takeIf(String::isNotBlank),
        artworkUrl = artworkURL?.toString(),
    )
}
