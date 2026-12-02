package com.gpo.yoin.ui.detail

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf

/**
 * One-shot focus request for opening an album directly on a specific track row (for example from a
 * song music link via Open in Yoin or Library Search) without auto-playing it. Expires after
 * [FRESH_FOR_MS] so an unconsumed request never hijacks a later visit.
 */
internal object AlbumTrackFocusRequest {
    @Immutable
    data class Pending(
        val albumId: String,
        val songId: String,
        val atMillis: Long,
    )

    private const val FRESH_FOR_MS = 10_000L

    private val state = mutableStateOf<Pending?>(null)

    val pending: Pending? get() = state.value

    fun request(songId: String, albumId: String) {
        state.value = Pending(albumId = albumId, songId = songId, atMillis = SystemClock.elapsedRealtime())
    }

    /** True when a fresh request is waiting for [albumId] as the album screen initializes. */
    fun waitsFor(albumId: String): Boolean {
        val current = state.value ?: return false
        val now = SystemClock.elapsedRealtime()
        if (now - current.atMillis > FRESH_FOR_MS) {
            state.value = null
            return false
        }
        return current.albumId == albumId
    }

    /** Consumes and returns the pending song ID when fresh, targeting [albumId], and present in [songIds]. */
    fun takeFor(albumId: String, songIds: Collection<String>): String? {
        val current = state.value ?: return null
        if (SystemClock.elapsedRealtime() - current.atMillis > FRESH_FOR_MS) {
            state.value = null
            return null
        }
        if (current.albumId != albumId || current.songId !in songIds) return null
        state.value = null
        return current.songId
    }
}
