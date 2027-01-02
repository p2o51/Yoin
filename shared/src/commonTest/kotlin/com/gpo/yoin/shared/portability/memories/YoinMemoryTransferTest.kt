package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.portability.BackupTrackAlbumLink
import com.gpo.yoin.shared.portability.ParsedBackup
import com.gpo.yoin.shared.portability.YoinBackup
import com.gpo.yoin.shared.portability.YoinTrackAlbumLinkStore
import com.gpo.yoin.shared.sync.CloudSyncKit
import com.gpo.yoin.shared.sync.SyncPersistence
import com.gpo.yoin.shared.sync.SyncTokenSource
import com.gpo.yoin.shared.sync.adapters.AlbumRatingRow
import com.gpo.yoin.shared.sync.adapters.SongNoteRow
import com.gpo.yoin.shared.sync.adapters.TrackRatingRow
import com.gpo.yoin.shared.sync.identity.SyncProfile
import com.gpo.yoin.shared.sync.testing.FakeSyncDomain
import com.gpo.yoin.shared.sync.testing.assertEquals
import com.gpo.yoin.shared.sync.testing.assertNull
import com.gpo.yoin.shared.sync.testing.assertTrue
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

/** 转移 Memories as Swift drives it: the facade over the iOS stores, Cloud sync's replica and its lock. */
@OptIn(ExperimentalCoroutinesApi::class)
class YoinMemoryTransferTest {
    private class Links : YoinTrackAlbumLinkStore {
        val rows = LinkedHashMap<List<String>, BackupTrackAlbumLink>()

        override fun links(profileId: String) = rows.filterKeys { it[0] == profileId }.values.toList()

        override fun link(profileId: String, provider: String, trackId: String) = rows[listOf(profileId, provider, trackId)]

        override fun putLink(profileId: String, link: BackupTrackAlbumLink): Boolean {
            rows[listOf(profileId, link.provider, link.trackId)] = link
            return true
        }
    }

    private val domain = FakeSyncDomain().apply {
        profileList += SyncProfile("spot", "spotify", "Mika", 1_000, spotifyUserId = "mika")
        profileList += SyncProfile("apple", "applemusic", "Apple Music", 2_000)
        putNote(note("a", "s1", "before ${mention("s2", "Two")}", "One"))
        putNote(note("b", "s2", "after ${mention("s1", "One")}", "Two"))
        putNote(note("c", "s3", "only here", "Three"))
        putTrackRating("spot", TrackRatingRow("spotify", "s1", 9.0, 2_100))
        putAlbumRating("spot", AlbumRatingRow("spotify", "al1", 8.0, "Rainy.", 2_300, 2_300))
    }
    private val links = Links()

    /** What is on the device's disk: it outlives [Process]. */
    private var record: String? = null
    private var replica: String? = null
    private var kept: ParsedBackup? = null

    private fun note(id: String, track: String, text: String, title: String) =
        SongNoteRow(id, "spot", track, "spotify", text, 2_000, 2_000, title, "Band", null)

    private fun mention(id: String, title: String) = NoteMarkup.serializeMention(NoteMention(MentionKind.Track, "spotify", id, title))

    private inner class App : YoinTransferApp, YoinTransferServices {
        var pause: YoinTransferAnswer? = null
        var signedIn = true
        var closed = 0
        var ran = 0
        var written = 0

        override fun readRecord() = record

        override fun writeRecord(json: String?) {
            record = json
            if (json == null) kept = null
        }

        override suspend fun backup() = kept

        override fun accountKey(profileId: String): String? = null

        override fun trackFacts(profileId: String) = mapOf(
            SourceRef("spotify", "s1") to SourceTrackFacts("One", "Band", "Record", "al1", 200),
        )

        override fun services(targetProfileId: String, sourceProfileId: String?): YoinTransferServices? {
            assertEquals("apple" to "spot".takeIf { kept == null }, targetProfileId to sourceProfileId)
            return takeIf { signedIn }
        }

        override fun onRunning() {
            ran++
        }

        override fun onWritten() {
            written++
        }

        override suspend fun describeTrack(ref: SourceRef): YoinTransferAnswer =
            YoinTransferAnswer.tracks(
                if (ref.id == "s1") listOf(FoundTrack(TargetRef("spotify", "s1"), "One", "Band", isrc = "GBAYE0000001")) else emptyList(),
            )

        override suspend fun describeAlbum(ref: SourceRef) = YoinTransferAnswer.albums(emptyList())

        override suspend fun tracksByIsrc(isrcs: List<String>) = pause
            ?: YoinTransferAnswer.tracks(listOf(song("1", "One", "gbaye0000001")).filter { found -> isrcs.any { it.equals(found.isrc, true) } })

        override suspend fun searchTracks(query: String) = pause
            ?: YoinTransferAnswer.tracks(listOf(song("1", "One", null), song("2", "Two", null)).filter { query.contains(it.title!!) })

        override suspend fun searchAlbums(query: String) = pause ?: YoinTransferAnswer.albums(emptyList())

        override suspend fun searchArtists(query: String) = pause ?: YoinTransferAnswer.artists(emptyList())

        override fun close() {
            closed++
        }

        private fun song(id: String, title: String, isrc: String?) =
            FoundTrack(TargetRef("applemusic", id), title, "Band", album = "Record", albumId = "x-al", durationSec = 200, isrc = isrc)
    }

    /** Cloud sync holds its lock on iOS's main thread, which a test never gives back. */
    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private inner class Process(test: TestScope) {
        init {
            Dispatchers.setMain(StandardTestDispatcher(test.testScheduler))
        }

        val app = App()
        val kit = CloudSyncKit(
            domain = domain,
            tokenSource = object : SyncTokenSource {
                override fun fetchToken(forceRefresh: Boolean, completion: (String?, String?) -> Unit) = completion(null, "signed out")
            },
            persistence = object : SyncPersistence {
                override fun load() = replica

                override fun save(text: String): Boolean {
                    replica = text
                    return true
                }
            },
            deviceName = "iPhone",
            versionCode = 1,
            apiBase = null,
            uploadBase = null,
            backupSink = null,
        )
        val transfer = YoinMemoryTransfer(domain, links, kit, app, { test.currentTime }, StandardTestDispatcher(test.testScheduler))
    }

    private val spotify = TransferAccount(SCOPE, "spotify", "Mika", null, "spot")
    private val apple = TransferAccount("local-apple", "applemusic", "Apple Music", null, "apple")

    @Test
    fun should_copyWhatIsSureWithItsLinks_when_swiftStartsARun() = runTest {
        val phone = Process(this)
        val seen = mutableListOf<TransferRunState?>()
        phone.transfer.onStateChange = { seen += it }

        phone.transfer.start(spotify, apple)
        advanceUntilIdle()

        val end = phone.transfer.state!!.record
        assertEquals(TransferPhase.Done, end.phase)
        assertEquals("two notes, the score, the album's score and review", 5, end.moved)
        assertEquals(listOf("track:spotify:s3"), end.left.map { it.key })
        assertEquals(setOf("1", "2"), domain.notes("apple").map { it.trackId }.toSet())
        val words = domain.notes("apple").associate { it.trackId to it.content }
        assertTrue("A names B's song there: $words", "applemusic:2" in words.getValue("1") && "applemusic:1" in words.getValue("2"))
        assertEquals(8.0, domain.albumRating("apple", "applemusic", "x-al")?.rating)
        assertEquals("the source is only read", 3, domain.notes("spot").size)
        assertEquals(listOf(1, 1, 1), listOf(phone.app.ran, phone.app.written, phone.app.closed))
        assertEquals(end, seen.last()?.record)
    }

    @Test
    fun should_goOnFromDisk_when_theAppWasKilledWhileAServiceRested() = runTest {
        val first = Process(this)
        first.app.pause = YoinTransferAnswer.pause(PauseReason.Limited, 20_000)
        first.transfer.start(spotify, apple)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(PauseReason.Limited, first.transfer.state!!.waiting)
        assertTrue("nobody finds a limit to be a miss", first.transfer.state!!.record.left.isEmpty())
        val onDisk = record
        first.transfer.stop()
        advanceUntilIdle()
        record = onDisk // a killed app writes no last word

        val second = Process(this)
        second.transfer.restore()
        advanceUntilIdle()

        assertEquals(TransferPhase.Done, second.transfer.state!!.record.phase)
        assertEquals(5, second.transfer.state!!.record.moved)
        second.transfer.dismiss()
        advanceUntilIdle()
        assertNull(record)

        // The ledger came from the replica's file: a third process copies nothing twice.
        val third = Process(this)
        third.transfer.start(spotify, apple)
        advanceUntilIdle()
        assertEquals(5, third.transfer.state!!.record.moved)
        assertEquals(2, domain.notes("apple").size)
    }

    @Test
    fun should_goOnFromTheKeptFile_when_theSourceIsInABackup() = runTest {
        val old = YoinBackup(domain, null, links, "dev-a", "iPhone", "1.0", 1)
        val file = old.exportBackup(1_795_400_000_000, null, "en", "UTC", emptyList(), emptyList())
        kept = old.readBackup(file.manifestJson.encodeToByteArray(), file.snapshotJson.encodeToByteArray(), 0).backup
        val source = old.transferSourcesOf(kept!!).first { it.account.provider == "spotify" }.account
        // The account itself is gone: only the file has its Memories.
        domain.notes("spot").forEach { domain.deleteNote(it.id, "spot") }

        val first = Process(this)
        first.app.pause = YoinTransferAnswer.pause(PauseReason.Limited, 20_000)
        first.transfer.startFromBackup(source, apple)
        advanceTimeBy(5_000)
        runCurrent()
        val onDisk = record
        first.transfer.stop()
        advanceUntilIdle()
        record = onDisk

        val second = Process(this)
        second.transfer.restore()
        advanceUntilIdle()

        val end = second.transfer.state!!.record
        assertEquals(TransferPhase.Done, end.phase)
        assertTrue(end.source.backup)
        assertEquals(2, domain.notes("apple").size)
        second.transfer.dismiss()
        advanceUntilIdle()
        assertNull(kept)
    }

    @Test
    fun should_stop_when_theBackupIsGone() = runTest {
        val phone = Process(this)
        phone.transfer.startFromBackup(TransferAccount("s-old", "spotify", "Mika", null, null), apple)
        advanceUntilIdle()

        assertEquals(TransferPhase.Stopped, phone.transfer.state!!.record.phase)
        assertTrue(domain.notes("apple").isEmpty())
    }

    @Test
    fun should_sayWhy_when_theTargetIsSignedOut() = runTest {
        val phone = Process(this)
        phone.app.signedIn = false
        phone.transfer.start(spotify, apple)
        advanceUntilIdle()
        assertEquals(PauseReason.SignedOut, phone.transfer.state!!.record.stoppedBy)

        phone.app.signedIn = true
        phone.transfer.resume()
        advanceUntilIdle()
        assertEquals(TransferPhase.Done, phone.transfer.state!!.record.phase)
    }

    @Test
    fun should_waitForTheLock_when_aPageReadsTheStoresMeanwhile() = runTest {
        val phone = Process(this)
        phone.kit.core.beginExclusive()
        val page = async { phone.kit.core.beginExclusive() }
        phone.transfer.start(spotify, apple)
        advanceUntilIdle()
        assertTrue(!page.isCompleted && domain.notes("apple").isEmpty())

        phone.kit.core.endExclusive()
        advanceUntilIdle()
        assertTrue("one at a time", page.isCompleted && domain.notes("apple").isEmpty())

        phone.kit.core.endExclusive()
        advanceUntilIdle()
        assertEquals(TransferPhase.Done, phone.transfer.state!!.record.phase)
    }

    private companion object {
        /** What the source had been transferred under before. */
        const val SCOPE = "local-spot"
    }
}
