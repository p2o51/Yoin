package com.gpo.yoin.data.library

import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.perf.YoinPerf
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** An account's artists, albums and playlists, each whole; null where it wasn't read. */
data class LibraryLists(
    val artists: List<Artist>? = null,
    val albums: List<Album>? = null,
    val playlists: List<Playlist>? = null,
) {
    val isComplete: Boolean get() = artists != null && albums != null && playlists != null

    /** These lists, and [earlier]'s where one wasn't read. */
    internal fun orElse(earlier: LibraryLists?): LibraryLists = if (earlier == null || isComplete) {
        this
    } else {
        LibraryLists(artists ?: earlier.artists, albums ?: earlier.albums, playlists ?: earlier.playlists)
    }
}

/**
 * What each account's library held when it was last read, so Library opens with it while the service is read again:
 * [HomeSnapshotStore]'s pattern for Library's lists.
 *
 * One versioned JSON file per profile under `noBackupFilesDir/library_snapshot/` (in no cloud backup or device
 * transfer, and not evicted like `cacheDir`), covers as storage keys that carry no credentials ([LibrarySnapshotDto]).
 * Construction performs no I/O. Writes are conflated and throttled per profile ([save]) and committed atomically by a
 * temp file and a move. A file that is corrupt, another profile's or of another version is deleted and reads as null.
 */
class LibrarySnapshotStore(
    // Resolved on the IO dispatcher: getNoBackupFilesDir() may create the directory.
    private val directory: () -> File,
    // Where conflated writes run: outlives a ViewModel, so a queued write isn't lost with it.
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val settleMs: Long = HomeSnapshotStore.SETTLE_MS,
    private val minWriteIntervalMs: Long = HomeSnapshotStore.MIN_WRITE_INTERVAL_MS,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    // Reads, writes and deletes of the files, one at a time.
    private val fileMutex = Mutex()

    // Guards the bookkeeping below; [save] runs on the caller's thread.
    private val lock = Any()
    private val pending = HashMap<String, Lists>()

    // Each account's lists as this process last read them from its service or its file: the newest there are.
    private val held = HashMap<String, Lists>()
    private val writers = HashMap<String, Job>()

    // Removed accounts: lists already on their way can't be written back (profile ids are never reused).
    private val deleted = HashSet<String>()

    private class Lists(val provider: String, val lists: LibraryLists)

    /** What this process already knows [read] would answer, at once; null when it would have to look. */
    fun held(profileId: String, provider: String): LibraryLists? =
        synchronized(lock) { held[profileId] }?.takeIf { it.provider == provider }?.lists

    /** [profileId]'s lists as last read from [provider], or null when none are kept or the file can't be read. */
    suspend fun read(profileId: String, provider: String): LibraryLists? = withContext(ioDispatcher) {
        held(profileId, provider)?.takeIf { it.isComplete }?.let { return@withContext it }
        val perf = YoinPerf.begin("library.snapshot")
        var result = "miss"
        var bytes = 0
        try {
            val kept = fileMutex.withLock { readFile(profileId) { how, size -> result = how; bytes = size } }
                ?.takeIf { it.provider == provider }?.lists
            synchronized(lock) {
                val known = held(profileId, provider)?.orElse(kept) ?: kept
                if (known != null && profileId !in deleted) held[profileId] = Lists(provider, known)
                known
            }
        } finally {
            YoinPerf.end(perf, "result" to result, "bytes" to bytes)
        }
    }

    /**
     * Keeps [lists] as what [profileId]'s library holds; one that is null keeps what is kept of it already. Written off
     * the caller's thread and conflated, the first write once a burst has settled and, once all three
     * lists are written, the next no sooner than [minWriteIntervalMs] after it.
     */
    fun save(profileId: String, provider: String, lists: LibraryLists) {
        synchronized(lock) {
            if (profileId in deleted) return
            val newest = Lists(provider, lists.orElse(held(profileId, provider)))
            held[profileId] = newest
            pending[profileId] = newest
            if (profileId in writers) return
            val writer = scope.launch(ioDispatcher) { drain(profileId) }
            writers[profileId] = writer
            // However it ends (done, cancelled, or never started), it frees the slot.
            writer.invokeOnCompletion {
                synchronized(lock) { if (writers[profileId] === writer) writers.remove(profileId) }
            }
        }
    }

    /** Drops what is kept of [profileId]'s library: it no longer reads as it did (its names come from elsewhere now). */
    suspend fun forget(profileId: String) = drop(profileId, forGood = false)

    /** Drops what is kept of [profileId]'s library, for good: the account is being removed. */
    suspend fun delete(profileId: String) = drop(profileId, forGood = true)

    private suspend fun drop(profileId: String, forGood: Boolean) {
        val writer = synchronized(lock) {
            if (forGood) deleted += profileId
            pending.remove(profileId)
            held.remove(profileId)
            writers.remove(profileId)
        }
        writer?.cancelAndJoin()
        withContext(ioDispatcher) {
            fileMutex.withLock {
                fileFor(profileId).delete()
                tempFor(profileId).delete()
            }
        }
    }

    private suspend fun drain(profileId: String) {
        while (true) {
            delay(settleMs)
            val next = synchronized(lock) { pending.remove(profileId) } ?: return
            write(profileId, next)
            // The lists come one after another. The last of them doesn't wait: Yoin may be gone by then.
            delay(if (next.lists.isComplete) minWriteIntervalMs else settleMs)
            synchronized(lock) {
                // Nothing new while it waited: this writer is done, its slot freed under the lock [save] checks.
                if (profileId !in pending) {
                    writers.remove(profileId)
                    return
                }
            }
        }
    }

    private suspend fun write(profileId: String, next: Lists) {
        val perf = YoinPerf.begin("library.snapshot.save")
        var result = "error"
        var bytes = 0
        try {
            fileMutex.withLock {
                val kept = if (next.lists.isComplete) null else readFile(profileId)?.takeIf { it.provider == next.provider }
                val dto = LibrarySnapshotDto.from(FORMAT_VERSION, profileId, next.provider, next.lists.orElse(kept?.lists))
                val text = json.encodeToString(LibrarySnapshotDto.serializer(), dto)
                bytes = text.length
                if (synchronized(lock) { profileId in deleted }) {
                    result = "deleted"
                    return@withLock
                }
                val file = fileFor(profileId)
                if (file.exists() && file.readText() == text) {
                    result = "same"
                    return@withLock
                }
                file.parentFile?.mkdirs()
                val temp = tempFor(profileId)
                temp.writeText(text)
                moveIntoPlace(temp, file)
                result = "ok"
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            // Best effort: the next read of the library writes again, and the move is the commit.
        } finally {
            YoinPerf.end(perf, "result" to result, "bytes" to bytes)
        }
    }

    /** The file, or null; one that can't be used is deleted. Called with [fileMutex] held. */
    private fun readFile(profileId: String, told: (result: String, bytes: Int) -> Unit = { _, _ -> }): Lists? {
        val file = fileFor(profileId)
        if (!file.exists()) return null
        val text = try {
            file.readText()
        } catch (_: IOException) {
            told("error", 0)
            return null
        }
        // A serialization error is an IllegalArgumentException too, as is an id that isn't one.
        val kept = try {
            json.decodeFromString(LibrarySnapshotDto.serializer(), text)
                .takeIf { it.version == FORMAT_VERSION && it.profileId == profileId }
                ?.let { Lists(it.provider, it.toLists()) }
        } catch (_: IllegalArgumentException) {
            null
        }
        if (kept == null) file.delete()
        told(if (kept == null) "unreadable" else "hit", text.length)
        return kept
    }

    private fun fileFor(profileId: String) = File(directory(), "${HomeSnapshotStore.fileStem(profileId)}.json")

    private fun tempFor(profileId: String) = File(directory(), "${HomeSnapshotStore.fileStem(profileId)}.json.tmp")

    private fun moveIntoPlace(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        /** The file format. Bump on any change an older reader can't take as it is; old files are then dropped. */
        const val FORMAT_VERSION = 1

        /** Under noBackupFilesDir. */
        const val DIRECTORY_NAME = "library_snapshot"
    }
}
