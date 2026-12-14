package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * YOI-64: QQ Music's share search walks its hosts (web `c.y` → `shc.y`, then the `musicu.fcg` gateway) and remembers
 * the one that last answered. Each "host" here is a path prefix on one [MockWebServer].
 */
class QqMusicSearchTest {
    private val server = MockWebServer()
    private val answers = mutableMapOf<String, () -> MockResponse>()

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val host = request.requestUrl!!.encodedPath.split('/')[1]
                return answers[host]?.invoke() ?: MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private val searcher by lazy {
        NetworkShareElsewhereSearcher(
            transport = OkHttpClient(),
            appleMusic = AppleMusicApiClient({ error("not used") }, { null }),
            lookup = object : MusicLinkLookup {
                override suspend fun resolve(link: YoinMusicLink) = link
                override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? = null
            },
            activeSource = { null },
            storefront = { "jp" },
            qqWebBases = listOf(server.url("/cy/").toString(), server.url("/shc/").toString()),
            qqGatewayBases = listOf(server.url("/u/").toString()),
        )
    }

    private val sunny = ShareSubject(kind = ShareKind.Track, title = "晴天", artist = "周杰伦", durationSec = 269)

    private val songJson = """{"code":0,"data":{"keyword":"晴天 周杰伦","song":{"curnum":1,"curpage":1,"list":[
        {"id":97773,"mid":"0039MnYb0qxYhV","name":"晴天","title":"晴天","interval":269,
         "singer":[{"id":4558,"mid":"0025NhlN2yWrP4","name":"周杰伦","title":"周杰伦"}],
         "album":{"id":8220,"mid":"000MkMni19ClKG","name":"叶惠美","title":"叶惠美"}}],"totalnum":300}},"subcode":0}"""

    private var taken = 0

    /** The paths asked since the last call. */
    private fun paths(): List<String> {
        val fresh = server.requestCount - taken
        taken = server.requestCount
        return List(fresh) { server.takeRequest(1, TimeUnit.SECONDS)!!.requestUrl!!.encodedPath }
    }

    @Test
    fun should_findSongsOnShc_when_cyAnswers500_and_askShcFirstNextTime() = runTest {
        answers["cy"] = { MockResponse().setResponseCode(500) }
        answers["shc"] = { MockResponse().setBody(songJson) }

        val first = searcher.search(YoinMusicLinkService.QQMusic, sunny, sunny.defaultQuery).single()
        assertEquals("https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV", first.url)
        assertEquals("叶惠美", first.album)
        assertEquals(listOf("/cy/soso/fcgi-bin/client_search_cp", "/shc/soso/fcgi-bin/client_search_cp"), paths())

        searcher.search(YoinMusicLinkService.QQMusic, sunny, sunny.defaultQuery)
        assertEquals(listOf("/shc/soso/fcgi-bin/client_search_cp"), paths())
    }

    @Test
    fun should_keepAnEmptyAnswer_insteadOfAskingTheNextHost() = runTest {
        answers["cy"] = { MockResponse().setBody("""{"code":0,"data":{"song":{"list":[],"totalnum":0}}}""") }

        val found = searcher.search(YoinMusicLinkService.QQMusic, sunny, sunny.defaultQuery)
        assertTrue(found.isEmpty())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun should_findSingersThroughTheGateway_when_bothWebHostsFail() = runTest {
        answers["cy"] = { MockResponse().setResponseCode(500) }
        answers["shc"] = { MockResponse().setBody("") }
        answers["u"] = {
            MockResponse().setBody(
                """{"code":0,"req_1":{"code":0,"data":{"body":{"singer":{"list":[{"singerMID":"0025NhlN2yWrP4",
                "singerName":"周杰伦","singerPic":"http://y.gtimg.cn/music/photo_new/T001R150x150M0000025NhlN2yWrP4_11.jpg"}]}}}}}""",
            )
        }
        val artist = ShareSubject(kind = ShareKind.Artist, title = "周杰伦")

        val found = searcher.search(YoinMusicLinkService.QQMusic, artist, artist.defaultQuery).single()
        assertEquals("https://y.qq.com/n/ryqq/singer/0025NhlN2yWrP4", found.url)
        assertEquals(3, server.requestCount)
        server.takeRequest(1, TimeUnit.SECONDS)
        server.takeRequest(1, TimeUnit.SECONDS)
        val gateway = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertEquals("POST", gateway.method)
        assertEquals("/u/cgi-bin/musicu.fcg", gateway.requestUrl!!.encodedPath)
        val param = Json.parseToJsonElement(gateway.body.readUtf8()).jsonObject["req_1"]!!.jsonObject["param"]!!.jsonObject
        assertEquals(1, param["search_type"]!!.jsonPrimitive.int)
        assertEquals("周杰伦", param["query"]!!.jsonPrimitive.content)
    }

    @Test
    fun should_failAsRateLimited_when_noHostAnswers_andOneAskedUsToWait() = runTest {
        answers["cy"] = { MockResponse().setResponseCode(500) }
        answers["shc"] = { MockResponse().setResponseCode(429) }
        answers["u"] = { MockResponse().setBody("""{"code":0,"req_1":{"code":2001,"data":{"body":{"song":{"list":[]}}}}}""") }

        try {
            searcher.search(YoinMusicLinkService.QQMusic, sunny, sunny.defaultQuery)
            fail("expected a failure")
        } catch (_: ShareRateLimitedException) {
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun should_fail_when_everyHostFails() = runTest {
        answers["cy"] = { MockResponse().setResponseCode(500) }
        answers["shc"] = { MockResponse().setResponseCode(500) }
        answers["u"] = { MockResponse().setBody("""{"code":0,"req_1":{"code":2001,"data":{"body":{"song":{"list":[]}}}}}""") }

        try {
            searcher.search(YoinMusicLinkService.QQMusic, sunny, sunny.defaultQuery)
            fail("expected a failure")
        } catch (e: IOException) {
            assertTrue(e !is ShareRateLimitedException)
        }
    }
}
