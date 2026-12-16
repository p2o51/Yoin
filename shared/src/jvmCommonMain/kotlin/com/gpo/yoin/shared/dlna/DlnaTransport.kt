package com.gpo.yoin.shared.dlna

import kotlin.math.max
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

data class DlnaPosition(val positionMs: Long?, val durationMs: Long?, val trackUri: String?)

data class DlnaTransportInfo(val state: String, val status: String?)

/**
 * The AVTransport / RenderingControl actions a player sends a renderer (UPnP AV 1.0). Android's OkHttp client and
 * the desktop's JDK client implement it; tests use fakes.
 */
interface DlnaTransport {
    suspend fun setUri(device: DlnaDevice, metadata: DlnaMetadata)
    suspend fun play(device: DlnaDevice)
    suspend fun pause(device: DlnaDevice)
    suspend fun stop(device: DlnaDevice)
    suspend fun seek(device: DlnaDevice, positionMs: Long)
    suspend fun position(device: DlnaDevice): DlnaPosition
    suspend fun transportInfo(device: DlnaDevice): DlnaTransportInfo
    suspend fun volume(device: DlnaDevice): Int
    suspend fun setVolume(device: DlnaDevice, volume: Int)

    /**
     * A SOAP acknowledgement may precede the renderer stopping its audio pipeline: Stop, then wait (up to 5 s) until
     * the renderer reports STOPPED or NO_MEDIA_PRESENT. Only then may playback go back to this device.
     */
    suspend fun stopAndConfirm(device: DlnaDevice) {
        stop(device)
        try {
            withTimeout(STOP_CONFIRM_MS) {
                while (true) {
                    if (transportInfo(device).state in STOPPED_STATES) return@withTimeout
                    delay(STOP_POLL_MS)
                }
            }
        } catch (_: TimeoutCancellationException) {
            throw DlnaCommandException("ConfirmStop")
        }
    }

    companion object {
        const val STOP_CONFIRM_MS = 5_000L
        const val STOP_POLL_MS = 250L
        val STOPPED_STATES = setOf("STOPPED", "NO_MEDIA_PRESENT")
    }
}

/** Conservative completion: an arbitrary external Stop must never silently advance Yoin's queue. */
object DlnaQueueEnd {
    fun reached(
        previous: String,
        current: String,
        oldPositionMs: Long,
        positionMs: Long,
        durationMs: Long,
        wantsPlay: Boolean,
    ): Boolean = wantsPlay && previous == "PLAYING" && current == "STOPPED" && durationMs > 0 &&
        max(oldPositionMs, positionMs) >= (durationMs - 2000).coerceAtLeast(0)
}
