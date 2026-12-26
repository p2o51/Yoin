package com.gpo.yoin.ui.nowplaying

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.gpo.yoin.player.SpatialPlayback
import kotlinx.coroutines.delay

/**
 * The format tags beside the artist, once per open (51: they are read once, never kept): from when the song's format is
 * known they stand for [ShownMs], then leave. Another song, Focus or the end of that time is the end of them until the
 * player is opened again; an open that starts in Focus shows none. Held by the ViewModel, so a rotation neither
 * brings them back nor starts their time again.
 */
class OpeningFormatTags {
    /** Whether they stand now. */
    var shown by mutableStateOf(false)
        private set

    /** Counts the opens, so the same song opened twice starts afresh. */
    internal var opens by mutableIntStateOf(0)
        private set
    private var ended = false
    private var song: String? = null
    private var untilMs = 0L

    /** The player opens anew. */
    fun onOpen() {
        shown = false
        ended = false
        song = null
        opens++
    }

    /** How the open player stands at [nowMs]; returns how long the tags still have, or null if there are none to time. */
    internal fun update(songId: String, known: Boolean, focus: Boolean, nowMs: Long): Long? {
        if (song == null) song = songId
        if (focus || song != songId) end()
        if (ended) return null
        if (!shown) {
            if (!known) return null
            shown = true
            untilMs = nowMs + ShownMs
        }
        return (untilMs - nowMs).coerceAtLeast(0L)
    }

    internal fun end() {
        ended = true
        shown = false
    }

    internal companion object {
        const val ShownMs = 4_000L
    }
}

/** Runs the time of [tags] while the player is open. */
@Composable
internal fun OpeningFormatTagsEffect(tags: OpeningFormatTags, state: NowPlayingUiState.Playing?, expanded: Boolean, focus: Boolean) {
    val songId = state?.songId
    val known = state?.formatTags?.isNotEmpty() == true
    LaunchedEffect(tags, tags.opens, expanded, songId, known, focus) {
        if (!expanded || songId == null) return@LaunchedEffect
        delay(tags.update(songId, known, focus, SystemClock.uptimeMillis()) ?: return@LaunchedEffect)
        tags.end()
    }
}

/** This open's [OpeningFormatTags]; null (the tip pages, previews): the tags stand as long as they are known. */
internal val LocalOpeningFormatTags = staticCompositionLocalOf<OpeningFormatTags?> { null }

/** The format as it plays now: what the server delivers, what it was made from if it transcodes, and Spatial. */
internal data class PlayingFormat(val tags: List<String>, val transcodedFrom: String?, val spatialized: Boolean)

internal fun NowPlayingUiState.Playing.playingFormat(): PlayingFormat? =
    if (formatTags.isEmpty()) null else PlayingFormat(formatTags, transcodedFrom, spatialPlayback == SpatialPlayback.Spatialized)

/** The playing song's [PlayingFormat] for the cover's menu. */
internal val LocalPlayingFormat = staticCompositionLocalOf<PlayingFormat?> { null }
