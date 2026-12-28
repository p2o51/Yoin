package com.gpo.yoin.data.source.plex

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.PlayReport
import com.gpo.yoin.data.source.PlayReportRejectedException
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.player.scrobble.SourceScrobbleTarget
import com.gpo.yoin.testutil.FakePlexServer
import com.gpo.yoin.testutil.FakePlexServer.Companion.SERVER_ID
import com.gpo.yoin.testutil.FakePlexServer.Companion.rawId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexMusicSourceTest {
    private val server = FakePlexServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions = PlexSessions(server.http, scope, { null }, { _, _ -> }, {})
    private val source = PlexMusicSource(sessions.open("p1", server.credentials()))
    private val lowTide = MediaId.plex(rawId("301"))

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    @Test
    fun should_listTheLibrary_when_browsed() = runBlocking {
        val library = source.library()

        assertTrue(library.ping())
        assertEquals(listOf("Harbour", "Low Season", "Vale"), library.getAlbumList("newest", 10, 0).map { it.name })
        // Only what was played: Plex puts the rest after it.
        assertEquals(listOf("Harbour"), library.getAlbumList("recent", 10, 0).map { it.name })
        assertEquals(listOf("L", "V"), library.getArtists().map { it.name })
        assertEquals(2, library.getRandomSongs(5).size)
        assertTrue(library.getAlbumList("starred", 10, 0).isEmpty())
    }

    @Test
    fun should_openAnAlbumWithItsSongs_when_asked() = runBlocking {
        val album = source.library().getAlbum(MediaId.plex(rawId("265")))!!

        assertEquals("Harbour", album.name)
        assertEquals(listOf("Low Tide", "High Water"), album.tracks.map { it.title })
        val song = album.tracks.first()
        assertEquals(lowTide, song.id)
        assertEquals(240, song.durationSec)
        assertEquals("flac", song.audioFormat?.codec)
        assertNull(source.library().getAlbum(MediaId.plex(rawId("999"))))
    }

    @Test
    fun should_listAnArtistsOwnAlbums_when_opened() = runBlocking {
        val artist = source.library().getArtist(MediaId.plex(rawId("251")))!!
        assertEquals(listOf("Harbour", "Low Season"), artist.albums.map { it.name })
    }

    @Test
    fun should_showPlaylistsAsReadOnly_when_listed() = runBlocking {
        val playlist = source.library().getPlaylists().single()

        assertEquals("Evening", playlist.name)
        assertFalse(playlist.canWrite)
        assertEquals(2, source.library().getPlaylist(playlist.id)!!.tracks.size)
        assertTrue(source.writeActions().deletePlaylist(playlist.id).isFailure)
    }

    @Test
    fun should_searchTheAccountsLibrary_when_asked() = runBlocking {
        val found = source.library().search("tide")

        assertEquals(listOf("Low Tide"), found.tracks.map { it.title })
        assertEquals("3", server.asked("/hubs/search").single().query["sectionId"])
        assertTrue(source.library().searchMore("tide", SearchResultType.Tracks, offset = 1).tracks.isEmpty())
    }

    @Test
    fun should_sendTheScoreInPlexsHalfStars_when_rated() = runBlocking {
        source.writeActions().setScore(lowTide, 7.3f, stars = 4).getOrThrow()
        source.writeActions().setScore(lowTide, null, stars = 0).getOrThrow()

        val sent = server.asked("/:/rate").map { it.query }
        // 0–10 in whole numbers: finer than the five stars, coarser than Yoin's tenths.
        assertEquals("7", sent[0]["rating"])
        assertEquals("301", sent[0]["key"])
        assertEquals("-1", sent[1]["rating"])
    }

    @Test
    fun should_readTheServersLyrics_when_itHasThem() = runBlocking {
        val lyrics = source.metadata().getLyrics(lowTide) as Lyrics.Synced
        assertEquals(listOf("The tide goes out", "The tide comes in"), lyrics.lines.map { it.text })
    }

    @Test
    fun should_countOnePlayACall_when_severalWaited() = runBlocking {
        val target = SourceScrobbleTarget.of(source)!!

        assertEquals(1, target.playsPerSubmit)
        source.playback().submitPlays(listOf(PlayReport(lowTide, 1_000))).getOrThrow()
        source.playback().reportNowPlaying(lowTide).getOrThrow()

        val scrobble = server.asked("/:/scrobble").single()
        assertEquals("301", scrobble.query["key"])
        // Its timeline could count the play again.
        assertTrue(server.asked("/:/timeline").isEmpty())
    }

    @Test
    fun should_giveUpAPlay_when_itsSongIsAnotherServers() = runBlocking {
        val elsewhere = PlayReport(MediaId.plex("fedcba9876543210_301"), 1_000)
        assertTrue(source.playback().submitPlays(listOf(elsewhere)).exceptionOrNull() is PlayReportRejectedException)
    }

    @Test
    fun should_nameNoTokenOrAddress_when_handingOutSongsAndCovers() = runBlocking {
        val album = source.library().getAlbum(MediaId.plex(rawId("265")))!!
        val song = source.playback().handleFor(album.tracks.first()) as PlaybackHandle.DirectStream
        val cover = source.resolveCoverUrl(album.coverArt!!, 300)!!

        listOf(song.uri, cover, album.toString()).forEach {
            assertFalse(it, it.contains("token") || it.contains("127.0.0.1"))
        }
        assertEquals("301", PlexUrls.songOf(song.uri)?.ratingKey)
        assertEquals(SERVER_ID, PlexUrls.songOf(song.uri)?.owner?.serverId)
        assertEquals(40_000L, PlexUrls.songOf(song.uri)?.sizeBytes)
        assertNull(source.metadata().webUrl(WebLinkKind.Track, lowTide))
        assertEquals("https://covers.example/a.jpg", source.resolveCoverUrl(CoverRef.Url("https://covers.example/a.jpg"), 300))
    }

    @Test
    fun should_haveNoHeartsOrDownloads_when_capabilitiesAreRead() {
        val missing = listOf(Capability.FAVORITES, Capability.PLAYLISTS_WRITE, Capability.PLAYLIST_IMPORT, Capability.LIBRARY_ADD)
        missing.forEach { assertFalse("$it", it in source.capabilities) }
        assertTrue(Capability.PLAY_REPORTING in source.capabilities)
    }
}
