package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.MarkConnection
import com.gpo.yoin.desktop.data.MarkEvent
import com.gpo.yoin.desktop.data.TrackMarks
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.macTrackId
import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/** The Spotify library's pages and the heart = Liked Songs, score = local only (Android's rules), against [FakeSpotifyServer]. */
class SpotifyLibraryTest {
    private val server = FakeSpotifyServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = JdkSpotifyHttp()
    private val lib = SpotifyLibrary(
        SpotifyApi(SpotifyTransport(http, SpotifyAuthService(http, server.base), SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, emptyList(), "c")), server.base),
        "Spotify · Test User",
    )
    private val store = LocalStore(null).apply {
        update { it.copy(accounts = listOf(Account("sp1", AccountKind.SPOTIFY, "Spotify · Test User")), activeAccountId = "sp1") }
    }
    private val events = mutableListOf<MarkEvent>()
    private val marks = TrackMarks(store, { MarkConnection("sp1", lib) }, scope, onEvent = { events += it })

    @AfterTest
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    @Test
    fun should_mapAnAlbumPage_when_readingItsTracks() = runBlocking {
        val c = lib.album("alb1")
        assertEquals("Album alb1", c.head.title)
        assertEquals(4, c.tracks.size)
        val t = c.tracks[1]
        assertEquals("spotify:track:t12", t.track.id)
        assertEquals(DesktopSource.SPOTIFY_CONNECT, t.track.source)
        assertEquals(2, t.number)
        assertEquals("alb1", t.albumId)
        assertEquals("t12", androidSongId(DesktopSource.SPOTIFY_CONNECT, t.track.id))
        assertEquals("spotify:track:t12", macTrackId(DesktopSource.SPOTIFY_CONNECT, "t12"))
    }

    @Test
    fun should_tellASongsDetails_byItsUri() = runBlocking {
        val answer = lib.songDetails(listOf("spotify:track:t12", "spotify:track:gone"))
        assertEquals(setOf("spotify:track:t12", "spotify:track:gone"), answer.keys)
        assertEquals("spotify:track:t12", answer["spotify:track:t12"]?.track?.id)
        assertEquals(null, answer["spotify:track:gone"])
    }

    @Test
    fun should_saveToLikedSongsAtOnce_when_theHeartIsClicked() = runBlocking {
        val item = lib.album("alb1").tracks[0]
        assertEquals(Heart.Favorite(false), marks.heartOf(item))
        val job = marks.toggle(item)!!
        // Optimistic, as on Android: the heart is on before Spotify answers.
        assertEquals(Heart.Favorite(true), marks.heartOf(item))
        job.join()
        assertTrue("spotify:track:t11" in server.saved)
        assertEquals("PUT", server.calls("me/library").single().method)
        assertEquals("spotify:track:t11", server.calls("me/library").single().query["uris"])
        // Spotify's own answer as the song plays.
        marks.refresh(item)!!.join()
        assertEquals(Heart.Favorite(true), marks.heartOf(item))
        marks.toggle(item)!!.join()
        assertFalse("spotify:track:t11" in server.saved)
        assertEquals(Heart.Favorite(false), marks.heartOf(item))
    }

    @Test
    fun should_putTheHeartBack_when_spotifyRefuses() = runBlocking {
        server.failLibrary = true
        val item = lib.album("alb1").tracks[0]
        marks.toggle(item)!!.join()
        assertEquals(Heart.Favorite(false), marks.heartOf(item))
        assertEquals(listOf(MarkEvent.FAVORITE_SAVE_FAILED), events)
    }

    @Test
    fun should_keepTheScoreLocal_when_aSpotifySongIsRated() = runBlocking {
        val item = lib.album("alb1").tracks[2]
        marks.setRating(item.track, 8.6f).join()
        val row = store.data.value.localRatings.single()
        assertEquals("spotify", row.provider)
        assertEquals("t13", row.songId)
        assertEquals(8.6f, row.rating)
        assertEquals(8.6f, store.data.value.ratings["spotify_connect:spotify:track:t13"])
        // Spotify has no rating API: nothing was sent.
        assertTrue(server.requests.none { it.path.contains("rating") || it.method == "PUT" })
        marks.syncPendingRatings()
        assertTrue(server.requests.none { it.method == "PUT" })
    }

    @Test
    fun should_offerOnlyMyPlaylistsAndAddOrCreate_when_theHeartIsHeld() = runBlocking {
        assertTrue(lib.playlistWrites)
        assertEquals(listOf("pl-mine"), lib.writablePlaylists().map { it.id }, "someone else's playlist is left out (Android: owner.id == me)")
        lib.addToPlaylist("pl-mine", listOf("spotify:track:t12"))
        assertEquals(listOf("spotify:track:t12"), server.playlists["pl-mine"]!!.items)
        assertEquals(1, server.calls("playlists/pl-mine/items", "POST").size)
        lib.createPlaylist("Mac picks", listOf("spotify:track:t21"))
        val made = server.playlists.values.single { it.name == "Mac picks" }
        assertEquals(listOf("spotify:track:t21"), made.items)
        assertTrue(server.calls("me/playlists", "POST").single().body.contains("\"public\":false"), "private, as Android")
        assertTrue("Mac picks" in lib.writablePlaylists().map { it.title }, "the list is read afresh after a write")
    }

    /**
     * YOI-95: a library read Spotify refuses says which call and why (the log line had only "LibraryException"): the
     * status and the endpoint's template, never the token.
     */
    @Test
    fun should_sayTheStatusAndEndpoint_when_aLibraryReadIsRefusedOrRateLimited() = runBlocking {
        server.failPaths["me/albums"] = 403
        val refused = runCatching { lib.recentlyAdded(10) }.exceptionOrNull() as com.gpo.yoin.desktop.data.LibraryException
        assertEquals(403, refused.status)
        assertEquals("GET /v1/me/albums", refused.endpoint)
        val line = com.gpo.yoin.desktop.data.LibraryException.describe(refused)
        assertTrue("status=403" in line && "endpoint=GET /v1/me/albums" in line && "Insufficient client scope" in line, line)
        assertFalse("at-1" in line, "no token in the log line")
        // The playlists still read.
        assertEquals(listOf("Mine", "Theirs"), lib.playlists().map { it.title })

        server.failPaths["me/albums"] = 429
        lib.reload()
        val busy = runCatching { lib.frequent(10) }.exceptionOrNull() as com.gpo.yoin.desktop.data.LibraryException
        assertEquals(429, busy.status)
        assertEquals("GET /v1/me/albums", busy.endpoint)
        assertTrue("status=429" in com.gpo.yoin.desktop.data.LibraryException.describe(busy))
    }
}
