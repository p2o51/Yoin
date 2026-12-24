package com.gpo.yoin.shared.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

/** What LRCLIB is asked: Find lyrics' one free-text query as `q`, a song's title and artist as their own fields. */
class LrclibFreeTextSearchTest {

    private val web = FakeWeb()
    private val provider = LrclibLyricsProvider(engine = web.engine, baseUrl = "https://lrclib.test")

    @Test
    fun should_sendTheWordsAsQ_when_searchingFreeText() = runTest {
        web.on("/api/search") { ok("""[{"id":7,"trackName":"Yellow","artistName":"Coldplay","duration":266.0}]""") }

        val matches = provider.searchMultiple("Coldplay Yellow", "", limit = 3)

        assertEquals(listOf(SongMatch("7", "Yellow", "Coldplay")), matches)
        val asked = web.seen.single()
        assertEquals("Coldplay Yellow", asked.queryParameter("q"))
        assertNull(asked.queryParameter("track_name"), "the artist's name is no part of the title")
        assertNull(asked.queryParameter("artist_name"))

        // The automatic match knows the title from the artist and says so.
        web.seen.clear()
        assertEquals("7", provider.search("Yellow", "Coldplay", durationMs = 266_000)?.songId)
        val auto = web.seen.single()
        assertEquals("Yellow", auto.queryParameter("track_name"))
        assertEquals("Coldplay", auto.queryParameter("artist_name"))
        assertNull(auto.queryParameter("q"))
    }
}
