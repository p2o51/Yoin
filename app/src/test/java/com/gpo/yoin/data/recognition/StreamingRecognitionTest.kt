package com.gpo.yoin.data.recognition

import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingRecognitionTest {

    private val ajala = RecognizedTrack(title = "Ajala", artist = "Ezra Collective", isrc = "ISRC1")

    /** 100 ms chunks for as long as it's collected; [open] says whether the microphone is open now. */
    private class ScriptedCapture(private val failAfterMs: Long? = null, private val failWith: RecognitionError? = null) : AudioCapture {
        var open = false
        var chunks = 0
        override fun chunks(): Flow<AudioChunk> = flow {
            open = true
            try {
                var t = 0L
                while (true) {
                    if (failAfterMs != null && t >= failAfterMs) throw RecognitionException(failWith!!)
                    delay(100)
                    t += 100
                    chunks++
                    emit(AudioChunk(ByteArray(4), 4, t))
                }
            } finally {
                open = false
            }
        }
    }

    private class ScriptedMatcher : StreamingMatcher {
        val answers = MutableSharedFlow<StreamResult>(extraBufferCapacity = 8)
        var fed = 0
        override fun feed(chunk: AudioChunk) {
            fed++
        }
        override fun results(): Flow<StreamResult> = answers
    }

    private fun recognition(capture: AudioCapture, matcher: StreamingMatcher) =
        streamingRecognition(capture, { matcher }, maxListenMs = 12_000, graceMs = 3_000, feedContext = EmptyCoroutineContext)

    @Test
    fun should_endAtOnce_and_closeTheMicrophone_when_theFirstMatchComes() = runTest {
        val capture = ScriptedCapture()
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(capture, matcher).toList(states) }
        advanceTimeBy(1_050)
        assertTrue(capture.open)
        matcher.answers.emit(StreamResult.NoMatch)
        advanceTimeBy(1_000)
        matcher.answers.emit(StreamResult.Match(ajala))
        runCurrent()
        job.join()

        assertEquals(listOf(RecognitionState.Listening, RecognitionState.Match(ajala)), states)
        assertFalse(capture.open)
        assertTrue(matcher.fed > 0)
        assertTrue(currentTime < 12_000)
    }

    @Test
    fun should_matchThenSayNoMatch_when_nothingMatchesIn12Seconds() = runTest {
        val capture = ScriptedCapture()
        val matcher = ScriptedMatcher()
        val states = recognition(capture, matcher).toList()

        assertEquals(listOf(RecognitionState.Listening, RecognitionState.Matching, RecognitionState.NoMatch), states)
        assertEquals(12_000L + 3_000L, currentTime)
        assertFalse(capture.open)
        assertTrue(capture.chunks >= 119) // 100 ms chunks for 12 s
    }

    @Test
    fun should_takeALateMatch_when_itComesWhileMatching() = runTest {
        val capture = ScriptedCapture()
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(capture, matcher).toList(states) }
        advanceTimeBy(13_000)
        assertEquals(RecognitionState.Matching, states.last())
        matcher.answers.emit(StreamResult.Match(ajala))
        runCurrent()
        job.join()

        assertEquals(listOf(RecognitionState.Listening, RecognitionState.Matching, RecognitionState.Match(ajala)), states)
    }

    @Test
    fun should_sayTheNetworkFailed_when_noAnswerEverCameBack() = runTest {
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(ScriptedCapture(), matcher).toList(states) }
        advanceTimeBy(3_050)
        matcher.answers.emit(StreamResult.Failed(RecognitionError.Network, retryable = true))
        runCurrent()
        job.join()

        assertEquals(RecognitionState.Error(RecognitionError.Network), states.last())
    }

    @Test
    fun should_sayNoMatch_when_aFailurePassedAndLaterAnswersCameBack() = runTest {
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(ScriptedCapture(), matcher).toList(states) }
        advanceTimeBy(3_050)
        matcher.answers.emit(StreamResult.Failed(RecognitionError.Network, retryable = true))
        advanceTimeBy(3_000)
        matcher.answers.emit(StreamResult.NoMatch)
        runCurrent()
        job.join()

        assertEquals(RecognitionState.NoMatch, states.last())
    }

    @Test
    fun should_stopAtOnce_when_theTokenIsRefused() = runTest {
        val capture = ScriptedCapture()
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(capture, matcher).toList(states) }
        advanceTimeBy(2_050)
        matcher.answers.emit(StreamResult.Failed(RecognitionError.Unauthorized, retryable = false))
        runCurrent()
        job.join()

        assertEquals(listOf(RecognitionState.Listening, RecognitionState.Error(RecognitionError.Unauthorized)), states)
        assertFalse(capture.open)
    }

    @Test
    fun should_recordNothing_when_theMicrophonePermissionIsMissing() = runTest {
        val matcher = ScriptedMatcher()
        val capture = ScriptedCapture(failAfterMs = 0, failWith = RecognitionError.PermissionMissing)
        val states = recognition(capture, matcher).toList()

        assertEquals(listOf(RecognitionState.Listening, RecognitionState.Error(RecognitionError.PermissionMissing)), states)
        assertEquals(0, matcher.fed)
        assertEquals(0L, currentTime)
    }

    @Test
    fun should_sayUnavailable_when_theMatcherCantBeOpened() = runTest {
        val capture = ScriptedCapture()
        val states = streamingRecognition(
            capture,
            { throw RecognitionException(RecognitionError.Unavailable) },
            feedContext = EmptyCoroutineContext,
        ).toList()

        assertEquals(listOf(RecognitionState.Listening, RecognitionState.Error(RecognitionError.Unavailable)), states)
        assertEquals(0, capture.chunks)
    }

    @Test
    fun should_endWithoutAFinalState_when_cancelled() = runTest {
        val capture = ScriptedCapture()
        val matcher = ScriptedMatcher()
        val recognizer = StreamingSongRecognizer(capture) { matcher }
        val states = mutableListOf<RecognitionState>()
        // The real recognizer feeds on Dispatchers.IO; here the capture is virtual, so stop it while it's open.
        val job = launch { recognizer.start().toList(states) }
        runCurrent()
        recognizer.cancel()
        job.join()

        assertEquals(listOf<RecognitionState>(RecognitionState.Listening), states)
        assertFalse(states.any { it.isFinal })
    }

    @Test
    fun should_readSilenceAsZero_and_aLoudToneNearTheTop() {
        val silence = AudioChunk(ByteArray(960), 960, 0)
        assertEquals(0f, pcm16Level(silence))
        // A square wave at a quarter of full scale: RMS 0.25, ×5.5 → clamped to 1.
        val loud = ByteArray(960) { i -> if (i % 2 == 0) 0 else if ((i / 2) % 2 == 0) 0x20 else (-0x20).toByte() }
        assertEquals(1f, pcm16Level(AudioChunk(loud, loud.size, 0)))
        // Quiet: about 1% of full scale.
        val quiet = ByteArray(960) { i -> if (i % 2 == 0) 0x48 else 0x01 }
        val level = pcm16Level(AudioChunk(quiet, quiet.size, 0))
        assertTrue(level in .02f..1f)
    }

    @Test
    fun should_reportTheMicrophonesLevel_while_listening() = runTest {
        val levels = mutableListOf<Float>()
        val loud = object : AudioCapture {
            override fun chunks(): Flow<AudioChunk> = flow {
                while (true) {
                    delay(100)
                    emit(AudioChunk(ByteArray(64) { i -> if (i % 2 == 0) 0 else 0x10 }, 64, 0))
                }
            }
        }
        streamingRecognition(loud, { ScriptedMatcher() }, maxListenMs = 1_000, graceMs = 0, feedContext = EmptyCoroutineContext, onLevel = { levels += it })
            .toList()

        assertTrue(levels.size >= 9)
        assertTrue(levels.all { it > .5f })
    }

    @Test
    fun should_waitForASecondHearing_when_aMatchIsDoubtful() = runTest {
        val capture = ScriptedCapture()
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(capture, matcher).toList(states) }
        advanceTimeBy(1_050)
        matcher.answers.emit(StreamResult.Match(ajala, confident = false))
        advanceTimeBy(1_000)
        assertEquals(listOf<RecognitionState>(RecognitionState.Listening), states)
        assertTrue(capture.open)
        // A different doubtful song replaces it; the same one again confirms it.
        val other = RecognizedTrack(title = "Treat You Better", artist = "Liza")
        matcher.answers.emit(StreamResult.Match(other, confident = false))
        advanceTimeBy(500)
        assertTrue(capture.open)
        matcher.answers.emit(StreamResult.Match(other, confident = false))
        runCurrent()
        job.join()

        assertEquals(RecognitionState.Match(other), states.last())
    }

    @Test
    fun should_takeTheDoubtfulMatch_when_nothingBetterCameByTheEnd() = runTest {
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(ScriptedCapture(), matcher).toList(states) }
        advanceTimeBy(2_050)
        matcher.answers.emit(StreamResult.Match(ajala, confident = false))
        runCurrent()
        job.join()

        assertEquals(listOf(RecognitionState.Listening, RecognitionState.Matching, RecognitionState.Match(ajala)), states)
        assertEquals(12_000L + 3_000L, currentTime)
    }

    @Test
    fun should_endAtOnce_when_aConfidentMatchFollowsADoubtfulOne() = runTest {
        val matcher = ScriptedMatcher()
        val states = mutableListOf<RecognitionState>()
        val job = launch { recognition(ScriptedCapture(), matcher).toList(states) }
        advanceTimeBy(1_050)
        matcher.answers.emit(StreamResult.Match(RecognizedTrack(title = "Treat You Better", artist = "Liza"), confident = false))
        advanceTimeBy(500)
        matcher.answers.emit(StreamResult.Match(ajala))
        runCurrent()
        job.join()

        assertEquals(RecognitionState.Match(ajala), states.last())
        assertTrue(currentTime < 2_000)
    }
}
