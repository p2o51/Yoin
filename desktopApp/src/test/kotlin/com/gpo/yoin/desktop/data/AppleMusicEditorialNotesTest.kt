package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Apple Music's own album notes for the scrapbook's About (YOI-34, Android `AppleMusicCatalogMapper.editorialNotes`):
 * a catalog album's `editorialNotes`, a library album's through its `catalog` relationship, as plain text; and the
 * view puts them before the phone's AI paragraph.
 */
class AppleMusicEditorialNotesTest {
    private object Tokens : AppleMusicTokenSource {
        override suspend fun developerToken() = "dev"
        override suspend fun userToken() = "user"
    }

    private class FakeApi : AppleMusicTransport {
        val calls = mutableListOf<String>()
        override suspend fun send(method: String, path: String, developerToken: String, userToken: String): AppleMusicReply {
            calls += path
            val track = """{"id":"1","type":"songs","attributes":{"name":"One","artistName":"A","durationInMillis":1000,"playParams":{"id":"1"}}}"""
            return when {
                path == "/v1/me/storefront" -> AppleMusicReply(200, """{"data":[{"id":"jp","type":"storefronts"}]}""")
                path.startsWith("/v1/catalog/jp/albums/100") -> AppleMusicReply(
                    200,
                    """{"data":[{"id":"100","type":"albums","attributes":{"name":"Cat","artistName":"A","recordLabel":"Cat Label",
                       "editorialNotes":{"standard":"<p>A <i>record</i> &amp; its story.</p>","short":"Short."}},
                       "relationships":{"tracks":{"data":[$track]}}}]}""",
                )
                path.startsWith("/v1/me/library/albums/l.lib") -> AppleMusicReply(
                    200,
                    """{"data":[{"id":"l.lib","type":"library-albums","attributes":{"name":"Lib","artistName":"A"},
                       "relationships":{"tracks":{"data":[$track]},"catalog":{"data":[{"id":"100","type":"albums",
                       "attributes":{"recordLabel":"Cat Label","editorialNotes":{"short":"Only the short one."}}}]}}}]}""",
                )
                path.startsWith("/v1/me/library/albums/l.bare") -> AppleMusicReply(
                    200,
                    """{"data":[{"id":"l.bare","type":"library-albums","attributes":{"name":"Bare","artistName":"A"},
                       "relationships":{"tracks":{"data":[$track]},"catalog":{"data":[]}}}]}""",
                )
                else -> AppleMusicReply(500, "")
            }
        }
    }

    @Test
    fun catalogAndLibraryAlbumsBringApplesNotesAsPlainText() = runBlocking {
        val api = FakeApi()
        val am = AppleMusicLibrary(Tokens, transport = api)
        val catalog = am.album("100")
        assertEquals("A record & its story.", catalog.editorialNotes)
        assertEquals(listOf("Cat Label"), catalog.labels)
        val library = am.album("l.lib")
        assertEquals("Only the short one.", library.editorialNotes, "`standard`, else `short`")
        assertEquals(listOf("Cat Label"), library.labels, "the label from the catalog relationship")
        assertTrue(api.calls.any { it.startsWith("/v1/me/library/albums/l.lib?include=tracks,catalog") }, api.calls.toString())
        assertNull(am.album("l.bare").editorialNotes)
    }

    @Test
    fun theServicesNotesStandBeforeThePhonesParagraph() {
        val phone = AlbumAboutRecord("English", "applemusic", "100", "Cat", "A", "canonical", "blurb", null, null, "The AI's paragraph.", 1, 1)
        val withNotes = AlbumAboutView.of(listOf(phone), "apple_music:album:100", emptyList(), null, serviceNotes = "Apple's notes.")
        assertEquals("Apple's notes.", withNotes.blurb)
        assertTrue(withNotes.fromService)
        assertEquals(AlbumAboutView.Form.CARD, withNotes.form)
        // Apple's notes alone are enough for the card, with nothing from the phone.
        val alone = AlbumAboutView.of(emptyList(), "apple_music:album:100", emptyList(), null, serviceNotes = "Apple's notes.")
        assertEquals(AlbumAboutView.Form.CARD, alone.form)
        val none = AlbumAboutView.of(listOf(phone), "apple_music:album:100", emptyList(), null, serviceNotes = "  ")
        assertEquals("The AI's paragraph.", none.blurb)
        assertTrue(!none.fromService)
    }
}
