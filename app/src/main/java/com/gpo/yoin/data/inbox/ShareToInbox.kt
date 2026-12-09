package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the share sheet shows ([com.gpo.yoin.ui.inbox.share.ShareToInboxActivity]). */
sealed interface ShareToInboxState {
    /** The text being read and the link kept: a few milliseconds, before anything is on screen. */
    data object Saving : ShareToInboxState

    /** No music link Yoin reads in what was shared (or its service is turned off): nothing kept. */
    data class NoLink(val text: String) : ShareToInboxState

    /**
     * The link is in the Inbox ([entryId]). While [resolving] its title is being read; then it has one, or it
     * hasn't ([willMatchLater]: the entry stays as "Spotify link" and is read again later). [alreadyListed]: it
     * was in the Inbox before this share (the same link, or the same song or album by another way in).
     */
    data class Kept(
        val entryId: String,
        val link: YoinMusicLink,
        val kind: InboxKind,
        val title: String? = null,
        val artist: String? = null,
        val artworkUrl: String? = null,
        val metadata: MusicLinkMetadata? = null,
        val resolving: Boolean = true,
        val alreadyListed: Boolean = false,
    ) : ShareToInboxState {
        val service: YoinMusicLinkService get() = link.service

        /** Read to the end without a title: kept as the link, matched once it can be read. */
        val willMatchLater: Boolean get() = !resolving && title.isNullOrBlank()
    }
}

/** One kept link read ([ShareToInbox.enrich]): the entry it is now, the link followed, and what it names. */
data class InboxLinkRead(
    val entryId: String,
    val link: YoinMusicLink,
    val metadata: MusicLinkMetadata?,
    val merged: Boolean,
    val alreadyListed: Boolean,
)

/**
 * Share to Yoin is "save for later" (YOI-46, Readwise-style): text shared to Yoin from any app goes into the
 * Inbox, no app opening. The link in it is kept **first** ([InboxRepository.keepLink], one Room write, before any
 * network), so the entry is there even if the process dies a moment later; then the link is read (a short link
 * followed, its title, artist and cover through [MusicLinkLookup], the reads Open in Yoin uses) and the entry
 * filled in ([InboxRepository.fillLink]) and looked for in each account ([InboxCoordinator.matchMissing], as
 * an add from the "+" sheet's search is). The same link shared again, or the same song arriving by another link,
 * is one entry: "Already in your Inbox".
 *
 * Runs in the app's scope: closing the sheet never stops it. A link that can't be read now stays as a link
 * ([InboxEntry.pending]) and is read again by [ShareToInboxWork] (network up) and whenever the Inbox is opened
 * ([enrichPending]).
 */
class ShareToInbox(
    private val scope: CoroutineScope,
    private val repository: InboxRepository,
    private val coordinator: InboxCoordinator,
    private val lookup: MusicLinkLookup,
    /** The service's name as the row's "Shared from X" says it ("Spotify", "QQ 音乐"). */
    private val serviceName: (YoinMusicLinkService) -> String,
    /** Settings › Smart assist › Magic links: a service turned off is left alone, as Open in Yoin does. */
    private val serviceEnabled: (YoinMusicLinkService) -> Boolean = { true },
    /** Books the background read ([ShareToInboxWork]) for links still not read; never throws. */
    private val scheduleRetry: () -> Unit = {},
    /** Called after a shared playlist's songs are persisted, to trigger background per-account auto-matching. */
    private val onPlaylistSaved: (entryId: String) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val reads = ConcurrentHashMap<String, Deferred<InboxLinkRead?>>()
    private val lastTried = ConcurrentHashMap<String, Long>()

    /** Keeps the link in [text] and reads it, the sheet following along. The work outlives the sheet. */
    fun share(text: String): StateFlow<ShareToInboxState> {
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Saving)
        scope.launch { run(text, state) }
        return state.asStateFlow()
    }

    /**
     * Keeps [link] as sharing it does ([share]: the read goes on in the app's scope) and gives its entry's id once
     * kept; null when its service is turned off. The clipboard card's Open on a playlist whose page is the Inbox's.
     */
    suspend fun keep(link: YoinMusicLink): String? =
        (share(link.canonicalUrl).first { it != ShareToInboxState.Saving } as? ShareToInboxState.Kept)?.entryId

    internal suspend fun run(text: String, state: MutableStateFlow<ShareToInboxState>) {
        val link = linkIn(text)?.takeIf { serviceEnabled(it.service) }
        if (link == null) {
            state.value = ShareToInboxState.NoLink(text.trim())
            return
        }
        val kept = repository.keepLink(
            url = link.canonicalUrl,
            kind = kindOf(link) ?: InboxKind.Song,
            originService = serviceName(link.service),
        )
        val entry = kept.entry
        val shown = ShareToInboxState.Kept(
            entryId = entry.id,
            link = link,
            kind = entry.kind,
            title = entry.title.takeIf(String::isNotBlank),
            artist = entry.artist.takeIf(String::isNotBlank),
            artworkUrl = entry.artworkUrl,
            resolving = entry.pending,
            alreadyListed = kept.wasListed,
        )
        state.value = shown
        if (!entry.pending) {
            // Read before (the same link shared again): nothing to read, only accounts added since to look in.
            coordinator.matchMissing(entry.id)
            return
        }
        // Booked before the read: if the process goes now, the work picks the link up once the network is there.
        scheduleRetry()
        val read = try {
            enrich(entry.id)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            null
        }
        // The link was an entry listed before this share (the same song by another way in, even one the kept link
        // had just pushed off the end): it took no room after all, so what it pushed off comes back.
        val joinedListed = read?.merged == true &&
            (read.alreadyListed || kept.evicted.any { it.id == read.entryId })
        if (joinedListed && !kept.wasListed) repository.restoreEvicted(kept.evicted.filterNot { it.id == read?.entryId })
        val now = read?.let { repository.entry(it.entryId) }
        state.value = shown.copy(
            entryId = read?.entryId ?: shown.entryId,
            link = read?.link ?: shown.link,
            kind = now?.kind ?: shown.kind,
            title = now?.title?.takeIf(String::isNotBlank),
            artist = now?.artist?.takeIf(String::isNotBlank),
            artworkUrl = now?.artworkUrl ?: read?.metadata?.artworkUrl,
            metadata = read?.metadata,
            resolving = false,
            alreadyListed = kept.wasListed || joinedListed,
        )
    }

    /**
     * Reads the link [entryId] was kept from and fills the entry in; null when there is no such entry or link.
     * One read per entry at a time: a second call while one runs waits for it.
     */
    suspend fun enrich(entryId: String): InboxLinkRead? {
        val read = reads.computeIfAbsent(entryId) { id ->
            scope.async(start = CoroutineStart.LAZY) { read(id) }
                .also { running -> running.invokeOnCompletion { reads.remove(id, running) } }
        }
        return read.await()
    }

    private suspend fun read(entryId: String): InboxLinkRead? {
        val entry = repository.entry(entryId) ?: return null
        val url = entry.linkUrl ?: return null
        val link = YoinMusicLinkParser.parse(url) ?: YoinMusicLinkParser.findFirst(url) ?: return null
        lastTried[entryId] = clock()
        val followed = lookup.resolve(link) ?: return InboxLinkRead(entryId, link, null, merged = false, alreadyListed = false)
        var id = entryId
        var merged = false
        var alreadyListed = false
        if (followed.canonicalUrl != url) {
            val relinked = repository.relinkLink(entryId, followed.canonicalUrl, kindOf(followed) ?: entry.kind) ?: return null
            id = relinked.entryId
            merged = relinked.merged
            alreadyListed = relinked.alreadyListed
            val other = repository.entry(id)
            if (merged && other != null && !other.pending) {
                coordinator.matchMissing(id)
                return InboxLinkRead(id, followed, other.toMetadata(followed.kind), merged = true, alreadyListed = alreadyListed)
            }
        }
        // A NetEase / QQ Music playlist (or NetEase radio program) is read whole: one entry, its songs kept with it.
        val songs = readSongs(followed)
        val metadata = songs?.toMetadata()
            ?: lookup.metadata(followed)?.takeIf { !it.title.isNullOrBlank() }
            ?: return InboxLinkRead(id, followed, null, merged, alreadyListed)
        val filled = repository.fillLink(id, draftOf(metadata, kindOf(followed) ?: entry.kind, url = followed.canonicalUrl))
            ?: return null
        songs?.let {
            repository.savePlaylist(filled.entryId, it)
            onPlaylistSaved(filled.entryId)
        }
        coordinator.matchMissing(filled.entryId)
        return InboxLinkRead(
            entryId = filled.entryId,
            link = followed,
            metadata = metadata,
            merged = merged || filled.merged,
            alreadyListed = alreadyListed || filled.alreadyListed,
        )
    }

    private suspend fun readSongs(link: YoinMusicLink): SharedPlaylist? {
        if (link.kind != YoinMusicLinkKind.Playlist) return null
        return try {
            lookup.playlist(link)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            null
        }
    }

    /**
     * The songs kept with [entryId], read from its link now when they weren't (the share's read had its title but
     * not its songs): what opening a shared NetEase / QQ Music playlist shows. Null when its link names no playlist
     * Yoin reads whole, or it can't be read now.
     */
    suspend fun playlistOf(entryId: String): InboxPlaylist? {
        repository.playlist(entryId)?.let { return it }
        val entry = repository.entry(entryId)?.takeIf { it.kind == InboxKind.Playlist } ?: return null
        val url = entry.linkUrl ?: return null
        val link = YoinMusicLinkParser.parse(url)?.takeUnless { it.needsRedirectResolution } ?: return null
        val songs = readSongs(link) ?: return null
        repository.savePlaylist(entryId, songs)
        onPlaylistSaved(entryId)
        return repository.playlist(entryId)
    }

    /**
     * Reads every listed link still without a title, each at most once per [PENDING_COOLDOWN_MS] (the Inbox
     * opening often must not mean as many reads of a dead link).
     */
    fun enrichPending(): Job = scope.launch { enrichPendingNow(force = false) }

    /** [enrichPending], waited for; how many are still not read after. [force]: ignore the cooldown. */
    suspend fun enrichPendingNow(force: Boolean = true): Int {
        val now = clock()
        repository.pendingLinks()
            .filter { force || now - (lastTried[it.id] ?: 0L) >= PENDING_COOLDOWN_MS }
            .forEach { entry ->
                try {
                    enrich(entry.id)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    // Left as a link; the next pass tries again.
                }
            }
        return repository.pendingLinks().size
    }

    companion object {
        /** How long a link that couldn't be read rests before the Inbox opening tries it again. */
        const val PENDING_COOLDOWN_MS: Long = 60_000L

        /**
         * The first music link Yoin reads in shared text, wherever it sits ("听这首：https://…，好听", a title
         * line then the link, a `spotify:` URI). Text and subject both count: some apps put the link in the
         * subject and a title in the text.
         */
        fun linkIn(text: String?, subject: String? = null): YoinMusicLink? =
            text?.let(YoinMusicLinkParser::findFirst) ?: subject?.let(YoinMusicLinkParser::findFirst)

        /** What the Inbox keeps a link as; null for a short link not followed yet. */
        fun kindOf(link: YoinMusicLink): InboxKind? = when (link.kind) {
            YoinMusicLinkKind.Track -> InboxKind.Song
            YoinMusicLinkKind.Album -> InboxKind.Album
            YoinMusicLinkKind.Playlist -> InboxKind.Playlist
            YoinMusicLinkKind.Artist -> InboxKind.Artist
            YoinMusicLinkKind.ShortLink -> null
        }

        internal fun draftOf(metadata: MusicLinkMetadata, kind: InboxKind, url: String?): InboxDraft = InboxDraft(
            kind = kind,
            title = metadata.title?.trim().orEmpty(),
            artist = metadata.artist?.trim().orEmpty(),
            album = metadata.album.takeIf { kind == InboxKind.Song },
            artworkUrl = metadata.artworkUrl,
            isrc = metadata.isrc,
            durationSec = metadata.durationSec,
            origin = InboxOrigin.Shared,
            linkUrl = url,
        )

        private fun InboxEntry.toMetadata(kind: YoinMusicLinkKind) = MusicLinkMetadata(
            kind = kind,
            title = title,
            artist = artist.takeIf(String::isNotBlank),
            album = album,
            isrc = isrc,
            durationSec = durationSec,
            artworkUrl = artworkUrl,
        )
    }
}
