package com.gpo.yoin.desktop.portability

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.spotify.SpotifyRateLimitException
import com.gpo.yoin.desktop.sync.MacSyncDomain
import com.gpo.yoin.desktop.sync.NoteKeys
import com.gpo.yoin.shared.portability.memories.MemoryTransfers
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.TransferPhase
import com.gpo.yoin.shared.portability.memories.TransferRecord
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** 转移 Memories on :shared's runner over this computer's store: sure songs at once, the rest left, found again after a restart. */
class DesktopTransfersTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tmp = Files.createTempDirectory("yoin-transfers-test")
    private val record: File = tmp.resolve("transfer.json").toFile()

    @AfterTest
    fun tearDown() {
        scope.cancel()
        tmp.toFile().deleteRecursively()
    }

    private val store = LocalStore(null).apply {
        update { d ->
            d.copy(
                accounts = listOf(
                    Account("a1", AccountKind.SUBSONIC, "alice", serverUrl = "https://music.example.com", username = "alice", createdAt = 1_000),
                    Account("b1", AccountKind.SUBSONIC, "bob", serverUrl = "https://other.example.com", username = "bob", createdAt = 2_000),
                ),
                notes = mapOf(
                    NoteKeys.track("subsonic", "tr-1") to listOf(Note("n-1", text = "the bridge", createdAt = 5_000, accountId = "a1", title = "Harbor Song", artist = "Kiri Ono")),
                    NoteKeys.track("subsonic", "tr-3") to listOf(Note("n-3", text = "who", createdAt = 5_200, accountId = "a1", title = "Nowhere Tune", artist = "Nobody")),
                ),
                localRatings = listOf(LocalRating("a1", "subsonic", "tr-1", 9f, 0, updatedAt = 6_000)),
                plays = listOf(PlayRecord(TrackSnapshot("tr-1", DesktopSource.SUBSONIC, "Harbor Song", "Kiri Ono", durationMs = 214_000), "a1", 7_000)),
            )
        }
    }

    /** A library that only answers searches: with [failure], or with Harbor Song. */
    private class Search(var failure: Exception? = null) {
        var closed = 0

        fun library(): MusicLibrary {
            val handler = InvocationHandler { _, method, args ->
                when (method.name) {
                    "search" -> {
                        failure?.let { throw it }
                        val song = DesktopTrack("x-1", DesktopSource.SUBSONIC, "Harbor Song", "Kiri Ono", durationMs = 213_000)
                        SearchHits(songs = if ("Harbor Song" in args[0] as String) listOf(TrackItem(song, albumId = "x-al")) else emptyList())
                    }
                    "close" -> closed++.let { }
                    else -> throw UnsupportedOperationException(method.name)
                }
            }
            return Proxy.newProxyInstance(MusicLibrary::class.java.classLoader, arrayOf(MusicLibrary::class.java), handler) as MusicLibrary
        }
    }

    private val portability = DesktopPortability(store, sync = null)

    private fun process(search: Search?) = desktopTransfers(portability, { id -> search?.takeIf { id == "b1" }?.library() }, record, scope)

    private suspend fun MemoryTransfers.end(): TransferRecord =
        withTimeout(10_000) { state.first { it != null && !it.running && !it.settling }!!.record }

    private suspend fun accounts() = portability.transferSources().map { it.account }.let { all -> all.first { it.localProfileId == "a1" } to all.first { it.localProfileId == "b1" } }

    @Test
    fun should_copyTheSureSongs_andFindTheEndAgainAfterARestart() = runBlocking {
        val search = Search()
        val transfers = process(search)
        val (source, target) = accounts()
        transfers.start(source, target)

        val end = transfers.end()
        assertEquals(TransferPhase.Done, end.phase)
        assertEquals(2, end.moved)
        assertEquals(listOf("track:subsonic:tr-3"), end.left.map { it.key })
        assertEquals(1, search.closed)
        val there = MacSyncDomain(store)
        assertEquals(listOf("x-1" to "the bridge"), there.notes("b1").map { it.trackId to it.content })
        assertEquals(9.0, there.trackRatings("b1").single().rating)
        assertEquals(2, there.notes("a1").size)

        val restarted = process(search)
        restarted.restore()
        assertEquals(end, restarted.state.value!!.record)
        restarted.resume()
        assertEquals(2, restarted.end().moved)
        assertEquals(1, MacSyncDomain(store).notes("b1").size)
    }

    @Test
    fun should_stopWithTheReason_whenTheServiceCantBeOpened() = runBlocking {
        val transfers = process(null)
        val (source, target) = accounts()
        transfers.start(source, target)
        val end = transfers.end()
        assertEquals(TransferPhase.Stopped to PauseReason.SignedOut, end.phase to end.stoppedBy)
    }

    @Test
    fun should_tellARestFromAMiss_byWhatTheServiceSaid() {
        fun reason(e: Throwable) = LibraryTransferCatalog.pauseOf(e)?.reason
        val why = LibraryException.Reason.OTHER
        assertEquals(PauseReason.Limited, reason(LibraryException(why, "Apple Music 429", status = 429)))
        val busy = LibraryException(why, "Spotify is busy", SpotifyRateLimitException(7_000, "GET /search"), status = 429)
        assertEquals(7_000L, LibraryTransferCatalog.pauseOf(busy)?.retryAfterMs)
        assertEquals(PauseReason.Offline, reason(LibraryException(why, "Apple Music 503", status = 503)))
        assertEquals(PauseReason.Offline, reason(LibraryException(LibraryException.Reason.UNREACHABLE, "no answer")))
        assertEquals(PauseReason.SignedOut, reason(LibraryException(LibraryException.Reason.SIGN_IN_AGAIN, "401", status = 401)))
        assertNull(reason(LibraryException(LibraryException.Reason.NOT_FOUND, "404", status = 404)))
    }
}
