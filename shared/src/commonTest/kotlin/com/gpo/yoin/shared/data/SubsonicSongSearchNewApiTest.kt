package com.gpo.yoin.shared.data

import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** `search3` for songs only, a page at a time (the desktop Library's Songs filter). */
class SubsonicSongSearchNewApiTest {
    @Test
    fun should_askForSongsOnlyFromTheOffset_when_searchSongs() = runTest {
        val asked = mutableListOf<Url>()
        val engine = MockEngine { request ->
            asked += request.url
            respond(SubsonicFixtures.search3, headers = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8"))
        }
        val songs = SubsonicClient("https://music.example.com/", "alice", "sesame", "c19b2d", engine).searchSongs("bohemian", songCount = 200, songOffset = 400)
        val url = asked.single()
        assertEquals("bohemian", url.parameters["query"])
        assertEquals("0", url.parameters["artistCount"])
        assertEquals("0", url.parameters["albumCount"])
        assertEquals("200", url.parameters["songCount"])
        assertEquals("400", url.parameters["songOffset"])
        assertEquals("Bohemian Rhapsody", songs.single().title)
    }
}
