package com.gpo.yoin.data.lyrics

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * NetEase and Huawei asked in both spellings, with the real ICU fold. The fixtures are live answers recorded
 * 2026-12-23 (YOI-159), trimmed to the fields the providers read, with the page size the search sheet asks for.
 * In real time: the requests run on the IO dispatcher, and virtual time would skip to the search's timeout.
 */
@RunWith(RobolectricTestRunner::class)
class LyricSpellingProvidersTest {

    private val asked = CopyOnWriteArrayList<String>()

    @Test
    fun should_putBothRightSongsFirst_when_searchingNetEaseInTraditional() = runBlocking<Unit> {
        val provider = NetEaseLyricsProvider(client = client(neteaseAnswers))

        val matches = search(provider, "線香花火 ガガガSP")

        // Before: 2629882495 (朋友关系 / 6SP), 829845 (スピカ), 1860740009. All three are still there.
        assertEquals(listOf("1860740009", "36357853", "829845", "2629882495"), matches.map(SongMatch::songId))
        assertEquals(setOf("線香花火 ガガガSP", "线香花火 ガガガSP"), asked.toSet())
    }

    @Test
    fun should_askNetEaseOnce_when_theAutomaticMatchIsExact() = runBlocking<Unit> {
        val provider = NetEaseLyricsProvider(client = client(neteaseAnswers))

        assertEquals("1860740009", provider.search("線香花火", "ガガガSP", durationMs = null)?.songId)
        assertEquals(listOf("線香花火 ガガガSP"), asked.toList())
    }

    @Test
    fun should_matchFromTheSimplifiedAnswer_when_theWrittenOneFails() = runBlocking<Unit> {
        val provider = NetEaseLyricsProvider(client = client(neteaseAnswers - "線香花火 ガガガSP"))

        assertEquals("36357853", provider.search("線香花火", "ガガガSP", durationMs = 300_000L)?.songId)
    }

    @Test
    fun should_putTheOriginalFirst_when_searchingHuaweiInTraditional() = runBlocking<Unit> {
        val provider = HuaweiLyricsProvider(client = client(huaweiAnswers))

        val matches = search(provider, "愛人錯過 告五人")

        // Huawei's first three: 74953270, 97485238 and 99351340, none of them by 告五人. The original comes fourth and
        // takes the place of 99351340, which is another song (錯過的愛人).
        assertEquals(
            listOf("21211778", "74953270", "97485238", "99763165", "98102537"),
            matches.map { HuaweiSongRef.parse(it.songId)!!.contentId },
        )
    }

    private suspend fun search(provider: LyricProvider, query: String): List<SongMatch> =
        LyricsProviderRegistry(listOf(provider)).searchManually(query).last().single().matches

    private val neteaseAnswers = mapOf(
        "線香花火 ガガガSP" to "netease/cloudsearch_pc_senkou_hanabi_written.json",
        "线香花火 ガガガSP" to "netease/cloudsearch_pc_senkou_hanabi_simplified.json",
    )

    private val huaweiAnswers = mapOf(
        "愛人錯過 告五人" to "huawei/search_airen_cuoguo_written.json",
        "爱人错过 告五人" to "huawei/search_airen_cuoguo_simplified.json",
    )

    /** Answers by the query sent; one without a fixture fails with a 500. */
    private fun client(answers: Map<String, String>): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val query = queryOf(chain.request())
            asked += query
            val file = answers[query]
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (file == null) 500 else 200)
                .message("")
                .body(file?.let(::fixture).orEmpty().toResponseBody())
                .build()
        }
        .build()

    private fun queryOf(request: Request): String = when (val body = request.body!!) {
        is FormBody -> body.value((0 until body.size).first { body.name(it) == "s" })
        else -> Json.parseToJsonElement(Buffer().also(body::writeTo).readUtf8())
            .jsonObject.getValue("queryWord").jsonPrimitive.content
    }

    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("lyrics/$name")) { "missing fixture $name" }.readText()
}
