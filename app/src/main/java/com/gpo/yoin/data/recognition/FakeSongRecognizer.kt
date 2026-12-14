package com.gpo.yoin.data.recognition

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow

/**
 * A recognizer that hears nothing and plays a script: [RecognitionState.Listening] for [listenMs],
 * [RecognitionState.Matching] for [matchMs], then [outcome]. For tests, and for debug builds made with
 * `-PyoinFakeRecognizer=true` (no microphone, no Apple). An [outcome] of
 * [RecognitionError.PermissionMissing] comes at once, as a real recognizer's would.
 */
class FakeSongRecognizer(
    private val outcome: RecognitionState = RecognitionState.Match(DEMO_TRACK),
    private val listenMs: Long = 2_500L,
    private val matchMs: Long = 800L,
) : CancellableSongRecognizer() {
    init {
        require(outcome.isFinal) { "A script ends in a final state" }
    }

    /** The level a test (or a debug build) plays; null = none, the mark breathes on its own. */
    val level = MutableStateFlow<Float?>(null)

    override fun levels(): StateFlow<Float?> = level

    /** How many listens started. */
    @Volatile var starts: Int = 0
        private set

    override fun listen(): Flow<RecognitionState> = flow {
        starts++
        if ((outcome as? RecognitionState.Error)?.reason == RecognitionError.PermissionMissing) {
            emit(outcome)
            return@flow
        }
        emit(RecognitionState.Listening)
        delay(listenMs)
        emit(RecognitionState.Matching)
        delay(matchMs)
        emit(outcome)
    }

    companion object {
        val DEMO_TRACK = RecognizedTrack(
            title = "Ajala",
            artist = "Ezra Collective",
            album = "Where I'm Meant to Be",
        )
    }
}
