package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.openin.YoinNavidromeShareLink
import com.gpo.yoin.shared.openin.YoinNavidromeShareParser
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
     * A link Yoin reads but doesn't keep (Inbox phase 2): a share on the listener's own server (already in their
     * library), a link into a Navidrome web app (it needs a login: a public share link plays), or a share that is
     * gone. Nothing kept.
     */
    data class Refused(val text: String, val reason: Reason) : ShareToInboxState {
        enum class Reason { OwnServer, NeedsPublicShare, ShareExpired, NotAudio, NotImage, FileUnreadable }
    }

    /**
     * The link is in the Inbox ([entryId]). While [resolving] its title is being read; then it has one, or it
     * hasn't ([willMatchLater]: the entry stays as "Spotify link" and is read again later). [alreadyListed]: it
     * was in the Inbox before this share (the same link, or the same song or album by another way in).
     */
    data class Kept(
        val entryId: String,
        /** The music link kept; null for audio that isn't one (a Navidrome share, a file shared in). */
        val link: YoinMusicLink?,
        val kind: InboxKind,
        val title: String? = null,
        val artist: String? = null,
        val artworkUrl: String? = null,
        val metadata: MusicLinkMetadata? = null,
        val resolving: Boolean = true,
        val alreadyListed: Boolean = false,
        /** Where it came from when that isn't a music service Yoin knows ("Navidrome", "微信文件"). */
        val serviceLabel: String? = null,
        /** How many pictures of one share the entry holds (YOI-226); the receipt shows the first. */
        val count: Int = 1,
        /** How to take this keep back ([InboxCoordinator.undo]); null for what has no Undo (a file, a picture). */
        internal val undo: InboxAddResult? = null,
    ) : ShareToInboxState {
        val service: YoinMusicLinkService? get() = link?.service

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
    /** When [merged]: what joining the other entry did to it ([InboxLinkFilled.joined]). */
    internal val joined: InboxAddResult? = null,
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
    /** Reads Navidrome public shares (Inbox phase 2); null: such links aren't read. */
    private val navidrome: NavidromeShareReader? = null,
    /** The hosts of the listener's own Subsonic / Navidrome servers: a share there is already in their library. */
    private val ownHosts: suspend () -> Set<String> = { emptySet() },
    /** A share's second line from its tracks' artists ("A、B 等"). */
    private val artistLine: (List<String>) -> String = { it.distinct().take(2).joinToString(", ") },
    /** Audio files shared in (Inbox phase 2); null: files aren't kept. */
    private val audioFiles: InboxAudioFiles? = null,
    /** Screenshots and photos shared in (YOI-97), made on first use; null: pictures aren't kept. */
    private val images: (() -> InboxImages)? = null,
    /** Reads the songs of a Spotify or Apple Music playlist, after its link; null: it stays a link. */
    private val linkPlaylists: InboxLinkPlaylists? = null,
    /** The link of the song or album a shared picture's tide code names; null without one, or none found. */
    private val tideLink: suspend (InboxImages.SharedImage) -> String? = { null },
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
     * Audio [files] shared in from another app ([appName], as it names itself; [label] how the receipt says where
     * they came from, "微信文件"): each copied in and kept as a song that plays at once ([InboxAudioFiles]). The
     * receipt shows the last one kept, or why none was.
     */
    fun shareFiles(files: List<InboxAudioFiles.SharedAudio>, appName: String?, label: String?): StateFlow<ShareToInboxState> {
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Saving)
        scope.launch {
            val importer = audioFiles
            val results = if (importer == null) emptyList() else files.map { importer.import(it, appName) }
            val kept = results.filterIsInstance<InboxAudioFiles.Imported.Kept>().lastOrNull()
            val names = files.mapNotNull { it.name }.joinToString("\n")
            state.value = if (kept != null) {
                ShareToInboxState.Kept(
                    entryId = kept.entryId,
                    link = null,
                    kind = InboxKind.Song,
                    title = kept.title,
                    artist = kept.artist.takeIf(String::isNotBlank),
                    artworkUrl = kept.coverUrl,
                    resolving = false,
                    alreadyListed = kept.wasListed,
                    serviceLabel = label,
                )
            } else {
                val reason = if (results.isNotEmpty() && results.all { it == InboxAudioFiles.Imported.NotAudio }) {
                    ShareToInboxState.Refused.Reason.NotAudio
                } else {
                    ShareToInboxState.Refused.Reason.FileUnreadable
                }
                ShareToInboxState.Refused(names, reason)
            }
        }
        return state.asStateFlow()
    }

    /**
     * Pictures shared in from [appName] (YOI-97): copied in and kept as one image entry in their order (YOI-226), the
     * text of each read and its songs looked for afterwards ([InboxImages]). At most [InboxImages.MAX_PER_SHARE]; the
     * receipt shows the first one and how many there are, or why none was kept. One picture alone with a tide code is a
     * Yoin share card: its song is kept, as its link shared would be.
     */
    fun shareImages(shared: List<InboxImages.SharedImage>, appName: String?, label: String?): StateFlow<ShareToInboxState> {
        val state = MutableStateFlow<ShareToInboxState>(ShareToInboxState.Saving)
        scope.launch {
            shared.singleOrNull()?.let { tideLinkOf(it) }?.let { return@launch run(it, state) }
            val importer = images?.invoke()
            val results = if (importer == null) {
                emptyList()
            } else {
                importer.importTogether(shared.take(InboxImages.MAX_PER_SHARE), InboxOrigin.Shared, appName)
            }
            val kept = results.filterIsInstance<InboxImages.Imported.Kept>().distinctBy { it.picture }
            state.value = if (kept.isNotEmpty()) {
                val first = kept.first()
                ShareToInboxState.Kept(
                    entryId = first.entryId,
                    link = null,
                    kind = InboxKind.Image,
                    title = null,
                    artworkUrl = java.io.File(first.filePath).toURI().toString(),
                    resolving = false,
                    alreadyListed = first.wasListed,
                    serviceLabel = label,
                    count = kept.size,
                )
            } else {
                val reason = if (results.isNotEmpty() && results.all { it == InboxImages.Imported.NotImage }) {
                    ShareToInboxState.Refused.Reason.NotImage
                } else {
                    ShareToInboxState.Refused.Reason.FileUnreadable
                }
                ShareToInboxState.Refused(shared.mapNotNull { it.name }.joinToString("\n"), reason)
            }
        }
        return state.asStateFlow()
    }

    /** Not looked up (offline): the picture itself is kept. */
    private suspend fun tideLinkOf(image: InboxImages.SharedImage): String? = try {
        tideLink(image)
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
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
            if (keepNavidromeShare(text, state)) return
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
            undo = kept.undo,
        )
        state.value = shown
        if (!entry.pending) {
            // Read before (the same link shared again): only accounts added since to look in, and its songs if they
            // couldn't be read then.
            coordinator.matchMissing(entry.id)
            linkPlaylists?.request(entry.id)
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
            // It joined another entry: that one goes back as it was, with whatever either step pushed off.
            undo = read?.joined?.let { it.copy(evicted = it.evicted + kept.evicted + listOfNotNull(kept.previous)) } ?: kept.undo,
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
        if (entry.originService == NavidromeShares.SERVICE) {
            YoinNavidromeShareParser.parse(url)?.let { share -> return readNavidromeShare(entry, share) }
        }
        val link = YoinMusicLinkParser.parse(url) ?: YoinMusicLinkParser.findFirst(url) ?: return null
        lastTried[entryId] = clock()
        val followed = lookup.resolve(link) ?: return InboxLinkRead(entryId, link, null, merged = false, alreadyListed = false)
        var id = entryId
        var merged = false
        var alreadyListed = false
        var joined: InboxAddResult? = null
        if (followed.canonicalUrl != url) {
            val relinked = repository.relinkLink(entryId, followed.canonicalUrl, kindOf(followed) ?: entry.kind) ?: return null
            id = relinked.entryId
            merged = relinked.merged
            alreadyListed = relinked.alreadyListed
            joined = relinked.joined
            val other = repository.entry(id)
            if (merged && other != null && !other.pending) {
                coordinator.matchMissing(id)
                linkPlaylists?.request(id)
                return InboxLinkRead(id, followed, other.toMetadata(followed.kind), merged = true, alreadyListed = alreadyListed, joined = joined)
            }
        }
        // A NetEase / QQ Music playlist (or NetEase radio program) is read whole: one entry, its songs kept with it.
        val whole = readSongs(followed)
        val named = whole?.toMetadata() ?: lookup.metadata(followed)?.takeIf { !it.title.isNullOrBlank() }
        // No name without an account (a private playlist of the listener's own): their account may give it.
        val songs = whole ?: if (named == null) linkPlaylists?.read(id, followed)?.takeIf { it.title.isNotEmpty() } else null
        val metadata = named
            ?: songs?.toMetadata()
            ?: return InboxLinkRead(id, followed, null, merged, alreadyListed, joined)
        val filled = repository.fillLink(id, draftOf(metadata, kindOf(followed) ?: entry.kind, url = followed.canonicalUrl))
            ?: return null
        songs?.let {
            repository.savePlaylist(filled.entryId, it)
            onPlaylistSaved(filled.entryId)
        }
        if (songs == null) linkPlaylists?.request(filled.entryId)
        coordinator.matchMissing(filled.entryId)
        return InboxLinkRead(
            entryId = filled.entryId,
            link = followed,
            metadata = metadata,
            merged = merged || filled.merged,
            alreadyListed = alreadyListed || filled.alreadyListed,
            joined = filled.joined ?: joined,
        )
    }

    // ── Navidrome public shares (Inbox phase 2) ────────────────────────────────────────────────────

    /**
     * A Navidrome public share link in [text], kept with its own audio ([InboxOriginal]): read first (its page says
     * whether it is a share at all), then kept as a song, an album or a playlist and looked for in each account.
     * A share on the listener's own server isn't kept (it is in their library already), nor a link into the web app
     * (it needs the owner's login), nor a share that is gone. Offline, the link is kept as a link and read later.
     * False when [text] holds no such link (or none that turned out a share).
     */
    private suspend fun keepNavidromeShare(text: String, state: MutableStateFlow<ShareToInboxState>): Boolean {
        val reader = navidrome ?: return false
        val share = YoinNavidromeShareParser.findFirst(text)
        if (share == null) {
            val login = YoinNavidromeShareParser.findLoginLink(text) ?: return false
            val reason = if (YoinNavidromeShareParser.hostOf(login) in ownHosts()) {
                ShareToInboxState.Refused.Reason.OwnServer
            } else {
                ShareToInboxState.Refused.Reason.NeedsPublicShare
            }
            state.value = ShareToInboxState.Refused(text.trim(), reason)
            return true
        }
        if (share.host in ownHosts()) {
            state.value = ShareToInboxState.Refused(text.trim(), ShareToInboxState.Refused.Reason.OwnServer)
            return true
        }
        when (val read = reader.read(share)) {
            NavidromeShareReader.Read.NotAShare -> return false
            NavidromeShareReader.Read.Gone ->
                state.value = ShareToInboxState.Refused(text.trim(), ShareToInboxState.Refused.Reason.ShareExpired)
            NavidromeShareReader.Read.Unreachable -> {
                // Kept as the link, read once the server answers (ShareToInboxWork, the Inbox opening).
                val kept = repository.keepLink(share.pageUrl, InboxKind.Song, NavidromeShares.SERVICE)
                if (kept.entry.pending) scheduleRetry()
                state.value = ShareToInboxState.Kept(
                    entryId = kept.entry.id,
                    link = null,
                    kind = kept.entry.kind,
                    title = kept.entry.title.takeIf(String::isNotBlank),
                    artist = kept.entry.artist.takeIf(String::isNotBlank),
                    artworkUrl = kept.entry.artworkUrl,
                    resolving = false,
                    alreadyListed = kept.wasListed,
                    serviceLabel = NavidromeShares.SERVICE,
                )
            }
            is NavidromeShareReader.Read.Ok -> {
                val keep = NavidromeShares.keepOf(share, read.info, artistLine)
                val result = repository.keepWithOriginal(keep.draft, keep.original, keep.songs)
                afterShareKept(result.entryId, keep)
                val entry = repository.entry(result.entryId)
                state.value = ShareToInboxState.Kept(
                    entryId = result.entryId,
                    link = null,
                    kind = entry?.kind ?: keep.draft.kind,
                    title = entry?.title ?: keep.draft.title,
                    artist = entry?.artist?.takeIf(String::isNotBlank) ?: keep.draft.artist.takeIf(String::isNotBlank),
                    artworkUrl = entry?.artworkUrl ?: keep.draft.artworkUrl,
                    resolving = false,
                    alreadyListed = result.wasListed,
                    serviceLabel = NavidromeShares.SERVICE,
                )
            }
        }
        return true
    }

    /** A pending share link read at last ([read]): filled in with its audio, or left as it is. */
    private suspend fun readNavidromeShare(entry: InboxEntry, share: YoinNavidromeShareLink): InboxLinkRead? {
        val reader = navidrome ?: return null
        lastTried[entry.id] = clock()
        val read = reader.read(share) as? NavidromeShareReader.Read.Ok ?: return null
        val keep = NavidromeShares.keepOf(share, read.info, artistLine)
        val filled = repository.fillWithOriginal(entry.id, keep.draft, keep.original, keep.songs) ?: return null
        afterShareKept(filled.entryId, keep)
        return null
    }

    private fun afterShareKept(entryId: String, keep: NavidromeShareKeep) {
        if (keep.draft.kind == InboxKind.Playlist) onPlaylistSaved(entryId) else coordinator.matchMissing(entryId)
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

    /** A playlist's songs being read, or read ahead of its page and not asked for yet. */
    private class SongsRead(val songs: Deferred<InboxPlaylist?>) {
        var asked = false
        var doneAt: Long? = null
    }

    private val songsReads = HashMap<String, SongsRead>()

    /**
     * Starts reading what [playlistOf] gives, for a page about to open (the tap on the wall). The page joins this
     * read, or takes its answer, a failed one too, if it comes within [HANDOFF_MS]: never a second read for one tap.
     */
    fun prefetchPlaylist(entryId: String) {
        songsRead(entryId, asked = false)
    }

    /**
     * The songs kept with [entryId], read from its link now when they weren't (the share's read had its title but
     * not its songs): what opening a shared NetEase / QQ Music playlist shows. Null when its link names no playlist
     * Yoin reads whole, or it can't be read now.
     */
    suspend fun playlistOf(entryId: String): InboxPlaylist? =
        repository.playlist(entryId) ?: songsRead(entryId, asked = true).songs.await()

    private fun songsRead(entryId: String, asked: Boolean): SongsRead {
        val read = synchronized(songsReads) {
            val known = songsReads[entryId]?.takeIf { read -> read.doneAt?.let { clock() - it < HANDOFF_MS } ?: true }
            val read = known ?: SongsRead(scope.async(start = CoroutineStart.LAZY) { readPlaylist(entryId) })
                .also { songsReads[entryId] = it }
            if (asked) {
                read.asked = true
                if (read.doneAt != null) songsReads.remove(entryId)
            }
            if (known != null) return read
            read
        }
        read.songs.invokeOnCompletion {
            synchronized(songsReads) {
                read.doneAt = clock()
                if (read.asked && songsReads[entryId] === read) songsReads.remove(entryId)
            }
        }
        read.songs.start()
        return read
    }

    private suspend fun readPlaylist(entryId: String): InboxPlaylist? {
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

    /**
     * [enrichPending], waited for; how many are still not read after. [force] (the background read): ignore the
     * cooldown, and read the playlists whose songs aren't kept yet too.
     */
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
        return repository.pendingLinks().size + (if (force) linkPlaylists?.readListed() ?: 0 else 0)
    }

    companion object {
        /** How long a link that couldn't be read rests before the Inbox opening tries it again. */
        const val PENDING_COOLDOWN_MS: Long = 60_000L

        /** How long songs read ahead of a page wait for it, as the detail pages' do. */
        const val HANDOFF_MS: Long = 5_000L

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
