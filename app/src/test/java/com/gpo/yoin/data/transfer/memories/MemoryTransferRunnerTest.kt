package com.gpo.yoin.data.transfer.memories

import com.gpo.yoin.shared.portability.memories.AlbumPick
import com.gpo.yoin.shared.portability.memories.CatalogAlbum
import com.gpo.yoin.shared.portability.memories.CatalogTrack
import com.gpo.yoin.shared.portability.memories.MemoryItems
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.SourceNote
import com.gpo.yoin.shared.portability.memories.SourceRef
import com.gpo.yoin.shared.portability.memories.TargetRef
import com.gpo.yoin.shared.portability.memories.TrackPick
import com.gpo.yoin.shared.portability.memories.TransferAccount
import com.gpo.yoin.shared.portability.memories.TransferCatalog
import com.gpo.yoin.shared.portability.memories.TransferLedger
import com.gpo.yoin.shared.portability.memories.TransferMentions
import com.gpo.yoin.shared.portability.memories.TransferPause
import com.gpo.yoin.shared.portability.memories.TransferRules
import com.gpo.yoin.shared.portability.memories.TransferSink
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The run behind 转移 Memories: it lives without a page, and goes on after the process was killed (YOI-248). */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoryTransferRunnerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val spotify = TransferAccount("s-spot", "spotify", "Mika", null, "spot")
    private val apple = TransferAccount("s-apple", "applemusic", "Apple Music", null, "apple")

    /** 60 songs with a note each; song 7 has only a live take there, song 8 is missing. */
    private inner class Backend : TransferBackend {
        val ledger = LinkedHashMap<String, String>()
        val searched = mutableListOf<String>()
        var portions = 0
        var signedIn = true
        var unreadable = false
        var published = 0
        var pause: TransferPause? = null

        override suspend fun open(source: MemorySource, targetProfileId: String, sourceScope: String?): TransferInput {
            if (unreadable) throw IOException("closed")
            assertEquals(MemorySource.LocalProfile("spot"), source)
            assertEquals("apple", targetProfileId)
            val items = MemoryItems(
                songNotes = (0 until 60).map { i -> SourceNote("n$i", SourceRef("spotify", "s$i"), "x", 1L, 100L - i, "Song $i;", "Artist", null) },
            )
            return TransferInput(spotify, apple, items, null, ledger.toMap(), Sink())
        }

        override suspend fun <T> withCatalog(source: MemorySource, targetProfileId: String, block: suspend (TransferCatalog) -> T): T? =
            if (signedIn) block(Catalog()) else null

        override fun onWritten() {
            published++
        }

        private inner class Sink : TransferSink {
            override suspend fun write(
                items: MemoryItems,
                tracks: List<TrackPick>,
                albums: List<AlbumPick>,
                ledger: Map<String, String>,
                mentions: TransferMentions,
                settled: Map<String, String>,
            ): Map<String, String> {
                val to = tracks.filter { it.chosen != null }.map { it.source }
                if (items.songNotes.isNotEmpty()) portions++
                val copied = items.songNotes.filter { it.track in to }.associate { "note:${it.id}" to TransferLedger.COPIED + "mig-${it.id}" }
                val picks = tracks.associate { pick ->
                    TransferRules.trackKey(pick.source) to
                        TransferRules.ledgerValue(pick.status, pick.chosen?.let { TargetRef(it.provider, it.id) })
                }
                return (copied + picks + settled).also { this@Backend.ledger += it }
            }

            override suspend fun relink(items: MemoryItems, ledger: Map<String, String>, mentions: TransferMentions) = emptyMap<String, String>()

            override suspend fun albumOf(track: TargetRef): String? = null
        }

        private inner class Catalog : TransferCatalog {
            override suspend fun searchTracks(query: String): List<CatalogTrack> {
                delay(1_000)
                pause?.let { throw it }
                searched += query
                val i = Regex("\\d+").find(query)!!.value.toInt()
                return when (i) {
                    7 -> listOf(CatalogTrack(TargetRef("applemusic", "a7"), "Song 7 (Live)", "Artist"))
                    8 -> emptyList()
                    else -> listOf(CatalogTrack(TargetRef("applemusic", "a$i"), "Song $i", "Artist"))
                }
            }

            override suspend fun searchAlbums(query: String): List<CatalogAlbum> = emptyList()
        }
    }

    private val backend = Backend()
    private val file by lazy { File(folder.root, "transfer.json") }
    private var services = 0
    private lateinit var life: CoroutineScope

    /** A runner as a fresh process has it: nothing in memory, only the file and the ledger. */
    private fun TestScope.process(): MemoryTransferRunner {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return MemoryTransferRunner(
            scope = CoroutineScope(dispatcher + SupervisorJob()).also { life = it },
            backend = { backend },
            store = TransferRecordStore { file },
            onRunning = { services++ },
            clock = { currentTime },
            dispatcher = dispatcher,
            io = dispatcher,
        )
    }

    @Test
    fun should_copyTheSureOnesAndListTheRest_when_started() = runTest {
        val runner = process()
        runner.start(spotify, apple)
        assertTrue(runner.state.value!!.running)
        assertEquals("the service keeps the process alive", 1, services)

        advanceUntilIdle()

        val record = runner.state.value!!.record
        assertEquals(TransferPhase.Done, record.phase)
        assertEquals(60, record.total)
        assertEquals(58, record.moved)
        assertEquals(2, record.stays)
        assertEquals(listOf("track:spotify:s7", "track:spotify:s8"), record.left.map { it.key })
        assertEquals("a7", record.left.first().choices.single().id)
        assertEquals("Cloud sync hears of it", 1, backend.published)
    }

    @Test
    fun should_goOnBehindTheLastPortion_when_theProcessWasKilled() = runTest {
        process().start(spotify, apple)
        // Two portions of 20 through, the third under way: 5 s each.
        advanceTimeBy(13_000)
        runCurrent()
        val before = backend.ledger.keys.count { it.startsWith("note:") }
        assertEquals(38, before)
        val asked = backend.searched.toList()
        val dead = file.readText()
        life.cancel()
        advanceUntilIdle()
        file.writeText(dead) // a killed process writes no last word
        backend.searched.clear()

        val runner = process()
        runner.restore()
        assertEquals(TransferPhase.Running, runner.state.value!!.record.phase)
        advanceUntilIdle()

        val record = runner.state.value!!.record
        assertEquals(TransferPhase.Done, record.phase)
        assertEquals(58, record.moved)
        assertEquals(2, record.left.size)
        val first = asked.take(40).map { Regex("\\d+").find(it)!!.value.toInt() }.toSet()
        val again = backend.searched.map { Regex("\\d+").find(it)!!.value.toInt() }
        assertTrue("what the first process settled isn't looked for again", again.none { it < 40 } && first.size >= 38)
    }

    @Test
    fun should_keepWhatWasCopiedAndGoOn_when_stoppedAndContinued() = runTest {
        val runner = process()
        runner.start(spotify, apple)
        advanceTimeBy(6_500)
        runCurrent()

        runner.stop()
        advanceUntilIdle()

        val stopped = runner.state.value!!.record
        assertEquals(TransferPhase.Stopped, stopped.phase)
        assertNull("the person's own stop needs no reason", stopped.stoppedBy)
        assertEquals(18, stopped.moved)

        runner.resume()
        advanceUntilIdle()
        assertEquals(58, runner.state.value!!.record.moved)
        assertEquals(TransferPhase.Done, runner.state.value!!.record.phase)
    }

    @Test
    fun should_restAndSaySo_when_theServiceLimitsSearches() = runTest {
        val runner = process()
        backend.pause = TransferPause(PauseReason.Limited, 20_000)
        runner.start(spotify, apple)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(PauseReason.Limited, runner.state.value!!.waiting)
        assertTrue(runner.state.value!!.running)

        backend.pause = null
        advanceUntilIdle()

        assertEquals(58, runner.state.value!!.record.moved)
        assertEquals("a limit isn't a miss", 1, runner.state.value!!.record.notFound)
    }

    @Test
    fun should_stopWithTheReason_when_theTargetIsSignedOutOrCannotBeRead() = runTest {
        val runner = process()
        backend.signedIn = false
        runner.start(spotify, apple)
        advanceUntilIdle()
        assertEquals(TransferPhase.Stopped, runner.state.value!!.record.phase)
        assertEquals(PauseReason.SignedOut, runner.state.value!!.record.stoppedBy)

        backend.signedIn = true
        backend.unreadable = true
        runner.resume()
        advanceUntilIdle()
        assertEquals(TransferPhase.Stopped, runner.state.value!!.record.phase)

        backend.unreadable = false
        runner.resume()
        advanceUntilIdle()
        assertEquals(TransferPhase.Done, runner.state.value!!.record.phase)
    }

    @Test
    fun should_copyThePicks_without_askingAnyService() = runTest {
        val runner = process()
        runner.start(spotify, apple)
        advanceUntilIdle()
        backend.searched.clear()
        val unsure = runner.state.value!!.record.left.first()

        runner.settle(mapOf(unsure.key to unsure.choices.single()))
        assertTrue(runner.state.value!!.settling)
        advanceUntilIdle()

        val state = runner.state.value!!
        assertFalse(state.settling)
        assertEquals(59, state.record.moved)
        assertEquals(listOf("s8"), state.record.left.map { it.id })
        assertTrue(backend.searched.isEmpty())
        assertEquals(TransferLedger.CHOSEN + "applemusic:a7", backend.ledger["track:spotify:s7"])
        assertEquals("no service for a moment's work", 1, services)
    }

    @Test
    fun should_showTheResultUntilItIsClosed_when_theProcessIsNew() = runTest {
        process().start(spotify, apple)
        advanceUntilIdle()

        val next = process()
        next.restore()
        assertEquals(TransferPhase.Done, next.state.value!!.record.phase)
        assertEquals("a finished run isn't started again", 1, services)
        next.dismiss()
        advanceUntilIdle()

        val last = process()
        last.restore()
        assertNull(last.state.value)
    }
}
