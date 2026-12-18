package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * Share to Yoin saves to the Inbox (YOI-46): the link found in messy shared text, kept before it is read, filled
 * in and matched once read, one entry however often (or however) it comes in, kept as a link when it can't be
 * read, a playlist kept as a playlist, and the free Inbox's cap.
 */
@RunWith(RobolectricTestRunner::class)
class ShareToInboxTest {

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private lateinit var scope: CoroutineScope
    private val spotify = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, capabilities = ServiceFeatureCatalog.spotify.capabilities)
    private val profiles = listOf(testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY, displayName = "Spotify"))
    private val lookup = FakeLookup()
    // Booked from the coordinator's scope (Dispatchers.Default) after the sheet already shows Kept: count it
    // thread-safely and wait for the booking itself rather than reading a plain var right after Kept.
    private val retried = java.util.concurrent.atomic.AtomicInteger()
    private val retries: Int get() = retried.get()
    private val firstRetry = CompletableDeferred<Unit>()
    private val enabled = YoinMusicLinkService.entries.toMutableSet()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        var n = 0
        // A clock that always moves: the list's order never hangs on two writes landing in the same millisecond.
        val tick = java.util.concurrent.atomic.AtomicLong(1_000L)
        repository = InboxRepository(database, clock = { tick.incrementAndGet() }, newId = { "e${++n}" })
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        // Wait for the coordinator's in-flight jobs (a lookup still saving its match) before closing the database:
        // a job writing after close throws "connection pool has been closed", uncaught, and fails the NEXT test.
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    private fun share(): ShareToInbox {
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
            serviceEnabled = { it in enabled },
            scheduleRetry = {
                retried.incrementAndGet()
                firstRetry.complete(Unit)
            },
        )
    }

    private suspend fun StateFlow<ShareToInboxState>.settled(): ShareToInboxState = withTimeout(5_000) {
        first { it is ShareToInboxState.NoLink || (it is ShareToInboxState.Kept && !it.resolving) }
    }

    private suspend fun waitFor(what: String, check: suspend () -> Boolean) = withTimeout(5_000) {
        while (!check()) delay(10)
        assertTrue(what, check())
    }

    private suspend fun listed(): List<InboxItem> = repository.items.first()

    // ── Finding the link ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_findTheLink_when_sharedTextIsMessy() {
        val spotifyText = "Check out Ajala by Ezra Collective on Spotify!\n" +
            "https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B?si=3f0c9a1b2c3d4e5f"
        assertEquals(YoinMusicLinkKind.Track, ShareToInbox.linkIn(spotifyText)?.kind)
        assertEquals("2takcwOaAZWiXQijPHIx7B", ShareToInbox.linkIn(spotifyText)?.id)

        // Spotoolfy's share: a line about the playlist, the link inside, full-width punctuation hugging it.
        val spotoolfy = "我正在 Spotoolfy 听歌单「City Pop 精选」：https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d?si=a1b2c3，一起听！— 来自 Spotoolfy"
        val playlist = ShareToInbox.linkIn(spotoolfy)
        assertEquals(YoinMusicLinkService.Spotify, playlist?.service)
        assertEquals(YoinMusicLinkKind.Playlist, playlist?.kind)
        assertEquals("37i9dQZF1DXdbXrPNafg9d", playlist?.id)
        assertEquals(InboxKind.Playlist, playlist?.let(ShareToInbox::kindOf))

        val apple = "Where I'm Meant to Be — Ezra Collective https://music.apple.com/cn/album/ajala/1586467023?i=1586467025 🎷"
        assertEquals(YoinMusicLinkService.AppleMusic, ShareToInbox.linkIn(apple)?.service)
        assertEquals(YoinMusicLinkKind.Track, ShareToInbox.linkIn(apple)?.kind)

        val netease = "分享Ezra Collective的单曲《Ajala》: https://music.163.com/song?id=1901371647&userid=12345 (来自@网易云音乐)"
        assertEquals(YoinMusicLinkService.NetEaseMusic, ShareToInbox.linkIn(netease)?.service)
        assertEquals("1901371647", ShareToInbox.linkIn(netease)?.id)

        // The link in the subject, a title in the text.
        val inSubject = ShareToInbox.linkIn("Ajala", "https://open.spotify.com/album/1A2GTWGtFfWp7KSQTwWOyo")
        assertEquals(YoinMusicLinkKind.Album, inSubject?.kind)

        assertNull(ShareToInbox.linkIn("just some words, https://example.com/not-music"))
    }

    @Test
    fun should_readTheLinkKeptAgain_when_parsedBackFromItsCanonicalUrl() {
        // The Inbox keeps a link by its canonical URL and reads it back from there.
        listOf(
            "https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d?si=x",
            "https://music.apple.com/cn/album/ajala/1586467023?i=1586467025",
            "https://music.163.com/#/album?id=123456",
            "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV",
        ).forEach { raw ->
            val link = YoinMusicLinkParser.findFirst(raw)!!
            val back = YoinMusicLinkParser.parse(link.canonicalUrl)
            assertEquals(raw, link.key, back?.key)
        }
    }

    // ── Keeping it ───────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_keepTheLinkInTheInbox_beforeItIsRead() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        lookup.gate = gate
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective", album = "Where I'm Meant to Be")
        val state = share().share("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B")

        // Kept while the read hangs: the row is there, not read yet, and the sheet says it is saved.
        val kept = withTimeout(5_000) { state.first { it is ShareToInboxState.Kept } } as ShareToInboxState.Kept
        assertTrue(kept.resolving)
        assertFalse(kept.alreadyListed)
        val entry = listed().single().entry
        assertTrue(entry.pending)
        assertEquals(InboxOrigin.Shared, entry.origin)
        assertEquals("Spotify", entry.originService)
        assertEquals("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B", entry.linkUrl)
        // ShareToInbox.run shows Kept, then books the retry: wait for the booking, it lands just after.
        withTimeout(5_000) { firstRetry.await() }
        assertEquals(1, retries)

        gate.complete(Unit)
        val read = state.settled() as ShareToInboxState.Kept
        assertEquals("Ajala", read.title)
        assertEquals("Ezra Collective", read.artist)
        assertFalse(read.willMatchLater)
        val filled = listed().single().entry
        assertFalse(filled.pending)
        assertEquals("Where I'm Meant to Be", filled.album)
        assertEquals(InboxDedupe.key(InboxKind.Song, "Ajala", "Ezra Collective"), database.inboxDao().byId(filled.id)?.dedupeKey)
    }

    @Test
    fun should_matchTheEntryInEachAccount_when_theLinkIsRead() = runBlocking {
        spotify.fakeLibrary.searchResults = SearchResults(
            tracks = listOf(testTrack(id = MediaId.spotify("t1"), title = "Ajala", artist = "Ezra Collective", album = "Where I'm Meant to Be")),
        )
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")
        val kept = share().share("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B").settled() as ShareToInboxState.Kept

        waitFor("matched in the Spotify account") { repository.matches(kept.entryId).containsKey("sp") }
        assertEquals("t1", (repository.matches(kept.entryId).getValue("sp").state as InboxMatch.State.Found).mediaId)
    }

    @Test
    fun should_beOneEntry_when_theSameLinkIsSharedTwice() = runBlocking {
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")
        val share = share()
        val first = share.share("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B?si=one").settled() as ShareToInboxState.Kept
        assertFalse(first.alreadyListed)

        val second = share.share("listen: https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B?si=two").settled()
            as ShareToInboxState.Kept
        assertTrue(second.alreadyListed)
        assertEquals("Ajala", second.title)
        assertEquals(first.entryId, second.entryId)
        assertEquals(1, listed().size)
        // Read once: the second share needed no read.
        assertEquals(1, lookup.metadataReads)
    }

    @Test
    fun should_joinTheEntryAlreadyThere_when_theSameSongComesInByAnotherWay() = runBlocking {
        val searched = repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")

        val kept = share().share("https://music.163.com/song?id=1901371647").settled() as ShareToInboxState.Kept

        assertTrue(kept.alreadyListed)
        assertEquals(searched.entryId, kept.entryId)
        val only = listed().single().entry
        assertEquals(searched.entryId, only.id)
        // It keeps the link it was shared from now.
        assertEquals("https://music.163.com/song?id=1901371647", only.linkUrl)
    }

    @Test
    fun should_giveBackTheRoom_when_aFullInboxTurnsOutToHoldTheSharedSongAlready() = runBlocking {
        repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        repeat(InboxCapacity.FREE_LIMIT - 1) { i ->
            repository.add(InboxDraft(InboxKind.Song, "Song $i", "Artist", origin = InboxOrigin.Searched))
        }
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")

        val kept = share().share("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B").settled() as ShareToInboxState.Kept

        // The kept link pushed Ajala off for a moment; it turned out to be Ajala, so Ajala is back and nothing went.
        assertTrue(kept.alreadyListed)
        val titles = listed().map { it.entry.title }
        assertEquals(InboxCapacity.FREE_LIMIT, titles.size)
        assertTrue("Ajala" in titles)
    }

    @Test
    fun should_keepTheOldest_when_aFullInboxHoldsTheSharedSongAlready() = runBlocking {
        repository.add(InboxDraft(InboxKind.Song, "Oldest", "Artist", origin = InboxOrigin.Searched))
        repository.add(InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Searched))
        repeat(InboxCapacity.FREE_LIMIT - 2) { i ->
            repository.add(InboxDraft(InboxKind.Song, "Song $i", "Artist", origin = InboxOrigin.Searched))
        }
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")

        val kept = share().share("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B").settled() as ShareToInboxState.Kept

        // The kept link pushed the oldest off for a moment; it was Ajala, already listed, so the oldest is back.
        assertTrue(kept.alreadyListed)
        val titles = listed().map { it.entry.title }
        assertEquals(InboxCapacity.FREE_LIMIT, titles.size)
        assertEquals("Ajala", titles.first())
        assertTrue("Oldest" in titles)
    }

    @Test
    fun should_letTheOldestGoQuietly_when_theInboxIsFull() = runBlocking {
        repeat(InboxCapacity.FREE_LIMIT) { i ->
            repository.add(InboxDraft(InboxKind.Song, "Song $i", "Artist", origin = InboxOrigin.Searched))
        }
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")

        share().share("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B").settled()

        val titles = listed().map { it.entry.title }
        assertEquals(InboxCapacity.FREE_LIMIT, titles.size)
        assertEquals("Ajala", titles.first())
        assertFalse("Song 0" in titles)
    }

    // ── Links that can't be read now ─────────────────────────────────────────────────────────────────

    @Test
    fun should_keepTheLinkToMatchLater_when_itCannotBeRead() = runBlocking {
        lookup.metadata = null
        val share = share()
        val kept = share.share("https://open.spotify.com/album/1A2GTWGtFfWp7KSQTwWOyo").settled() as ShareToInboxState.Kept

        assertTrue(kept.willMatchLater)
        assertNull(kept.title)
        assertEquals(InboxKind.Album, kept.kind)
        val entry = listed().single().entry
        assertTrue(entry.pending)
        assertFalse(entry.matchable)
        assertEquals(1, retries)
        assertEquals(1, share.enrichPendingNow())

        // Later (the network back): read, filled in, matched.
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Album, "Where I'm Meant to Be", "Ezra Collective")
        assertEquals(0, share.enrichPendingNow())
        val filled = listed().single().entry
        assertEquals("Where I'm Meant to Be", filled.title)
        assertEquals(InboxKind.Album, filled.kind)
    }

    @Test
    fun should_followAShortLink_and_keepWhatItNames() = runBlocking {
        val target = YoinMusicLinkParser.findFirst("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B")!!
        lookup.follow = { target }
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective")

        val kept = share().share("Ajala on Spotify https://spotify.link/AbCdEf123").settled() as ShareToInboxState.Kept

        assertEquals(InboxKind.Song, kept.kind)
        assertEquals("Ajala", kept.title)
        assertEquals(target.canonicalUrl, listed().single().entry.linkUrl)
    }

    // ── Playlists and the rest ───────────────────────────────────────────────────────────────────────

    @Test
    fun should_keepAPlaylistAsAPlaylist_and_notLookForItPerAccount() = runBlocking {
        lookup.metadata = MusicLinkMetadata(YoinMusicLinkKind.Playlist, "City Pop Essentials", "Spotify", artworkUrl = "https://i.scdn.co/image/x")
        val share = share()
        val kept = share.share("我正在 Spotoolfy 听：https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d?si=a1b2c3，一起听！")
            .settled() as ShareToInboxState.Kept

        assertEquals(InboxKind.Playlist, kept.kind)
        assertEquals("City Pop Essentials", kept.title)
        assertEquals("https://i.scdn.co/image/x", kept.artworkUrl)
        val entry = listed().single().entry
        assertEquals(InboxKind.Playlist, entry.kind)
        assertFalse(entry.matchable)
        delay(100)
        assertTrue("no per-account search for a playlist", repository.matches(entry.id).isEmpty())
        assertTrue(spotify.fakeLibrary.searchQueries.isEmpty())
    }

    @Test
    fun should_keepNothing_when_theTextHoldsNoMusicLink() = runBlocking {
        val state = share().share("a great band I heard last night, https://example.com/gig").settled()
        assertTrue(state is ShareToInboxState.NoLink)
        assertTrue(listed().isEmpty())
        assertEquals(0, retries)
    }

    @Test
    fun should_leaveTheLinkAlone_when_itsServiceIsTurnedOff() = runBlocking {
        enabled -= YoinMusicLinkService.NetEaseMusic
        val state = share().share("https://music.163.com/song?id=1901371647").settled()
        assertTrue(state is ShareToInboxState.NoLink)
        assertTrue(listed().isEmpty())
        assertNotNull(state)
    }

    /** Reads on cue: [gate] holds them, [follow] says where a short link leads, [metadata] what any link names. */
    private class FakeLookup : MusicLinkLookup {
        var gate: CompletableDeferred<Unit>? = null
        var follow: (YoinMusicLink) -> YoinMusicLink? = { null }
        var metadata: MusicLinkMetadata? = null
        var metadataReads = 0

        override suspend fun resolve(link: YoinMusicLink): YoinMusicLink? {
            gate?.await()
            return if (link.needsRedirectResolution) follow(link) else link
        }

        override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? {
            gate?.await()
            metadataReads++
            return metadata?.copy(kind = link.kind)
        }
    }
}
