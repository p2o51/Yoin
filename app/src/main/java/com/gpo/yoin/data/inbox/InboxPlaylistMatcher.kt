package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.backup.BackupTrack
import com.gpo.yoin.data.backup.PlaylistSnapshots
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.data.source.spotify.SpotifyResponseDecodeException
import com.gpo.yoin.data.transfer.PlaylistTransfer
import com.gpo.yoin.data.transfer.RestoreReview
import com.gpo.yoin.data.transfer.ReviewStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Live progress while one shared Inbox playlist is being matched against one account. */
data class InboxPlaylistMatchProgress(
    val entryId: String,
    val profileId: String,
    val profileName: String,
    val playlistName: String,
    val done: Int,
    val total: Int,
    /** How far into the list it is by now: [done], but for a run that first looks again for songs passed before. */
    val checked: Int = done,
)

/** External progress surface for Inbox playlist auto-matching (Android 16 Live Updates). */
interface InboxPlaylistProgressSink {
    fun matching(
        entryId: String,
        playlistName: String,
        profileName: String,
        done: Int,
        total: Int,
        outcomes: List<ReviewStatus> = emptyList(),
    )

    fun finished(
        entryId: String,
        playlistName: String,
        profileName: String,
        found: Int,
        total: Int,
    )

    fun clear()

    object None : InboxPlaylistProgressSink {
        override fun matching(
            entryId: String,
            playlistName: String,
            profileName: String,
            done: Int,
            total: Int,
            outcomes: List<ReviewStatus>,
        ) = Unit

        override fun finished(
            entryId: String,
            playlistName: String,
            profileName: String,
            found: Int,
            total: Int,
        ) = Unit

        override fun clear() = Unit
    }
}

/**
 * Background auto-matcher for the playlists whose songs the Inbox keeps.
 *
 * - Runs **one playlist at a time** through a serial channel so Spotify / catalog rate limits
 *   are respected.
 * - Auto-matches up to [AUTO_MATCH_CAP] (300) tracks per profile when a playlist is added or
 *   when a new profile is missing matches; longer playlists can resume via [continueMatching].
 * - A song whose id on the profile's own service is known ([InboxPlaylistTrack.idIn]) is taken by it: nothing is
 *   looked up, so it doesn't count towards the cap.
 * - [refresh] looks again for the songs an earlier run didn't find: the account may have them by now.
 * - A search that didn't go through ([endsMatching]) ends the run where it stands: that song isn't "not found". What
 *   was matched is kept, and the next run goes on from there.
 * - Emits live progress to [active] (for M3E wavy progress ring & playlist page) and [progressSink]
 *   (Android 16 Live Updates).
 */
class InboxPlaylistMatcher(
    private val scope: CoroutineScope,
    private val repository: InboxRepository,
    private val accounts: InboxAccounts,
    private val transfer: PlaylistTransfer = PlaylistTransfer(stopsOn = ::endsMatching),
    private val progressSink: InboxPlaylistProgressSink = InboxPlaylistProgressSink.None,
    private val clock: () -> Long = System::currentTimeMillis,
    private val autoCap: Int = AUTO_MATCH_CAP,
) {
    private sealed interface Request {
        data class Auto(val entryId: String) : Request
        data class Continue(val entryId: String, val profileId: String) : Request
        data class Refresh(val entryId: String, val profileId: String, val answer: CompletableDeferred<Boolean>) : Request
    }

    private val queue = Channel<Request>(capacity = Channel.UNLIMITED)

    private val _active = MutableStateFlow<InboxPlaylistMatchProgress?>(null)
    val active: StateFlow<InboxPlaylistMatchProgress?> = _active.asStateFlow()

    private val _pendingEntryIds = MutableStateFlow<Set<String>>(emptySet())
    val pendingEntryIds: StateFlow<Set<String>> = _pendingEntryIds.asStateFlow()

    init {
        scope.launch {
            for (request in queue) {
                when (request) {
                    is Request.Auto -> runAuto(request.entryId)
                    is Request.Continue -> runContinue(request.entryId, request.profileId)
                    is Request.Refresh -> runRefresh(request)
                }
            }
        }
    }

    /** Enqueues [entryId] for auto-matching across all configured profiles (up to [autoCap] tracks). */
    fun enqueue(entryId: String) {
        _pendingEntryIds.update { it + entryId }
        queue.trySend(Request.Auto(entryId))
    }

    /** Enqueues the remaining unchecked tracks (> [autoCap]) of [entryId] on [profileId]. */
    fun continueMatching(entryId: String, profileId: String) {
        _pendingEntryIds.update { it + entryId }
        queue.trySend(Request.Continue(entryId, profileId))
    }

    /**
     * Looks again on [profileId] for the songs of [entryId] not found there, or not for sure, and for those a run cut
     * short never came to. What was found, picked or taken out stays as it is. True once every search went through;
     * what was found before one that didn't is kept.
     */
    suspend fun refresh(entryId: String, profileId: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        _pendingEntryIds.update { it + entryId }
        queue.trySend(Request.Refresh(entryId, profileId, answer))
        return answer.await()
    }

    private suspend fun runAuto(entryId: String) {
        try {
            val entry = repository.entry(entryId) ?: return
            val playlist = repository.playlist(entryId) ?: return
            if (playlist.tracks.isEmpty()) return
            val profiles = accounts.profiles()
            for (profile in profiles) {
                val targetLimit = autoLimit(playlist, profile)
                val existing = repository.playlistMatch(entryId, profile.id)
                if (existing != null && existing.checkedCount >= targetLimit) continue
                matchSlice(
                    entry = entry,
                    playlist = playlist,
                    profile = profile,
                    existing = existing,
                    upTo = targetLimit,
                )
            }
        } finally {
            _pendingEntryIds.update { it - entryId }
        }
    }

    /** How far into [playlist] a run goes by itself on [profile]: [autoCap] songs to look up, those known besides. */
    private fun autoLimit(playlist: InboxPlaylist, profile: Profile): Int {
        var lookUps = 0
        val stop = playlist.tracks.indexOfFirst { it.idIn(profile) == null && ++lookUps > autoCap }
        return if (stop < 0) playlist.tracks.size else stop
    }

    private suspend fun runContinue(entryId: String, profileId: String) {
        try {
            val entry = repository.entry(entryId) ?: return
            val playlist = repository.playlist(entryId) ?: return
            if (playlist.tracks.isEmpty()) return
            val profile = accounts.profiles().firstOrNull { it.id == profileId } ?: return
            val existing = repository.playlistMatch(entryId, profile.id)
            if (existing != null && existing.checkedCount >= playlist.tracks.size) return
            matchSlice(
                entry = entry,
                playlist = playlist,
                profile = profile,
                existing = existing,
                upTo = playlist.tracks.size,
            )
        } finally {
            _pendingEntryIds.update { it - entryId }
        }
    }

    private suspend fun runRefresh(request: Request.Refresh) {
        val entryId = request.entryId
        var done = false
        try {
            val entry = repository.entry(entryId) ?: return
            val playlist = repository.playlist(entryId) ?: return
            val profile = accounts.profiles().firstOrNull { it.id == request.profileId } ?: return
            val existing = repository.playlistMatch(entryId, profile.id)
            val size = playlist.tracks.size
            val checked = (existing?.checkedCount ?: 0).coerceAtMost(size)
            val again = existing?.unmatchedPositions.orEmpty().map { it.position }.filter { it < checked }
            val limit = autoLimit(playlist, profile)
            done = matchSlice(
                entry = entry,
                playlist = playlist,
                profile = profile,
                existing = existing,
                // Songs past the cap are left to 继续匹配, unless there is nothing else to look for.
                upTo = if (again.isEmpty() && checked >= limit) size else maxOf(checked, limit).coerceAtMost(size),
                again = again,
            )
        } finally {
            _pendingEntryIds.update { it - entryId }
            request.answer.complete(done)
        }
    }

    /**
     * Looks for the songs at [again], then for those from where [existing] stopped [upTo]. True when every search went
     * through.
     */
    private suspend fun matchSlice(
        entry: InboxEntry,
        playlist: InboxPlaylist,
        profile: Profile,
        existing: InboxPlaylistMatch?,
        upTo: Int,
        again: List<Int> = emptyList(),
    ): Boolean {
        val total = playlist.tracks.size
        val startIndex = existing?.checkedCount?.coerceIn(0, upTo) ?: 0
        val positions = again + (startIndex until upTo)
        if (positions.isEmpty()) return true
        // A run that goes on counts from the top of the list; one that looks again counts what it looks for.
        val before = if (again.isEmpty()) startIndex else 0
        val goal = before + positions.size

        val accumulated = linkedMapOf<Int, InboxPlaylistTrackMatch>()
        existing?.tracks?.forEach { accumulated[it.position] = it }

        val outcomes = ArrayList<ReviewStatus>(goal)
        for (i in 0 until before) {
            outcomes += accumulated[i]?.toReviewStatus() ?: ReviewStatus.NotFound
        }

        val profileName = profile.displayName.ifBlank { profile.provider }
        val playlistName = entry.title.ifBlank { playlist.owner.orEmpty() }
        val sliceTracks = positions.map { pos ->
            val track = playlist.tracks[pos]
            val ownId = track.idIn(profile)
            PlaylistSnapshots.toTrack(
                BackupTrack(
                    title = track.title,
                    artists = track.artists,
                    album = track.album,
                    durationSec = track.durationSec,
                    isrc = track.isrc,
                    sourceTrackId = (ownId ?: MediaId(InboxPlaylist.PROVIDER, "${entry.id}:$pos")).toString(),
                ),
            ).let { if (ownId == null) it else it.copy(coverArt = CoverRef.fromStorageKey(track.coverKey)) }
        }
        // Nothing to look up: done before there is any progress to show.
        val looksUp = sliceTracks.any { it.id.provider == InboxPlaylist.PROVIDER }
        val sink = if (looksUp) progressSink else InboxPlaylistProgressSink.None

        fun checkedAt(looked: Int) = startIndex + (looked - again.size).coerceAtLeast(0)

        fun say(looked: Int) {
            _active.value = InboxPlaylistMatchProgress(
                entryId = entry.id,
                profileId = profile.id,
                profileName = profileName,
                playlistName = playlistName,
                done = before + looked,
                total = goal,
                checked = checkedAt(looked),
            )
            sink.matching(
                entryId = entry.id,
                playlistName = playlistName,
                profileName = profileName,
                done = before + looked,
                total = goal,
                outcomes = outcomes.toList(),
            )
        }
        say(0)

        var looked = 0
        var completedSlice = false
        try {
            val matched = accounts.withSource(profile.id) { source ->
                // A few at a time: a run cut short has the earlier ones, their ISRCs not all asked for up front.
                sliceTracks.chunked(CHUNK).forEachIndexed { chunk, tracks ->
                    // Deleted meanwhile: nothing to look for any more.
                    if (repository.entry(entry.id) == null) return@withSource false
                    val chunkStart = chunk * CHUNK
                    transfer.resolve(
                        tracks = tracks,
                        target = source,
                        known = { it.id.provider != InboxPlaylist.PROVIDER },
                        onResolved = { resolution ->
                            val pos = positions[chunkStart + resolution.position]
                            // A song replaced or taken out by hand meanwhile stays so ([InboxRepository.savePlaylistMatch]).
                            accumulated[pos] = InboxPlaylistTrackMatch.fromResolution(pos, resolution)
                            outcomes += RestoreReview.statusOf(resolution)
                        },
                        onProgress = { doneInChunk, _ ->
                            looked = chunkStart + doneInChunk
                            if (looksUp) say(looked)
                        },
                    )
                }
                true
            } ?: false

            if (matched) {
                completedSlice = true
                val found = InboxPlaylistMatch(
                    entryId = entry.id,
                    profileId = profile.id,
                    provider = profile.provider,
                    checkedCount = upTo,
                    totalTracks = total,
                    tracks = accumulated.values.sortedBy { it.position },
                    completed = upTo >= total,
                    updatedAt = clock(),
                )
                when (val kept = repository.savePlaylistMatch(found)) {
                    null -> sink.clear()
                    else -> sink.finished(
                        entryId = entry.id,
                        playlistName = playlistName,
                        profileName = profileName,
                        found = kept.foundCount,
                        total = kept.effectiveTotal,
                    )
                }
            } else {
                sink.clear()
            }
        } catch (cancelled: CancellationException) {
            sink.clear()
            throw cancelled
        } catch (_: Exception) {
            // Save partial progress if we matched at least one track before failing.
            if (!completedSlice && looked > 0) {
                repository.savePlaylistMatch(
                    InboxPlaylistMatch(
                        entryId = entry.id,
                        profileId = profile.id,
                        provider = profile.provider,
                        checkedCount = checkedAt(looked),
                        totalTracks = total,
                        tracks = accumulated.values.sortedBy { it.position },
                        completed = checkedAt(looked) >= total,
                        updatedAt = clock(),
                    ),
                )
            }
            sink.clear()
        } finally {
            _active.value = null
        }
        return completedSlice
    }

    companion object {
        const val AUTO_MATCH_CAP = 300
        private const val CHUNK = 25
    }
}

/**
 * Whether [error] means a search didn't go through (no network, the server down, the account to reconnect, too many
 * requests), so nothing can be said of the songs after it either. False for an answer to that one search alone (a query
 * the service refuses, a reply that doesn't fit): the same song would stop every later run too.
 */
private fun endsMatching(error: Exception): Boolean = when (error) {
    // No request of its own: the sign-in itself was refused, whatever the code.
    is SpotifyAuthException -> error.request == null || error.code !in QUERY_REFUSED
    is AppleMusicApiException -> error.status !in QUERY_REFUSED
    is SpotifyResponseDecodeException -> false
    else -> true
}

private val QUERY_REFUSED = setOf(400, 404, 413, 414, 422)
