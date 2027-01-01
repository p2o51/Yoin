package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.share.ShareSong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The look-ups as Swift gets them: what the app's HTTP answers comes to a code, a link or nothing, never an exception. */
class IosTideCodesTest {
    private val asked = mutableListOf<String>()
    private var enabled = true
    private var track: TideTrack? = null
    private var answer: (List<String>) -> TideCatalogReply? = { TideCatalogReply(200, """{"data":[]}""") }

    private val codes = IosTideCodes(
        get = { path, query, done ->
            asked += (path + query.keys).joinToString("/")
            answer(path)?.let(done)
        },
        storefront = { "jp" },
        enabled = { enabled },
        track = { _, done -> done(track) },
        timeoutMs = 8_000,
    )

    private fun song(id: String = "subsonic:7") =
        ShareSong(songId = id, title = "Glass Harbour", artist = "The Paper Lamps", coverArtUrl = null, durationMs = 200_000)

    private fun resource(id: String) =
        """{"id":"$id","attributes":{"name":"Glass Harbour","artistName":"The Paper Lamps","durationInMillis":200500}}"""

    private fun code(number: Long) = TideCodeContent(TideCodeKind.Song, number).id

    @Test
    fun should_knowAnAppleMusicSongsNumber_only() = runTest {
        assertEquals(code(1440316771), codes.known(song("applemusic:1440316771")))
        assertNull(codes.known(song("applemusic:library:i.abc")))
        assertNull(codes.known(song("spotify:1440316771")))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun should_findASong_andKeepTheAnswer() = runTest {
        answer = { TideCatalogReply(200, """{"results":{"songs":{"data":[${resource("4242")}]}}}""") }
        assertEquals(code(4242), codes.codeFor(song()))
        assertEquals(listOf("jp/search/term/types/limit"), asked)
        assertEquals(code(4242), codes.known(song()))
    }

    @Test
    fun should_takeTheIsrc_fromTheSongsService() = runTest {
        track = TideTrack(isrc = "JPAB02100001")
        answer = { TideCatalogReply(200, """{"data":[{"id":"5151","attributes":{"name":"Another name","isrc":"JPAB02100001"}}]}""") }
        assertEquals(code(5151), codes.codeFor(song()))
        assertEquals(listOf("jp/songs/filter[isrc]"), asked)
    }

    @Test
    fun should_beNothing_whenUnreached_refused_silent_orNoJson() = runTest {
        for (reply in listOf(TideCatalogReply(0), TideCatalogReply(429), TideCatalogReply(200, "<html>"), TideCatalogReply(200, "[]"), TideCatalogReply(200), null)) {
            answer = { reply }
            assertNull(codes.codeFor(song()))
            assertNull(codes.link(code(4242)))
        }
        answer = { TideCatalogReply(200, """{"results":{"songs":{"data":[${resource("4242")}]}}}""") }
        assertEquals(code(4242), codes.codeFor(song()), "none of those was an answer: asked again")
    }

    @Test
    fun should_linkTheReadersOwnCounterpart_elseTheStoreThatHasIt() = runTest {
        answer = { TideCatalogReply(200, """{"data":[${resource("77")}]}""") }
        assertEquals("https://music.apple.com/jp/song/77", codes.link(code(4242)))
        answer = { path -> if (path[0] == "tw") TideCatalogReply(200, """{"data":[${resource("4242")}]}""") else TideCatalogReply(404) }
        assertEquals("https://music.apple.com/tw/album/4242", codes.link(TideCodeContent(TideCodeKind.Album, 4242).id))
    }

    @Test
    fun should_sayWhatTheCodeNames_asAppleSaysIt() = runTest {
        answer = { TideCatalogReply(200, """{"data":[${resource("77")}]}""") }
        val found = codes.find(code(4242))
        assertEquals("https://music.apple.com/jp/song/77", found.link)
        assertTrue("\"artistName\":\"The Paper Lamps\"" in found.resource.orEmpty())
        assertFalse(found.unreached)
    }

    @Test
    fun should_tellNoStoreHasIt_fromNotReached() = runTest {
        answer = { TideCatalogReply(404) }
        assertFalse(codes.find(code(4242)).unreached)
        for (status in listOf(0, 429, 503)) {
            answer = { TideCatalogReply(status) }
            val missed = codes.find(code(4242))
            assertTrue(missed.unreached, "$status")
            assertNull(missed.link)
        }
        enabled = false
        assertFalse(codes.find(code(4242)).unreached, "off is an answer")
        assertFalse(codes.find(4242).unreached, "so is a code of no kind Yoin knows")
    }

    @Test
    fun should_openAndAskNothing_whenOff_orNoCodeYoinKnows() = runTest {
        assertNull(codes.link(4242))
        enabled = false
        assertNull(codes.link(code(4242)))
        assertNull(codes.codeFor(song()))
        assertTrue(asked.isEmpty())
    }
}
