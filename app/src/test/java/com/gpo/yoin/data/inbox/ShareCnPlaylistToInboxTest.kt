package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.backup.PlaylistSnapshots
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.data.openin.SharedPlaylistReader
import com.gpo.yoin.data.openin.SharedPlaylistTrack
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.transfer.MatchDecision
import com.gpo.yoin.data.transfer.PlaylistTransfer
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A NetEase radio program and a QQ Music playlist shared into Yoin (YOI-63), end to end over a [MockWebServer]: the
 * share text read, the link kept, the service's API read, one Inbox playlist entry with its songs kept beside it, the
 * songs shown as a backup page reads them, and found in an account by title + artist + length.
 */
@RunWith(RobolectricTestRunner::class)
class ShareCnPlaylistToInboxTest {

    private lateinit var server: MockWebServer
    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private lateinit var scope: CoroutineScope
    private val spotify = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, capabilities = ServiceFeatureCatalog.spotify.capabilities)
    private val profiles = listOf(testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY, displayName = "Spotify"))

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/api/dj/program/detail?id=3735550455" -> ok("netease_program.json")
                    path.startsWith("/gw/cgi-bin/musicu.fcg") -> MockResponse().setResponseCode(500)
                    path.startsWith("/web/") && path.contains("disstid=7326220501") -> ok("qq_fcg_cdinfo.json")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        var n = 0
        val tick = java.util.concurrent.atomic.AtomicLong(1_000L)
        repository = InboxRepository(database, clock = { tick.incrementAndGet() }, newId = { "e${++n}" })
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
        server.shutdown()
    }

    @Test
    fun should_keepANetEaseProgram_asOnePlaylistEntry_withItsSongs() = runBlocking {
        val share = share()
        val text = "分享#CUPNOODLE MUSIC RADIO#的声音《Vol.6 Dank Sewers of Setagaya 阴暗潮湿的世田谷下水道》" +
            "https://music.163.com/#/program?id=3735550455 (@网易云音乐)"

        val kept = share.share(text).settled() as ShareToInboxState.Kept

        assertEquals("Vol.6 Dank Sewers of Setagaya 阴暗潮湿的世田谷下水道", kept.title)
        assertEquals("CUPNOODLE MUSIC RADIO", kept.artist)
        assertEquals(InboxKind.Playlist, kept.kind)
        assertNotNull(kept.artworkUrl)
        val listed = repository.items.first()
        assertEquals(1, listed.size)
        val entry = listed.single().entry
        assertEquals("https://music.163.com/program?id=3735550455", entry.linkUrl)
        assertEquals("NetEaseMusic", entry.originService)
        assertTrue(InboxPlaylist.readsSongs(entry.linkUrl))

        val songs = repository.playlist(entry.id)
        assertNotNull(songs)
        songs!!
        assertEquals(20, songs.tracks.size)
        assertTrue(songs.episode)
        assertEquals(YoinMusicLinkService.NetEaseMusic, songs.service)
        assertEquals("CUPNOODLE MUSIC RADIO", songs.owner)

        // Opened: the backup page's record, its songs in order.
        val record = songs.toBackupRecord(entry)
        assertEquals(entry.title, record.name)
        assertEquals(20, record.trackCount)
        assertEquals(songs.tracks.map { it.title }, record.content.tracks.map { it.title })

        // Found in the Spotify account by title + artist + length (no ISRC from NetEase).
        val paradise = songs.tracks.first { it.title == "Paradise Lost" }
        spotify.fakeLibrary.searchResults = SearchResults(
            tracks = listOf(
                testTrack(
                    id = MediaId.spotify("paradise"),
                    title = "Paradise Lost",
                    artist = paradise.artists.single(),
                    album = paradise.album,
                    durationSec = paradise.durationSec,
                ),
            ),
        )
        val resolutions = PlaylistTransfer().resolve(record.content.tracks.map(PlaylistSnapshots::toTrack), spotify)
        val matched = resolutions.single { it.source.title == "Paradise Lost" }.decision as? MatchDecision.Matched
        assertEquals(MediaId.spotify("paradise"), matched?.track?.id)

        // Shared again: the same entry, nothing read twice.
        val again = share.share(text).settled() as ShareToInboxState.Kept
        assertTrue(again.alreadyListed)
        assertEquals(1, repository.items.first().size)
    }

    @Test
    fun should_keepAQqPlaylist_fromTheAppsSharePage_whenTheGatewayFails() = runBlocking {
        val share = share()
        val text = "分享歌单「Spring」https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?" +
            "platform=11&appshare=android_qq&hosteuin=oSynthetic0000**&id=7326220501&ADTAG=h5_share_personalized_playlist"

        val kept = share.share(text).settled() as ShareToInboxState.Kept

        assertEquals("Spring 🍀˖ synthetic & more", kept.title)
        assertEquals("Synthetic curator", kept.artist)
        val entry = repository.items.first().single().entry
        assertEquals("https://y.qq.com/n/ryqq/playlist/7326220501", entry.linkUrl)
        assertFalse("the sharer's id is not kept", entry.linkUrl!!.contains("hosteuin"))
        val songs = repository.playlist(entry.id)!!
        assertEquals(listOf("Smooth Operator", "出路"), songs.tracks.map { it.title })
        assertFalse(songs.episode)
    }

    @Test
    fun should_readTheSongsOnOpen_when_theShareKeptOnlyTheTitle() = runBlocking {
        val share = share(readsSongs = false)
        val kept = share.share("https://music.163.com/program?id=3735550455").settled() as ShareToInboxState.Kept
        assertNull(repository.playlist(kept.entryId))

        val songs = share(readsSongs = true).playlistOf(kept.entryId)

        assertEquals(20, songs?.tracks?.size)
        assertEquals(20, repository.playlist(kept.entryId)?.tracks?.size)
    }

    @Test
    fun should_dropTheSongs_when_theAddIsUndone() = runBlocking {
        val added = repository.add(
            InboxDraft(kind = InboxKind.Playlist, title = "P", artist = "O", origin = InboxOrigin.Shared, linkUrl = "https://music.163.com/playlist?id=1"),
        )
        repository.savePlaylist(
            added.entryId,
            SharedPlaylist(YoinMusicLinkService.NetEaseMusic, "P", "O", null, null, 0, emptyList()),
        )
        assertNotNull(repository.playlist(added.entryId))

        repository.undo(added)

        assertNull(repository.playlist(added.entryId))
    }

    // ── one read for one tap ──

    @Volatile
    private var now = 0L
    private val asked = AtomicInteger()

    /** An entry whose title was kept but not its songs, and what reads them: [answers] in turn, the last for good. */
    private suspend fun unread(vararg answers: suspend () -> SharedPlaylist?): Pair<ShareToInbox, String> {
        val entry = repository.add(
            InboxDraft(kind = InboxKind.Playlist, title = "P", artist = "O", origin = InboxOrigin.Shared, linkUrl = "https://music.163.com/playlist?id=1"),
        ).entryId
        return share(readsPlaylist = { answers[(asked.getAndIncrement()).coerceAtMost(answers.lastIndex)]() }) to entry
    }

    private val songs = SharedPlaylist(
        YoinMusicLinkService.NetEaseMusic, "P", "O", null, null, 1, listOf(SharedPlaylistTrack("Harbour", listOf("Mira Sol"))),
    )

    @Test
    fun should_readTheSongsOnce_when_thePageComesWhileTheTapsReadIsUnderWay() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val (share, entry) = unread({ gate.await(); songs })
        // A double tap, then the page, which may ask twice as well.
        share.prefetchPlaylist(entry)
        share.prefetchPlaylist(entry)
        val pages = List(2) { async(start = CoroutineStart.UNDISPATCHED) { share.playlistOf(entry) } }
        gate.complete(Unit)

        withTimeout(10_000) { pages.forEach { assertEquals(listOf("Harbour"), it.await()?.tracks?.map { song -> song.title }) } }
        assertEquals(1, asked.get())
        // Kept: another tap and another page read nothing.
        share.prefetchPlaylist(entry)
        assertEquals(1, share.playlistOf(entry)?.tracks?.size)
        assertEquals(1, asked.get())
    }

    @Test
    fun should_giveThePageTheTapsFailedRead_once_andReadAnewAfterThat() = runBlocking {
        val (share, entry) = unread({ null }, { songs })
        share.prefetchPlaylist(entry)
        withTimeout(10_000) { while (asked.get() == 0) delay(5) }
        // Let it end: the page comes right after.
        delay(100)

        assertNull(share.playlistOf(entry))
        assertEquals("the same read", 1, asked.get())
        // Opened again: read anew, as ever.
        assertEquals(1, share.playlistOf(entry)?.tracks?.size)
        assertEquals(2, asked.get())
    }

    @Test
    fun should_readAnew_when_thePageComesLongAfterAFailedReadAhead() = runBlocking {
        val (share, entry) = unread({ null }, { songs })
        share.prefetchPlaylist(entry)
        withTimeout(10_000) { while (asked.get() == 0) delay(5) }
        delay(100)
        now += ShareToInbox.HANDOFF_MS

        assertEquals(1, share.playlistOf(entry)?.tracks?.size)
        assertEquals(2, asked.get())
    }

    @Test
    fun should_readNothing_when_theSongsAreKept() = runBlocking {
        val (share, entry) = unread({ null })
        repository.savePlaylist(entry, songs)
        share.prefetchPlaylist(entry)
        assertEquals(1, share.playlistOf(entry)?.tracks?.size)
        delay(100)
        assertEquals(0, asked.get())
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────────────────────────

    private fun share(readsSongs: Boolean = true, readsPlaylist: (suspend () -> SharedPlaylist?)? = null): ShareToInbox {
        val reader = SharedPlaylistReader(
            transport = OkHttpClient(),
            netEaseBase = server.url("/").toString().trimEnd('/'),
            qqGatewayBases = listOf(server.url("/gw").toString()),
            qqWebBases = listOf(server.url("/web").toString()),
        )
        // MusicLinkResolver's reads for these links, on the mock server.
        val lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink): YoinMusicLink = link

            override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? =
                reader.read(link, withTracks = false)?.toMetadata()

            override suspend fun playlist(link: YoinMusicLink): SharedPlaylist? =
                if (readsPlaylist != null) readsPlaylist() else if (readsSongs) reader.read(link) else null
        }
        val coordinator = InboxCoordinator(
            scope = scope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = profiles
                override fun activeProfileId(): String = "sp"
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(spotify)
            },
            matcher = InboxMatcher(),
            writer = InboxLibraryWriter { _, _, _ -> Result.success(Unit) },
        )
        return ShareToInbox(
            scope = scope,
            repository = repository,
            coordinator = coordinator,
            lookup = lookup,
            serviceName = { it.name },
            clock = { now },
        )
    }

    private suspend fun StateFlow<ShareToInboxState>.settled(): ShareToInboxState = withTimeout(10_000) {
        first { it is ShareToInboxState.NoLink || (it is ShareToInboxState.Kept && !it.resolving) }
    }

    private fun ok(name: String) = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(requireNotNull(javaClass.classLoader?.getResource("sharedplaylist/$name")) { name }.readText())
}
