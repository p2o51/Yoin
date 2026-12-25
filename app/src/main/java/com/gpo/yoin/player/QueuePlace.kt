package com.gpo.yoin.player

import kotlin.math.abs

/**
 * Where the queue has the entry last seen at [index], -1 once it has left. An entry without an id of its own is known
 * by its place alone ("i3"), which is another song's once the list moves: there it is the nearest [songId].
 */
internal fun queuePlaceOf(
    size: Int,
    index: Int,
    entryId: String,
    songId: String?,
    entryIdAt: (Int) -> String,
    songIdAt: (Int) -> String,
): Int {
    val byPlace = entryId == "i$index"
    val indices = 0 until size
    return when {
        index in indices && entryIdAt(index) == entryId && (!byPlace || songId == null || songIdAt(index) == songId) -> index
        !byPlace -> indices.firstOrNull { entryIdAt(it) == entryId } ?: -1
        songId == null -> -1
        else -> indices.filter { songIdAt(it) == songId }.minByOrNull { abs(it - index) } ?: -1
    }
}

/** [queuePlaceOf] in the published queue. */
internal fun PlaybackState.placeOf(index: Int, entryId: String, songId: String?): Int = queuePlaceOf(
    size = queue.size,
    index = index,
    entryId = entryId,
    songId = songId,
    entryIdAt = { queueEntryIds.getOrNull(it) ?: "i$it" },
    songIdAt = { queue[it].id.toString() },
)
