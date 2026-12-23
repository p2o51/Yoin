package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.model.MediaId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One account's search for one entry, while it runs. */
data class InboxSearchKey(val entryId: String, val profileId: String)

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
) {
    private val _searching = MutableStateFlow<Set<InboxSearchKey>>(emptySet())

    /** The (entry, account) searches running now: those rows read "正在搜索…". */
    val searching: StateFlow<Set<InboxSearchKey>> = _searching.asStateFlow()

    private val _adding = MutableStateFlow<Set<String>>(emptySet())

    /** Entries whose library write is under way (already out of the list). */
    val adding: StateFlow<Set<String>> = _adding.asStateFlow()

    val items: Flow<List<InboxItem>> get() = repository.items

    /** Entries a process that ended was still holding back ([addWithUndo]): never written, so back in the list. */
    private val leftovers: Job? = if (held === InboxHeldStore.None) {
        null
    } else {
        scope.launch {
            withContext(disk) { held.ids() }.forEach { id ->
                if (repository.entry(id) != null) repository.restore(id)
                withContext(disk) { held.drop(id) }
            }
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
    fun addWithUndo(entryId: String, undoMs: Long): InboxHeldAdd {
        val decision = CompletableDeferred<Boolean>()
        val result = scope.async {
            leftovers?.join()
            val target = accounts.activeProfileId()
                ?: return@async Result.failure(IllegalStateException("No music account selected"))
            if (repository.matches(entryId)[target]?.state !is InboxMatch.State.Found) {
                return@async Result.failure(IllegalStateException("Not found in this account"))
            }
            withContext(disk) { held.keep(entryId) }
            repository.markInLibrary(entryId)
            _adding.update { it + entryId }
            // The time is up, unless an undo was quicker.
            withTimeoutOrNull(undoMs) { decision.await() } ?: decision.complete(true)
            if (decision.await()) {
                writeToLibrary(entryId, target, held = true)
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
            ?: return Result.failure(IllegalStateException("Not found in this account"))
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
