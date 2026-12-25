package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

/** A server that is down, or no longer takes the sign-in, has not said a song has no lyrics; one that refuses has. */
class SubsonicLyricsDownTest {
    private val song = TrackItem(DesktopTrack("s1", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono"))

    private fun answering(status: Int, body: String, block: suspend (MusicLibrary) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        val library = SubsonicLibrary(SubsonicClient("http://127.0.0.1:${server.address.port}", "demo", "token", "salt"), "Demo")
        try {
            runBlocking { block(library) }
        } finally {
            library.close()
            server.stop(0)
        }
    }

    @Test
    fun aProxyInFrontOfADownServerIsNoAnswer() = answering(502, "<html>Bad gateway</html>") {
        assertFailsWith<LibraryException> { it.lyrics(song) }
    }

    @Test
    fun aSignInItNoLongerTakesIsNoAnswer() = answering(200, """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":40,"message":"Wrong username or password"}}}""") {
        assertFailsWith<LibraryException> { it.lyrics(song) }
    }

    @Test
    fun aRefusalMeansNone() = answering(200, """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":70,"message":"no lyrics"}}}""") {
        assertNull(it.lyrics(song))
    }
}
