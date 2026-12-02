package com.gpo.yoin.data.source.subsonic

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Lyrics
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.remote.Album as RemoteAlbum
import com.gpo.yoin.data.remote.AlbumList2Response
import com.gpo.yoin.data.remote.Artist as RemoteArtist
import com.gpo.yoin.data.remote.ArtistDetail as RemoteArtistDetail
import com.gpo.yoin.data.remote.ArtistIndex as RemoteArtistIndex
import com.gpo.yoin.data.remote.ArtistsResponse
import com.gpo.yoin.data.remote.LyricsList
import com.gpo.yoin.data.remote.OpenSubsonicExtension
import com.gpo.yoin.data.remote.Playlist as RemotePlaylist
import com.gpo.yoin.data.remote.PlaylistsResponse
import com.gpo.yoin.data.remote.RandomSongsResponse
import com.gpo.yoin.data.remote.SearchResult
import com.gpo.yoin.data.remote.ServerCredentials
import com.gpo.yoin.data.remote.Song as RemoteSong
import com.gpo.yoin.data.remote.StarredResponse
import com.gpo.yoin.data.remote.StructuredLyrics
import com.gpo.yoin.data.remote.SubsonicApi
import com.gpo.yoin.data.remote.SubsonicError
import com.gpo.yoin.data.remote.SubsonicResponse
import com.gpo.yoin.data.remote.SubsonicResponseBody
import com.gpo.yoin.data.remote.SyncedLine
import com.gpo.yoin.data.repository.SubsonicException
import com.gpo.yoin.data.source.PlayReport
import com.gpo.yoin.data.source.PlayReportRejectedException
import com.gpo.yoin.testutil.testTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class SubsonicMusicSourceTest {

    private val credentials = ServerCredentials(
        serverUrl = "https://music.example.com",
        username = "alice",
        password = "secret",
    )

    private val createdSources = mutableListOf<SubsonicMusicSource>()

    @After
    fun tearDown() {
        createdSources.forEach { it.dispose() }
        createdSources.clear()
    }

    private fun ok(body: SubsonicResponseBody = SubsonicResponseBody(status = "ok")) =
        SubsonicResponse(subsonicResponse = body)

    private fun failed(code: Int, message: String = "error $code") = SubsonicResponse(
        subsonicResponse = SubsonicResponseBody(
            status = "failed",
            error = SubsonicError(code = code, message = message),
        ),
    )

    private fun source(
        api: SubsonicApi = mockk(relaxed = true),
        creds: ServerCredentials = credentials,
        clock: () -> Long = { 1_000L },
    ): SubsonicMusicSource = SubsonicMusicSource(
        credentials = creds,
        apiFactory = { api },
        profileId = "p-sub",
        clock = clock,
    ).also { createdSources += it }

    // ── MusicPlayback ─────────────────────────────────────────────────

    @Test
    fun should_buildDirectStreamHandleAndRejectForeignProvider_when_handleForIsCalled() = runTest {
        val src = source()
        val handle = src.playback().handleFor(testTrack(id = MediaId.subsonic("song-42")))

        assertTrue(handle is PlaybackHandle.DirectStream)
        val uri = (handle as PlaybackHandle.DirectStream).uri
        assertTrue(uri.startsWith("https://music.example.com/rest/stream"))
        assertTrue(uri.contains("id=song-42"))
        assertEquals(src.buildStreamUrl("song-42").substringBefore("&s="), uri.substringBefore("&s="))

        try {
            src.playback().handleFor(testTrack(id = MediaId.spotify("sp-1")))
            fail("Expected IllegalArgumentException for non-Subsonic track")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun should_scrobbleNowPlayingAndInvalidateRecentCache_when_reportNowPlayingRuns() = runTest {
        var recentCalls = 0
        val api = mockk<SubsonicApi>(relaxed = true) {
            coEvery { getAlbumList2("recent", 20, 0) } coAnswers {
                recentCalls++
                ok(SubsonicResponseBody("ok", albumList2 = AlbumList2Response(listOf(RemoteAlbum("al1", "A")))))
            }
            coEvery { scrobble(listOf("s1"), null, false) } returns ok()
        }
        val src = source(api)

        src.library().getRecentlyPlayedAlbums(20)
        assertEquals(1, recentCalls)
        // Cached before now-playing report.
        src.library().getRecentlyPlayedAlbums(20)
        assertEquals(1, recentCalls)

        val result = src.playback().reportNowPlaying(MediaId.subsonic("s1"))
        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { api.scrobble(id = listOf("s1"), time = null, submission = false) }

        // Recent cache was invalidated so the next read hits the server again.
        src.library().getRecentlyPlayedAlbums(20)
        assertEquals(2, recentCalls)
    }

    @Test
    fun should_submitPlaysAndInvalidateRecentAndFrequentCaches_when_scrobbleSucceeds() = runTest {
        var recentCalls = 0
        var frequentCalls = 0
        val api = mockk<SubsonicApi>(relaxed = true) {
            coEvery { getAlbumList2("recent", 10, 0) } coAnswers {
                recentCalls++
                ok(SubsonicResponseBody("ok", albumList2 = AlbumList2Response()))
            }
            coEvery { getAlbumList2("frequent", 10, 0) } coAnswers {
                frequentCalls++
                ok(SubsonicResponseBody("ok", albumList2 = AlbumList2Response()))
            }
            coEvery { scrobble(listOf("s1", "s2"), listOf(100L, 200L), true) } returns ok()
        }
        val src = source(api)

        src.library().getAlbumList("recent", 10, 0)
        src.library().getAlbumList("frequent", 10, 0)

        val res = src.playback().submitPlays(
            listOf(
                PlayReport(MediaId.subsonic("s1"), 100L),
                PlayReport(MediaId.subsonic("s2"), 200L),
            ),
        )
        assertTrue(res.isSuccess)
        coVerify(exactly = 1) {
            api.scrobble(id = listOf("s1", "s2"), time = listOf(100L, 200L), submission = true)
        }

        src.library().getAlbumList("recent", 10, 0)
        src.library().getAlbumList("frequent", 10, 0)
        assertEquals(2, recentCalls)
        assertEquals(2, frequentCalls)
    }

    @Test
    fun should_classifySubsonicError10And70AsRejectedAndOthersAsRetryable_when_submitPlaysFails() = runTest {
        val api = mockk<SubsonicApi>(relaxed = true)
        val src = source(api)
        val plays = listOf(PlayReport(MediaId.subsonic("s1"), 1_000L))

        coEvery { api.scrobble(any(), any(), true) } returns failed(10, "Missing required param")
        val err10 = src.playback().submitPlays(plays).exceptionOrNull()
        assertTrue("code 10 must be PlayReportRejectedException", err10 is PlayReportRejectedException)

        coEvery { api.scrobble(any(), any(), true) } returns failed(70, "Song not found")
        val err70 = src.playback().submitPlays(plays).exceptionOrNull()
        assertTrue("code 70 must be PlayReportRejectedException", err70 is PlayReportRejectedException)

        coEvery { api.scrobble(any(), any(), true) } returns failed(50, "Server hiccup")
        val err50 = src.playback().submitPlays(plays).exceptionOrNull()
        assertTrue("code 50 must remain retryable SubsonicException", err50 is SubsonicException)
        assertFalse(err50 is PlayReportRejectedException)

        coEvery { api.scrobble(any(), any(), true) } throws IOException("offline")
        val ioErr = src.playback().submitPlays(plays).exceptionOrNull()
        assertTrue(ioErr is IOException)
    }

    @Test
    fun should_cachePlaybackReportSupportForServerRepliesButRetryAfterOfflineError_when_checkingExtension() = runTest {
        // 1. Supported extension is cached across calls.
        val apiSupported = mockk<SubsonicApi> {
            coEvery { getOpenSubsonicExtensions() } returns ok(
                SubsonicResponseBody(
                    status = "ok",
                    openSubsonicExtensions = listOf(OpenSubsonicExtension("playbackReport", listOf(1))),
                ),
            )
        }
        val supportedSrc = source(apiSupported)
        assertTrue(supportedSrc.playback().supportsPlaybackStateReport())
        assertTrue(supportedSrc.playback().supportsPlaybackStateReport())
        coVerify(exactly = 1) { apiSupported.getOpenSubsonicExtensions() }

        // 2. Subsonic error (plain Subsonic without extension) is cached as false.
        val apiPlain = mockk<SubsonicApi> {
            coEvery { getOpenSubsonicExtensions() } returns failed(0, "Not implemented")
        }
        val plainSrc = source(apiPlain)
        assertFalse(plainSrc.playback().supportsPlaybackStateReport())
        assertFalse(plainSrc.playback().supportsPlaybackStateReport())
        coVerify(exactly = 1) { apiPlain.getOpenSubsonicExtensions() }

        // 3. HTTP 404 is cached as false.
        val http404 = HttpException(Response.error<Any>(404, "not found".toResponseBody("text/plain".toMediaType())))
        val api404 = mockk<SubsonicApi> {
            coEvery { getOpenSubsonicExtensions() } throws http404
        }
        val src404 = source(api404)
        assertFalse(src404.playback().supportsPlaybackStateReport())
        assertFalse(src404.playback().supportsPlaybackStateReport())
        coVerify(exactly = 1) { api404.getOpenSubsonicExtensions() }

        // 4. Offline IOException propagates and is NOT cached, so a retry succeeds.
        var failFirst = true
        val apiFlaky = mockk<SubsonicApi> {
            coEvery { getOpenSubsonicExtensions() } coAnswers {
                if (failFirst) {
                    failFirst = false
                    throw IOException("offline")
                }
                ok(
                    SubsonicResponseBody(
                        status = "ok",
                        openSubsonicExtensions = listOf(OpenSubsonicExtension("playbackReport", listOf(1))),
                    ),
                )
            }
        }
        val flakySrc = source(apiFlaky)
        try {
            flakySrc.playback().supportsPlaybackStateReport()
            fail("Expected IOException when offline")
        } catch (_: IOException) {
            // Expected.
        }
        assertTrue(flakySrc.playback().supportsPlaybackStateReport())
        coVerify(exactly = 2) { apiFlaky.getOpenSubsonicExtensions() }
    }

    @Test
    fun should_clampNegativePositionAndIgnoreScrobble_when_reportPlaybackStateRuns() = runTest {
        val api = mockk<SubsonicApi> {
            coEvery { reportPlayback(any(), any(), any(), any(), any()) } returns ok()
        }
        val src = source(api)

        val res = src.playback().reportPlaybackState(
            trackId = MediaId.subsonic("s9"),
            state = "playing",
            positionMs = -250L,
        )
        assertTrue(res.isSuccess)
        coVerify(exactly = 1) {
            api.reportPlayback(
                mediaId = "s9",
                mediaType = "song",
                positionMs = 0L,
                state = "playing",
                ignoreScrobble = true,
            )
        }
    }

    // ── Library, Metadata & WriteActions ──────────────────────────────

    @Test
    fun should_mapLibraryReadsAndBypassCacheOnlyForRandomAlbums_when_queryingLibrary() = runTest {
        var randomCalls = 0
        val api = mockk<SubsonicApi> {
            coEvery { ping() } returns ok()
            coEvery { getAlbum("al1") } returns ok(
                SubsonicResponseBody("ok", album = RemoteAlbum("al1", "OK Computer", artist = "Radiohead")),
            )
            coEvery { getArtist("ar1") } returns ok(
                SubsonicResponseBody("ok", artist = RemoteArtistDetail("ar1", "Radiohead", albumCount = 9)),
            )
            coEvery { getPlaylist("pl1") } returns ok(
                SubsonicResponseBody("ok", playlist = RemotePlaylist("pl1", "Favorites", owner = "alice")),
            )
            coEvery { getPlaylists(null) } returns ok(
                SubsonicResponseBody("ok", playlists = PlaylistsResponse(listOf(RemotePlaylist("pl1", "Favorites", owner = "alice")))),
            )
            coEvery { getArtists() } returns ok(
                SubsonicResponseBody("ok", artists = ArtistsResponse(listOf(RemoteArtistIndex("R", listOf(RemoteArtist("ar1", "Radiohead")))))),
            )
            coEvery { getStarred2() } returns ok(
                SubsonicResponseBody("ok", starred2 = StarredResponse(song = listOf(RemoteSong("s1", title = "Airbag")))),
            )
            coEvery { getRandomSongs(5) } returns ok(
                SubsonicResponseBody("ok", randomSongs = RandomSongsResponse(listOf(RemoteSong("s2", title = "Lucky")))),
            )
            coEvery { search3("radio") } returns ok(
                SubsonicResponseBody(
                    "ok",
                    searchResult3 = SearchResult(
                        artist = listOf(RemoteArtist("ar1", "Radiohead")),
                        album = listOf(RemoteAlbum("al1", "OK Computer")),
                        song = listOf(RemoteSong("s1", title = "Airbag")),
                    ),
                ),
            )
            coEvery { getAlbumList2("random", 10, 0) } coAnswers {
                randomCalls++
                ok(SubsonicResponseBody("ok", albumList2 = AlbumList2Response(listOf(RemoteAlbum("r$randomCalls", "R")))))
            }
        }
        val src = source(api)

        assertTrue(src.library().ping())
        assertEquals("OK Computer", src.library().getAlbum(MediaId.subsonic("al1"))?.name)
        assertEquals("Radiohead", src.library().getArtist(MediaId.subsonic("ar1"))?.name)
        assertEquals("Favorites", src.library().getPlaylist(MediaId.subsonic("pl1"))?.name)
        assertEquals(1, src.library().getPlaylists().size)
        assertEquals(1, src.library().getArtists().size)
        assertEquals("Airbag", src.library().getStarred().tracks.single().title)
        assertEquals("Lucky", src.library().getRandomSongs(5).single().title)

        val search = src.library().search("radio")
        assertEquals(1, search.artists.size)
        assertEquals(1, search.albums.size)
        assertEquals(1, search.tracks.size)

        // Random album lists are never cached.
        assertEquals("r1", src.library().getAlbumList("random", 10, 0).single().id.rawId)
        assertEquals("r2", src.library().getAlbumList("random", 10, 0).single().id.rawId)
    }

    @Test
    fun should_fetchLyricsAndResolveSongLinks_when_queryingMetadata() = runTest {
        val api = mockk<SubsonicApi> {
            coEvery { getLyricsBySongId("s1") } returns ok(
                SubsonicResponseBody(
                    "ok",
                    lyricsList = LyricsList(
                        structuredLyrics = listOf(
                            StructuredLyrics(
                                lang = "eng",
                                synced = true,
                                line = listOf(SyncedLine(1_000L, "In the next world war")),
                            ),
                        ),
                    ),
                ),
            )
            coEvery { getSong("s1") } returns ok(
                SubsonicResponseBody(
                    "ok",
                    song = RemoteSong("s1", title = "Airbag", albumId = "al1", artistId = "ar1"),
                ),
            )
        }
        val src = source(api)

        val lyrics = src.metadata().getLyrics(MediaId.subsonic("s1")) as? Lyrics.Synced
        assertNotNull(lyrics)
        assertEquals("In the next world war", lyrics!!.lines.single().text)

        val links = src.metadata().songLinks(MediaId.subsonic("s1"))
        assertEquals(MediaId.subsonic("al1"), links?.albumId)
        assertEquals(MediaId.subsonic("ar1"), links?.artistId)
    }

    @Test
    fun should_clampRatingsStarUnstarAndManagePlaylists_when_runningWriteActions() = runTest {
        val api = mockk<SubsonicApi>(relaxed = true) {
            coEvery { star(id = "s1") } returns ok()
            coEvery { unstar(id = "s1") } returns ok()
            coEvery { star(artistId = "ar1") } returns ok()
            coEvery { unstar(artistId = "ar1") } returns ok()
            coEvery { setRating("s1", any()) } returns ok()
            coEvery { createPlaylist("Road Trip") } returns ok(
                SubsonicResponseBody("ok", playlist = RemotePlaylist("pl-new", "Road Trip", owner = "alice")),
            )
            coEvery { createPlaylist("Empty Reply") } returns ok(SubsonicResponseBody("ok", playlist = null))
            coEvery { updatePlaylist(playlistId = "pl-new", comment = "Highway jams") } returns ok()
            coEvery { updatePlaylist(playlistId = "pl-new", name = "Renamed", comment = "New desc") } returns ok()
            coEvery { updatePlaylist(playlistId = "pl-new", songIdToAdd = listOf("s1", "s2")) } returns ok()
            coEvery { deletePlaylist("pl-new") } returns ok()
        }
        val src = source(api)

        assertTrue(src.writeActions().setFavorite(MediaId.subsonic("s1"), true).isSuccess)
        assertTrue(src.writeActions().setFavorite(MediaId.subsonic("s1"), false).isSuccess)
        assertTrue(src.writeActions().setArtistFollowed(MediaId.subsonic("ar1"), true).isSuccess)
        assertTrue(src.writeActions().setArtistFollowed(MediaId.subsonic("ar1"), false).isSuccess)

        // Rating is clamped to [0, 5].
        assertTrue(src.writeActions().setRating(MediaId.subsonic("s1"), 9).isSuccess)
        assertTrue(src.writeActions().setRating(MediaId.subsonic("s1"), -3).isSuccess)
        coVerify(exactly = 1) { api.setRating("s1", 5) }
        coVerify(exactly = 1) { api.setRating("s1", 0) }

        // Playlist creation follows up with comment when description is non-blank.
        val created = src.writeActions().createPlaylist("Road Trip", "Highway jams")
        assertEquals("pl-new", created.getOrThrow().id.rawId)
        coVerify(exactly = 1) { api.updatePlaylist(playlistId = "pl-new", comment = "Highway jams") }

        // Missing playlist object in createPlaylist response surfaces failure.
        assertTrue(src.writeActions().createPlaylist("Empty Reply", null).isFailure)

        assertTrue(src.writeActions().renamePlaylist(MediaId.subsonic("pl-new"), "Renamed", "New desc").isSuccess)
        // Adding empty list skips network call.
        assertNull(src.writeActions().addTracksToPlaylist(MediaId.subsonic("pl-new"), emptyList()).getOrThrow())
        coVerify(exactly = 0) { api.updatePlaylist(playlistId = "pl-new", songIdToAdd = any()) }
        assertNull(
            src.writeActions().addTracksToPlaylist(
                MediaId.subsonic("pl-new"),
                listOf(MediaId.subsonic("s1"), MediaId.subsonic("s2")),
            ).getOrThrow(),
        )
        assertTrue(src.writeActions().deletePlaylist(MediaId.subsonic("pl-new")).isSuccess)
    }

    @Test
    fun should_primeWarmSlicesResolveCoversAndCheckHelpers_when_calledOnSource() = runTest {
        val api = mockk<SubsonicApi> {
            coEvery { getAlbumList2("recent", 20, 0) } throws IOException("first call failed")
            coEvery { getArtists() } returns ok(
                SubsonicResponseBody("ok", artists = ArtistsResponse(listOf(RemoteArtistIndex("A", listOf(RemoteArtist("ar1", "A")))))),
            )
        }
        val src = source(api)

        // prime() swallows failures from one slice and still warms the other into readCache.
        src.prime()
        assertEquals(1, src.library().getArtists().size)
        coVerify(exactly = 1) { api.getArtists() }

        // invalidateReadCache forces a re-fetch.
        src.invalidateReadCache()
        src.library().getArtists()
        coVerify(exactly = 2) { api.getArtists() }

        // Cover URL resolution handles both external URLs and Subsonic source-relative ids.
        assertEquals("https://cdn.example/a.jpg", src.resolveCoverUrl(CoverRef.Url("https://cdn.example/a.jpg"), 300))
        val relativeUrl = src.resolveCoverUrl(CoverRef.SourceRelative("cov-9"), 300)
        assertNotNull(relativeUrl)
        assertTrue(relativeUrl!!.startsWith("https://music.example.com/rest/getCoverArt"))
        assertTrue(relativeUrl.contains("id=cov-9"))
        assertTrue(relativeUrl.contains("size=300"))
        assertTrue(src.buildCoverArtUrl("cov-9", 200).contains("size=200"))

        assertTrue(src.isConfigured)
        val unconfigured = source(creds = credentials.copy(serverUrl = "   "))
        assertFalse(unconfigured.isConfigured)

        val fromCreds = SubsonicMusicSource.fromProfileCredentials(
            ProfileCredentials.Subsonic("https://srv.example", "bob", "pw"),
        ).also { createdSources += it }
        assertEquals("https://srv.example", fromCreds.rawCredentials.serverUrl)
        assertEquals(0, SubsonicMusicSource.toServerRating(-2f))
        assertEquals(4, SubsonicMusicSource.toServerRating(3.6f))
        assertEquals(5, SubsonicMusicSource.toServerRating(9.9f))
    }
}
