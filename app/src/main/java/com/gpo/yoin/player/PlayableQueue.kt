package com.gpo.yoin.player

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.model.isUnplayableAppleImport

/** The queue [PlaybackManager.play] actually hands to a player. */
internal data class PlayableQueue(val tracks: List<Track>, val startIndex: Int)

/** Apple caps GET catalog/{storefront}/songs?ids= at 300; MusicKit 1.1.1 does not batch that request. */
internal const val APPLE_MUSIC_CATALOG_MAX_IDS = 300

/**
 * The playable queue for a start, after unavailable songs are removed. Large Apple Music lists use
 * the same 100-song window as Library Songs and artist starts: the SDK otherwise requests every
 * catalog id at once and the entire start fails above Apple's limit. The selected song and order
 * within the window stay intact; this does not queue the rest of a large playlist.
 * An explicit unavailable target still reaches the provider's error path without substituting a song.
 */
internal fun playableStartQueue(
    tracks: List<Track>,
    startIndex: Int,
    explicitStart: Boolean,
    sourceId: String
): PlayableQueue {
    val queue = playableQueue(tracks, startIndex, explicitStart)
    return if (
        sourceId == MediaId.PROVIDER_APPLE_MUSIC && queue.tracks.size > APPLE_MUSIC_CATALOG_MAX_IDS &&
        !queue.tracks[queue.startIndex].isUnplayableAppleImport
    ) {
        startWindowQueue(queue.tracks, queue.startIndex)
    } else {
        queue
    }
}

/**
 * Filters out unplayable Apple Music imports ([isUnplayableAppleImport]) from
 * [tracks] and adjusts [startIndex] so a single unplayable import cannot abort
 * starting the rest of the queue.
 *
 * When [explicitStart] is true (user tapped a specific row) and that track is
 * unplayable, the list is returned unchanged so the provider's error surfaces
 * rather than silently substituting another track. For Play/Shuffle starts
 * ([explicitStart] false), an unplayable start advances to the next playable
 * track (or falls back to the last playable one). All-unplayable or
 * non-Apple-Music lists pass through unchanged.
 */
internal fun playableQueue(tracks: List<Track>, startIndex: Int, explicitStart: Boolean): PlayableQueue {
    val unplayable = tracks.map { it.isUnplayableAppleImport }
    if (true !in unplayable || false !in unplayable) return PlayableQueue(tracks, startIndex)
    if (explicitStart && unplayable[startIndex]) return PlayableQueue(tracks, startIndex)
    val playable = tracks.filterIndexed { index, _ -> !unplayable[index] }
    return PlayableQueue(
        tracks = playable,
        // The playable songs ahead of the start: its own new index, or for an
        // import start, the next playable song's.
        startIndex = (0 until startIndex).count { !unplayable[it] }.coerceAtMost(playable.lastIndex)
    )
}

/**
 * Returns the queueable subset of [tracks] (excluding unplayable Apple Music
 * imports). Returns null when [tracks] is empty so the caller stays silent;
 * returns an empty list when every track is unplayable so feedback can report
 * 0 tracks added.
 */
internal fun queueableSongs(tracks: List<Track>): List<Track>? =
    if (tracks.isEmpty()) null else tracks.filterNot { it.isUnplayableAppleImport }
