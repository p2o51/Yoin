package com.gpo.yoin.desktop.portability

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.sync.FakeGoogleServer
import com.gpo.yoin.desktop.sync.GoogleOAuthClient
import com.gpo.yoin.desktop.sync.MacCloudSync
import com.gpo.yoin.desktop.sync.MacSyncDomain
import com.gpo.yoin.desktop.sync.NoteKeys
import com.gpo.yoin.shared.portability.BackupFormat
import com.gpo.yoin.shared.portability.memories.MatchStatus
import com.gpo.yoin.shared.transfer.MatchTrack
import com.gpo.yoin.shared.transfer.ReviewStatus
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Transfer Memories on the desktop: the flow (source → target → summary → matching → review → copy → done) over a
 * Mac store, a direct copy between two accounts of one Navidrome, a matched one into another server through a fake
 * catalog (sure, unsure and missing songs; albums by their songs), the ledger skipping what a run copied, and — with
 * Cloud sync on — an account only in the cloud copied into one here, then its cloud copy removed.
 */
class TransferFlowTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val google = FakeGoogleServer()
    private val tmp: Path = Files.createTempDirectory("yoin-transfer-test")

    @AfterTest
    fun tearDown() {
        scope.cancel()
        google.close()
        tmp.toFile().deleteRecursively()
    }

    private fun subsonic(id: String, user: String, url: String, createdAt: Long = 1_000) =
        Account(id, AccountKind.SUBSONIC, "$user · ${url.removePrefix("https://")}", serverUrl = url, username = user, createdAt = createdAt)

    private val harbor = TrackSnapshot("tr-1", DesktopSource.SUBSONIC, "Harbor Song", "Kiri Ono", album = "Paper Lanterns", albumId = "al-1", durationMs = 214_000)
    private val ferry = TrackSnapshot("tr-2", DesktopSource.SUBSONIC, "Ferry (Live)", "Kiri Ono", album = "Paper Lanterns", albumId = "al-1", durationMs = 199_000)
    private val ghost = TrackSnapshot("tr-3", DesktopSource.SUBSONIC, "Nowhere Tune", "Nobody", album = "Lost", albumId = "al-3", durationMs = 120_000)

    /** Account "a1" with notes on three songs, a score, an album rating and review; its plays know the songs. */
    private fun seeded(store: LocalStore, accountId: String = "a1") = store.update { d ->
        d.copy(
            notes = mapOf(
                NoteKeys.track("subsonic", "tr-1") to listOf(Note("n-1", atMs = 30_000, text = "the bridge", createdAt = 5_000, accountId = accountId, title = "Harbor Song", artist = "Kiri Ono")),
                NoteKeys.track("subsonic", "tr-2") to listOf(Note("n-2", text = "crowd sings", createdAt = 5_100, accountId = accountId, title = "Ferry (Live)", artist = "Kiri Ono")),
                NoteKeys.track("subsonic", "tr-3") to listOf(Note("n-3", text = "who is this", createdAt = 5_200, accountId = accountId, title = "Nowhere Tune", artist = "Nobody")),
            ),
            localRatings = listOf(LocalRating(accountId, "subsonic", "tr-1", 9f, 0, updatedAt = 6_000)),
            albumRatings = listOf(AlbumRatingRecord(accountId, "subsonic", "al-1", 8f, "Rainy day record.", 6_100, 6_100)),
            plays = listOf(PlayRecord(harbor, accountId, 7_000), PlayRecord(ferry, accountId, 7_100), PlayRecord(ghost, accountId, 7_200)),
        )
    }

    /** The other server's catalog: Harbor Song for sure (on album x-al); for the live Ferry a studio take and a live one 7 s longer (unsure). */
    private class FakeCatalog : MemoryCatalog {
        var closed = false
        val queries = mutableListOf<String>()

        override suspend fun searchTracks(query: String): List<CatalogTrack> {
            queries += query
            return when {
                "Harbor Song" in query -> listOf(CatalogTrack(MatchTrack("subsonic:x-1", "Harbor Song", "Kiri Ono", "Paper Lanterns", 213, null), "subsonic", "x-al"))
                "Ferry" in query -> listOf(
                    CatalogTrack(MatchTrack("subsonic:x-2", "Ferry", "Kiri Ono", "Paper Lanterns", 201, null), "subsonic", "x-al"),
                    CatalogTrack(MatchTrack("subsonic:x-9", "Ferry (Live)", "Kiri Ono", "Live at the Pier", 206, null), "subsonic", "x-live"),
                )
                else -> emptyList()
            }
        }

        override suspend fun searchAlbums(query: String): List<CatalogAlbum> = emptyList()

        override fun close() {
            closed = true
        }
    }

    private suspend fun TransferFlow.waitFor(what: String, ok: (TransferState) -> Boolean): TransferState =
        withTimeout(10_000) { state.first(ok) }.also { assertNotNull(it, what) }

    @Test
    fun should_copyDirectly_betweenTwoAccountsOfOneServer() = runBlocking {
        val store = LocalStore(null).apply {
            update { it.copy(accounts = listOf(subsonic("a1", "alice", "https://music.example.com"), subsonic("a2", "bob", "https://music.example.com", 2_000))) }
        }
        seeded(store)
        val ops = DesktopPortability(store, sync = null)
        var finished: TransferFinish? = null
        val flow = TransferFlow(ops, scope, onFinished = { finished = it })
        flow.load().join()
        assertEquals(TransferStep.Source, flow.state.value.step)
        assertEquals(listOf("local:a1", "local:a2"), flow.state.value.accounts.map { it.key })
        assertEquals(ScopeCounts(notes = 3, albums = 1, songRatings = 1, titles = 0), flow.state.value.accounts.first().counts)

        flow.pickSource("local:a1")
        flow.next()
        assertEquals(listOf("local:a2"), flow.state.value.targets.map { it.key })
        assertEquals(TransferKind.Direct, transferKindOf(flow.state.value.source!!.account, flow.state.value.targets.single().account))
        flow.pickTarget("local:a2")
        flow.next()
        val summary = flow.waitFor("draft") { it.draft != null }
        assertFalse(summary.needsMatching)
        assertEquals(4, summary.stepCount)
        assertTrue(summary.remainingItems > 0)
        flow.start()
        val done = flow.waitFor("done") { it.step == TransferStep.Done }
        assertEquals(0, done.result!!.unmatched.total)

        val domain = MacSyncDomain(store)
        assertEquals(setOf("tr-1", "tr-2", "tr-3"), domain.notes("a2").map { it.trackId }.toSet())
        assertEquals(9.0, domain.trackRatings("a2").single().rating)
        assertEquals("Rainy day record.", domain.albumRatings("a2").single().review)
        // Copy, never move: the source keeps everything.
        assertEquals(3, domain.notes("a1").size)

        // Done with "Remove original account card": Settings' Sign out for a1.
        var removed: String? = null
        val ops2 = DesktopPortability(store, sync = null, removeAccount = { removed = it })
        val again = TransferFlow(ops2, scope, onFinished = { finished = it })
        again.load().join()
        again.pickSource("local:a1"); again.next(); again.pickTarget("local:a2"); again.next()
        val rerun = again.waitFor("draft") { it.draft != null }
        // The ledger: a second run has nothing new.
        assertEquals(0, rerun.remainingItems)
        assertEquals(rerun.totalItems, rerun.draft!!.previouslyCopied)
        flow.finish()
        assertEquals(TransferFinish.Copied("alice · music.example.com"), finished)
        assertNull(removed)
    }

    @Test
    fun should_matchSongs_onAnotherServer_thenCopyWhatTheReviewChecked() = runBlocking {
        val store = LocalStore(null).apply {
            update { it.copy(accounts = listOf(subsonic("a1", "alice", "https://music.example.com"), subsonic("b1", "alice", "https://other.example.com", 2_000))) }
        }
        seeded(store)
        val catalog = FakeCatalog()
        var removed: String? = null
        val ops = DesktopPortability(store, sync = null, catalogFor = { id -> if (id == "b1") catalog else null }, removeAccount = { removed = it })
        var finished: TransferFinish? = null
        val flow = TransferFlow(ops, scope, onFinished = { finished = it })
        flow.load().join()
        flow.pickSource("local:a1"); flow.next(); flow.pickTarget("local:b1"); flow.next()
        assertEquals(TransferKind.Match, transferKindOf(flow.state.value.source!!.account, flow.state.value.target!!.account))
        val summary = flow.waitFor("draft") { it.draft != null }
        assertTrue(summary.needsMatching)
        assertEquals(3, summary.draft!!.tracksToMatch.size)
        assertEquals("Harbor Song", summary.draft!!.tracksToMatch.first { it.source.id == "tr-1" }.title)
        assertEquals(214, summary.draft!!.tracksToMatch.first { it.source.id == "tr-1" }.durationSec, "facts from this computer's plays")
        flow.start()
        val review = flow.waitFor("review") { it.step == TransferStep.Review }
        assertTrue(catalog.closed, "the catalog is closed after matching")
        val byId = review.tracks.withIndex().associate { (i, m) -> m.source.id to (i to m) }
        assertEquals(MatchStatus.Matched, byId.getValue("tr-1").second.status)
        assertEquals(MatchStatus.Uncertain, byId.getValue("tr-2").second.status, "a live take is never matched unasked; queries: ${catalog.queries}")
        assertEquals(MatchStatus.Unmatched, byId.getValue("tr-3").second.status)
        assertEquals(listOf(ReviewStatus.Matched, ReviewStatus.Uncertain, ReviewStatus.NotFound), review.rows.sortedBy { it.position }.map { it.status }.let { s -> listOf(s[byId.getValue("tr-1").first], s[byId.getValue("tr-2").first], s[byId.getValue("tr-3").first]) })
        // The album goes where its matched song is.
        assertEquals("x-al", review.albums.single { it.source.id == "al-1" }.chosen?.id)
        assertEquals(1, review.songsToCopy)

        // The user picks the live candidate for Ferry.
        val ferryRow = byId.getValue("tr-2").first
        val liveIndex = review.rows.first { it.position == ferryRow }.candidates.indexOfFirst { it.id == "subsonic:x-9" }
        flow.choose(ferryRow, liveIndex)
        assertEquals(2, flow.state.value.songsToCopy)
        flow.copyReviewed()
        val done = flow.waitFor("done") { it.step == TransferStep.Done }
        assertTrue(done.result!!.unmatched.total > 0, "the unfound song stays in the source")

        val domain = MacSyncDomain(store)
        val notes = domain.notes("b1")
        assertEquals(setOf("x-1", "x-9"), notes.map { it.trackId }.toSet())
        assertEquals("the bridge", notes.first { it.trackId == "x-1" }.content)
        assertEquals(9.0, domain.trackRatings("b1").single { it.songId == "x-1" }.rating)
        assertEquals("Rainy day record.", domain.albumRatings("b1").single { it.albumId == "x-al" }.review)

        flow.setRemoveCard(true)
        flow.finish()
        assertEquals("a1", removed)
        assertEquals(TransferFinish.CardRemoved("alice · music.example.com"), finished)

        // A second run: only the song that wasn't found is left, and the picks are remembered.
        val again = TransferFlow(ops, scope)
        again.load().join()
        again.pickSource("local:a1"); again.next(); again.pickTarget("local:b1"); again.next()
        val rerun = again.waitFor("draft") { it.draft != null }
        assertEquals(listOf("tr-3"), rerun.draft!!.tracksToMatch.map { it.source.id })
        assertTrue(rerun.draft!!.previouslyCopied > 0)
    }

    @Test
    fun should_keepTheLedger_acrossARestart_withoutCloudSync() = runBlocking {
        val file = tmp.resolve("store.json")
        val store = LocalStore(file, scope).apply {
            update { it.copy(accounts = listOf(subsonic("a1", "alice", "https://music.example.com"), subsonic("a2", "bob", "https://music.example.com", 2_000))) }
        }
        seeded(store)
        val flow = TransferFlow(DesktopPortability(store, sync = null), scope)
        flow.load().join()
        flow.pickSource("local:a1"); flow.next(); flow.pickTarget("local:a2"); flow.next()
        flow.waitFor("draft") { it.draft != null }
        flow.start()
        flow.waitFor("done") { it.step == TransferStep.Done }
        assertTrue(store.flush())

        // The app restarts: a new store read from the file, a new DesktopPortability.
        val reopened = LocalStore(file, scope)
        val again = TransferFlow(DesktopPortability(reopened, sync = null), scope)
        again.load().join()
        again.pickSource("local:a1"); again.next(); again.pickTarget("local:a2"); again.next()
        val rerun = again.waitFor("draft") { it.draft != null }
        assertEquals(0, rerun.remainingItems)
        assertTrue(rerun.totalItems > 0)
        assertEquals(3, MacSyncDomain(reopened).notes("a2").size)
    }

    @Test
    fun should_fail_whenTheTargetCatalogCantBeOpened_andCancel_withoutWriting() = runBlocking {
        val store = LocalStore(null).apply {
            update { it.copy(accounts = listOf(subsonic("a1", "alice", "https://music.example.com"), subsonic("b1", "alice", "https://other.example.com", 2_000))) }
        }
        seeded(store)
        val ops = DesktopPortability(store, sync = null, catalogFor = { null })
        var finished: TransferFinish? = TransferFinish.Copied("sentinel")
        val flow = TransferFlow(ops, scope, onFinished = { finished = it })
        flow.load().join()
        flow.pickSource("local:a1"); flow.next(); flow.pickTarget("local:b1"); flow.next()
        flow.waitFor("draft") { it.draft != null }
        flow.start()
        val failed = flow.waitFor("failed") { it.step == TransferStep.Failed }
        assertEquals(TransferFailure.TargetUnreachable, failed.failure)
        flow.cancel()
        assertNull(finished)
        assertTrue(MacSyncDomain(store).notes("b1").isEmpty())
    }

    @Test
    fun should_copyAnAccountOnlyInTheCloud_intoOneHere_withCloudSyncOn() = runBlocking {
        val oauth = GoogleOAuthClient(tokenUrl = "${google.base}/token", authorizeBase = "${google.base}/authorize")
        fun device(name: String, accounts: List<Account>): Pair<LocalStore, MacCloudSync> {
            val store = LocalStore(null, scope).also { s -> s.update { it.copy(accounts = accounts, activeAccountId = accounts.first().id) } }
            lateinit var sync: MacCloudSync
            sync = MacCloudSync(
                store = store, secrets = InMemorySecretStore(), scope = scope,
                openUrl = { url -> Thread { sync.handleCallback(FakeGoogleServer.follow(url)) }.start() },
                syncDir = tmp.resolve(name).resolve("sync"), backupDir = tmp.resolve(name).resolve("backups"),
                oauth = oauth, driveBase = "${google.base}/", deviceName = name, loopback = false,
            )
            return store to sync
        }
        // The old computer: alice on one server, with Memories; synced, then gone.
        val (oldStore, oldSync) = device("Old Mac", listOf(subsonic("a1", "alice", "https://music.example.com")))
        seeded(oldStore)
        oldSync.turnOn()
        oldSync.syncNow()
        assertNull(oldSync.message.value)
        // This computer: alice on another server only.
        val (store, sync) = device("Mac", listOf(subsonic("b1", "alice", "https://other.example.com")))
        sync.turnOn()
        sync.syncNow()
        assertTrue(sync.state.value.cloudOnlyAccounts.isNotEmpty(), "${sync.state.value}")
        val cloudScope = sync.state.value.cloudOnlyAccounts.single().syncProfileId

        val catalog = FakeCatalog()
        val ops = DesktopPortability(store, sync, catalogFor = { catalog })
        assertTrue(ops.cloudSyncOn)
        var cleaned: Boolean? = null
        val flow = TransferFlow(ops, scope, presetCloudScope = cloudScope, onMessage = { ok, _ -> cleaned = ok })
        flow.load().join()
        // Preset from Cloud sync's row: straight to the target.
        assertEquals(TransferStep.Target, flow.state.value.step)
        val source = flow.state.value.source!!
        assertTrue(source.cloudOnly)
        assertEquals(3, source.counts?.notes)
        assertEquals("Old Mac", source.fromDevice)
        flow.pickTarget("local:b1"); flow.next()
        val summary = flow.waitFor("draft") { it.draft != null }
        // Song names come from the cloud copy's notes.
        assertEquals("Harbor Song", summary.draft!!.tracksToMatch.first { it.source.id == "tr-1" }.title)
        flow.start()
        flow.waitFor("review") { it.step == TransferStep.Review }
        flow.copyReviewed()
        val done = flow.waitFor("done") { it.step == TransferStep.Done }
        assertTrue(done.cloudSyncOn)
        assertEquals("the bridge", MacSyncDomain(store).notes("b1").single { it.trackId == "x-1" }.content)

        // The ledger lives in the replica: a new flow sees the copy.
        val draft = ops.planTransfer(source, "b1")
        assertTrue(draft.previouslyCopied > 0)

        // The export now says Google Drive and lists the cloud-only account too.
        val out = java.io.ByteArrayOutputStream()
        val summaryOut = ops.export(out)
        assertEquals(BackupFormat.LOCATION_GOOGLE_DRIVE, summaryOut.manifest.source.location)
        assertTrue(summaryOut.manifest.accounts.any { it.scope == cloudScope && !it.onDevice })

        // Remove original cloud data.
        flow.cleanSource()?.join()
        assertEquals(true, cleaned)
        assertTrue(flow.state.value.cleaned)
    }
}
