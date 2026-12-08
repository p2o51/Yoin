package com.gpo.yoin.data.recognition

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One answer from a streaming matcher (ShazamKit's MatchResult, provider-neutral). */
sealed interface StreamResult {
    /**
     * [confident] false: the recognizer itself had doubts (ShazamKit: the audio matched only pitch-shifted, a
     * frequency skew well away from 0). Such a match waits for the same song to come back before it counts.
     */
    data class Match(val track: RecognizedTrack, val confident: Boolean = true) : StreamResult

    data object NoMatch : StreamResult

    /** [retryable]: the stream goes on and a later answer may still match (a dropped request); else the listen ends. */
    data class Failed(val error: RecognitionError, val retryable: Boolean) : StreamResult
}

/** A matcher fed live audio, answering as it goes (ShazamKit's StreamingSession). */
interface StreamingMatcher {
    fun feed(chunk: AudioChunk)

    /** Answers as they come; one stream of audio gives many, the same match maybe more than once. */
    fun results(): Flow<StreamResult>
}

/**
 * One listen over a streaming matcher: [RecognitionState.Listening] while the microphone feeds [openMatcher]'s
 * matcher, for at most [maxListenMs]; the first confident match ends it at once (a doubtful one only once the same
 * song is matched again, or, failing that, at the end). When the time is up (or the microphone
 * stops), [RecognitionState.Matching] waits [graceMs] for a last answer, then says no match — or the last network
 * failure, when no answer came back at all. A failure the matcher can't go on from ends the listen with it.
 */
internal fun streamingRecognition(
    capture: AudioCapture,
    openMatcher: suspend () -> StreamingMatcher,
    maxListenMs: Long = SongRecognizer.MAX_LISTEN_MS,
    graceMs: Long = MATCH_GRACE_MS,
    feedContext: CoroutineContext = Dispatchers.IO,
    onLevel: (Float) -> Unit = {},
): Flow<RecognitionState> = channelFlow {
    send(RecognitionState.Listening)
    val matcher = try {
        openMatcher()
    } catch (e: RecognitionException) {
        send(RecognitionState.Error(e.reason))
        return@channelFlow
    }
    val verdict = CompletableDeferred<RecognitionState>()
    var failure: RecognitionError? = null
    var tentative: RecognizedTrack? = null
    val answers = launch {
        try {
            matcher.results().collect { result ->
                when (result) {
                    is StreamResult.Match -> when {
                        result.confident -> verdict.complete(RecognitionState.Match(result.track))
                        tentative?.identity == result.track.identity -> verdict.complete(RecognitionState.Match(result.track))
                        else -> {
                            RecognizeLog.d { "doubtful match held for a second hearing: ${result.track.title} — ${result.track.artist}" }
                            tentative = result.track
                        }
                    }
                    // An answer came back: whatever failed before was passing.
                    StreamResult.NoMatch -> failure = null
                    is StreamResult.Failed ->
                        if (result.retryable) failure = result.error else verdict.complete(RecognitionState.Error(result.error))
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            verdict.complete(RecognitionState.Error(RecognitionError.Unavailable))
        }
    }
    val listening = launch {
        try {
            // Off the caller's thread: the matcher may sign each chunk as it is fed.
            withTimeoutOrNull(maxListenMs) { withContext(feedContext) {
                    capture.chunks().collect { chunk ->
                        onLevel(pcm16Level(chunk))
                        matcher.feed(chunk)
                    }
                } }
        } catch (e: RecognitionException) {
            verdict.complete(RecognitionState.Error(e.reason))
        }
        if (!verdict.isCompleted) {
            send(RecognitionState.Matching)
            val late = withTimeoutOrNull(graceMs) { verdict.await() }
            verdict.complete(
                late ?: tentative?.let(RecognitionState::Match) ?: failure?.let(RecognitionState::Error) ?: RecognitionState.NoMatch,
            )
        }
    }
    val final = verdict.await()
    // The microphone closes the moment there is an answer.
    listening.cancel()
    answers.cancel()
    send(final)
}

/**
 * A chunk's loudness for the listening mark: the RMS of its 16-bit little-endian samples, scaled so ordinary music
 * near the phone reads around 0.3–0.8 and silence near 0 (×[LEVEL_GAIN], clamped to 1).
 */
internal fun pcm16Level(chunk: AudioChunk): Float {
    val samples = chunk.length / 2
    if (samples == 0) return 0f
    var sum = 0.0
    for (i in 0 until samples) {
        val lo = chunk.bytes[2 * i].toInt() and 0xFF
        val hi = chunk.bytes[2 * i + 1].toInt()
        val s = ((hi shl 8) or lo).toShort() / 32768.0
        sum += s * s
    }
    return (kotlin.math.sqrt(sum / samples) * LEVEL_GAIN).toFloat().coerceIn(0f, 1f)
}

private const val LEVEL_GAIN = 5.5

/** After the microphone closes, how long a listen waits for the matcher's last answer. */
internal const val MATCH_GRACE_MS: Long = 3_000L

/** A [SongRecognizer] whose [cancel] ends the listen under way, whatever [listen] is. */
abstract class CancellableSongRecognizer : SongRecognizer {
    @Volatile private var running: Job? = null

    protected abstract fun listen(): Flow<RecognitionState>

    final override fun start(): Flow<RecognitionState> = channelFlow {
        val job = launch { listen().collect { send(it) } }
        running = job
        job.join()
        if (running === job) running = null
    }

    final override fun cancel() {
        running?.cancel()
    }
}

/** The microphone into a streaming matcher ([streamingRecognition]): ShazamKit's shape. */
class StreamingSongRecognizer(
    private val capture: AudioCapture,
    private val openMatcher: suspend () -> StreamingMatcher,
) : CancellableSongRecognizer() {
    private val level = MutableStateFlow<Float?>(null)

    override fun levels(): StateFlow<Float?> = level.asStateFlow()

    override fun listen(): Flow<RecognitionState> = streamingRecognition(capture, openMatcher, onLevel = { level.value = it })
        .onCompletion { level.value = null }
}
