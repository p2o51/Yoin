package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.PlaylistUnreadableItem
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.testutil.FakeMusicLibrary
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A playlist kept as its Spotify or Apple Music link, its songs read through the accounts and kept beside it, then
 * found in each account: by id where they came from, by ISRC elsewhere. One that can't be read stays a link and is
 * left alone.
 */
@RunWith(RobolectricTestRunner::class)
class InboxLinkPlaylistsTest {

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository
    private lateinit var scope: CoroutineScope
    private val now = AtomicLong(1_000_000L)

    /** What a service answers, and how often it was asked. */
    private class Library : FakeMusicLibrary() {
        var reads = 0
        var failure: Exception? = null
        var byIsrc: Map<String, List<Track>> = emptyMap()
        var isrcFailsAfter = Int.MAX_VALUE
        val isrcAsked = mutableListOf<String>()

        override suspend fun getPlaylistInFull(id: MediaId): Playlist? {
            reads++
            failure?.let { throw it }
            return playlistsById[id]
        }

        override suspend fun tracksByIsrc(isrcs: List<String>): Map<String, List<Track>> {
            if (isrcAsked.size >= isrcFailsAfter) throw SpotifyRateLimitException(30, "search")
            isrcAsked += isrcs
            return byIsrc.filterKeys { it in isrcs }
        }
    }

    private val spotify = Library()
    private val apple = Library()
    private val sources = mapOf<String, MusicSource>(
        "sp" to FakeMusicSource(MediaId.PROVIDER_SPOTIFY, ServiceFeatureCatalog.spotify.capabilities, fakeLibrary = spotify),
        "am" to FakeMusicSource(MediaId.PROVIDER_APPLE_MUSIC, ServiceFeatureCatalog.appleMusic.capabilities, fakeLibrary = apple),
    )
    private val sp = testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY)
    private val am = testProfile(id = "am", provider = MediaId.PROVIDER_APPLE_MUSIC)
    private var profiles = listOf(sp)
    private var catalogue: (suspend (YoinMusicLink) -> Playlist?)? = null

    private val accounts = object : InboxAccounts {
        override suspend fun profiles(): List<Profile> = this@InboxLinkPlaylistsTest.profiles
        override fun activeProfileId(): String? = this@InboxLinkPlaylistsTest.profiles.firstOrNull()?.id
        override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? =
            sources[profileId]?.let { block(it) }
    }
    private lateinit var matcher: InboxPlaylistMatcher
    private lateinit var linked: InboxLinkPlaylists

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = InboxRepository(database)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        matcher = InboxPlaylistMatcher(scope, repository, accounts, autoCap = 3)
        linked = linked()
    }

    @After
    fun tearDown() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        database.close()
    }

    private fun linked(rests: InboxLinkRestStore = InboxLinkRestStore.InMemory()) = InboxLinkPlaylists(
        scope = scope,
        repository = repository,
        accounts = accounts,
        reader = LinkedPlaylistReader(accounts) { link -> catalogue?.invoke(link) },
        rests = rests,
        onKept = matcher::enqueue,
        clock = now::get,
    )

    private suspend fun keep(url: String, title: String = "City Pop"): String = repository.add(
        InboxDraft(InboxKind.Playlist, title, "", origin = InboxOrigin.Shared, linkUrl = url),
    ).entryId

    private fun song(provider: String, n: Int, isrc: String? = "ISRC$n") = testTrack(
        id = MediaId(provider, "$provider-$n"),
        title = "Song $n",
        coverArt = CoverRef.Url("https://i.test/$n"),
        extras = isrc?.let { mapOf(Track.EXTRA_ISRC to it) }.orEmpty(),
    )

    private fun playlist(provider: String, songs: Int, raw: String = SPOTIFY_ID) = Playlist(
        id = MediaId(provider, raw), name = "City Pop", owner = "Mika", coverArt = null, songCount = songs, durationSec = null,
        tracks = (1..songs).map { song(provider, it) }, comment = "Late <b>drives</b>", entryCount = songs,
    )

    private suspend fun match(entryId: String, profileId: String): InboxPlaylistMatch = withTimeout(5_000) {
        while (repository.playlistMatch(entryId, profileId) == null) delay(10)
        repository.playlistMatch(entryId, profileId)!!
    }

    private suspend fun entry(id: String) = repository.items.first().single { it.entry.id == id }.entry

    private fun spotifyHas(playlist: Playlist) {
        spotify.playlistsById[playlist.id] = playlist
    }

    // ── Read whole ───────────────────────────────────────────────────────────────────────────────────

    @Test
    fun should_takeEverySongByItsId_when_theAccountInUseIsOnTheLinksService() = runBlocking {
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 120))
        val id = keep(SPOTIFY)
        assertTrue(entry(id).songsUnread)
        assertFalse(entry(id).keepsSongs)

        assertEquals(0, linked.readListed())

        assertTrue(entry(id).keepsSongs)
        assertFalse(entry(id).songsUnread)
        val kept = repository.playlist(id)!!
        assertEquals(120, kept.totalTracks)
        assertEquals("Late drives", kept.description)
        // Past the cap of songs looked up by itself: none had to be.
        val match = match(id, "sp")
        assertTrue(match.addsWhole)
        assertEquals((1..120).map { "spotify:spotify-$it" }, match.tracks.map { it.trackId })
        assertEquals("https://i.test/1", match.tracks.first().coverKey)
        assertTrue(spotify.searchQueries.isEmpty())
        assertTrue(spotify.isrcAsked.isEmpty())
    }

    @Test
    fun should_findTheSongsByIsrc_when_anotherServicesAccountIsLookedIn() = runBlocking {
        profiles = listOf(am, sp)
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 2))
        apple.byIsrc = (1..2).associate { "ISRC$it" to listOf(song(MediaId.PROVIDER_APPLE_MUSIC, it)) }
        val id = keep(SPOTIFY)

        linked.readListed()

        val match = match(id, "am")
        assertTrue(match.addsWhole)
        assertEquals(listOf("applemusic-1", "applemusic-2"), match.tracks.map { MediaId.parse(it.trackId!!).rawId })
        assertTrue(match(id, "sp").addsWhole)
    }

    @Test
    fun should_notTakeAnAppleMusicId_inAnotherAppleMusicAccount() = runBlocking {
        val track = InboxPlaylistTrack("Song", id = "applemusic:1", idProfile = "am")
        assertEquals(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1"), track.idIn(am))
        assertNull(track.idIn(am.copy(id = "am2")))
        assertNull(track.idIn(sp))
    }

    @Test
    fun should_readAnAppleMusicPlaylistFromThePublicCatalogue_when_noAccountIsOnAppleMusic() = runBlocking {
        catalogue = { playlist(MediaId.PROVIDER_APPLE_MUSIC, songs = 2, raw = it.id).copy(entryCount = null) }
        spotify.byIsrc = (1..2).associate { "ISRC$it" to listOf(song(MediaId.PROVIDER_SPOTIFY, it)) }
        val id = keep(APPLE)

        linked.readListed()

        // The catalogue's ids are its storefront's, no account's.
        assertTrue(repository.playlist(id)!!.tracks.all { it.id == null && it.isrc != null })
        assertTrue(match(id, "sp").addsWhole)
    }

    @Test
    fun should_leaveASongToLookOver_when_itIsNoSongOfTheService() = runBlocking {
        val whole = playlist(MediaId.PROVIDER_SPOTIFY, songs = 2)
        spotifyHas(
            whole.copy(
                entryCount = 4,
                unreadable = listOf(
                    PlaylistUnreadableItem(1, "Demo tape", "Me", PlaylistUnreadableItem.Reason.LocalFile),
                    PlaylistUnreadableItem(3, null, null, PlaylistUnreadableItem.Reason.Unavailable),
                ),
            ),
        )
        val id = keep(SPOTIFY)

        linked.readListed()

        assertEquals(listOf("Song 1", "Demo tape", "Song 2"), repository.playlist(id)!!.tracks.map { it.title })
        val match = match(id, "sp")
        assertFalse(match.addsWhole)
        assertEquals(listOf(1), match.unmatchedPositions.map { it.position })
        assertEquals(0, match.remainingUnchecked)
    }

    // ── Not read ─────────────────────────────────────────────────────────────────────────────────────

    private fun assertStaysALink(id: String) = runBlocking {
        assertNull(repository.playlist(id))
        assertFalse(entry(id).keepsSongs)
        assertEquals(SPOTIFY, entry(id).linkUrl)
    }

    @Test
    fun should_stayALink_when_onlyPartOfItWasRead() = runBlocking {
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 200).copy(entryCount = 340))
        val id = keep(SPOTIFY)
        linked.readListed()
        assertStaysALink(id)
    }

    @Test
    fun should_stayALink_andBeLeftAlone_when_theServiceKeepsTheSongsToItsOwner() = runBlocking {
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 0).copy(tracksUnavailable = true, entryCount = 40))
        val id = keep(SPOTIFY)

        assertEquals(0, linked.readListed())
        repeat(3) { linked.readListed() }
        assertStaysALink(id)
        assertEquals("asked once, however often the Inbox opens", 1, spotify.reads)

        // A day later its owner has let it be read.
        now.addAndGet(25 * 3_600_000L)
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 2))
        linked.readListed()
        assertTrue(entry(id).keepsSongs)
    }

    @Test
    fun should_readItAtOnce_when_anAccountOnItsServiceIsAdded() = runBlocking {
        profiles = listOf(am)
        val rests = InboxLinkRestStore.InMemory()
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 2))
        val id = keep(SPOTIFY)

        assertEquals(0, linked(rests).readListed())
        assertStaysALink(id)
        assertEquals(0, spotify.reads)

        // The app started again since: what it rests from is on disk.
        profiles = listOf(am, sp)
        linked(rests).readDue(listOf(entry(id)), profiles)
        withTimeout(5_000) { while (!entry(id).keepsSongs) delay(10) }
        assertEquals(1, spotify.reads)
    }

    @Test
    fun should_waitAsLongAsTheServiceAsks_forEveryPlaylistOfIt_when_rateLimited() = runBlocking {
        spotify.failure = SpotifyRateLimitException(retryAfterSeconds = 600, endpoint = "playlists")
        keep(SPOTIFY)
        repository.add(InboxDraft(InboxKind.Playlist, "Other", "", origin = InboxOrigin.Shared, linkUrl = SPOTIFY.dropLast(1) + "m"))

        assertEquals(2, linked.readListed())
        assertEquals(1, spotify.reads)
        now.addAndGet(599_000L)
        linked.readListed()
        assertEquals(1, spotify.reads)

        now.addAndGet(2_000L)
        spotify.failure = null
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 2))
        linked.readListed()
        assertEquals(3, spotify.reads)
    }

    @Test
    fun should_tryLessAndLessOften_when_offline() = runBlocking {
        spotify.failure = IOException("offline")
        val id = keep(SPOTIFY)

        assertEquals(1, linked.readListed())
        assertEquals("still to be read, not asked again yet", 1, linked.readListed())
        assertEquals(1, spotify.reads)
        now.addAndGet(61_000L)
        linked.readListed()
        now.addAndGet(61_000L)
        linked.readListed()
        assertEquals(2, spotify.reads)
        assertStaysALink(id)
    }

    @Test
    fun should_stayALink_when_itIsLongerThanTheInboxKeeps() = runBlocking {
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = LinkedPlaylistReader.MAX_TRACKS + 1))
        val id = keep(SPOTIFY)
        linked.readListed()
        assertStaysALink(id)
    }

    @Test
    fun should_askThePublicCatalogue_when_theAppleMusicAccountIsRefused() = runBlocking {
        profiles = listOf(am)
        apple.failure = AppleMusicApiException(AppleMusicApiFailure.Http(404), 404)
        catalogue = { playlist(MediaId.PROVIDER_APPLE_MUSIC, songs = 1, raw = it.id) }
        val id = keep(APPLE)
        linked.readListed()
        assertTrue(entry(id).keepsSongs)

        val other = keep("https://music.apple.com/jp/playlist/other/pl.other", title = "Other")
        apple.failure = AppleMusicApiException(AppleMusicApiFailure.RateLimited, 429)
        catalogue = { error("asked although Apple Music wants to be left alone") }
        assertEquals(1, linked.readListed())
        assertFalse(entry(other).keepsSongs)
    }

    // ── Matching cut short ───────────────────────────────────────────────────────────────────────────

    @Test
    fun should_keepWhatWasFound_andGoOnFromThere_when_theMatchingIsRateLimited() = runBlocking {
        profiles = listOf(am, sp)
        matcher = InboxPlaylistMatcher(scope, repository, accounts)
        linked = linked()
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 60))
        apple.byIsrc = (1..60).associate { "ISRC$it" to listOf(song(MediaId.PROVIDER_APPLE_MUSIC, it)) }
        apple.isrcFailsAfter = 25
        val id = keep(SPOTIFY)
        linked.readListed()

        val cut = match(id, "am")
        assertEquals(25, cut.checkedCount)
        assertFalse("part of it is never the whole", cut.addsWhole)
        assertTrue(cut.unmatchedPositions.isEmpty())

        apple.isrcFailsAfter = Int.MAX_VALUE
        matcher.enqueue(id)
        withTimeout(5_000) { while (!match(id, "am").addsWhole) delay(10) }
        assertEquals("nothing looked up twice", 60, apple.isrcAsked.size)
    }

    // ── From the share ───────────────────────────────────────────────────────────────────────────────

    private fun share(title: String?) = ShareToInbox(
        scope = scope,
        repository = repository,
        coordinator = InboxCoordinator(scope, repository, accounts, InboxMatcher(), InboxLibraryWriter { _, _, _ -> Result.success(Unit) }),
        lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink) = link
            override suspend fun metadata(link: YoinMusicLink) = title?.let { MusicLinkMetadata(YoinMusicLinkKind.Playlist, it, artist = null) }
        },
        serviceName = { it.name },
        onPlaylistSaved = matcher::enqueue,
        linkPlaylists = linked,
    )

    private suspend fun StateFlow<ShareToInboxState>.settled() =
        withTimeout(5_000) { first { it is ShareToInboxState.Kept && !it.resolving } } as ShareToInboxState.Kept

    @Test
    fun should_keepTheSongsOfASharedPlaylist_afterItsLinkIsRead() = runBlocking {
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 2))
        val kept = share("City Pop").share(SPOTIFY).settled()
        assertEquals("City Pop", kept.title)
        assertTrue(match(kept.entryId, "sp").addsWhole)
    }

    @Test
    fun should_takeTitleAndSongsFromTheAccount_when_onlyItCanSeeThePlaylist() = runBlocking {
        spotifyHas(playlist(MediaId.PROVIDER_SPOTIFY, songs = 2).copy(name = "Just mine"))
        val kept = share(title = null).share(SPOTIFY).settled()
        assertEquals("Just mine", kept.title)
        assertTrue(match(kept.entryId, "sp").addsWhole)
        assertEquals(1, spotify.reads)
    }

    @Test
    fun should_remember_whatItRestsFrom() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val rest = InboxLinkRest(until = now.get() + 5, tries = 2, accounts = "a,b|c")
        InboxLinkRestPrefs(context, now::get).put("e1", rest)
        assertEquals(rest, InboxLinkRestPrefs(context, now::get).get("e1"))
        InboxLinkRestPrefs(context, now::get).put("e1", null)
        assertNull(InboxLinkRestPrefs(context, now::get).get("e1"))
    }

    @Test
    fun should_readRowsKeptBeforeIdsWere() = runBlocking {
        val id = keep(SPOTIFY)
        val row = InboxPlaylistCodec.textRow(id, listOf(InboxPlaylistTrack("Harbour", listOf("Mira Sol"))), 1)
        assertFalse("nothing written for what isn't known", "idProfile" in row.tracksJson)
        val old = row.copy(tracksJson = """[{"title":"Harbour","artists":["Mira Sol"],"album":null,"durationSec":null}]""")
        assertEquals(InboxPlaylistTrack("Harbour", listOf("Mira Sol")), InboxPlaylistCodec.fromRow(old)!!.tracks.single())
        spotify.searchResults = SearchResults()
    }

    private companion object {
        const val SPOTIFY_ID = "3cEYpjA9oz9GiPac4AsH4n"
        const val SPOTIFY = "https://open.spotify.com/playlist/$SPOTIFY_ID"
        const val APPLE = "https://music.apple.com/jp/playlist/city-pop/pl.city"
    }
}
