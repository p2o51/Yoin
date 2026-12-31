package com.gpo.yoin.data.tidecode

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.share.ShareSong
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The code a share card prints (YOI-246): the song's number when it is known or surely found, and nothing otherwise. */
@RunWith(RobolectricTestRunner::class)
class ShareTideCodesTest {
    private var enabled = true
    private var track: Track? = null
    private val harbour = FakeAppleCatalog.song("4242", "Glass Harbour", "The Paper Lamps", 201)
    private val catalog = FakeAppleCatalog { FakeAppleCatalog.found(harbour) }
    private val codes = shareTideCodes(
        catalog = catalog.client,
        storefront = { "jp" },
        enabled = { enabled },
        track = { id -> track?.takeIf { it.id == id } },
    )

    private fun song(id: String = "subsonic:7", title: String = "Glass Harbour", artist: String = "The Paper Lamps", seconds: Long = 200) =
        ShareSong(songId = id, title = title, artist = artist, coverArtUrl = null, albumName = "Tidewater", durationMs = seconds * 1000)

    private fun code(number: Long) = TideCodeContent(TideCodeKind.Song, number).id

    @Test
    fun should_knowAnAppleMusicSongsNumber_withoutAsking() = runBlocking {
        val playing = song("applemusic:1440316771")
        assertEquals(code(1440316771), codes.known(playing))
        assertEquals(code(1440316771), codes.codeFor(playing))
        enabled = false
        assertEquals("known here: nothing is looked up", code(1440316771), codes.known(playing))
        assertTrue(catalog.asked.isEmpty())
    }

    @Test
    fun should_readALibrarySongsNumber_offItsTrack() = runBlocking {
        val id = MediaId(MediaId.PROVIDER_APPLE_MUSIC, "library:i.abc")
        track = track(id, extras = mapOf("appleMusicCatalogId" to "99"))
        assertNull(codes.known(song(id.toString())))
        assertEquals(code(99), codes.codeFor(song(id.toString())))
        assertTrue(catalog.asked.isEmpty())
    }

    @Test
    fun should_findAnotherServicesSong_sendingItsTitleAndArtistOnly_andAskOnce() = runBlocking {
        assertNull(codes.known(song()))
        assertEquals(code(4242), codes.codeFor(song()))
        val url = catalog.asked.single()
        assertEquals("/v1/catalog/jp/search", url.encodedPath)
        assertEquals("Glass Harbour The Paper Lamps", url.queryParameter("term"))
        assertEquals(setOf("term", "types", "limit"), url.queryParameterNames)
        assertEquals("the answer is kept", code(4242), codes.known(song()))
        codes.codeFor(song())
        assertEquals(1, catalog.asked.size)
    }

    @Test
    fun should_goByTheIsrc_first() = runBlocking {
        val id = MediaId(MediaId.PROVIDER_SPOTIFY, "abc")
        track = track(id, extras = mapOf(Track.EXTRA_ISRC to "JPAB02100001"))
        catalog.answer = { url ->
            url.queryParameter("filter[isrc]")?.let {
                FakeAppleCatalog.data(FakeAppleCatalog.song("5151", "Glass Harbor", "Paper Lamps", 200, isrc = "JPAB02100001"))
            }
        }
        assertEquals(code(5151), codes.codeFor(song(id.toString())))
        assertEquals("JPAB02100001", catalog.asked.single().queryParameter("filter[isrc]"))
    }

    @Test
    fun should_lookInTheStoreThatWritesTheNamesSo_whenTheOwnOneDoesnt() = runBlocking {
        catalog.answer = { url ->
            if (url.pathSegments[2] == "cn") FakeAppleCatalog.found(FakeAppleCatalog.song("77", "夜航", "林小舟", 200)) else FakeAppleCatalog.nothing
        }
        assertEquals(code(77), codes.codeFor(song(title = "夜航", artist = "林小舟")))
        assertEquals(listOf("jp", "cn"), catalog.stores)
    }

    @Test
    fun should_printNothing_andNotAskAgain_whenNoStoreHasTheSong() = runBlocking {
        catalog.answer = { FakeAppleCatalog.found(FakeAppleCatalog.song("1", "Glass Harbour (Live)", "The Paper Lamps", 200)) }
        assertNull(codes.codeFor(song()))
        val requests = catalog.asked.size
        assertTrue("a few stores at most", requests <= 4)
        assertNull(codes.codeFor(song()))
        assertEquals(requests, catalog.asked.size)
    }

    @Test
    fun should_printNothing_butAskAgainLater_whenOfflineOrRefused() = runBlocking {
        catalog.offline = true
        assertNull(codes.codeFor(song()))
        assertEquals("no use in asking the next store", 1, catalog.asked.size)
        catalog.offline = false
        catalog.status = 429
        assertNull(codes.codeFor(song()))
        assertEquals(2, catalog.asked.size)
        catalog.status = null
        assertEquals(code(4242), codes.codeFor(song()))
    }

    @Test
    fun should_goOn_whenAppleHasNoStoreInTheRegion() = runBlocking {
        catalog.answer = { url -> if (url.pathSegments[2] == "jp") null else FakeAppleCatalog.found(harbour) }
        assertEquals(code(4242), codes.codeFor(song()))
        assertEquals(listOf("jp", "us"), catalog.stores)
    }

    @Test
    fun should_askNothing_whenAppleMusicLinksAreOff_orTheSongIsNotNamed() = runBlocking {
        enabled = false
        assertNull(codes.codeFor(song()))
        enabled = true
        assertNull(codes.codeFor(song(title = "Track 01", artist = "Unknown Artist")))
        assertNull(codes.codeFor(song(id = "", title = "", artist = "")))
        assertNull("no length to tell a cover by", codes.codeFor(song(seconds = 0)))
        assertTrue(catalog.asked.isEmpty())
        // On again: it is looked for after all.
        assertEquals(code(4242), codes.codeFor(song()))
    }

    @Test
    fun should_codeAnAppleMusicAlbumsCards_only() {
        assertEquals(TideCodeContent(TideCodeKind.Album, 1440315799).id, albumTideCode("applemusic:1440315799"))
        assertNull(albumTideCode("applemusic:library:l.abc"))
        assertNull(albumTideCode("spotify:1440315799"))
        assertNull(albumTideCode(null))
    }

    private fun track(id: MediaId, extras: Map<String, String>) = Track(
        id = id, title = "Glass Harbour", artist = "The Paper Lamps", artistId = null, album = "Tidewater", albumId = null,
        coverArt = null, durationSec = 200, trackNumber = null, year = null, genre = null, userRating = null, extras = extras,
    )
}
