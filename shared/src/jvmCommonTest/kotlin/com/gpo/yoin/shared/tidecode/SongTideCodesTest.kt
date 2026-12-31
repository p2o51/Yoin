package com.gpo.yoin.shared.tidecode

import com.gpo.yoin.shared.share.ShareSong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** What the catalogue's songs are read as, and a look-up that is too slow (the rest: Android's ShareTideCodesTest, on the same code). */
class SongTideCodesTest {
    private val song = ShareSong(songId = "x:7", title = "Glass Harbour", artist = "The Paper Lamps", coverArtUrl = null, durationMs = 200_000)

    private fun found(vararg songs: String): JsonObject =
        Json.parseToJsonElement("""{"results":{"songs":{"data":[${songs.joinToString()}]}}}""").jsonObject

    private fun resource(id: String, more: String) =
        """{"id":"$id","type":"songs","attributes":{"name":"Glass Harbour","artistName":"The Paper Lamps","durationInMillis":200500,"url":"https://music.apple.com/x"$more}}"""

    private fun codes(track: TideTrack? = null, timeoutMs: Long = 5_000, catalog: TideCatalog) =
        SongTideCodes(catalog, storefront = { "us" }, ownNumber = { null }, track = { track }, timeoutMs = timeoutMs)

    private fun id(number: Long) = TideCodeContent(TideCodeKind.Song, number).id

    @Test
    fun should_passOverASongAppleLists_butDoesNotPlay() = runBlocking {
        val codes = codes { _, _ -> found(resource("5", ""), resource("60", ""","playParams":{"id":"60"}""")) }
        assertEquals(id(60), codes.codeFor(song))
    }

    @Test
    fun should_takeTheVersionTheServiceSaysItIs() = runBlocking {
        val both = TideCatalog { _, _ ->
            found(resource("1", ""","playParams":{}"""), resource("2", ""","contentRating":"explicit","playParams":{}"""))
        }
        assertEquals(id(1), codes(TideTrack(explicit = false), catalog = both).codeFor(song))
        assertEquals(id(2), codes(TideTrack(explicit = true), catalog = both).codeFor(song))
        assertEquals(id(2), codes(catalog = both).codeFor(song), "not said: the explicit one")
    }

    @Test
    fun should_giveUpOnASlowLookUp_andAskAgainLater() = runBlocking {
        var slow = true
        val codes = codes(timeoutMs = 50) { _, _ ->
            if (slow) delay(5_000)
            found(resource("60", ""","playParams":{}"""))
        }
        assertNull(codes.codeFor(song))
        slow = false
        assertEquals(id(60), codes.codeFor(song))
    }
}
