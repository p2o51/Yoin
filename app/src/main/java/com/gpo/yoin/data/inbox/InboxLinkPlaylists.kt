package com.gpo.yoin.data.inbox

import android.content.Context
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The songs of the playlists the Inbox keeps as a Spotify or Apple Music link: read ([LinkedPlaylistReader]) and kept
 * beside the entry, so it goes into the Library as a NetEase playlist or a list from text does. Until they are, the
 * entry stays what it was, opened from its link.
 *
 * One playlist is read at a time. One that couldn't be is left alone for a while ([InboxLinkRest], on disk), however
 * often the Inbox is opened, unless the accounts on its service change; a rate limit stops every read of that service.
 */
class InboxLinkPlaylists(
    private val scope: CoroutineScope,
    private val repository: InboxRepository,
    private val accounts: InboxAccounts,
    private val reader: LinkedPlaylistReader,
    private val rests: InboxLinkRestStore = InboxLinkRestStore.InMemory(),
    /** The songs of an entry were kept: looked for in each account ([InboxPlaylistMatcher.enqueue]). */
    private val onKept: (entryId: String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val reading = Mutex()
    private val underWay: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val known = ConcurrentHashMap<String, InboxLinkRest>()
    private val restingUntil = ConcurrentHashMap<YoinMusicLinkService, Long>()

    /** Reads what [entries] still lack and is due; nothing starts when nothing is (called as the list changes). */
    fun readDue(entries: List<InboxEntry>, profiles: List<Profile>) {
        entries.forEach { entry ->
            val link = linkOf(entry) ?: return@forEach
            if (known[entry.id]?.let { isDue(it, link, profiles) } == false || isResting(link)) return@forEach
            start(entry.id, force = false)
        }
    }

    /** Reads [entryId]'s songs now, its rest set aside (it was shared just now); no-op when they are kept. */
    fun request(entryId: String) = start(entryId, force = true)

    private fun start(entryId: String, force: Boolean) {
        if (!underWay.add(entryId)) return
        scope.launch {
            try {
                keep(entryId, force)
            } finally {
                underWay -= entryId
            }
        }
    }

    /** Reads every listed one that is due, waited for; how many a later try may still read. */
    suspend fun readListed(): Int = repository.items.first().map { it.entry }.count { entry ->
        linkOf(entry) != null && keep(entry.id, force = false) is LinkedPlaylistRead.Later
    }

    /**
     * The playlist [link] names, for entry [entryId] whose link gave no title without an account (a private
     * playlist of the listener's own); null when it isn't due or can't be read. The caller keeps it.
     */
    suspend fun read(entryId: String, link: YoinMusicLink): SharedPlaylist? =
        (reading.withLock { readOnce(entryId, link, force = false) } as? LinkedPlaylistRead.Whole)?.playlist

    private suspend fun keep(entryId: String, force: Boolean): LinkedPlaylistRead? = reading.withLock {
        val link = repository.entry(entryId)?.let(::linkOf) ?: return@withLock null
        val read = readOnce(entryId, link, force)
        if (read is LinkedPlaylistRead.Whole) {
            repository.savePlaylist(entryId, read.playlist)
            onKept(entryId)
        }
        read
    }

    /** Null when it is resting for good reason; [LinkedPlaylistRead.Later] when it is only waiting its turn. */
    private suspend fun readOnce(entryId: String, link: YoinMusicLink, force: Boolean): LinkedPlaylistRead? {
        if (isResting(link)) return LinkedPlaylistRead.Later()
        val profiles = accounts.profiles()
        val rest = known[entryId] ?: rests.get(entryId)?.also { known[entryId] = it }
        if (!force && rest != null && !isDue(rest, link, profiles)) {
            return if (rest.tries > 0) LinkedPlaylistRead.Later() else null
        }
        val read = reader.read(link)
        val now = clock()
        when (read) {
            is LinkedPlaylistRead.Whole -> {
                known -= entryId
                rests.put(entryId, null)
                return read
            }
            LinkedPlaylistRead.Refused -> rest(entryId, InboxLinkRest(now + REFUSED_REST_MS, 0, accountsOn(link, profiles)))
            LinkedPlaylistRead.TooLong -> rest(entryId, InboxLinkRest(now + TOO_LONG_REST_MS, 0, accountsOn(link, profiles)))
            is LinkedPlaylistRead.Later -> {
                read.waitMs?.let { restingUntil[link.service] = now + it }
                val tries = (rest?.tries ?: 0) + 1
                val backoff = (RETRY_MS shl (tries - 1).coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_RETRY_MS)
                rest(entryId, InboxLinkRest(now + maxOf(backoff, read.waitMs ?: 0), tries, accountsOn(link, profiles)))
            }
        }
        return read
    }

    private fun rest(entryId: String, rest: InboxLinkRest) {
        known[entryId] = rest
        rests.put(entryId, rest)
    }

    private fun linkOf(entry: InboxEntry): YoinMusicLink? = entry.takeIf { it.songsUnread }?.linkUrl?.let(YoinMusicLinkParser::parse)

    private fun isResting(link: YoinMusicLink): Boolean = clock() < (restingUntil[link.service] ?: 0L)

    private fun isDue(rest: InboxLinkRest, link: YoinMusicLink, profiles: List<Profile>): Boolean =
        clock() >= rest.until || rest.accounts != accountsOn(link, profiles)

    private fun accountsOn(link: YoinMusicLink, profiles: List<Profile>): String {
        val provider = OpenInRouting.providerOf(link.service)
        return profiles.filter { it.provider == provider }.map { it.id }.sorted().joinToString(",")
    }

    private companion object {
        /** A playlist the service won't give: someone may make it public, or the listener's own, some day. */
        const val REFUSED_REST_MS = 24 * 3_600_000L
        const val TOO_LONG_REST_MS = 30 * 24 * 3_600_000L

        /** After a failure: a minute, then twice as long each time, up to [MAX_RETRY_MS]. */
        const val RETRY_MS = 60_000L
        const val MAX_RETRY_MS = 6 * 3_600_000L
        const val MAX_DOUBLINGS = 10
    }
}

/**
 * A linked playlist left alone [until] then, unless the [accounts] on its service change first. [tries]: failures in a
 * row, 0 when the service refused it.
 */
data class InboxLinkRest(val until: Long, val tries: Int, val accounts: String)

/** The rests ([InboxLinkRest]) by entry. */
interface InboxLinkRestStore {
    fun get(entryId: String): InboxLinkRest?

    fun put(entryId: String, rest: InboxLinkRest?)

    class InMemory : InboxLinkRestStore {
        private val rests = ConcurrentHashMap<String, InboxLinkRest>()

        override fun get(entryId: String): InboxLinkRest? = rests[entryId]

        override fun put(entryId: String, rest: InboxLinkRest?) {
            if (rest == null) rests -= entryId else rests[entryId] = rest
        }
    }
}

/** [InboxLinkRestStore] in this device's preferences. Called off the main thread. */
class InboxLinkRestPrefs(context: Context, private val clock: () -> Long = System::currentTimeMillis) : InboxLinkRestStore {
    private val prefs by lazy { context.getSharedPreferences("yoin_inbox_link_rests", Context.MODE_PRIVATE) }

    override fun get(entryId: String): InboxLinkRest? = parse(prefs.getString(entryId, null))

    override fun put(entryId: String, rest: InboxLinkRest?) {
        val edit = prefs.edit()
        // Entries long gone from the list leave with their rests.
        prefs.all.forEach { (id, value) ->
            if ((parse(value as? String)?.until ?: 0L) < clock() - STALE_MS) edit.remove(id)
        }
        if (rest == null) edit.remove(entryId) else edit.putString(entryId, "${rest.until}|${rest.tries}|${rest.accounts}")
        edit.apply()
    }

    private fun parse(value: String?): InboxLinkRest? {
        val parts = value?.split('|', limit = 3)?.takeIf { it.size == 3 } ?: return null
        return InboxLinkRest(parts[0].toLongOrNull() ?: return null, parts[1].toIntOrNull() ?: return null, parts[2])
    }

    private companion object {
        const val STALE_MS = 30 * 24 * 3_600_000L
    }
}
