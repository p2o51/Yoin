package com.gpo.yoin.shared.openin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YoinNavidromeShareTest {

    @Test
    fun should_readShareIdAndBase_when_linkIsAPlainSharePage() {
        val link = YoinNavidromeShareParser.parse("https://Music.Example.com/share/AbC123xyz0")
        assertEquals(YoinNavidromeShareLink(shareId = "AbC123xyz0", base = "https://music.example.com"), link)
        assertEquals("https://music.example.com/share/AbC123xyz0", link?.pageUrl)
        assertEquals("music.example.com", link?.host)
    }

    @Test
    fun should_keepPortAndBasePath_when_serverLivesUnderAPath() {
        val link = YoinNavidromeShareParser.parse("http://10.0.0.2:4533/navidrome/share/q1W2e3R4t5/?x=1#top")
        assertEquals("http://10.0.0.2:4533/navidrome", link?.base)
        assertEquals("q1W2e3R4t5", link?.shareId)
        assertEquals("10.0.0.2", link?.host)
        assertEquals("http://10.0.0.2:4533/navidrome/share/s/TOKEN", link?.streamUrl("TOKEN"))
        assertEquals("http://10.0.0.2:4533/navidrome/share/d/q1W2e3R4t5", link?.downloadUrl)
    }

    @Test
    fun should_readTheShare_when_linkIsItsM3u() {
        assertEquals("abcdEFGH12", YoinNavidromeShareParser.parse("https://n.example.org/share/abcdEFGH12/m3u")?.shareId)
    }

    @Test
    fun should_notReadAShare_when_linkIsAStreamImageOrOtherPath() {
        assertNull(YoinNavidromeShareParser.parse("https://n.example.org/share/s/eyJhbGciOi"))
        assertNull(YoinNavidromeShareParser.parse("https://n.example.org/share/img/eyJhbGciOi"))
        assertNull(YoinNavidromeShareParser.parse("https://n.example.org/share/abcdEFGH12/extra/path"))
        assertNull(YoinNavidromeShareParser.parse("https://n.example.org/app/#/album/123/show"))
        assertNull(YoinNavidromeShareParser.parse("ftp://n.example.org/share/abcdEFGH12"))
        assertNull(YoinNavidromeShareParser.parse("https://n.example.org/share"))
    }

    @Test
    fun should_findTheLinkInChatText_when_wordsSurroundIt() {
        val link = YoinNavidromeShareParser.findFirst("听这个：https://music.example.com/share/AbC123xyz0，超好听")
        assertEquals("AbC123xyz0", link?.shareId)
        assertNull(YoinNavidromeShareParser.findFirst("no links here"))
    }

    @Test
    fun should_findALoginOnlyLink_when_textPointsIntoTheWebApp() {
        assertEquals(
            "https://music.example.com",
            YoinNavidromeShareParser.findLoginLink("看 https://music.example.com/app/#/album/7f3a/show 这张"),
        )
        assertNull(YoinNavidromeShareParser.findLoginLink("https://music.example.com/share/AbC123xyz0"))
    }

    @Test
    fun should_readTracksCoverAndDownload_when_pageInjectsShareInfoAsAJsString() {
        val info = YoinNavidromeSharePage.decode(NavidromeShareFixtures.ALBUM_PAGE)
        assertNotNull(info)
        assertEquals("AbC123xyz0", info.id)
        assertEquals("周末听的", info.description)
        assertEquals("周末听的", info.title)
        assertEquals("https://music.example.com/share/img/eyJ.cover?size=300", info.imageUrl)
        assertTrue(info.downloadable)
        assertEquals(2, info.tracks.size)
        assertEquals(
            YoinNavidromeShareTrack("eyJ.t1", "晴天", "周杰伦", "叶惠美", 270),
            info.tracks[0],
        )
        assertEquals("Tom's \"Song\" <live> & more", info.tracks[1].title)
        assertTrue(info.oneAlbum)
    }

    @Test
    fun should_readASingleSong_when_shareIsOneTrackNotDownloadable() {
        val info = YoinNavidromeSharePage.decode(NavidromeShareFixtures.SONG_PAGE)
        assertNotNull(info)
        assertFalse(info.downloadable)
        assertEquals(listOf("Ajala"), info.tracks.map { it.title })
        assertNull(info.description)
        assertTrue(info.oneAlbum)
    }

    @Test
    fun should_readMixedAlbums_when_shareIsAPlaylist() {
        val info = YoinNavidromeSharePage.decode(NavidromeShareFixtures.PLAYLIST_PAGE)
        assertNotNull(info)
        assertFalse(info.oneAlbum)
        assertEquals(3, info.tracks.size)
    }

    @Test
    fun should_readShareInfoInsideAppConfig_when_serverIsAnOlderBuild() {
        val info = YoinNavidromeSharePage.decode(NavidromeShareFixtures.LEGACY_PAGE)
        assertEquals(listOf("Old Song"), info?.tracks?.map { it.title })
    }

    @Test
    fun should_returnNull_when_pageIsNotANavidromeShare() {
        assertNull(YoinNavidromeSharePage.decode("<html><head><title>Hi</title></head><body>/share/</body></html>"))
        assertNull(YoinNavidromeSharePage.decode(NavidromeShareFixtures.APP_INDEX_PAGE))
    }

    @Test
    fun should_unescapeJsEscapes_when_readingAStringLiteral() {
        assertEquals("a\"b<c/d\né", YoinNavidromeSharePage.jsString("\"a\\\"b\\u003cc\\/d\\n\\xe9\"", 0, '"'))
        assertNull(YoinNavidromeSharePage.jsString("\"never ends", 0, '"'))
    }
}

/** Pages as Navidrome renders them (html/template's JS escaping of `{{ .ShareInfo }}`). */
internal object NavidromeShareFixtures {
    private fun page(shareInfo: String, title: String, image: String) = """
        <!doctype html><html lang="en"><head><meta charset="utf-8"/>
        <meta name="description" content="Navidrome Music Server - v0.58.0"/>
        <meta property="og:site_name" content="Navidrome">
        <meta property="og:url" content="https://music.example.com/share/AbC123xyz0">
        <meta property="og:title" content="$title">
        <meta property="og:image" content="$image">
        <title>Navidrome</title>
        <script>window.process = { env: {} };</script>
        <script>
          window.__APP_CONFIG__ = "{\"version\":\"0.58.0\",\"publicBaseUrl\":\"/share\"}"
        </script>
        <script>
          window.__SHARE_INFO__ = $shareInfo
        </script>
        </head><body><div id="root"></div></body></html>
    """.trimIndent()

    val ALBUM_PAGE = page(
        "\"{\\\"id\\\":\\\"AbC123xyz0\\\",\\\"description\\\":\\\"周末听的\\\",\\\"downloadable\\\":true,\\\"tracks\\\":[" +
            "{\\\"id\\\":\\\"eyJ.t1\\\",\\\"title\\\":\\\"晴天\\\",\\\"artist\\\":\\\"周杰伦\\\",\\\"album\\\":\\\"叶惠美\\\"," +
            "\\\"updatedAt\\\":\\\"2024-01-01T00:00:00Z\\\",\\\"duration\\\":269.6}," +
            "{\\\"id\\\":\\\"eyJ.t2\\\",\\\"title\\\":\\\"Tom\\u0027s \\\\\\\"Song\\\\\\\" \\u003clive\\u003e \\u0026 more\\\"," +
            "\\\"artist\\\":\\\"周杰伦\\\",\\\"album\\\":\\\"叶惠美\\\",\\\"updatedAt\\\":\\\"2024-01-01T00:00:00Z\\\",\\\"duration\\\":230}]}\"",
        title = "周末听的",
        image = "https://music.example.com/share/img/eyJ.cover?size=300",
    )

    val SONG_PAGE = page(
        "\"{\\\"id\\\":\\\"SoNg000001\\\",\\\"description\\\":\\\"\\\",\\\"downloadable\\\":false,\\\"tracks\\\":[" +
            "{\\\"id\\\":\\\"eyJ.s1\\\",\\\"title\\\":\\\"Ajala\\\",\\\"artist\\\":\\\"Ezra Collective\\\"," +
            "\\\"album\\\":\\\"Where I\\u0027m Meant to Be\\\",\\\"updatedAt\\\":\\\"2024-01-01T00:00:00Z\\\",\\\"duration\\\":301.2}]}\"",
        title = "Ajala",
        image = "https://music.example.com/share/img/eyJ.s1?size=300",
    )

    val PLAYLIST_PAGE = page(
        "\"{\\\"id\\\":\\\"PlAy000001\\\",\\\"description\\\":\\\"给你的歌\\\",\\\"downloadable\\\":true,\\\"tracks\\\":[" +
            "{\\\"id\\\":\\\"a\\\",\\\"title\\\":\\\"One\\\",\\\"artist\\\":\\\"A\\\",\\\"album\\\":\\\"X\\\",\\\"duration\\\":100}," +
            "{\\\"id\\\":\\\"b\\\",\\\"title\\\":\\\"Two\\\",\\\"artist\\\":\\\"B\\\",\\\"album\\\":\\\"Y\\\",\\\"duration\\\":200}," +
            "{\\\"id\\\":\\\"c\\\",\\\"title\\\":\\\"Three\\\",\\\"artist\\\":\\\"C\\\",\\\"album\\\":\\\"Z\\\"}]}\"",
        title = "给你的歌",
        image = "https://music.example.com/share/img/eyJ.p?size=300",
    )

    val LEGACY_PAGE = """
        <html><head><meta property="og:title" content="Old Song"></head><body><script>
        window.__APP_CONFIG__ = "{\"version\":\"0.47.0\",\"shareInfo\":{\"id\":\"OlD0000001\",\"downloadable\":false,\"tracks\":[{\"id\":\"o1\",\"title\":\"Old Song\",\"artist\":\"Someone\",\"album\":\"Old\",\"duration\":60}]}}"
        </script></body></html>
    """.trimIndent()

    val APP_INDEX_PAGE = """
        <html><head><meta property="og:site_name" content="Navidrome"></head><body><script>
        window.__APP_CONFIG__ = "{\"version\":\"0.58.0\"}"
        </script><script>
        window.__SHARE_INFO__ = ""
        </script></body></html>
    """.trimIndent()
}
