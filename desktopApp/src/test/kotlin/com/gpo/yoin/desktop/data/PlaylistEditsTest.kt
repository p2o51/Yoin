package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.spotify.FakeSpotifyServer
import com.gpo.yoin.desktop.spotify.JdkSpotifyHttp
import com.gpo.yoin.desktop.spotify.SpotifyApi
import com.gpo.yoin.desktop.spotify.SpotifyAuthService
import com.gpo.yoin.desktop.spotify.SpotifyLibrary
import com.gpo.yoin.desktop.spotify.SpotifyTokens
import com.gpo.yoin.desktop.spotify.SpotifyTransport
import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Mac 0.8 WP12 on the services' side, against fake servers: playlists the user may edit ([LibraryItem.editable]),
 * rename, removing one row (the copy nearest it, Android's rule) and putting it back where it was, Subsonic share links
 * (createShare, a playlist shared as its songs, a refusing server asked once), and the public pages for Open in /
 * Copy link (open.spotify.com, music.apple.com catalog ids in the storefront).
 */
class PlaylistEditsTest {
    private val subsonic = FakeSubsonicServer()
    private val spotify = FakeSpotifyServer()

    @AfterTest
    fun tearDown() {
        subsonic.close()
        spotify.close()
    }

    private fun subsonicLibrary() = SubsonicLibrary(SubsonicClient(subsonic.url, "demo", "token", "salt"), "Navidrome · demo")

    private fun spotifyLibrary(): SpotifyLibrary {
        val http = JdkSpotifyHttp()
        return SpotifyLibrary(
            SpotifyApi(SpotifyTransport(http, SpotifyAuthService(http, spotify.base), SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, emptyList(), "c")), spotify.base),
            "Spotify · Test User",
        )
    }

    @Test
    fun should_findTheCopyNearestTheRow() {
        val ids = listOf("a", "b", "a", "c", "a")
        assertEquals(2, nearestIndexOf(ids, "a", 2))
        assertEquals(4, nearestIndexOf(ids, "a", 4))
        assertEquals(2, nearestIndexOf(ids, "a", 3), "the row moved: the nearest copy")
        assertEquals(-1, nearestIndexOf(ids, "z", 0))
    }

    // ------------------------------------------------------------------ Subsonic

    @Test
    fun should_markOnlyTheUsersOwnSubsonicPlaylistsEditable() = runBlocking {
        subsonic.playlists["pl-1"] = FakeSubsonicServer.Playlist("Mine", "demo")
        subsonic.playlists["pl-2"] = FakeSubsonicServer.Playlist("Shared by Mika", "mika")
        val lists = subsonicLibrary().playlists().associateBy { it.id }
        assertTrue(lists.getValue("pl-1").editable)
        assertFalse(lists.getValue("pl-2").editable)
        assertTrue(subsonicLibrary().playlist("pl-1").head.editable)
    }

    @Test
    fun should_renameASubsonicPlaylist() = runBlocking {
        subsonic.playlists["pl-1"] = FakeSubsonicServer.Playlist("Mine", "demo")
        subsonicLibrary().renamePlaylist("pl-1", "Night drives")
        assertEquals("Night drives", subsonic.playlists.getValue("pl-1").name)
        assertEquals("Night drives", subsonic.playlistWrites.single().name)
    }

    @Test
    fun should_removeOneRowAndPutItBackWhereItWas_onSubsonic() = runBlocking {
        val p = FakeSubsonicServer.Playlist("Mine", "demo").also { it.songs += listOf("s1", "s2", "s1", "s3") }
        subsonic.playlists["pl-1"] = p
        val lib = subsonicLibrary()
        // The page's row 2 is the second copy of s1: only that one goes.
        val at = lib.removePlaylistRow("pl-1", 2, "s1")
        assertEquals(2, at)
        assertEquals(listOf("s1", "s2", "s3"), p.songs.toList())
        // Undo: back at 2, the rest after it, in one updatePlaylist.
        lib.restorePlaylistRow("pl-1", "s1", at)
        assertEquals(listOf("s1", "s2", "s1", "s3"), p.songs.toList())
        val undo = subsonic.playlistWrites.last()
        assertEquals(listOf(2), undo.removedIndexes)
        assertEquals(listOf("s1", "s3"), undo.songs)
        // Already gone on the server: nothing is sent, nothing to undo.
        val before = subsonic.playlistWrites.size
        assertEquals(-1, lib.removePlaylistRow("pl-1", 1, "zz"))
        assertEquals(before, subsonic.playlistWrites.size)
    }

    @Test
    fun should_makeShareLinks_andStopAskingARefusingServer() = runBlocking {
        subsonic.playlists["pl-1"] = FakeSubsonicServer.Playlist("Mine", "demo").also { it.songs += listOf("s1", "s2") }
        val lib = subsonicLibrary()
        assertFalse(lib.canShareLink(ItemKind.ARTIST), "Subsonic shares no artists")
        assertNull(lib.webService(ItemKind.ALBUM, "al-1"), "no public page on a Subsonic server")
        assertEquals("${subsonic.url}/share/1", lib.createShareLink(ItemKind.SONG, "s1", "Song — Artist"))
        // A playlist the server won't share by its id goes as its songs (Android's fallback).
        subsonic.shareRefusedIds += "pl-1"
        assertEquals("${subsonic.url}/share/3", lib.createShareLink(ItemKind.PLAYLIST, "pl-1", "Mine"))
        assertEquals(listOf(listOf("s1"), listOf("pl-1"), listOf("s1", "s2")), subsonic.shareCalls.toList())
        // Sharing off: refused for good this session.
        subsonic.sharesOff = true
        assertFailsWith<LibraryException> { lib.createShareLink(ItemKind.ALBUM, "al-1", "Album") }
        assertFalse(lib.canShareLink(ItemKind.ALBUM))
        Unit
    }

    // ------------------------------------------------------------------ Spotify

    @Test
    fun should_renameAndEditOnlyTheUsersOwnSpotifyPlaylists() = runBlocking {
        val lib = spotifyLibrary()
        val lists = lib.playlists().associateBy { it.id }
        assertTrue(lists.getValue("pl-mine").editable)
        assertFalse(lists.getValue("pl-theirs").editable)
        lib.renamePlaylist("pl-mine", "Runs")
        assertEquals("Runs", spotify.playlists.getValue("pl-mine").name)
        assertEquals("""{"name":"Runs"}""", spotify.calls("playlists/pl-mine", "PUT").single().body)
    }

    @Test
    fun should_removeARowByItsPositionWithTheSnapshot_andPutItBack_onSpotify() = runBlocking {
        spotify.playlists.getValue("pl-mine").items += listOf("spotify:track:t11", "spotify:track:t12", "spotify:track:t11")
        val lib = spotifyLibrary()
        val page = lib.playlist("pl-mine")
        assertTrue(page.head.editable)
        assertEquals(3, page.tracks.size)
        val at = lib.removePlaylistRow("pl-mine", 2, page.tracks[2].track.id)
        assertEquals(2, at)
        assertEquals(listOf("spotify:track:t11", "spotify:track:t12"), spotify.playlists.getValue("pl-mine").items.toList(), "only the copy at row 2")
        val body = spotify.calls("playlists/pl-mine/items", "DELETE").single().body
        assertTrue(""""positions":[2]""" in body && """"snapshot_id":"s3"""" in body, body)
        lib.restorePlaylistRow("pl-mine", page.tracks[2].track.id, at)
        assertEquals(listOf("spotify:track:t11", "spotify:track:t12", "spotify:track:t11"), spotify.playlists.getValue("pl-mine").items.toList())
        assertTrue(""""position":2""" in spotify.calls("playlists/pl-mine/items", "POST").single().body)
    }

    @Test
    fun should_linkToOpenSpotify() = runBlocking {
        val lib = spotifyLibrary()
        assertEquals("https://open.spotify.com/album/alb1", lib.webUrl(ItemKind.ALBUM, "alb1"))
        assertEquals("https://open.spotify.com/track/t12", lib.webUrl(ItemKind.SONG, "spotify:track:t12"))
        assertEquals("https://open.spotify.com/playlist/pl-mine", lib.webUrl(ItemKind.PLAYLIST, "pl-mine"))
        assertEquals(WebService.SPOTIFY, lib.webService(ItemKind.ARTIST, "ar1"))
    }

    // ------------------------------------------------------------------ Apple Music

    private object Tokens : AppleMusicTokenSource {
        override suspend fun developerToken() = "dev"
        override suspend fun userToken() = "user"
    }

    private class Storefront(val code: Int = 200) : AppleMusicTransport {
        override suspend fun send(method: String, path: String, developerToken: String, userToken: String) =
            if (path == "/v1/me/storefront") AppleMusicReply(code, """{"data":[{"id":"jp","type":"storefronts"}]}""") else AppleMusicReply(404, "")
    }

    @Test
    fun should_linkCatalogIdsToMusicAppleCom_inTheUsersStorefront() = runBlocking {
        val am = AppleMusicLibrary(Tokens, transport = Storefront())
        assertEquals("https://music.apple.com/jp/album/1440833098", am.webUrl(ItemKind.ALBUM, "1440833098"))
        assertEquals("https://music.apple.com/jp/song/1440833102", am.webUrl(ItemKind.SONG, "1440833102"))
        assertEquals("https://music.apple.com/jp/playlist/pl.f4d106fed2bd41149aaacabb233eb5eb", am.webUrl(ItemKind.PLAYLIST, "pl.f4d106fed2bd41149aaacabb233eb5eb"))
        // Library ids have no public page; Apple Music playlists aren't edited here (Android: "Manage this in Apple Music").
        assertNull(am.webService(ItemKind.ALBUM, "l.AbCdEf"))
        assertNull(am.webUrl(ItemKind.PLAYLIST, "p.AbCdEf"))
        assertFalse(am.canShareLink(ItemKind.ALBUM))
        assertFailsWith<UnsupportedOperationException> { am.renamePlaylist("p.AbCdEf", "x") }
        Unit
    }
}
