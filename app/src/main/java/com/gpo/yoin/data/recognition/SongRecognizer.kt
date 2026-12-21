package com.gpo.yoin.data.recognition

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/*
 * Song recognition (听歌识曲) for the Inbox (docs/design.md › Inbox): listen to what is playing nearby and say
 * which song it is. The app only knows [SongRecognizer]; Apple's ShazamKit does the work when its SDK is built in
 * (src/shazamkit/, see app/libs/README-shazamkit.md), [FakeSongRecognizer] stands in for debug builds and tests.
 */

/** A song heard and identified, as the recognizer describes it (ShazamKit's MatchedMediaItem, trimmed). */
data class RecognizedTrack(
    val title: String,
    val artist: String,
    /** Not every recognizer knows it (ShazamKit's Android SDK has no album field). */
    val album: String? = null,
    val isrc: String? = null,
    /** The song's Apple Music catalogue id. */
    val appleMusicId: String? = null,
    val artworkUrl: String? = null,
) {
    /** The same song heard twice reads the same: its ISRC, else its Apple Music id, else title and artist. */
    val identity: String get() = isrc ?: appleMusicId ?: "$title|$artist"
}

/** Where one listen is. [Match], [NoMatch] and [Error] end it. */
sealed interface RecognitionState {
    /** The microphone is open. */
    data object Listening : RecognitionState

    /** The microphone is closed; the last answer is on its way. */
    data object Matching : RecognitionState

    data class Match(val track: RecognizedTrack) : RecognitionState

    /** Heard, but nothing it matched. */
    data object NoMatch : RecognitionState

    data class Error(val reason: RecognitionError) : RecognitionState

    val isFinal: Boolean get() = this is Match || this is NoMatch || this is Error
}

enum class RecognitionError {
    /** No RECORD_AUDIO: nothing was recorded. */
    PermissionMissing,

    /** The microphone couldn't be opened or stopped giving audio (another app holding it, a device fault). */
    Microphone,

    /** The matching service couldn't be reached. */
    Network,

    /** The matching service refused the developer token. */
    Unauthorized,

    /** The recognizer couldn't start (no developer token, the SDK failed to set up). */
    Unavailable,
}

/** Thrown inside a listen to end it with [reason]. */
class RecognitionException(val reason: RecognitionError, cause: Throwable? = null) : Exception(reason.name, cause)

/**
 * Listens and identifies one song at a time. [start] is cold: collecting it opens the microphone, and it ends after
 * a final state ([RecognitionState.isFinal]) — or with no final state at all when [cancel] stops it.
 */
interface SongRecognizer {
    fun start(): Flow<RecognitionState>

    /** Stops the listen under way, closing the microphone; its flow ends without a final state. */
    fun cancel()

    /**
     * The microphone's level while listening (0 silence … 1 loud), or null when this recognizer can't tell (the
     * fake one, or before the first audio): the listening mark then breathes on its own.
     */
    fun levels(): StateFlow<Float?> = NoLevel

    companion object {
        /** The longest a listen keeps the microphone open (ShazamKit's own query signatures top out at 12 s). */
        const val MAX_LISTEN_MS: Long = 12_000L

        private val NoLevel: StateFlow<Float?> = MutableStateFlow(null)
    }
}

/**
 * Whether recognition can be offered now ([isAvailable]: a recognizer built in and, for ShazamKit, a developer
 * token in hand) and a recognizer for each listen.
 */
class SongRecognition(
    private val ready: suspend () -> Boolean,
    private val newRecognizer: () -> SongRecognizer,
    /** 识别 on an audio file (YOI-146), where the recognizer can do it. */
    val file: AudioFileRecognizer? = null,
) {
    suspend fun isAvailable(): Boolean = try {
        ready()
    } catch (c: kotlin.coroutines.cancellation.CancellationException) {
        throw c
    } catch (_: Exception) {
        false
    }

    fun recognizer(): SongRecognizer = newRecognizer()
}
