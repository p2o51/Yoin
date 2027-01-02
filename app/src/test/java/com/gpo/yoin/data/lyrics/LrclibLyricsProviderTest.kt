package com.gpo.yoin.data.lyrics

import android.util.Log
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LrclibLyricsProviderTest {

    private lateinit var server: MockWebServer
    private lateinit var provider: LrclibLyricsProvider

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        server = MockWebServer()
        server.start()
        provider = LrclibLyricsProvider(
            client = OkHttpClient.Builder().build(),
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
        unmockkStatic(Log::class)
    }

    @Test
    fun should_pickSameLength_when_firstResultIsAnotherCut() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"id":1,"trackName":"Pop Sound","artistName":"Kim Petras","duration":150.0},
                  {"id":2,"trackName":"Pop Sound","artistName":"Kim Petras","duration":171.0}
                ]
                """.trimIndent(),
            ),
        )

        assertEquals("2", provider.search("Pop Sound", "Kim Petras", durationMs = 171_172)?.songId)
    }

    @Test
    fun should_keepFirstResult_when_noResultHasTheLength() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"id":1,"trackName":"Pop Sound","artistName":"Kim Petras","duration":150.0},
                  {"id":2,"trackName":"Pop Sound","artistName":"Kim Petras","duration":140.0}
                ]
                """.trimIndent(),
            ),
        )

        assertEquals("1", provider.search("Pop Sound", "Kim Petras", durationMs = 171_172)?.songId)
    }

    @Test
    fun should_keepTheOriginal_when_aLaterSameLengthResultIsInstrumental() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"id":1,"trackName":"Pop Sound","artistName":"Kim Petras","duration":150.0},
                  {"id":2,"trackName":"Pop Sound","artistName":"Kim Petras","duration":171.0,"instrumental":true},
                  {"id":3,"trackName":"Pop Sound (Instrumental)","artistName":"Kim Petras","duration":171.0}
                ]
                """.trimIndent(),
            ),
        )

        assertEquals("1", provider.search("Pop Sound", "Kim Petras", durationMs = 171_172)?.songId)
    }

    @Test
    fun should_keepTheOriginal_when_aLaterSameLengthResultIsAnotherArtistsSong() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"id":1,"trackName":"Pop Sound","artistName":"Kim Petras","duration":150.0},
                  {"id":2,"trackName":"Pop Sound","artistName":"Losing N3mo","duration":171.0}
                ]
                """.trimIndent(),
            ),
        )

        assertEquals("1", provider.search("Pop Sound", "Kim Petras", durationMs = 171_172)?.songId)
    }

    @Test
    fun should_matchOneArtistOfACredit_when_lrclibJoinsThem() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"id":1,"trackName":"Unholy","artistName":"Sam Smith, Kim Petras","duration":120.0},
                  {"id":2,"trackName":"Unholy","artistName":"Sam Smith, Kim Petras","duration":156.0}
                ]
                """.trimIndent(),
            ),
        )

        assertEquals("2", provider.search("Unholy", "Kim Petras", durationMs = 156_000)?.songId)
    }

    @Test
    fun search_returns_first_match() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {"id":123,"trackName":"Paranoid","artistName":"Black Sabbath"},
                  {"id":456,"trackName":"Paranoid (Remix)","artistName":"Black Sabbath"}
                ]
                """.trimIndent(),
            ),
        )

        val match = provider.search("Paranoid", "Black Sabbath")

        assertNotNull(match)
        assertEquals("123", match?.songId)
        assertEquals("Paranoid", match?.title)
        val recorded = server.takeRequest()
        assertTrue(recorded.path!!.contains("/api/search"))
        assertTrue(recorded.path!!.contains("track_name=Paranoid"))
        // Space may be encoded as '+' or '%20' depending on OkHttp's encoder —
        // we only care that Black + Sabbath ended up in the query somehow.
        assertTrue(recorded.path!!.contains("artist_name=Black"))
        assertTrue(recorded.path!!.contains("Sabbath"))
    }

    @Test
    fun should_sendTheWordsAsTheGeneralQuery_when_theyAreTypedByHand() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":9,"trackName":"Blinding Lights","artistName":"The Weeknd"}]""",
            ),
        )

        val matches = provider.searchSongs("Blinding Lights The Weeknd", artist = "", limit = 3).map { it.match }

        assertEquals(listOf(SongMatch("9", "Blinding Lights", "The Weeknd")), matches)
        val url = server.takeRequest().requestUrl!!
        assertEquals("Blinding Lights The Weeknd", url.queryParameter("q"))
        assertEquals(setOf("q"), url.queryParameterNames)
    }

    @Test
    fun should_keepTitleAndArtistFields_when_matchingAutomatically() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        provider.search("Blinding Lights", "The Weeknd", durationMs = 200_000)

        val url = server.takeRequest().requestUrl!!
        assertEquals("Blinding Lights", url.queryParameter("track_name"))
        assertEquals("The Weeknd", url.queryParameter("artist_name"))
        assertEquals(setOf("track_name", "artist_name"), url.queryParameterNames)
    }

    @Test
    fun search_returns_null_on_empty_result() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        assertNull(provider.search("nope", "nobody"))
    }

    @Test
    fun should_failInsteadOfFindingNothing_when_aManualSearchGetsNoAnswer() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"code":500,"name":"Error"}"""))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        repeat(3) {
            val failed = runCatching { provider.searchSongs("nope", "nobody", 3) }
            assertTrue(failed.exceptionOrNull() is IOException)
        }
        assertNull("an automatic search just moves on", provider.search("nope", "nobody"))
        assertEquals(emptyList<FoundSong>(), provider.searchSongs("nope", "nobody", 3))
    }

    @Test
    fun fetch_prefers_synced_over_plain() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "id": 42,
                  "syncedLyrics": "[00:01.00]synced line",
                  "plainLyrics": "plain line"
                }
                """.trimIndent(),
            ),
        )

        val lrc = provider.fetchLyric("42")

        assertEquals("[00:01.00]synced line", lrc)
        assertTrue(server.takeRequest().path!!.endsWith("/api/get/42"))
    }

    @Test
    fun fetch_falls_back_to_plain_when_no_synced() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":42,"syncedLyrics":null,"plainLyrics":"just plain"}""",
            ),
        )

        assertEquals("just plain", provider.fetchLyric("42"))
    }

    @Test
    fun fetch_returns_null_on_404() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":404}"""))

        assertNull(provider.fetchLyric("missing"))
    }

    @Test
    fun getLyric_chains_search_and_fetch() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """[{"id":7,"trackName":"x","artistName":"y"}]""",
            ),
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"syncedLyrics":"[00:00.00]hi"}""",
            ),
        )

        val lrc = provider.getLyric("x", "y")
        assertEquals("[00:00.00]hi", lrc)
    }
}
