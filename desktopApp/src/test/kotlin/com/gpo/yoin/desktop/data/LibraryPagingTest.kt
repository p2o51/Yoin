package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.app.LibraryFeed
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * Complete libraries (Mac 0.8 WP4): Subsonic past the old 2,000-album cap and its Songs view as Android pages it
 * (newest albums' songs), Apple Music following `next` past 100 (albums, artists, playlists, songs, a 450-song
 * playlist), its retries (429 Retry-After, 5xx back-off, a 401 once), and Library's cache (snapshot without URLs,
 * stale-while-revalidate, Reload).
 */
class LibraryPagingTest {
    private val subsonic = FakeSubsonicServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tmp = Files.createTempDirectory("yoin-library")

    @AfterTest
    fun tearDown() {
        scope.cancel()
        subsonic.close()
        tmp.toFile().deleteRecursively()
    }

    private fun subsonicLibrary() = SubsonicLibrary(SubsonicClient(subsonic.url, "demo", "token", "salt"), "Navidrome · demo")

    // ------------------------------------------------------------------ Subsonic

    @Test
    fun subsonicReadsEveryAlbum_pastTheOld2000Cap() = runBlocking {
        subsonic.albumCount = 2_600
        val pages = mutableListOf<Int>()
        val albums = subsonicLibrary().allAlbums { pages += it.size }
        assertEquals(2_600, albums.size)
        assertEquals(2_600, albums.map { it.id }.toSet().size)
        assertEquals(listOf(500, 1_000, 1_500, 2_000, 2_500, 2_600), pages)
        assertEquals(listOf(0, 500, 1_000, 1_500, 2_000, 2_500), subsonic.albumListCalls.map { it.second })
    }

    @Test
    fun subsonicSongsPageThroughTheNewestAlbums_eachSongOnce(): Unit = runBlocking {
        subsonic.albumCount = 25
        subsonic.songsPerAlbum = 3
        val pager = subsonicLibrary().songPager()
        val first = pager.next()
        assertEquals(30, first.size, "ten albums a page (Android's ALBUMS_PER_PAGE)")
        assertEquals("al-0000-1", first.first().track.id)
        assertTrue(subsonic.albumListCalls.all { it.first == "newest" })
        val all = first.toMutableList()
        while (!pager.reachedEnd) all += pager.next()
        assertEquals(75, all.size)
        assertEquals(75, all.map { it.track.id }.toSet().size)
        assertTrue(pager.next().isEmpty())
    }

    @Test
    fun aBrokenAlbumFailsOneRead_thenIsLeftOut(): Unit = runBlocking {
        val albums = (0 until 4).map { LibraryItem("a$it", ItemKind.ALBUM, DesktopSource.SUBSONIC, "A$it") }
        var opens = 0
        val pager = NewestAlbumSongsPager(
            loadAlbums = { offset, size -> albums.drop(offset).take(size) },
            loadAlbum = { id ->
                opens++
                if (id == "a1") error("broken") else listOf(TrackItem(DesktopTrack("$id-t", DesktopSource.SUBSONIC, "t", "a")))
            },
            albumsPerPage = 10,
        )
        assertFailsWith<IllegalStateException> { pager.next() }
        assertEquals(listOf("a0-t", "a2-t", "a3-t"), pager.next().map { it.track.id })
        assertTrue(pager.reachedEnd)
    }

    // ------------------------------------------------------------------ Apple Music

    private object Tokens : AppleMusicTokenSource {
        override suspend fun developerToken() = "dev"
        override suspend fun userToken() = "user"
    }

    /** A library with [albums] albums, [artists] artists, [playlists] playlists, [songs] songs, a 450-song playlist. */
    private class FakeAppleLibrary(val albums: Int = 250, val artists: Int = 230, val playlists: Int = 120, val songs: Int = 250) : AppleMusicTransport {
        val calls = mutableListOf<String>()
        val faults = ArrayDeque<AppleMusicReply>()

        override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply {
            calls += path
            faults.removeFirstOrNull()?.let { return it }
            val base = path.substringBefore('?')
            val q = path.substringAfter('?', "").split('&').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
            val offset = q["offset"]?.toInt() ?: 0
            val limit = q["limit"]?.toInt() ?: 25
            fun page(type: String, total: Int, item: (Int) -> String, nextBase: String = base) =
                AppleMusicReply(
                    200,
                    """{"data":[${(offset until minOf(total, offset + limit)).joinToString(",", transform = item)}]""" +
                        (if (offset + limit < total) ""","next":"$nextBase?offset=${offset + limit}"""" else "") + "}",
                )
            fun res(type: String, id: String, name: String) = """{"id":"$id","type":"$type","attributes":{"name":"$name","artistName":"X"}}"""
            fun song(i: Int) = """{"id":"i.$i","type":"library-songs","attributes":{"name":"Song $i","artistName":"X","durationInMillis":1000,"playParams":{"id":"i.$i","kind":"song","catalogId":"$i"}}}"""
            return when (base) {
                "/v1/me/library/albums" -> page("library-albums", albums, { res("library-albums", "l.$it", "Album $it") })
                "/v1/me/library/artists" -> page("library-artists", artists, { res("library-artists", "r.$it", "Artist $it") })
                "/v1/me/library/playlists" -> page("library-playlists", playlists, { res("library-playlists", "p.$it", "Playlist $it") })
                "/v1/me/library/songs" -> page("library-songs", songs, ::song)
                "/v1/me/library/playlists/p.long" -> AppleMusicReply(
                    200,
                    """{"data":[{"id":"p.long","type":"library-playlists","attributes":{"name":"Long"},"relationships":{"tracks":{"data":[${(0 until 100).joinToString(",", transform = ::song)}],"next":"/v1/me/library/playlists/p.long/tracks?offset=100"}}}]}""",
                )
                "/v1/me/library/playlists/p.long/tracks" -> page("library-songs", 450, ::song)
                else -> AppleMusicReply(404, "")
            }
        }
    }

    private fun apple(api: FakeAppleLibrary) = AppleMusicLibrary(Tokens, transport = api, retryDelaysMs = listOf(0L, 0L, 0L))

    @Test
    fun appleMusicFollowsNextPastAHundred(): Unit = runBlocking {
        val api = FakeAppleLibrary()
        val lib = apple(api)
        assertEquals(250, lib.allAlbums().size)
        assertEquals(230, lib.artists().size)
        assertEquals(120, lib.playlists().size)
        val pager = lib.songPager()
        val songs = mutableListOf<TrackItem>()
        while (!pager.reachedEnd) songs += pager.next()
        assertEquals(250, songs.size)
        assertTrue(api.calls.filter { it.startsWith("/v1/me/library/albums") }.all { "limit=100" in it }, api.calls.toString())
    }

    @Test
    fun aLongAppleMusicPlaylistHasEveryRow(): Unit = runBlocking {
        val api = FakeAppleLibrary()
        val c = apple(api).playlist("p.long")
        assertEquals(450, c.tracks.size)
        assertEquals(450, c.tracks.map { it.track.id }.toSet().size)
        assertTrue("/v1/me/library/playlists/p.long/tracks?offset=100&limit=100" in api.calls, api.calls.toString())
    }

    @Test
    fun appleMusicRetriesRateLimitsServerErrorsAndOneExpiredToken(): Unit = runBlocking {
        val api = FakeAppleLibrary(albums = 10)
        api.faults += AppleMusicReply(429, "", retryAfterSec = 0)
        api.faults += AppleMusicReply(503, "")
        api.faults += AppleMusicReply(401, "")
        assertEquals(10, apple(api).allAlbums().size)
        assertEquals(4, api.calls.size)
        // Two 401s in a row: sign in again.
        api.faults += AppleMusicReply(401, "")
        api.faults += AppleMusicReply(401, "")
        val e = assertFailsWith<LibraryException> { apple(api).allAlbums() }
        assertEquals(LibraryException.Reason.SIGN_IN_AGAIN, e.reason)
        // 5xx beyond the retries: a failure, not a loop.
        repeat(4) { api.faults += AppleMusicReply(500, "") }
        assertFailsWith<LibraryException> { apple(api).allAlbums() }
    }

    @Test
    fun appleMusicNextIsOnlyFollowedOnTheSameResource() {
        val first = "/v1/me/library/albums?limit=100"
        assertEquals("/v1/me/library/albums?offset=100&limit=100", AppleMusicLibrary.nextPath(first, "/v1/me/library/albums?offset=100"))
        assertEquals("/v1/me/library/albums?offset=100&limit=100", AppleMusicLibrary.nextPath(first, "https://api.music.apple.com/v1/me/library/albums?offset=100"))
        assertNull(AppleMusicLibrary.nextPath(first, "/v1/me/library/songs?offset=100"))
        assertNull(AppleMusicLibrary.nextPath(first, "https://evil.example/v1/me/library/albums?offset=100"))
        assertNull(AppleMusicLibrary.nextPath(first, null))
    }

    // ------------------------------------------------------------------ cache

    private suspend fun LibraryFeed.awaitIdle() = withTimeout(10_000) {
        while (state.value.refreshing || state.value.contents == null) delay(20)
    }

    @Test
    fun libraryIsKeptOnDiskWithoutUrls_andShownAtOnceNextTime(): Unit = runBlocking {
        subsonic.albumCount = 30
        val cacheDir = tmp.resolve("cache")
        val feed = LibraryFeed(scope, LibraryCache(cacheDir))
        feed.attach("subsonic-1", subsonicLibrary())
        feed.open()
        feed.awaitIdle()
        assertEquals(30, feed.state.value.contents!!.albums.size)
        assertTrue(feed.state.value.contents!!.songs.isNotEmpty())
        val file = cacheDir.resolve("library-subsonic-1.json")
        val text = Files.readString(file)
        assertFalse("http" in text || "t=token" in text || "salt" in text, "no URL, no token in the snapshot")

        // A new launch: the snapshot shows before anything is read; then it is read again (it came from disk).
        val calls = subsonic.albumListCalls.size
        val again = LibraryFeed(scope, LibraryCache(cacheDir))
        again.attach("subsonic-1", subsonicLibrary())
        withTimeout(5_000) { while (again.state.value.contents == null) delay(10) }
        assertTrue(again.state.value.fromDisk)
        assertEquals(30, again.state.value.contents!!.albums.size)
        val cover = again.state.value.contents!!.albums.first().coverUrl
        assertNotNull(cover)
        assertTrue("getCoverArt" in cover, "covers rebuilt with this account's client")
        assertEquals(calls, subsonic.albumListCalls.size, "nothing read before Library opens")
        again.open()
        again.awaitIdle()
        assertFalse(again.state.value.fromDisk)
        assertTrue(subsonic.albumListCalls.size > calls)

        // Opened again while fresh: nothing read. Reload: read now.
        val before = subsonic.albumListCalls.size
        again.open()
        delay(200)
        assertEquals(before, subsonic.albumListCalls.size)
        subsonic.albumCount = 31
        again.reload()
        delay(50)
        again.awaitIdle()
        assertEquals(31, again.state.value.contents!!.albums.size)

        again.forget("subsonic-1")
        assertFalse(Files.exists(file), "sign-out drops the snapshot")
    }

    @Test
    fun aFirstReadShowsAlbumsAsTheyArrive_andSongsPageOnDemand(): Unit = runBlocking {
        subsonic.albumCount = 1_200
        val feed = LibraryFeed(scope, LibraryCache(null))
        val seen = mutableListOf<Int>()
        val watcher = scope.launch { feed.state.collect { v -> v.contents?.albums?.size?.let { synchronized(seen) { seen += it } } } }
        feed.attach("s", subsonicLibrary())
        feed.open()
        feed.awaitIdle()
        watcher.cancel()
        assertTrue(seen.any { it in 1 until 1_200 }, "partial album lists were shown: $seen")
        val songs = feed.state.value.contents!!.songs.size
        feed.loadMoreSongs()
        withTimeout(5_000) { while (feed.state.value.contents!!.songs.size == songs) delay(10) }
        assertTrue(feed.state.value.contents!!.songs.size > songs)
    }
}
