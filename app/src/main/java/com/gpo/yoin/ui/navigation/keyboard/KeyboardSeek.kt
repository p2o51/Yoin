package com.gpo.yoin.ui.navigation.keyboard

/**
 * ← / → from a keyboard: 5 s back or on, kept inside the song (iOS's
 * seekFromKeyboard). A press that follows the last one closely (a held key's
 * repeats, quick taps) goes on from where that one landed, not from the
 * playhead, which the player may not have moved yet: holding → keeps going.
 * [clock] is uptime in ms.
 */
class KeyboardSeek(private val clock: () -> Long) {
    private var lastSong: String? = null
    private var lastTarget = 0L
    private var lastAt: Long? = null

    /** Where to seek in [song] for a press of [deltaMs], the playhead at [positionMs]. */
    fun target(song: String?, positionMs: Long, durationMs: Long, deltaMs: Long): Long {
        val now = clock()
        val chained = song != null && song == lastSong && lastAt?.let { now - it < CHAIN_MS } == true
        val from = if (chained) lastTarget else positionMs
        val raw = (from + deltaMs).coerceAtLeast(0L)
        val target = if (durationMs > 0) raw.coerceAtMost(durationMs) else raw
        lastSong = song
        lastTarget = target
        lastAt = now
        return target
    }

    companion object {
        /** One press: 5 s, as on iOS and the desktop app. */
        const val STEP_MS = 5_000L

        /** How soon a press must follow the last one to go on from where it landed. */
        const val CHAIN_MS = 600L
    }
}
