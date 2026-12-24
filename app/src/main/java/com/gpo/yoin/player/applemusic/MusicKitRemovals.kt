package com.gpo.yoin.player.applemusic

/**
 * Queue removals MusicKit hasn't answered yet.
 *
 * `removeQueueItemWithId()` only posts a message to MusicKit's queue thread: `queueItems` lists the item until that
 * thread gets to it, and nothing says so when it refuses. Published as listed meanwhile, a removed song came back to
 * the queue and left again. It stays out until MusicKit lists it no more (done), it plays (too late), or
 * [MUSICKIT_REMOVAL_ANSWER_MS] went by (refused): then it is back, as MusicKit has it.
 */
internal class MusicKitRemovals<T> {
    private class Removal<T>(val item: T, val askedAtMs: Long)

    private val asked = LinkedHashMap<Long, Removal<T>>()

    /** [item], queued as [queueId], was asked to go. */
    fun ask(queueId: Long, item: T, nowMs: Long) {
        asked[queueId] = Removal(item, nowMs)
    }

    /** Whether [queueId] is to be left out of the queue. */
    fun hides(queueId: Long): Boolean = queueId in asked

    /** What MusicKit has now: the item playing and those after it. Returns the items it didn't take out. */
    fun observe(currentId: Long?, upcomingIds: Collection<Long>, nowMs: Long): List<T> {
        if (asked.isEmpty()) return emptyList()
        val listed = upcomingIds.toSet()
        val kept = mutableListOf<T>()
        val pending = asked.iterator()
        while (pending.hasNext()) {
            val (queueId, removal) = pending.next()
            val refused = queueId == currentId ||
                (queueId in listed && nowMs - removal.askedAtMs >= MUSICKIT_REMOVAL_ANSWER_MS)
            if (refused) kept += removal.item
            if (refused || queueId !in listed) pending.remove()
        }
        return kept
    }

    fun clear() = asked.clear()
}

/** Far past any answer seen late (2 s and more, #727): MusicKit isn't going to take the item out. */
internal const val MUSICKIT_REMOVAL_ANSWER_MS = 15_000L
