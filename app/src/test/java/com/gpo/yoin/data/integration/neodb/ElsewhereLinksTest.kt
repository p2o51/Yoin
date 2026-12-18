package com.gpo.yoin.data.integration.neodb

import com.gpo.yoin.data.remote.musicbrainz.MusicBrainzPace
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "别人怎么说" page's split button's links: the searches they start as, MusicBrainz's and Wikidata's answers as
 * the resolver reads them (payloads shaped like musicbrainz.org's and wikidata.org's, checked 2026-12-16), and
 * the resolver over an OkHttp interceptor (no network).
 */
class ElsewhereLinksTest {

    @Test
    fun should_searchEachPlace_when_noPageIsKnown() {
        val targets = ElsewhereLinksParsing.targets(ElsewhereLinks.None, null, "OK Computer (Remastered)", "Radiohead", "en")

        // RYM and AOTY search the title as it is, as their buttons always did.
        assertEquals(
            "https://rateyourmusic.com/search?searchtype=l&searchterm=OK+Computer+%28Remastered%29+Radiohead",
            targets.rym,
        )
        assertEquals(
            "https://www.albumoftheyear.org/search/albums/?q=OK+Computer+%28Remastered%29+Radiohead",
            targets.aoty,
        )
        assertEquals("https://www.discogs.com/search/?q=OK+Computer+Radiohead&type=master", targets.discogs)
        assertEquals("https://www.allmusic.com/search/albums/OK%20Computer%20Radiohead", targets.allMusic)
        assertEquals("https://en.wikipedia.org/w/index.php?search=OK+Computer+Radiohead", targets.wikipedia)
    }

    @Test
    fun should_searchChineseWikipedia_when_theUiIsChinese() {
        val language = ElsewhereLinksParsing.wikiLanguage(Locale.SIMPLIFIED_CHINESE)
        val targets = ElsewhereLinksParsing.targets(ElsewhereLinks.None, null, "范特西", "周杰伦", language)

        assertEquals("zh", language)
        assertEquals("en", ElsewhereLinksParsing.wikiLanguage(Locale.UK))
        assertEquals(
            "https://zh.wikipedia.org/w/index.php?search=%E8%8C%83%E7%89%B9%E8%A5%BF+%E5%91%A8%E6%9D%B0%E4%BC%A6",
            targets.wikipedia,
        )
    }

    @Test
    fun should_openThePages_when_theyAreKnown() {
        val links = ElsewhereLinks(
            rym = RYM_PAGE,
            aoty = AOTY_PAGE,
            discogs = "https://www.discogs.com/master/21491",
            allMusic = "https://www.allmusic.com/album/mw0000024289",
            wikipedia = mapOf("en" to EN_ARTICLE, "zh" to ZH_ARTICLE),
        )

        val zh = ElsewhereLinksParsing.targets(links, null, "OK Computer", "Radiohead", "zh")
        assertEquals(RYM_PAGE, zh.rym)
        assertEquals(AOTY_PAGE, zh.aoty)
        assertEquals("https://www.discogs.com/master/21491", zh.discogs)
        assertEquals("https://www.allmusic.com/album/mw0000024289", zh.allMusic)
        assertEquals(ZH_ARTICLE, zh.wikipedia)
        assertEquals(EN_ARTICLE, ElsewhereLinksParsing.targets(links, null, "OK Computer", "Radiohead", "en").wikipedia)
    }

    @Test
    fun should_openEachSitesTarget_when_theSiteIsPicked() {
        val targets = ElsewhereTargets(rym = "r", aoty = "a", discogs = "d", allMusic = "m", wikipedia = "w")

        assertEquals(
            listOf("r", "a", "d", "m", "w"),
            ElsewhereSite.entries.map(targets::url),
        )
        // The menu's order and names.
        assertEquals(listOf("RYM", "AOTY", "Discogs", "AllMusic", "Wikipedia"), ElsewhereSite.entries.map { it.label })
    }

    @Test
    fun should_leadWithRym_when_nothingOrAnUnknownSiteIsKept() {
        assertEquals(ElsewhereSite.Rym, ElsewhereSite.Default)
        assertEquals(ElsewhereSite.Rym, ElsewhereSite.fromKey(null))
        assertEquals(ElsewhereSite.Rym, ElsewhereSite.fromKey("douban"))
        ElsewhereSite.entries.forEach { assertEquals(it, ElsewhereSite.fromKey(it.key)) }
    }

    @Test
    fun should_fallBackToTheEnglishArticle_when_noChineseOneExists() {
        val links = ElsewhereLinks(wikipedia = mapOf("en" to EN_ARTICLE))

        assertEquals(EN_ARTICLE, ElsewhereLinksParsing.targets(links, null, "OK Computer", "Radiohead", "zh").wikipedia)
    }

    @Test
    fun should_takeNeoDbsDiscogsPage_when_musicBrainzHasNone() {
        val neoDb = "https://www.discogs.com/release/123-Radiohead-OK-Computer"

        assertEquals(neoDb, ElsewhereLinksParsing.targets(ElsewhereLinks.None, neoDb, "OK Computer", "Radiohead", "en").discogs)
        // A link of another shape is not a Discogs page.
        assertTrue(
            ElsewhereLinksParsing.targets(ElsewhereLinks.None, "https://example.com/x", "OK Computer", "Radiohead", "en")
                .discogs.startsWith("https://www.discogs.com/search/"),
        )
    }

    @Test
    fun should_askForTheTitleAndFirstArtist_when_searchingMusicBrainz() {
        assertEquals(
            "releasegroup:\"OK Computer\" AND artist:\"Radiohead\"",
            ElsewhereLinksParsing.musicBrainzQuery("OK Computer [2011 Remaster]", "Radiohead"),
        )
        assertEquals(
            "releasegroup:\"Say \\\"Hi\\\"\" AND artist:\"A\"",
            ElsewhereLinksParsing.musicBrainzQuery("Say \"Hi\"", "A, B & C"),
        )
        // A title alone names too many albums.
        assertNull(ElsewhereLinksParsing.musicBrainzQuery("Museum", null))
    }

    @Test
    fun should_pickTheReleaseGroup_when_titleAndArtistAgree() {
        assertEquals(OK_COMPUTER, ElsewhereLinksParsing.pickReleaseGroup(SEARCH, "OK Computer", "Radiohead"))
        // An alias the artist carries on MusicBrainz agrees too.
        assertEquals(OK_COMPUTER, ElsewhereLinksParsing.pickReleaseGroup(SEARCH, "OK Computer", "电台司令"))
    }

    @Test
    fun should_pickNothing_when_onlyAnotherArtistsAlbumSharesTheTitle() {
        assertNull(ElsewhereLinksParsing.pickReleaseGroup(SEARCH, "OK Computer", "OWIS"))
        assertNull(ElsewhereLinksParsing.pickReleaseGroup(SEARCH, "Kid A", "Radiohead"))
        assertNull(ElsewhereLinksParsing.pickReleaseGroup("""{"error":"busy"}""", "OK Computer", "Radiohead"))
        assertNull(ElsewhereLinksParsing.pickReleaseGroup("not json", "OK Computer", "Radiohead"))
    }

    @Test
    fun should_readDiscogsAllMusicAndWikidata_when_theReleaseGroupLinksThem() {
        val relations = ElsewhereLinksParsing.releaseGroupRelations(RELEASE_GROUP)!!

        // RYM by its address under "other databases", over https; an ended AOTY link gives way to the current one.
        assertEquals(RYM_PAGE, relations.rym)
        assertEquals(AOTY_PAGE, relations.aoty)

        assertEquals("https://www.discogs.com/master/21491", relations.discogs)
        assertEquals("https://www.allmusic.com/album/mw0000024289", relations.allMusic)
        assertEquals("Q202996", relations.wikidataId)
        // An ended link is no longer the album's, and an http article is opened over https.
        assertEquals(mapOf("de" to "https://de.wikipedia.org/wiki/OK_Computer"), relations.wikipedia)
    }

    @Test
    fun should_readTheArticlesByLanguage_when_wikidataHasThem() {
        assertEquals(
            mapOf("zh" to ZH_ARTICLE, "en" to EN_ARTICLE),
            ElsewhereLinksParsing.wikipediaSitelinks(SITELINKS, "Q202996"),
        )
        assertEquals(emptyMap<String, String>(), ElsewhereLinksParsing.wikipediaSitelinks(SITELINKS, "Q1"))
    }

    // The resolver, over canned answers.

    private val requests = CopyOnWriteArrayList<HttpUrl>()

    /** What each host answers, by request. Null: HTTP 503. */
    private var answer: (Request) -> String? = { request ->
        val path = request.url.encodedPath
        when {
            path == "/ws/2/release-group" -> SEARCH
            path == "/ws/2/release-group/$OK_COMPUTER" -> RELEASE_GROUP
            path == "/w/api.php" -> SITELINKS
            else -> null
        }
    }

    private fun resolver(): ElsewhereLinksResolver {
        val client = OkHttpClient.Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val request = chain.request()
                    requests += request.url
                    val body = answer(request)
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(if (body == null) 503 else 200)
                        .message(if (body == null) "Busy" else "OK")
                        .body((body ?: "{}").toResponseBody("application/json".toMediaType()))
                        .build()
                },
            )
            .build()
        return ElsewhereLinksResolver(
            client = client,
            pace = MusicBrainzPace(minGapMs = 0),
            musicBrainzBase = "https://musicbrainz.test/".toHttpUrl(),
            wikidataBase = "https://wikidata.test/".toHttpUrl(),
        )
    }

    @Test
    fun should_findEveryPage_when_musicBrainzAndWikidataKnowTheAlbum() = runBlocking {
        val resolver = resolver()

        val links = resolver.resolve("OK Computer", "Radiohead")

        assertEquals(RYM_PAGE, links.rym)
        assertEquals(AOTY_PAGE, links.aoty)
        assertEquals("https://www.discogs.com/master/21491", links.discogs)
        assertEquals("https://www.allmusic.com/album/mw0000024289", links.allMusic)
        assertEquals(
            mapOf("zh" to ZH_ARTICLE, "en" to EN_ARTICLE, "de" to "https://de.wikipedia.org/wiki/OK_Computer"),
            links.wikipedia,
        )
        assertEquals(3, requests.size)
        val search = requests[0]
        assertEquals("releasegroup:\"OK Computer\" AND artist:\"Radiohead\"", search.queryParameter("query"))
        assertEquals("url-rels", requests[1].queryParameter("inc"))
        assertEquals("Q202996", requests[2].queryParameter("ids"))
        assertEquals("zhwiki|enwiki", requests[2].queryParameter("sitefilter"))
    }

    @Test
    fun should_askOnce_when_theAlbumWasFoundBefore() = runBlocking {
        val resolver = resolver()
        resolver.resolve("OK Computer", "Radiohead")
        requests.clear()

        val again = resolver.resolve("OK Computer", "Radiohead")

        assertTrue(requests.isEmpty())
        assertEquals("https://www.discogs.com/master/21491", again.discogs)
        assertEquals(again, resolver.cached("OK Computer", "Radiohead"))
    }

    @Test
    fun should_keepTheSearches_when_musicBrainzIsBusy() = runBlocking {
        answer = { null }
        val resolver = resolver()

        assertEquals(ElsewhereLinks.None, resolver.resolve("OK Computer", "Radiohead"))
        // A failure isn't kept: the next visit asks again.
        assertNull(resolver.cached("OK Computer", "Radiohead"))
    }

    @Test
    fun should_keepMusicBrainzsPages_when_wikidataFails() = runBlocking {
        val musicBrainzOnly = answer
        answer = { request -> if (request.url.encodedPath == "/w/api.php") null else musicBrainzOnly(request) }
        val resolver = resolver()

        val links = resolver.resolve("OK Computer", "Radiohead")

        assertEquals("https://www.discogs.com/master/21491", links.discogs)
        assertEquals(mapOf("de" to "https://de.wikipedia.org/wiki/OK_Computer"), links.wikipedia)
        assertNull(resolver.cached("OK Computer", "Radiohead"))
    }

    @Test
    fun should_askNothing_when_theArtistIsUnknown() = runBlocking {
        val resolver = resolver()

        assertEquals(ElsewhereLinks.None, resolver.resolve("Museum", null))
        assertTrue(requests.isEmpty())
    }

    private companion object {
        const val OK_COMPUTER = "b1392450-e666-3926-a536-22c65f834433"
        const val EN_ARTICLE = "https://en.wikipedia.org/wiki/OK_Computer"
        const val ZH_ARTICLE = "https://zh.wikipedia.org/wiki/OK%E7%94%B5%E8%84%91"
        const val RYM_PAGE = "https://rateyourmusic.com/release/album/radiohead/ok-computer/"
        const val AOTY_PAGE = "https://www.albumoftheyear.org/album/1592-radiohead-ok-computer.php"

        val SEARCH = """
            {"created":"2026-12-15T15:10:00.209Z","count":2,"offset":0,"release-groups":[
              {"id":"$OK_COMPUTER","score":100,"title":"OK Computer","primary-type":"Album",
               "artist-credit":[{"name":"Radiohead","artist":{"id":"a74b1b7f","name":"Radiohead",
                 "aliases":[{"name":"电台司令","locale":"zh","type":"Artist name"},
                            {"name":"レディオヘッド","locale":"ja","type":"Artist name"}]}}]},
              {"id":"other","score":61,"title":"OK Computer","primary-type":"Album",
               "artist-credit":[{"name":"Easy Star All-Stars","artist":{"id":"e","name":"Easy Star All-Stars"}}]}
            ]}
        """.trimIndent()

        val RELEASE_GROUP = """
            {"id":"$OK_COMPUTER","title":"OK Computer","primary-type":"Album","relations":[
              {"type":"allmusic","target-type":"url","ended":false,
               "url":{"resource":"https://www.allmusic.com/album/mw0000024289","id":"1"}},
              {"type":"discography entry","target-type":"url","ended":false,
               "url":{"resource":"https://www.last.fm/music/Radiohead/OK+Computer","id":"2"}},
              {"type":"discogs","target-type":"url","ended":false,
               "url":{"resource":"https://www.discogs.com/master/21491","id":"3"}},
              {"type":"wikipedia","target-type":"url","ended":false,
               "url":{"resource":"http://de.wikipedia.org/wiki/OK_Computer","id":"4"}},
              {"type":"wikipedia","target-type":"url","ended":true,
               "url":{"resource":"https://fr.wikipedia.org/wiki/OK_Computer","id":"5"}},
              {"type":"wikidata","target-type":"url","ended":false,
               "url":{"resource":"https://www.wikidata.org/wiki/Q202996","id":"6"}},
              {"type":"other databases","target-type":"url","ended":false,
               "url":{"resource":"https://rateyourmusic.com/artist/radiohead","id":"7"}},
              {"type":"other databases","target-type":"url","ended":false,
               "url":{"resource":"http://rateyourmusic.com/release/album/radiohead/ok-computer/","id":"8"}},
              {"type":"other databases","target-type":"url","ended":true,
               "url":{"resource":"https://www.albumoftheyear.org/album/1-old.php","id":"9"}},
              {"type":"other databases","target-type":"url","ended":false,
               "url":{"resource":"https://www.albumoftheyear.org/album/1592-radiohead-ok-computer.php","id":"10"}}
            ]}
        """.trimIndent()

        val SITELINKS = """
            {"entities":{"Q202996":{"type":"item","id":"Q202996","sitelinks":{
              "enwiki":{"site":"enwiki","title":"OK Computer","badges":["Q17437796"],
                        "url":"https://en.wikipedia.org/wiki/OK_Computer"},
              "zhwiki":{"site":"zhwiki","title":"OK电脑","badges":[],
                        "url":"https://zh.wikipedia.org/wiki/OK%E7%94%B5%E8%84%91"}}}},"success":1}
        """.trimIndent()
    }
}
