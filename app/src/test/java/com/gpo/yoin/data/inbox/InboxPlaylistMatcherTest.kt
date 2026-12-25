package com.gpo.yoin.data.inbox

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.openin.SharedPlaylist
import com.gpo.yoin.data.openin.SharedPlaylistTrack
import com.gpo.yoin.data.source.MusicLibrary
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyAuthException
import com.gpo.yoin.data.transfer.FakeTransferTarget
import com.gpo.yoin.data.transfer.ReviewStatus
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InboxPlaylistMatcherTest {

    private lateinit var database: YoinDatabase
    private lateinit var repository: InboxRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), YoinDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = InboxRepository(database, clock = { 1_000L })
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun track(provider: String, id: String, title: String, artist: String) = Track(
        id = MediaId(provider, id),
        title = title,
        artist = artist,
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = null,
        durationSec = 210,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    private fun profile(id: String, name: String, provider: String, createdAt: Long) = Profile(
        id = id,
        displayName = name,
        provider = provider,
        credentialsJson = "{}",
        createdAt = createdAt,
    )

    private fun fakeSource(provider: String, catalog: List<Track>, onSearch: suspend (String) -> Unit = {}): MusicSource {
        val delegate = FakeTransferTarget(id = provider)
        return object : MusicSource by delegate {
            override fun library(): MusicLibrary = object : MusicLibrary by delegate {
                override suspend fun search(query: String): SearchResults {
                    onSearch(query)
                    val q = query.lowercase()
                    val hits = catalog.filter {
                        (it.title ?: "").lowercase() in q || q in (it.title ?: "").lowercase()
                    }
                    return SearchResults(tracks = hits)
                }
            }
        }
    }

    private suspend fun addSharedPlaylist(
        idUrl: String,
        title: String,
        tracks: List<SharedPlaylistTrack>,
    ): String {
        val added = repository.add(
            InboxDraft(
                kind = InboxKind.Playlist,
                title = title,
                artist = "Curator",
                origin = InboxOrigin.Shared,
                originService = "NetEase Cloud Music",
                linkUrl = idUrl,
            ),
        )
        repository.savePlaylist(
            added.entryId,
            SharedPlaylist(
                service = YoinMusicLinkService.NetEaseMusic,
                title = title,
                owner = "Curator",
                artworkUrl = null,
                description = null,
                totalTracks = tracks.size,
                tracks = tracks,
            ),
        )
        return added.entryId
    }

    private suspend fun TestScope.eventually(ok: suspend () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(5_000) {
            while (!ok()) {
                testScheduler.advanceUntilIdle()
                delay(15)
            }
        }
    }

    @Test
    fun should_autoMatchAcrossProfiles_reportLiveUpdates_and_respectCapAndContinue() = runTest {
        val entryId = addSharedPlaylist(
            idUrl = "https://music.163.com/playlist?id=1001",
            title = "Night Drive",
            tracks = listOf(
                SharedPlaylistTrack("Song One", listOf("Artist A"), "Album", 210),
                SharedPlaylistTrack("Song Two", listOf("Artist B"), "Album", 210),
                SharedPlaylistTrack("Missing Song", listOf("Unknown"), "Album", 210),
                SharedPlaylistTrack("Song Four", listOf("Artist D"), "Album", 210),
            ),
        )
        val spProfile = profile("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, 1L)
        val amProfile = profile("am", "Apple Music", MediaId.PROVIDER_APPLE_MUSIC, 2L)
        val spSource = fakeSource(
            MediaId.PROVIDER_SPOTIFY,
            listOf(
                track(MediaId.PROVIDER_SPOTIFY, "s1", "Song One", "Artist A"),
                track(MediaId.PROVIDER_SPOTIFY, "s2", "Song Two", "Artist B"),
                track(MediaId.PROVIDER_SPOTIFY, "s4", "Song Four", "Artist D"),
            ),
        )
        val amSource = fakeSource(
            MediaId.PROVIDER_APPLE_MUSIC,
            listOf(
                track(MediaId.PROVIDER_APPLE_MUSIC, "a1", "Song One", "Artist A"),
            ),
        )

        val progressEvents = mutableListOf<Triple<String, Int, Int>>()
        val finishedEvents = mutableListOf<Triple<String, Int, Int>>()
        val sink = object : InboxPlaylistProgressSink {
            override fun matching(
                entryId: String,
                playlistName: String,
                profileName: String,
                done: Int,
                total: Int,
                outcomes: List<ReviewStatus>,
            ) {
                progressEvents += Triple(profileName, done, total)
            }

            override fun finished(entryId: String, playlistName: String, profileName: String, found: Int, total: Int) {
                finishedEvents += Triple(profileName, found, total)
            }

            override fun clear() = Unit
        }

        val matcher = InboxPlaylistMatcher(
            scope = backgroundScope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = listOf(spProfile, amProfile)
                override fun activeProfileId(): String? = "sp"
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? =
                    when (profileId) {
                        "sp" -> block(spSource)
                        "am" -> block(amSource)
                        else -> null
                    }
            },
            progressSink = sink,
            clock = { 2_000L },
            autoCap = 3,
        )

        matcher.enqueue(entryId)
        eventually {
            repository.playlistMatch(entryId, "sp") != null &&
                repository.playlistMatch(entryId, "am") != null &&
                matcher.active.value == null
        }

        // Cap of 3 checked on both accounts; Song Four (index 3) awaits continueMatching.
        val spMatch = repository.playlistMatch(entryId, "sp")
        assertNotNull(spMatch)
        assertEquals(3, spMatch!!.checkedCount)
        assertEquals(4, spMatch.totalTracks)
        assertEquals(2, spMatch.foundCount)
        assertEquals(1, spMatch.unmatchedPositions.size)
        assertEquals(1, spMatch.remainingUnchecked)
        assertFalse(spMatch.completed)

        val amMatch = repository.playlistMatch(entryId, "am")
        assertNotNull(amMatch)
        assertEquals(1, amMatch!!.foundCount)
        assertTrue(progressEvents.any { it.first == "Spotify" && it.second == 3 && it.third == 3 })
        assertTrue(finishedEvents.any { it.first == "Spotify" && it.second == 2 && it.third == 4 })

        // Continue matching remaining songs on Spotify -> Song Four matched and completed becomes true.
        matcher.continueMatching(entryId, "sp")
        eventually { repository.playlistMatch(entryId, "sp")?.completed == true }

        val spContinued = repository.playlistMatch(entryId, "sp")!!
        assertEquals(4, spContinued.checkedCount)
        assertEquals(3, spContinued.foundCount)
        assertEquals(0, spContinued.remainingUnchecked)
        assertTrue(spContinued.completed)
        assertEquals(listOf("s1", "s2", "s4"), spContinued.playableTracks.map { it.id.rawId })

        // Replace missing track (position 2) -> now playable and ordered between s2 and s4.
        repository.replacePlaylistTrack(
            entryId = entryId,
            profileId = "sp",
            provider = MediaId.PROVIDER_SPOTIFY,
            position = 2,
            track = track(MediaId.PROVIDER_SPOTIFY, "s3-picked", "Found Manually", "Artist C"),
        )
        val afterReplace = repository.playlistMatch(entryId, "sp")!!
        assertEquals(4, afterReplace.foundCount)
        assertEquals(0, afterReplace.unmatchedPositions.size)
        assertEquals(listOf("s1", "s2", "s3-picked", "s4"), afterReplace.playableTracks.map { it.id.rawId })

        // Remove missing track (position 1) on Apple Music -> dropped from unmatched and effectiveTotal shrinks.
        repository.removePlaylistTrack(entryId, "am", MediaId.PROVIDER_APPLE_MUSIC, position = 1)
        val afterRemove = repository.playlistMatch(entryId, "am")!!
        assertEquals(1, afterRemove.removedCount)
        assertEquals(3, afterRemove.effectiveTotal)
        assertFalse(afterRemove.unmatchedPositions.any { it.position == 1 })
    }

    @Test
    fun should_serializeMatchingOnePlaylistAtATime() = runTest {
        val e1 = addSharedPlaylist(
            idUrl = "https://music.163.com/playlist?id=2001",
            title = "First",
            tracks = listOf(SharedPlaylistTrack("Alpha", listOf("A"), "Album", 210)),
        )
        val e2 = addSharedPlaylist(
            idUrl = "https://music.163.com/playlist?id=2002",
            title = "Second",
            tracks = listOf(SharedPlaylistTrack("Beta", listOf("B"), "Album", 210)),
        )
        val spProfile = profile("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, 1L)
        val gate = CompletableDeferred<Unit>()
        val searchOrder = mutableListOf<String>()
        val source = fakeSource(
            MediaId.PROVIDER_SPOTIFY,
            listOf(
                track(MediaId.PROVIDER_SPOTIFY, "1", "Alpha", "A"),
                track(MediaId.PROVIDER_SPOTIFY, "2", "Beta", "B"),
            ),
        ) { query ->
            searchOrder += query
            if ("Alpha" in query) gate.await()
        }

        val matcher = InboxPlaylistMatcher(
            scope = backgroundScope,
            repository = repository,
            accounts = object : InboxAccounts {
                override suspend fun profiles(): List<Profile> = listOf(spProfile)
                override fun activeProfileId(): String? = "sp"
                override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(source)
            },
        )

        matcher.enqueue(e1)
        matcher.enqueue(e2)
        eventually { searchOrder.isNotEmpty() }

        // While First is blocked on Alpha, Second has not started searching Beta yet.
        assertEquals(listOf("Alpha A"), searchOrder)
        assertEquals(e1, matcher.active.value?.entryId)

        gate.complete(Unit)
        eventually { repository.playlistMatch(e2, "sp") != null && matcher.active.value == null }

        assertEquals(listOf("Alpha A", "Beta B"), searchOrder)
        assertEquals(1, repository.playlistMatch(e1, "sp")?.foundCount)
        assertEquals(1, repository.playlistMatch(e2, "sp")?.foundCount)
    }

    private fun TestScope.matcherOf(source: MusicSource) = InboxPlaylistMatcher(
        scope = backgroundScope,
        repository = repository,
        accounts = object : InboxAccounts {
            override suspend fun profiles(): List<Profile> = listOf(profile("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, 1L))
            override fun activeProfileId(): String? = "sp"
            override suspend fun <T> withSource(profileId: String, block: suspend (MusicSource) -> T): T? = block(source)
        },
    )

    private val threeSongs = listOf("Alpha", "Beta", "Gamma").map { SharedPlaylistTrack(it, listOf("A"), "Album", 210) }

    private val threeFound = listOf("Alpha", "Beta", "Gamma").map { track(MediaId.PROVIDER_SPOTIFY, it.lowercase(), it, "A") }

    @Test
    fun should_stopWhereTheNetworkWent_andGoOnFromThere_when_aSearchDoesNotGoThrough() = runTest {
        val entryId = addSharedPlaylist("https://music.163.com/playlist?id=3001", "Cut", threeSongs)
        var offline = true
        val searched = mutableListOf<String>()
        val matcher = matcherOf(
            fakeSource(MediaId.PROVIDER_SPOTIFY, threeFound) { query ->
                searched += query
                if (offline && "Alpha" !in query) throw java.net.UnknownHostException()
            },
        )

        matcher.enqueue(entryId)
        eventually { matcher.pendingEntryIds.value.isEmpty() }

        val cut = repository.playlistMatch(entryId, "sp")!!
        assertEquals(1, cut.checkedCount)
        assertEquals(2, cut.remainingUnchecked)
        assertFalse(cut.completed)
        assertFalse(cut.autoRunDone)
        assertTrue("a song not looked for isn't not found", cut.unmatchedPositions.isEmpty())
        assertEquals(listOf("Alpha A", "Beta A"), searched)

        offline = false
        searched.clear()
        matcher.enqueue(entryId)
        eventually { repository.playlistMatch(entryId, "sp")?.completed == true }

        assertEquals(listOf("Beta A", "Gamma A"), searched)
        assertEquals(3, repository.playlistMatch(entryId, "sp")?.foundCount)
    }

    @Test
    fun should_keepNothing_when_theFirstSearchDoesNotGoThrough() = runTest {
        val entryId = addSharedPlaylist("https://music.163.com/playlist?id=3002", "Offline", threeSongs)
        val matcher = matcherOf(fakeSource(MediaId.PROVIDER_SPOTIFY, threeFound) { throw java.io.IOException("offline") })

        matcher.enqueue(entryId)
        eventually { matcher.pendingEntryIds.value.isEmpty() }

        assertEquals(null, repository.playlistMatch(entryId, "sp"))
    }

    @Test
    fun should_leaveOnlyThatSongNotFound_when_theServiceRefusesItsSearch() = runTest {
        val entryId = addSharedPlaylist("https://music.163.com/playlist?id=3003", "Odd", threeSongs)
        val matcher = matcherOf(
            fakeSource(MediaId.PROVIDER_SPOTIFY, threeFound) { query ->
                if ("Beta" in query) throw SpotifyAuthException(code = 400, message = "bad query", request = "GET /v1/search")
            },
        )

        matcher.enqueue(entryId)
        eventually { repository.playlistMatch(entryId, "sp")?.completed == true }

        val match = repository.playlistMatch(entryId, "sp")!!
        assertEquals(2, match.foundCount)
        assertEquals(listOf(1), match.unmatchedPositions.map { it.position })
    }
}
