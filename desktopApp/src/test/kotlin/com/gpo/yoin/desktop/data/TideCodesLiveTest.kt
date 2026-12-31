package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.share.ShareSong
import com.gpo.yoin.shared.tidecode.SongTideCodes
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.tidecode.TideCodePages
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.measureTimedValue
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue

/**
 * Yoin's token service and Apple's public catalogue themselves, asked with the desktop's HTTP client. Only with
 * YOIN_TIDECODE_LIVE=1 in the environment. It says each request's host, status and time, never the token.
 */
class TideCodesLiveTest {
    private var requests = 0

    private val http = JdkCatalogHttp().let { jdk ->
        CatalogHttp { url, bearer ->
            check(++requests <= MOST_REQUESTS) { "Too many requests" }
            val (reply, time) = measureTimedValue { runCatching { jdk.get(url, bearer) } }
            println("live ${URI.create(url).host}: ${reply.fold({ it.status }, { it.javaClass.simpleName })} in ${time.inWholeMilliseconds} ms")
            reply.getOrThrow()
        }
    }

    @Test
    fun findAWellKnownSongAndAlbum() = runBlocking {
        assumeTrue(System.getenv("YOIN_TIDECODE_LIVE") == "1")
        val catalog = PublicAppleMusicCatalog(http)
        val codes = SongTideCodes(catalog, storefront = { "us" }, ownNumber = { null }, track = { null })
        val song = codes.codeFor(ShareSong("live", "Blinding Lights", "The Weeknd", coverArtUrl = null, albumName = "After Hours", durationMs = 200_000))
        val read = song?.let(TideCodeContent::read)
        println("live song: ${read?.kind} ${read?.number}")

        // The album of the golden list (shared/src/commonTest/resources/golden/tide-code-content.json).
        val album = TideCodePages(catalog, storefront = { "us" }).find(TideCodeContent(TideCodeKind.Album, 1440315799))
        println("live album: ${album?.link?.id} ${album?.title} / ${album?.artist}")

        assertEquals(TideCodeKind.Song, assertNotNull(read).kind)
        assertEquals("1440315799", assertNotNull(album).link.id)
    }

    private companion object {
        const val MOST_REQUESTS = 6
    }
}
