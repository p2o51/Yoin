package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/**
 * Scores and hearts written back as Android does, against a fake Subsonic server (real [SubsonicClient]
 * over HTTP) and a fake Apple Music library: the local-first score, its push as 0–5 stars, retries, the
 * clear that stays a row, per-account keys; star / unstar and the server's own heart.
 */
class TrackMarksTest {
    private val server = FakeSubsonicServer(initiallyStarred = setOf("s2"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val nav = Account("nav-1", AccountKind.SUBSONIC, "Navidrome · demo", server.url, "demo")
    private val apple = Account("applemusic", AccountKind.APPLE_MUSIC, "Apple Music")
    private val store = LocalStore(null, scope).apply { update { it.copy(accounts = listOf(nav, apple), activeAccountId = nav.id) } }
    private val library = SubsonicLibrary(SubsonicClient(server.url, "demo", "token", "salt"), "test")
    private var connection: MarkConnection? = MarkConnection(nav.id, library)
    private val events = mutableListOf<MarkEvent>()
    private val marks = TrackMarks(store, { connection }, scope, onEvent = { synchronized(events) { events += it } }, clock = { 1_000L })

    @AfterTest
    fun tearDown() {
        scope.cancel()
        library.close()
        server.close()
    }

    private fun song(id: String, starred: Boolean = false) =
        TrackItem(DesktopTrack(id, DesktopSource.SUBSONIC, "Song $id", "Artist"), starred = starred)

    private fun row(id: String, provider: String = "subsonic", account: String = nav.id) =
        store.data.value.ratingRow(account, provider, id)

    @Test
    fun aScoreIsStoredAtOnceThenSentAsHalfStars() = runBlocking {
        val job = marks.setRating(song("s1").track, 8.6f)
        // Stored before the push answers (local-first), owed to the server.
        assertEquals(8.6f, row("s1")?.rating)
        assertEquals(4, row("s1")?.serverRating)
        job.join()
        assertEquals(listOf(FakeSubsonicServer.Write("setRating", "s1", 4)), server.writes.toList())
        assertFalse(row("s1")!!.needsSync, "the server took it")
        assertEquals(8.6f, store.data.value.ratings["subsonic:s1"])
        marks.setRating(song("s1").track, 9.0f).join()
        assertEquals(5, server.ratings["s1"])
    }

    @Test
    fun aClearKeepsTheRowAndRemovesTheServersRating() = runBlocking {
        marks.setRating(song("s1").track, 6.2f).join()
        marks.clearRating(song("s1").track).join()
        val r = row("s1")!!
        assertNull(r.rating, "the clear is a row, so it syncs")
        assertEquals(0, r.serverRating)
        assertFalse(r.needsSync)
        assertEquals(FakeSubsonicServer.Write("setRating", "s1", 0), server.writes.last())
        assertNull(server.ratings["s1"])
        assertNull(store.data.value.ratings["subsonic:s1"], "not rated")
        // A real 0.0 is a score.
        marks.setRating(song("s1").track, 0f).join()
        assertEquals(0f, store.data.value.ratings["subsonic:s1"])
    }

    @Test
    fun aRefusedScoreStaysOwedAndGoesOutWhenRetried() = runBlocking {
        server.failWrites = true
        marks.setRating(song("s1").track, 7.4f).join()
        assertTrue(row("s1")!!.needsSync, "still owed after a refusal")
        assertEquals(7.4f, store.data.value.ratings["subsonic:s1"], "shown all the same")
        server.failWrites = false
        marks.syncPendingRatings()
        assertFalse(row("s1")!!.needsSync)
        assertEquals(4, server.ratings["s1"])
    }

    @Test
    fun withoutTheAccountConnectedAScoreWaitsForIt() = runBlocking {
        connection = null
        marks.setRating(song("s1").track, 8.0f).join()
        assertTrue(server.writes.isEmpty())
        assertTrue(row("s1")!!.needsSync)
        connection = MarkConnection(nav.id, library)
        marks.syncPendingRatings()
        assertEquals(listOf(FakeSubsonicServer.Write("setRating", "s1", 4)), server.writes.toList())
    }

    @Test
    fun theNewestScoreWins() = runBlocking {
        val jobs = listOf(3f, 5f, 7f, 9.6f).map { marks.setRating(song("s1").track, it) }
        jobs.forEach { it.join() }
        assertEquals(9.6f, row("s1")?.rating)
        assertEquals(5, server.ratings["s1"], "the last value reached the server")
        assertFalse(row("s1")!!.needsSync)
    }

    @Test
    fun appleMusicScoresStayLocalAndOwed() = runBlocking {
        connection = MarkConnection(apple.id, FakeAppleLibrary())
        val track = DesktopTrack("i.AbC123", DesktopSource.APPLE_MUSIC, "Library song", "Artist")
        marks.setRating(track, 8.2f).join()
        val r = row("library:i.AbC123", provider = "applemusic", account = apple.id)!!
        assertEquals(8.2f, r.rating)
        assertTrue(r.needsSync, "Apple Music takes no rating (Android: stays owed)")
        assertEquals(8.2f, store.data.value.ratings["apple_music:i.AbC123"])
        marks.syncPendingRatings() // unsupported: stops, nothing thrown
        assertTrue(server.writes.isEmpty())
    }

    @Test
    fun scoresArePerAccount() = runBlocking {
        marks.setRating(song("s1").track, 8.6f).join()
        val other = Account("nav-2", AccountKind.SUBSONIC, "Other · demo", "http://127.0.0.1:9", "demo")
        store.update { it.copy(accounts = it.accounts + other, activeAccountId = other.id) }
        assertNull(store.data.value.ratings["subsonic:s1"], "another server's song with the same id")
        store.update { it.copy(activeAccountId = nav.id) }
        assertEquals(8.6f, store.data.value.ratings["subsonic:s1"])
    }

    @Test
    fun theHeartStarsAndUnstarsOnTheServerAndFollowsIt() = runBlocking {
        val s1 = song("s1")
        assertEquals(Heart.Favorite(false), marks.heartOf(s1))
        marks.toggle(s1)!!.join()
        assertEquals(Heart.Favorite(true), marks.heartOf(s1))
        assertTrue("s1" in server.starred)
        marks.toggle(s1)!!.join()
        assertEquals(Heart.Favorite(false), marks.heartOf(s1))
        assertEquals(listOf("star", "unstar"), server.writes.map { it.endpoint })
    }

    @Test
    fun aRefusedHeartStaysAsItWasAndSaysSo() = runBlocking {
        server.failWrites = true
        val s1 = song("s1")
        marks.toggle(s1)!!.join()
        assertEquals(Heart.Favorite(false), marks.heartOf(s1), "Android shows it once the server took it")
        assertEquals(listOf(MarkEvent.FAVORITE_SAVE_FAILED), events.toList())
    }

    @Test
    fun theServersHeartIsReadWhenASongStarts() = runBlocking {
        // Starred on the phone since the page was loaded (the row says not starred).
        val s2 = song("s2", starred = false)
        marks.refresh(s2)!!.join()
        assertEquals(Heart.Favorite(true), marks.heartOf(s2))
        server.starred -= "s2"
        marks.refresh(s2)!!.join()
        assertEquals(Heart.Favorite(false), marks.heartOf(s2))
    }

    @Test
    fun appleMusicsSlotAddsToTheLibrary() = runBlocking {
        val am = FakeAppleLibrary()
        connection = MarkConnection(apple.id, am)
        val catalog = TrackItem(DesktopTrack("1440833098", DesktopSource.APPLE_MUSIC, "Catalog song", "Artist"))
        assertEquals(Heart.Library(LibraryMembership.UNKNOWN, false), marks.heartOf(catalog))
        marks.refresh(catalog)!!.join()
        assertEquals(Heart.Library(LibraryMembership.NOT_ADDED, false), marks.heartOf(catalog))
        marks.toggle(catalog)!!.join()
        assertEquals(Heart.Library(LibraryMembership.ADDED, false), marks.heartOf(catalog))
        assertEquals(listOf(MarkEvent.LIBRARY_ADDED), events.toList())
        assertNull(marks.toggle(catalog), "no remove: Android's library button only adds")
        assertEquals(1, am.adds)
        val librarySong = TrackItem(DesktopTrack("i.XyZ", DesktopSource.APPLE_MUSIC, "Library song", "Artist"))
        assertEquals(Heart.Library(LibraryMembership.ADDED, false), marks.heartOf(librarySong))
    }

    @Test
    fun legacyScoresMoveUnderTheirAccountAndLegacyHeartsAreKept() {
        val file = Files.createTempDirectory("yoin-store").resolve("store.json")
        Files.writeString(
            file,
            """{"accounts":[{"id":"nav-1","kind":"SUBSONIC","label":"N","serverUrl":"http://x","username":"u"}],
               "activeAccountId":"nav-1",
               "ratings":{"subsonic:s1":8.6,"apple_music:1440833098":7.0},
               "likes":["subsonic:s1"]}""",
        )
        val s = LocalStore(file, scope)
        val d = s.data.value
        // Their time is unknown: the oldest possible, so cloud sync never lets them beat the phone's score.
        assertEquals(LocalRating("nav-1", "subsonic", "s1", 8.6f, 4, needsSync = false, updatedAt = StoreData.LEGACY_SCORE_TIME), d.localRatings.single())
        assertEquals(mapOf("apple_music:1440833098" to 7.0f), d.legacyRatings, "no Apple Music account yet: kept as it was")
        assertEquals(setOf("subsonic:s1"), d.legacyLikes)
        s.update { it.copy(accounts = it.accounts + apple) }
        assertEquals(7.0f, s.data.value.ratingRow("applemusic", "applemusic", "1440833098")?.rating)
        assertTrue(s.data.value.legacyRatings.isEmpty())
    }

    @Test
    fun scoresAnEarlierBuildMigratedLoseTheirMigrationTime_once() {
        val file = Files.createTempDirectory("yoin-store").resolve("store.json")
        // An earlier build moved two legacy scores at 1,800,000,000,000 (one batch, not owed to the server); one score
        // given by hand and taken by the server, and one still owed, keep their times.
        Files.writeString(
            file,
            """{"accounts":[{"id":"nav-1","kind":"SUBSONIC","label":"N","serverUrl":"http://x","username":"u"}],
               "localRatings":[
                 {"accountId":"nav-1","provider":"subsonic","songId":"a","rating":8.0,"serverRating":4,"needsSync":false,"updatedAt":1800000000000},
                 {"accountId":"nav-1","provider":"subsonic","songId":"b","rating":6.0,"serverRating":3,"needsSync":false,"updatedAt":1800000000000},
                 {"accountId":"nav-1","provider":"subsonic","songId":"c","rating":7.0,"serverRating":4,"needsSync":false,"updatedAt":1800000000123},
                 {"accountId":"nav-1","provider":"subsonic","songId":"d","rating":5.0,"serverRating":3,"needsSync":true,"updatedAt":1800000000000}]}""",
        )
        val s = LocalStore(file, scope)
        val times = s.data.value.localRatings.associate { it.songId to it.updatedAt }
        assertEquals(mapOf("a" to 0L, "b" to 0L, "c" to 1_800_000_000_123L, "d" to 1_800_000_000_000L), times)
        assertTrue(s.data.value.legacyScoresRestamped)
        // Once only: scores given later in one millisecond (never by hand, but still) are left alone.
        s.update { d -> d.copy(localRatings = d.localRatings + listOf(LocalRating("nav-1", "subsonic", "e", 1f, 1, false, 5L), LocalRating("nav-1", "subsonic", "f", 1f, 1, false, 5L))) }
        assertEquals(5L, s.data.value.ratingRow("nav-1", "subsonic", "e")?.updatedAt)
    }

    @Test
    fun idsAreAndroids() {
        assertEquals("1440833098", androidSongId(DesktopSource.APPLE_MUSIC, "1440833098"))
        assertEquals("library:i.AbC", androidSongId(DesktopSource.APPLE_MUSIC, "i.AbC"))
        assertEquals("i.AbC", macTrackId(DesktopSource.APPLE_MUSIC, "library:i.AbC"))
        assertEquals("al-1-t2", androidSongId(DesktopSource.SUBSONIC, "al-1-t2"))
        assertEquals("applemusic", DesktopSource.APPLE_MUSIC.provider())
        assertEquals("subsonic", DesktopSource.SUBSONIC.provider())
    }

    /** Apple Music as [TrackMarks] sees it: library membership, no ratings or favorites. */
    private class FakeAppleLibrary : MusicLibrary by NoLibrary {
        val library = mutableSetOf<String>()
        var adds = 0
        override val source = DesktopSource.APPLE_MUSIC
        override val heart = HeartKind.LIBRARY_ADD
        override suspend fun libraryMembership(track: TrackItem) =
            if (track.track.id in library || !track.track.id.isAppleCatalogId()) LibraryMembership.ADDED else LibraryMembership.NOT_ADDED

        override suspend fun addToLibrary(track: TrackItem): LibraryMembership {
            adds++
            library += track.track.id
            return LibraryMembership.ADDED
        }

        override suspend fun setRating(songId: String, stars: Int) = throw UnsupportedOperationException()
    }
}

/** A [MusicLibrary] with nothing in it, to delegate the parts a fake doesn't need. */
object NoLibrary : MusicLibrary {
    override val source = DesktopSource.SUBSONIC
    override val label = "none"
    override suspend fun recentlyAdded(count: Int) = emptyList<LibraryItem>()
    override suspend fun recentlyPlayed(count: Int) = emptyList<LibraryItem>()
    override suspend fun frequent(count: Int) = emptyList<LibraryItem>()
    override suspend fun albums(offset: Int, count: Int) = emptyList<LibraryItem>()
    override suspend fun artists() = emptyList<LibraryItem>()
    override suspend fun playlists() = emptyList<LibraryItem>()
    override suspend fun songs(count: Int) = emptyList<TrackItem>()
    override suspend fun favorites() = SearchHits()
    override suspend fun album(id: String): TrackCollection = throw LibraryException(LibraryException.Reason.NOT_FOUND, id)
    override suspend fun playlist(id: String): TrackCollection = throw LibraryException(LibraryException.Reason.NOT_FOUND, id)
    override suspend fun artist(id: String): ArtistPage = throw LibraryException(LibraryException.Reason.NOT_FOUND, id)
    override suspend fun search(query: String) = SearchHits()
    override suspend fun lyrics(track: TrackItem) = null
    override fun coverUrl(coverRef: String?, sizePx: Int): String? = null
}
