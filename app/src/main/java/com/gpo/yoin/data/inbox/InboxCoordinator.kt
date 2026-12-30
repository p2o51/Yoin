package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.PLAYLIST_ADD_BATCH
import com.gpo.yoin.data.source.PlaylistNotSavableException
import com.gpo.yoin.data.transfer.PlaylistTransfer
import com.gpo.yoin.data.transfer.PlaylistWrite
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One account's search for one entry, while it runs. */
data class InboxSearchKey(val entryId: String, val profileId: String)

/** A linked playlist its own service can't save to [profileId]'s library: only a copy can be made there. */
data class InboxUnsavable(val entryId: String, val profileId: String)

/**
 * The Inbox's app-wide work: adding (and then finding the new entry in every account, in the background, so the
 * row's per-account lines fill in on their own), searching an account again on a tap, searching accounts an
 * entry has no answer from yet (one added since), and 加入资料库.
 *
 * Lives in the app's scope: a search or a library write started from a row outlives the page that started it.
 */
class InboxCoordinator(
    private val scope: CoroutineScope,
    val repository: InboxRepository,
    private val accounts: InboxAccounts,
    private val matcher: InboxMatcher,
    private val writer: InboxLibraryWriter,
    private val held: InboxHeldStore = InboxHeldStore.None,
    /** Where [held] is read and written. */
    private val disk: CoroutineDispatcher = Dispatchers.IO,
    /** Deletes the pictures and audio files whose entries are gone. */
    private val dropFiles: suspend () -> Unit = {},
) {
    private val _searching = MutableStateFlow<Set<InboxSearchKey>>(emptySet())

    /** The (entry, account) searches running now: those rows read "正在搜索…". */
    val searching: StateFlow<Set<InboxSearchKey>> = _searching.asStateFlow()

    private val _adding = MutableStateFlow<Set<String>>(emptySet())

    /** Entries whose library write is under way (already out of the list). */
    val adding: StateFlow<Set<String>> = _adding.asStateFlow()

    val items: Flow<List<InboxItem>> get() = repository.items

    /**
     * What a process that ended left: entries it was still holding back ([addWithUndo]) were never written, so they are
     * back in the list; deleted ones still in their Undo go for good.
     */
    private val leftovers: Job? = if (held === InboxHeldStore.None) {
        null
    } else {
        scope.launch {
            withContext(disk) { held.ids() }.forEach { id ->
                if (repository.entry(id) != null) repository.restore(id)
                withContext(disk) { held.drop(id) }
            }
            if (repository.deletedIds().count { repository.purge(it) } > 0) dropFiles()
        }
    }

    /**
     * Runs a write on the coordinator's own scope and waits for it: a page left (its scope cancelled) mid-write
     * stops waiting, but the write — and any rollback it owes — still runs to the end.
     */
    private suspend fun <T> outlivingThePage(block: suspend () -> T): T = scope.async { block() }.await()

    suspend fun add(draft: InboxDraft): InboxAddResult = outlivingThePage {
        val result = repository.add(draft)
        matchMissing(result.entryId)
        result
    }

    suspend fun undo(result: InboxAddResult) = outlivingThePage { repository.undo(result) }

    /**
     * A song found in an Inbox picture (YOI-97) put in [profileId]'s library, as an entry's 加入资料库 writes. The
     * picture's entry stays: it may hold more songs.
     */
    suspend fun addSong(profileId: String, id: MediaId): Result<Unit> =
        outlivingThePage { writer.add(profileId, InboxKind.Song, id) }

    /** The same for an album whose link was copied to a picture (YOI-226). */
    suspend fun addAlbum(profileId: String, id: MediaId): Result<Unit> =
        outlivingThePage { writer.add(profileId, InboxKind.Album, id) }

    /**
     * Searches every account [entryId] has no answer from yet. Not for an entry that isn't looked for per account
     * ([InboxEntry.matchable]: a playlist, an artist, a shared link not read yet).
     */
    fun matchMissing(entryId: String): Job = scope.launch {
        if (repository.entry(entryId)?.matchable != true) return@launch
        val known = repository.matches(entryId).keys
        accounts.profiles().filterNot { it.id in known }.forEach { search(entryId, it.id) }
    }

    /** Searches the accounts each of [items] has no answer from yet and isn't already being searched in. */
    fun matchMissing(items: List<InboxItem>) {
        scope.launch {
            val profiles = accounts.profiles()
            items.filter { it.entry.matchable }.forEach { item ->
                profiles.filter { it.id !in item.matches }.forEach { search(item.entry.id, it.id) }
            }
        }
    }

    /** Searches [profileId] for [entryId] again (a tap on its "not found" line). */
    fun research(entryId: String, profileId: String): Job = scope.launch { search(entryId, profileId, force = true) }

    private fun search(entryId: String, profileId: String, force: Boolean = false) {
        val key = InboxSearchKey(entryId, profileId)
        var started = false
        _searching.update { running ->
            if (key in running) {
                running
            } else {
                started = true
                running + key
            }
        }
        if (!started) return
        scope.launch {
            try {
                val entry = repository.entry(entryId)?.takeIf { it.matchable } ?: return@launch
                if (!force && profileId in repository.matches(entryId)) return@launch
                val found = try {
                    accounts.withSource(profileId) { source -> matcher.find(entry, source) }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    // Unreachable for now: say not found, so a tap searches again.
                    null
                }
                val provider = accounts.profiles().firstOrNull { it.id == profileId }?.provider ?: return@launch
                // An answer that landed meanwhile (a known match, a tap's search) stands.
                if (!force && profileId in repository.matches(entryId)) return@launch
                repository.saveMatch(entryId, profileId, found?.match ?: InboxMatch(provider, InboxMatch.State.NotFound))
                found?.artworkUrl?.let { repository.fillArtwork(entryId, it) }
            } finally {
                _searching.update { it - key }
            }
        }
    }

    /**
     * 加入资料库 in [profileId] (the account in use when null). In the account in use the entry leaves the list at
     * once and comes back if the write fails; in another account it stays, that account's line reading 已在资料库.
     */
    suspend fun addToLibrary(entryId: String, profileId: String? = null): Result<Unit> = outlivingThePage {
        writeToLibrary(entryId, profileId)
    }

    /**
     * 加入资料库 in the account in use, with [undoMs] to think again: the entry leaves the list at once, the account is
     * told when the time is up (or [InboxHeldAdd.settle]), and an undo before that puts the entry back where it was.
     */
    fun addWithUndo(entryId: String, undoMs: Long): InboxHeldAdd = hold(
        entryId,
        undoMs,
        ready = { target -> repository.matches(entryId)[target]?.state is InboxMatch.State.Found },
    ) { target -> writeToLibrary(entryId, target, held = true) }

    /**
     * The same for a playlist whose songs Yoin keeps, every one found in the account in use
     * ([InboxPlaylistMatch.addsWhole]): once the time is up it is made there. One cut short ([InboxPlaylistCutShort])
     * comes back too: not all of it is in the library.
     */
    fun addPlaylistWithUndo(entryId: String, undoMs: Long): InboxHeldAdd = hold(
        entryId,
        undoMs,
        ready = { target -> repository.playlistMatch(entryId, target)?.addsWhole == true },
    ) { target -> backUnlessDone(entryId) { copyWhole(entryId, target) } }

    private val _unsavable = MutableStateFlow<Set<InboxUnsavable>>(emptySet())

    /** Playlists whose service said it can't save them, since Yoin started: pulled, they are copied as before. */
    val unsavable: StateFlow<Set<InboxUnsavable>> = _unsavable.asStateFlow()

    /**
     * The same for a linked playlist on its own service ([originalOn]): the original is saved, whatever is known of its
     * songs. Where the service can't save it, a copy is made if every song was found; else it comes back, and its
     * songs open from then on ([unsavable]).
     */
    fun saveOriginalWithUndo(entryId: String, undoMs: Long): InboxHeldAdd = hold(
        entryId,
        undoMs,
        ready = { target -> originalIn(entryId, target) != null },
    ) { target ->
        backUnlessDone(entryId) {
            val saved = saveOriginal(entryId, target)
            if (saved.exceptionOrNull() is PlaylistNotSavableException) {
                _unsavable.update { it + InboxUnsavable(entryId, target) }
                if (repository.playlistMatch(entryId, target)?.addsWhole == true) return@backUnlessDone copyWhole(entryId, target)
            }
            saved
        }
    }

    private suspend fun originalIn(entryId: String, profileId: String): MediaId? =
        accounts.profiles().firstOrNull { it.id == profileId }?.let { repository.entry(entryId)?.originalOn(it) }

    private suspend fun saveOriginal(entryId: String, profileId: String): Result<Unit> = runSuspendCatching {
        val id = checkNotNull(originalIn(entryId, profileId)) { "Not on this account's service" }
        val saved = accounts.withSource(profileId) { it.writeActions().savePlaylist(id) }
        checkNotNull(saved) { "The account isn't available" }.asInboxWrite().getOrThrow()
        _playlistsMade.tryEmit(profileId)
        Unit
    }

    private suspend fun copyWhole(entryId: String, profileId: String): Result<Unit> =
        makePlaylist(entryId, profileId).mapCatching { if (!it.whole) throw InboxPlaylistCutShort(it) }

    /** Runs a held playlist's [write]; one that fails, or is cut off, puts the entry back. */
    private suspend fun backUnlessDone(entryId: String, write: suspend () -> Result<Unit>): Result<Unit> {
        val result = try {
            write()
        } catch (c: CancellationException) {
            withContext(NonCancellable) { repository.restore(entryId) }
            throw c
        } finally {
            _adding.update { it - entryId }
        }
        return result.onFailure { repository.restore(entryId) }
    }

    private val _playlistsMade = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** The accounts a playlist was just made or saved on, by profile: whoever lists that account's playlists reads them again. */
    val playlistsMade: SharedFlow<String> = _playlistsMade.asSharedFlow()

    private val _making = MutableStateFlow<Set<InboxPlaylistOn>>(emptySet())

    /** The playlists being made right now, whoever asked: a page opened again meanwhile doesn't offer to make another. */
    val making: StateFlow<Set<InboxPlaylistOn>> = _making.asStateFlow()

    private val _made = MutableStateFlow<Map<InboxPlaylistOn, List<MediaId>>>(emptyMap())

    /** The playlists made since Yoin started, whole, with the songs in them. */
    val made: StateFlow<Map<InboxPlaylistOn, List<MediaId>>> = _made.asStateFlow()

    /** A playlist made with only the first [added] of its [ids]: asked for again, the rest go into it. */
    private class CutShort(val playlist: Playlist, val ids: List<MediaId>, val added: Int)

    private val cutShort = ConcurrentHashMap<InboxPlaylistOn, CutShort>()

    /** Makes a playlist of [entryId]'s name on [profileId], holding the songs found there; the entry stays. */
    suspend fun savePlaylist(entryId: String, profileId: String): Result<InboxPlaylistSaved> =
        outlivingThePage { makePlaylist(entryId, profileId) }

    private suspend fun makePlaylist(entryId: String, profileId: String): Result<InboxPlaylistSaved> {
        val entry = repository.entry(entryId)
        val ids = repository.playlistMatch(entryId, profileId)?.playableTracks.orEmpty().map { it.id }
        if (entry == null || ids.isEmpty()) return Result.failure(IllegalStateException("Nothing found in this account"))
        val description = repository.playlist(entryId)?.description
        val on = InboxPlaylistOn(entryId, profileId)
        _making.update { it + on }
        val write = try {
            accounts.withSource(profileId) { source ->
                finishCutShort(on, ids, source) ?: PlaylistTransfer().writeTracks(entry.title, description, ids, source)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            return Result.failure(e)
        } finally {
            _making.update { it - on }
        }
        if (write == null || (write.created == null && write.added == 0)) {
            return Result.failure(write?.failure ?: IllegalStateException("The account isn't available"))
        }
        val playlist = write.created
        if (write.added < ids.size && playlist != null) {
            cutShort[on] = CutShort(playlist, ids, write.added)
        } else {
            cutShort -= on
            _made.update { it + (on to ids) }
        }
        _playlistsMade.tryEmit(profileId)
        return Result.success(InboxPlaylistSaved(profileId, entry.title, write.added, ids.size))
    }

    /**
     * The rest of [ids] put into the playlist an earlier try made and couldn't fill. Null when there is none, its songs
     * are others by now, or it was deleted meanwhile: one is made as the first time.
     */
    private suspend fun finishCutShort(on: InboxPlaylistOn, ids: List<MediaId>, source: MusicSource): PlaylistWrite? {
        val cut = cutShort[on]?.takeIf { ids.take(it.added) == it.ids.take(it.added) } ?: return null
        if (source.library().getPlaylists().none { it.id == cut.playlist.id }) return null
        var added = cut.added
        for (batch in ids.drop(added).chunked(PLAYLIST_ADD_BATCH)) {
            source.writeActions().addTracksToPlaylist(cut.playlist.id, batch).onFailure { failure ->
                if (failure is CancellationException) throw failure
                return PlaylistWrite(cut.playlist, added, ids.size, failure)
            }
            added += batch.size
        }
        return PlaylistWrite(cut.playlist, added, ids.size)
    }

    private fun hold(
        entryId: String,
        undoMs: Long,
        ready: suspend (profileId: String) -> Boolean,
        write: suspend (profileId: String) -> Result<Unit>,
    ): InboxHeldAdd {
        val decision = CompletableDeferred<Boolean>()
        val result = scope.async {
            leftovers?.join()
            val target = accounts.activeProfileId()
                ?: return@async Result.failure(IllegalStateException("No music account selected"))
            if (!ready(target)) return@async Result.failure(IllegalStateException("Not found in this account"))
            withContext(disk) { held.keep(entryId) }
            repository.markInLibrary(entryId)
            _adding.update { it + entryId }
            // The time is up, unless an undo was quicker.
            withTimeoutOrNull(undoMs) { decision.await() } ?: decision.complete(true)
            if (decision.await()) {
                write(target)
            } else {
                repository.restore(entryId)
                _adding.update { it - entryId }
                null
            }.also { withContext(disk) { held.drop(entryId) } }
        }
        return InboxHeldAdd(entryId, decision, result)
    }

    private suspend fun writeToLibrary(entryId: String, profileId: String?, held: Boolean = false): Result<Unit> {
        val target = profileId ?: accounts.activeProfileId()
            ?: return Result.failure(IllegalStateException("No music account selected"))
        val entry = repository.entry(entryId) ?: return Result.failure(IllegalStateException("Not in the Inbox"))
        val match = repository.matches(entryId)[target]
        val found = match?.state as? InboxMatch.State.Found
        if (found == null) {
            // Its match went while it was held back (识别 gave it another name): marked already, so back it goes.
            if (held) {
                repository.restore(entryId)
                _adding.update { it - entryId }
            }
            return Result.failure(IllegalStateException("Not found in this account"))
        }
        // One held back left the list in the account in use then, whichever is by now.
        val leaves = held || target == accounts.activeProfileId()
        if (leaves) {
            // One held back is marked already; added to the Inbox again meanwhile, it stays there.
            if (!held) repository.markInLibrary(entryId)
            _adding.update { it + entryId }
        }
        val result = try {
            writer.add(target, entry.kind, MediaId(match.provider, found.mediaId))
        } catch (c: CancellationException) {
            // Only the app's own scope ending stops this: put the entry back before going.
            if (leaves) withContext(NonCancellable) { repository.restore(entryId) }
            throw c
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            _adding.update { it - entryId }
        }
        result.onSuccess {
            repository.saveMatch(entryId, target, match.copy(state = found.copy(inLibrary = true)))
        }.onFailure {
            if (leaves) repository.restore(entryId)
        }
        return result
    }

    /** Takes [entryId] out of the list by hand ([InboxRepository.archive]); null when it wasn't listed. */
    suspend fun archive(entryId: String): InboxArchiveResult? = outlivingThePage { repository.archive(entryId) }

    /**
     * The entry archived on a page of its own over the wall: once that page is back in its piece the wall lets it go
     * itself, as a pull does, with its few seconds to call it back. Null once taken.
     */
    val archivedOnPage = MutableStateFlow<String?>(null)

    suspend fun undoArchive(result: InboxArchiveResult) = outlivingThePage {
        repository.undoArchive(result)
        if (!result.kept) matchMissing(result.entryId)
        Unit
    }

    /** Deletes [entryId] ([InboxRepository.delete]); gone for good at [purge]. Null when it wasn't listed. */
    suspend fun delete(entryId: String): InboxDeleteResult? = outlivingThePage {
        leftovers?.join()
        repository.delete(entryId)
    }

    suspend fun undoDelete(result: InboxDeleteResult) = outlivingThePage { repository.undoDelete(result) }

    /** The delete's Undo is over: all that was kept for [entryId] goes, its files with it. */
    fun purge(entryId: String): Job = scope.launch { if (repository.purge(entryId)) dropFiles() }

    suspend fun unarchive(entryId: String) = outlivingThePage {
        repository.unarchive(entryId)
        matchMissing(entryId)
        Unit
    }

    /** 改名 ([InboxRepository.rename]), then looked for again in every account under the new name. */
    suspend fun rename(entryId: String, title: String, artist: String): Boolean = outlivingThePage {
        val renamed = repository.rename(entryId, title, artist)
        if (renamed) matchMissing(entryId)
        renamed
    }

    /** Forgets what removed accounts had matched. */
    suspend fun pruneProfiles() {
        repository.forgetProfilesExcept(accounts.profiles().map { it.id })
    }
}
