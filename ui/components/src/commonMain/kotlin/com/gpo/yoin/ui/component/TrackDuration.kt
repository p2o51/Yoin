package com.gpo.yoin.ui.component

/**
 * Playback position in milliseconds → "m:ss" (e.g. "3:45", "0:00"); negatives clamp to "0:00". [hours]: past an hour
 * "h:mm:ss" (the desktop), rather than minutes counting on.
 */
fun formatTrackDurationMs(ms: Long, hours: Boolean = false): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    if (!hours || minutes < 60) return "$minutes:$seconds"
    return "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$seconds"
}
