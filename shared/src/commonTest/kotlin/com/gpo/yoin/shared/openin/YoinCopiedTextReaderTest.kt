package com.gpo.yoin.shared.openin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a copied text is taken for (YOI-226). Songs and names are invented, the links' ids too. */
class YoinCopiedTextReaderTest {

    private fun read(text: String) = YoinCopiedTextReader.read(text)
    private val album = "https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL?si=abc"
    private val track = "https://open.spotify.com/intl-ja/track/7k8L9m0N1o2P3q4R5s6T7u"

    @Test
    fun should_beSongs_when_theTextIsAnAnswerWithAList() {
        val copied = read("以下の通りです。\n1. 夜の庭 / 白瀬ナギ\n2. Citron / Otto Vale\n3. Glass Harbour / The Paper Lamps")
        assertEquals(YoinCopiedKind.Songs, copied.kind)
        assertEquals(listOf("夜の庭", "Citron", "Glass Harbour"), copied.list.songs.map { it.title })
        assertEquals(YoinCopiedKind.Songs, read("夜の庭\nCitron\nGlass Harbour").kind)
    }

    @Test
    fun should_beTheLink_when_textStandsAroundIt() {
        for (text in listOf(album, "Listen to Tidewater by The Paper Lamps on Spotify! $album", "Tidewater\nThe Paper Lamps\n$album")) {
            val copied = read(text)
            assertEquals(YoinCopiedKind.Links, copied.kind, text)
            assertEquals(YoinMusicLinkKind.Album, copied.links.single().music?.kind)
            assertEquals("open.spotify.com", copied.links.single().host)
        }
        assertEquals(true, read("夜の庭 - 白瀬ナギ\n$track").links.single().isSong)
        assertEquals(2, read("$album\n$track\n$album&x=1").links.size)
    }

    @Test
    fun should_keepSongsAndTheLinkBeside_when_aListHasBoth() {
        val copied = read("1. 夜の庭 - 白瀬ナギ $track\n2. Citron - Otto Vale\n3. Glass Harbour - The Paper Lamps\n$album")
        assertEquals(YoinCopiedKind.Songs, copied.kind)
        assertEquals(3, copied.list.songs.size)
        assertEquals(listOf(YoinMusicLinkKind.Album), copied.links.map { it.music?.kind })
    }

    @Test
    fun should_standWithItsHost_when_theAddressIsNoMusicLink() {
        val link = read("https://www.example.com/watch?v=1").links.single()
        assertNull(link.music)
        assertEquals("example.com", link.host)
        assertEquals(YoinCopiedKind.Nothing, read("The page www.example.com/watch says a great many things about this and that band, and none of them is a song title at all").kind)
    }

    @Test
    fun should_beOneName_when_oneOrTwoShortLinesWereCopied() {
        assertEquals(listOf("夜の庭"), read(" 夜の庭 \n").name)
        assertEquals(listOf("夜の庭 - 白瀬ナギ"), read("夜の庭 - 白瀬ナギ").name)
        assertEquals(YoinCopiedKind.Name, read("Glass Harbour\nThe Paper Lamps").kind)
        assertEquals(listOf("Glass Harbour"), read("Here is the text from the image:\n\"Glass Harbour\"").name)
    }

    @Test
    fun should_beNothing_when_noSongIsInIt() {
        assertEquals(YoinCopiedKind.Nothing, read("  \n ").kind)
        assertEquals(YoinCopiedKind.Nothing, read("🎵🎵").kind)
        assertEquals(YoinCopiedKind.Nothing, read("この画像には手書きの文字は見当たりませんでした。別の画像をお試しください。").kind)
        assertEquals(YoinCopiedKind.Nothing, read("I couldn't find any handwritten text in this image. Would you like to try another one?").kind)
    }

    @Test
    fun should_dropTheLoneQuote_when_theTitleWasQuoted() {
        val copied = read("- \"Glass Harbour\" by The Paper Lamps\n- \"Citron\" by Otto Vale")
        assertEquals(listOf("Glass Harbour", "Citron"), copied.list.songs.map { it.title })
    }

    @Test
    fun should_readTheTwoLinesAsOneSong_when_theyAreJoined() {
        fun joined(a: String, b: String) = YoinCopiedTextReader.join(a, b, YoinTextSongRule.Auto)?.let { it.title to it.artist }
        assertEquals("夜の庭" to "白瀬ナギ", joined("1. 夜の庭", "白瀬ナギ"))
        assertEquals("Glass Harbour" to "The Paper Lamps", joined("Glass", "Harbour / The Paper Lamps"))
    }
}
