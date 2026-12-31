package com.gpo.yoin.data.tidecode

import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What a read tide code opens (YOI-246): Apple Music's page of the song, as if its link had been pasted. */
@RunWith(RobolectricTestRunner::class)
class TideCodeLinksTest {
    private var enabled = true
    private val catalog = FakeAppleCatalog { null }
    private val links = TideCodeLinks(catalog.client, storefront = { "jp" }, enabled = { enabled })
    private val song = TideCodeContent(TideCodeKind.Song, 4242)

    @Test
    fun should_openTheReadersOwnRelease_ofANumberFromAnotherCountry() = runBlocking {
        catalog.answer = { url ->
            assertEquals("4242", url.queryParameter("filter[equivalents]"))
            FakeAppleCatalog.data(FakeAppleCatalog.song("9001", "夜航", "Lin Xiaozhou", 200, album = "夜航", isrc = "CNAB02100001"))
        }
        val item = links.find(song)!!
        assertEquals("https://music.apple.com/jp/song/9001", item.url)
        assertEquals("夜航", item.metadata.title)
        assertEquals("Lin Xiaozhou", item.metadata.artist)
        assertEquals("CNAB02100001", item.metadata.isrc)
        assertEquals(1, catalog.asked.size)
        val link = YoinMusicLinkParser.parse(item.url)!!
        assertEquals(YoinMusicLinkKind.Track, link.kind)
        assertEquals("9001", link.id)
        assertEquals(item.url, link.canonicalUrl)
    }

    @Test
    fun should_openTheSongWhereverItIs_whenTheReadersStoreLacksIt() = runBlocking {
        catalog.answer = { url ->
            when {
                url.queryParameter("filter[equivalents]") != null -> FakeAppleCatalog.data()
                url.pathSegments[2] == "cn" -> FakeAppleCatalog.data(FakeAppleCatalog.song("4242", "夜航", "林小舟", 200))
                else -> null
            }
        }
        val item = links.find(song)!!
        assertEquals("https://music.apple.com/cn/song/4242", item.url)
        assertEquals("夜航", item.metadata.title)
    }

    @Test
    fun should_openAnAlbum() = runBlocking {
        catalog.answer = { url ->
            assertEquals("albums", url.pathSegments[3])
            FakeAppleCatalog.data(FakeAppleCatalog.album("55", "Tidewater", "The Paper Lamps"))
        }
        val item = links.find(TideCodeContent(TideCodeKind.Album, 55))!!
        assertEquals("https://music.apple.com/jp/album/55", item.url)
        assertEquals(YoinMusicLinkKind.Album, item.metadata.kind)
    }

    @Test
    fun should_openNothing_whenNoStoreKnowsTheNumber() = runBlocking {
        assertNull(links.find(song))
        assertTrue(catalog.asked.size in 2..9)
    }

    @Test
    fun should_openNothing_andAskNothing_whenAppleMusicLinksAreOff() = runBlocking {
        enabled = false
        assertNull(links.find(song))
        assertTrue(catalog.asked.isEmpty())
    }

    @Test
    fun should_saySo_whenItCouldntBeLookedUp() {
        catalog.offline = true
        assertThrows(IOException::class.java) { runBlocking { links.find(song) } }
        catalog.offline = false
        catalog.status = 429
        assertThrows(IOException::class.java) { runBlocking { links.find(song) } }
    }
}
