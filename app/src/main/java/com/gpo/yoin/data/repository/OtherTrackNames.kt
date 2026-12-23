package com.gpo.yoin.data.repository

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * What else a song is called, for looking up lyrics filed under another name than the (often localized) one shown.
 * Automatic matching and manual search both read it. In order, each asked for only when the reader gets to it:
 * 1. The service's English names, when the shown ones have non-Latin letters.
 * 2. The service's names in the song's own languages.
 * 3. The names released under its ISRC ([isrcReleaseNames]), when the shown ones may be localized.
 *
 * Repeats aren't removed, except the shown names themselves. A lookup that fails counts as no names.
 */
internal class OtherTrackNames(
    private val isrcReleaseNames: suspend (isrc: String, durationMs: Long?) -> TrackNames?,
) {
    /** [native]: from step 2. */
    class Other(val names: TrackNames, val native: Boolean)

    fun of(source: MusicSource, trackId: MediaId, shown: TrackNames, durationMs: Long?): Flow<Other> = flow {
        if (trackId.provider != source.id) return@flow
        suspend fun offer(names: TrackNames?, native: Boolean = false) {
            if (names == null || names == shown || names.title.isBlank() || names.artist.isBlank()) return
            emit(Other(names, native))
        }
        val metadata = source.metadata()
        val nonLatinShown = hasNonLatinLetter(shown)
        if (nonLatinShown) offer(runSuspendCatching { metadata.alternateNames(trackId) }.getOrNull())
        val native = runSuspendCatching { metadata.nativeNames(trackId) }.getOrNull().orEmpty().filter { it != shown }
        native.forEach { offer(it, native = true) }
        if (!nonLatinShown && native.isEmpty()) return@flow
        val isrc = runSuspendCatching { metadata.isrc(trackId) }.getOrNull() ?: return@flow
        offer(runSuspendCatching { isrcReleaseNames(isrc, durationMs) }.getOrNull())
    }

    companion object {
        fun hasNonLatinLetter(names: TrackNames): Boolean = (names.title + names.artist).codePoints().anyMatch { cp ->
            Character.isLetter(cp) && Character.UnicodeScript.of(cp) != Character.UnicodeScript.LATIN
        }
    }
}
