package com.gpo.yoin.data.remote.musicbrainz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicBrainzBarcodeClientTest {

    private val client = MusicBrainzBarcodeClient()

    @Test
    fun should_readTheFirstRelease_when_theBarcodeIsKnown() {
        val body = """
            {"count":1,"releases":[{"id":"abc-123","title":"Blue Rev","date":"2022-10-07","track-count":14,
             "artist-credit":[{"name":"Alvvays","joinphrase":""}]}]}
        """.trimIndent()
        val release = client.parse(body)!!
        assertEquals("Blue Rev", release.title)
        assertEquals("Alvvays", release.artist)
        assertEquals(2022, release.year)
        assertEquals(14, release.trackCount)
        assertEquals("https://coverartarchive.org/release/abc-123/front-500", release.coverUrl)
    }

    @Test
    fun should_joinCreditedArtists_withTheirPhrases() {
        val body = """
            {"releases":[{"id":"x","title":"Collab","artist-credit":[
              {"name":"A","joinphrase":" & "},{"name":"B","joinphrase":""}]}]}
        """.trimIndent()
        assertEquals("A & B", client.parse(body)!!.artist)
    }

    @Test
    fun should_returnNull_when_noReleaseMatches() {
        assertNull(client.parse("""{"count":0,"releases":[]}"""))
        assertNull(client.parse("not json"))
    }

    @Test
    fun should_keepDigitsOnly_when_normalizingABarcode() {
        assertEquals("0880882472926", MusicBrainzBarcodeClient.normalize("0 880882 47292 6"))
        assertNull(MusicBrainzBarcodeClient.normalize("12345"))
    }
}
