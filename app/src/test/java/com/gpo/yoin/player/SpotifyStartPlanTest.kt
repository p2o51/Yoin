package com.gpo.yoin.player

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.spotify.SpotifyDevice
import com.gpo.yoin.data.source.spotify.SpotifyPlaybackStateResponse
import com.gpo.yoin.data.source.spotify.pickLocalSpotifyDevice
import com.gpo.yoin.data.source.spotify.connectState
import com.gpo.yoin.data.source.spotify.startPlaybackBody
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyStartPlanTest {

    private fun track(rawId: String, provider: String = MediaId.PROVIDER_SPOTIFY) = Track(
        id = MediaId(provider, rawId),
        title = rawId,
        artist = null,
        artistId = null,
        album = null,
        albumId = null,
        coverArt = null,
        durationSec = null,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    private val album = ActivityContext.Album(albumId = "spotify:al1", albumName = "Album")
    private val playlist = ActivityContext.Playlist(playlistId = "spotify:pl1", playlistName = "Playlist")
    private val tracks = (1..6).map { track("t$it") }

    private fun attempts(
        context: ActivityContext,
        list: List<Track> = tracks,
        start: Int,
        shuffled: Boolean = false,
        playlistOffset: (MediaId, Int) -> Int? = { _, _ -> null },
    ) = spotifyStartAttempts(context, list, start, shuffled, playlistOffset)

    @Test
    fun should_startTheAlbumAtTheTappedTracksUri_when_aTrackIsTappedInAnAlbum() {
        val result = attempts(album, start = 3)

        assertEquals(
            SpotifyStartAttempt.Context(contextUri = "spotify:album:al1", offsetUri = "spotify:track:t4"),
            result.first(),
        )
    }

    @Test
    fun should_neverUseAPositionForAnAlbum_when_theListIsShuffled() {
        val shuffled = tracks.reversed()

        val result = attempts(album, list = shuffled, start = 0, shuffled = true)

        assertEquals(
            SpotifyStartAttempt.Context(contextUri = "spotify:album:al1", offsetUri = "spotify:track:t6"),
            result.first(),
        )
    }

    @Test
    fun should_useTheProvenRawOffset_when_aPlaylistTrackIsTapped() {
        val result = attempts(playlist, start = 2, playlistOffset = { _, visible -> visible + 5 })

        assertEquals(
            SpotifyStartAttempt.Context(contextUri = "spotify:playlist:pl1", offsetPosition = 7),
            result.first(),
        )
    }

    @Test
    fun should_fallBackToTheUri_when_thePlaylistOffsetIsUnknownOrTheListIsShuffled() {
        val unknown = attempts(playlist, start = 2)
        val shuffled = attempts(playlist, start = 2, shuffled = true, playlistOffset = { _, _ -> 9 })

        val expected = SpotifyStartAttempt.Context(contextUri = "spotify:playlist:pl1", offsetUri = "spotify:track:t3")
        assertEquals(expected, unknown.first())
        assertEquals(expected, shuffled.first())
    }

    @Test
    fun should_leaveAppRemoteTheAlbumOrPlaylist_when_theStartHasOne() {
        assertEquals("spotify:album:al1", attempts(album, start = 3).remoteContext()?.contextUri)
        assertEquals("spotify:playlist:pl1", attempts(playlist, start = 2, shuffled = true).remoteContext()?.contextUri)
    }

    @Test
    fun should_leaveAppRemoteTheSongAlone_when_theStartIsLikedSongsOrAPlainList() {
        assertNull(attempts(ActivityContext.LikedSongs(), start = 1).remoteContext())
        assertNull(attempts(ActivityContext.None, start = 1).remoteContext())
    }

    @Test
    fun should_startTheSecondCopy_when_aPlaylistHasTheSongTwiceAndTheSecondIsTapped() = runTest {
        // [A, B, A, C]: the second A is raw offset 2; by uri App Remote found the first, then played B.
        val a = track("a")
        val list = listOf(a, track("b"), a, track("c"))
        val lookedUp = mutableListOf<String>()

        val start = attempts(playlist, list = list, start = 2, playlistOffset = { _, visible -> visible })
            .remoteContext()!!
            .remoteStart { _, uri -> lookedUp += uri; 0 }

        assertEquals(SpotifyRemoteContextStart("spotify:playlist:pl1", 2), start)
        assertEquals(emptyList<String>(), lookedUp)
    }

    @Test
    fun should_findTheSongsEntryByUri_when_noPositionIsKnown() = runTest {
        val start = attempts(album, start = 3).remoteContext()!!
            .remoteStart { contextUri, uri -> if (contextUri == "spotify:album:al1" && uri == "spotify:track:t4") 5 else null }

        assertEquals(SpotifyRemoteContextStart("spotify:album:al1", 5), start)
    }

    @Test
    fun should_leaveNoStart_when_theSongIsNotInTheContext() = runTest {
        assertNull(attempts(album, start = 3).remoteContext()!!.remoteStart { _, _ -> null })
    }

    @Test
    fun should_tryLikedSongsThenThePlainList_when_playingFromLikedSongs() {
        val result = attempts(ActivityContext.LikedSongs(), start = 1)

        assertEquals(SpotifyStartAttempt.LikedSongs(offsetUri = "spotify:track:t2"), result[0])
        assertEquals(SpotifyStartAttempt.Tracks(uris = tracks.map { "spotify:track:${it.id.rawId}" }, offsetPosition = 1), result[1])
    }

    @Test
    fun should_startLikedSongsAtTheTappedSong_when_aSpotifySongsRowHandsOverItsWindow() {
        // Library Songs on Spotify is Liked Songs, cut to the start window around the row.
        val liked = (0 until 300).map { track("x$it") }
        val window = startWindowQueue(liked, startIndex = 150)

        val result = attempts(ActivityContext.LikedSongs(), list = window.tracks, start = window.startIndex)

        // The collection itself first, at the tapped song; the window's uris only if that fails.
        assertEquals(SpotifyStartAttempt.LikedSongs(offsetUri = "spotify:track:x150"), result[0])
        val fallback = result[1] as SpotifyStartAttempt.Tracks
        assertEquals((130 until 230).map { "spotify:track:x$it" }, fallback.uris)
        assertEquals("spotify:track:x150", fallback.uris[fallback.offsetPosition])
        assertEquals(2, result.size)
    }

    @Test
    fun should_useAppRemoteWithoutHttp_when_aBareSingleTrackIsTapped() {
        assertTrue(attempts(ActivityContext.None, list = tracks.take(1), start = 0).isEmpty())
        assertEquals(2, attempts(album, list = tracks.take(1), start = 0).size)
    }

    @Test
    fun should_playThePlainListWithoutTouchingTheQueue_when_thereIsNoContext() {
        val result = attempts(ActivityContext.None, start = 4)

        assertEquals(listOf(SpotifyStartAttempt.Tracks(uris = tracks.map { "spotify:track:${it.id.rawId}" }, offsetPosition = 4)), result)
    }

    @Test
    fun should_playThePlainList_when_playingFromAnArtist() {
        // Spotify's artist context is its own order (artist radio); Yoin's queue is the artist page's list.
        val artist = ActivityContext.Artist(artistId = "spotify:ar1", artistName = "Artist")

        val result = attempts(artist, start = 0)

        val uris = tracks.map { "spotify:track:${it.id.rawId}" }
        assertEquals(listOf(SpotifyStartAttempt.Tracks(uris = uris, offsetPosition = 0)), result)
    }

    @Test
    fun should_windowALongListAroundTheStart_when_itExceedsTheUriLimit() {
        val long = (0 until 250).map { track("x$it") }

        val result = attempts(ActivityContext.None, list = long, start = 120).single() as SpotifyStartAttempt.Tracks

        assertEquals(SPOTIFY_START_MAX_URIS, result.uris.size)
        assertEquals("spotify:track:x100", result.uris.first())
        assertEquals("spotify:track:x120", result.uris[result.offsetPosition])
    }

    @Test
    fun should_returnNothing_when_theStartTrackIsNotASpotifyTrack() {
        val mixed = listOf(track("s1", provider = MediaId.PROVIDER_SUBSONIC))

        assertTrue(attempts(album, list = mixed, start = 0).isEmpty())
    }

    @Test
    fun should_nameTheStartTrackByUri_when_buildingAContextBody() {
        val body = startPlaybackBody(
            contextUri = "spotify:album:al1",
            uris = null,
            offsetPosition = null,
            offsetUri = "spotify:track:t4",
        )

        assertEquals("""{"context_uri":"spotify:album:al1","offset":{"uri":"spotify:track:t4"}}""", body)
    }

    @Test
    fun should_startInsideTheSong_when_buildingABodyWithAPlaceInIt() {
        val body = startPlaybackBody(contextUri = null, uris = listOf("spotify:track:a"), offsetPosition = 0, offsetUri = null, positionMs = 120_000L)

        assertEquals("""{"uris":["spotify:track:a"],"offset":{"position":0},"position_ms":120000}""", body)
    }

    @Test
    fun should_sendAUrisListWithAPosition_when_buildingAPlainListBody() {
        val body = startPlaybackBody(
            contextUri = null,
            uris = listOf("spotify:track:a", "spotify:track:b"),
            offsetPosition = 1,
            offsetUri = null,
        )

        assertEquals("""{"uris":["spotify:track:a","spotify:track:b"],"offset":{"position":1}}""", body)
    }

    @Test
    fun should_pickThisPhonesDevice_when_anotherDeviceIsActive() {
        val devices = listOf(
            SpotifyDevice(id = "fold", name = "SM-F971Q", type = "Smartphone", isActive = true),
            SpotifyDevice(id = "tab", name = "Pixel Tablet", type = "Tablet"),
        )

        assertEquals("tab", pickLocalSpotifyDevice(devices, listOf("", "Pixel Tablet"))?.id)
    }

    @Test
    fun should_preferTheUserSetNameAndIgnoreDevicesWithoutAnId_when_matching() {
        val devices = listOf(
            SpotifyDevice(id = null, name = "Gpo's Tablet", type = "Tablet"),
            SpotifyDevice(id = "named", name = "gpo's tablet", type = "Tablet"),
        )

        assertEquals("named", pickLocalSpotifyDevice(devices, listOf("Gpo's Tablet", "Pixel Tablet"))?.id)
        assertNull(pickLocalSpotifyDevice(devices, listOf("Pixel 9")))
    }

    @Test
    fun should_tellThisPhoneFromAnotherDevice_when_spotifysPlaybackStateIsRead() {
        val speaker = SpotifyDevice(id = "s", name = "Living Room", type = "Speaker", isActive = true)
        val tablet = SpotifyDevice(id = "t", name = "Pixel Tablet", type = "Tablet", isActive = true)
        val here = listOf("Gpo's Tablet", "Pixel Tablet")

        val elsewhere = connectState(SpotifyPlaybackStateResponse(speaker, isPlaying = true, progressMs = 42L), here)
        assertEquals("s", elsewhere?.deviceId)
        assertEquals("Living Room", elsewhere?.deviceName)
        assertEquals(42L, elsewhere?.progressMs)
        assertTrue(elsewhere?.playsElsewhere == true)
        assertEquals(false, connectState(SpotifyPlaybackStateResponse(speaker, isPlaying = false), here)?.playsElsewhere)
        assertEquals(true, connectState(SpotifyPlaybackStateResponse(tablet, isPlaying = true), here)?.isThisDevice)
        assertNull(connectState(null, here))
    }
}
