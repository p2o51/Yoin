package com.gpo.yoin.shared.wear

/**
 * The rules of the watch's track list (docs/wear.md, "Album and playlist songs"): what the phone sends in one
 * message, how long the watch keeps a list, how a row is numbered and timed, and how the phone's ratings join
 * a list the watch read from the server itself.
 */
object WearTrackListRules {

    /** At most this many songs in one answer — a watch list longer than this is scrolled by nobody. */
    const val MAX_TRACKS = 300

    /**
     * The answer's encoded size limit. The Data Layer refuses a message payload of 100 KB or more; this leaves
     * room for the envelope.
     */
    const val MAX_BYTES = 90_000

    /** How long the watch reuses a list it read (reopened within this, it shows at once without asking again). */
    const val FRESH_MS = 5 * 60_000L

    /**
     * [list] trimmed to fit one message: at most [MAX_TRACKS] songs and [MAX_BYTES] encoded, the first songs
     * kept. [WearTrackList.total] keeps counting every song (never fewer than the songs sent).
     */
    fun fit(list: WearTrackList): WearTrackList {
        val total = maxOf(list.total, list.tracks.size)
        var kept = list.copy(tracks = list.tracks.take(MAX_TRACKS), total = total)
        if (bytes(kept) <= MAX_BYTES) return kept
        // The largest prefix that fits: the size grows with the count, so a binary search finds it.
        var low = 0
        var high = kept.tracks.size
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (bytes(kept.copy(tracks = kept.tracks.take(mid))) <= MAX_BYTES) low = mid else high = mid - 1
        }
        kept = kept.copy(tracks = kept.tracks.take(low))
        return kept
    }

    /** The UTF-8 size of [list] inside its answer, as it goes on the wire. */
    fun bytes(list: WearTrackList): Int =
        WearJson.encodeToString(WearTracksAnswer.serializer(), WearTracksAnswer(ok = true, list = list))
            .encodeToByteArray().size

    /** How many songs the phone has beyond those sent. */
    fun more(list: WearTrackList): Int = (list.total - list.tracks.size).coerceAtLeast(0)

    /** Whether a list read at [fetchedAtMs] is still shown without asking again (a clock set back counts as old). */
    fun fresh(fetchedAtMs: Long, nowMs: Long): Boolean = nowMs - fetchedAtMs in 0 until FRESH_MS

    /**
     * The number a row shows: an album's own track numbers (the phone's album page does the same), a playlist's
     * place in it. A song without a track number takes its place.
     */
    fun number(entity: WearEntity, row: WearTrackRow, index: Int): Int = when (entity) {
        WearEntity.ALBUM -> row.number?.takeIf { it > 0 } ?: (index + 1)
        WearEntity.PLAYLIST -> index + 1
    }

    /** "3:07", "1:02:03"; empty when the length isn't known. */
    fun duration(ms: Long): String {
        if (ms <= 0L) return ""
        val seconds = ms / 1_000
        val h = seconds / 3_600
        val m = (seconds % 3_600) / 60
        val s = (seconds % 60).toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$s" else "$m:$s"
    }

    /**
     * The watch read [server]'s list from the Subsonic server itself (it plays there): the phone's copy, when it
     * answered, adds what only the phone knows — the ratings — and its explicit marks. Songs are matched by id;
     * the server's order and songs stay.
     */
    fun withPhone(server: WearTrackList, phone: WearTrackList?): WearTrackList {
        if (phone == null || phone.id != server.id) return server
        val byId = phone.tracks.associateBy { it.id }
        return server.copy(
            tracks = server.tracks.map { row ->
                val known = byId[row.id] ?: return@map row
                row.copy(rating = known.rating, explicit = row.explicit || known.explicit)
            },
        )
    }
}
