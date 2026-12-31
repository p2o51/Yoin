package com.gpo.yoin.shared.tidecode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Which number of Apple Music's catalogue a playing song may print (YOI-246). A card must never open another song: in doubt
 * there is no code.
 */
class TideSongMatcherTest {
    private fun song(
        title: String,
        artist: String,
        seconds: Int? = 240,
        album: String? = null,
        isrc: String? = null,
        explicit: Boolean? = null,
    ) = TideSong(title, artist, album, seconds, isrc, explicit)

    private fun row(
        number: String,
        title: String,
        artist: String,
        seconds: Int? = 240,
        album: String? = null,
        isrc: String? = null,
        released: String? = null,
        explicit: Boolean = false,
    ) = TideCandidate(number, title, artist, album, seconds, isrc, released, explicit)

    private fun number(song: TideSong, vararg rows: TideCandidate) = TideSongMatcher.choose(song, rows.toList())?.number

    @Test
    fun should_takeTheSameSong_howeverItsCreditsAndEditionAreWritten() {
        val it = row("7", "Paper Moonrise (feat. Otto Vale)", "Nagi Shirase & Otto Vale", 241)
        assertEquals("7", number(song("Paper Moonrise", "Nagi Shirase"), it))
        assertEquals("7", number(song("paper moonrise - feat. Otto Vale", "Nagi Shirase, Otto Vale"), it))
        assertEquals("7", number(song("Paper Moonrise", "Nagi Shirase"), row("7", "Paper Moonrise (Remastered 2011)", "Nagi Shirase", 239)))
        assertEquals("7", number(song("Paper Moonrise - 2011 Remaster", "Nagi Shirase"), row("7", "Paper Moonrise", "Nagi Shirase", 239)))
        assertEquals("7", number(song("Café Tide", "The Paper Lamps"), row("7", "Cafe Tide", "Paper Lamps")))
    }

    @Test
    fun should_neverTakeAnotherRecording() {
        val plain = song("Glass Harbour", "The Paper Lamps", album = "Tidewater")
        for (title in listOf(
            "Glass Harbour (Live)", "Glass Harbour - Live at the Pier", "Glass Harbour (Remix)", "Glass Harbour (Mono Tide Remix)",
            "Glass Harbour (Instrumental)", "Glass Harbour (伴奏)", "Glass Harbour (现场版)", "Glass Harbour (Acoustic Version)",
            "Glass Harbour (Cover)", "Glass Harbour (Demo)", "Glass Harbour (2019 Mix)", "Glass Harbour (Sped Up)", "Glass Harbour (TV Size)",
            "Glass Harbour (The Lamps' Version)", "Glass Harbour (粤语版)", "Glass Harbour (Ten Minute Version)", "Glass Harbours", "Glass Harbour II",
        )) {
            assertNull(number(plain, row("7", title, "The Paper Lamps", album = "Tidewater")), title)
            assertNull(number(song(title, "The Paper Lamps"), row("7", "Glass Harbour", "The Paper Lamps")), "$title playing")
        }
    }

    @Test
    fun should_takeTheSameVersion_whereverTheWordForItStands() {
        val live = song("Glass Harbour - Live", "The Paper Lamps", album = "Lamps on the Pier")
        assertEquals("7", number(live, row("7", "Glass Harbour (Live)", "The Paper Lamps")))
        assertEquals("7", number(song("晴れ (伴奏)", "遠野リツ"), row("7", "晴れ (Instrumental)", "遠野リツ")))
        // The album alone says that it is a concert.
        val concert = row("7", "Glass Harbour", "The Paper Lamps", album = "Live at the Pier")
        assertNull(number(song("Glass Harbour", "The Paper Lamps", album = "Tidewater"), concert))
        assertEquals("7", number(song("Glass Harbour", "The Paper Lamps", album = "Live at the Pier"), concert))
        assertNull(number(song("夜航", "林小舟", album = "夜航"), row("7", "夜航", "林小舟", album = "夜航 世界巡回演唱会")))
    }

    @Test
    fun should_readTheVersion_besideItsCredits() {
        val edit = row("7", "Glass Harbour (feat. Otto Vale & Nagi Shirase) [Radio Edit]", "The Paper Lamps, Otto Vale & Nagi Shirase", 208)
        assertEquals("7", number(song("Glass Harbour (Radio Edit - feat. Otto Vale and Nagi Shirase)", "The Paper Lamps", 208), edit))
        assertNull(number(song("Glass Harbour (feat. Otto Vale)", "The Paper Lamps", 208), edit))
    }

    @Test
    fun should_takeAConcertsSong_calledLiveByOneServiceOnly_onTheSameAlbumAlone() {
        val live = row("7", "夜航 (Live)", "林小舟", album = "2004 小舟演唱会 (Live)")
        assertEquals("7", number(song("夜航", "林小舟", album = "2004 小舟演唱会"), live))
        assertNull(number(song("夜航", "林小舟", album = "2019 地表巡回演唱会"), live), "another concert")
        assertNull(number(song("夜航", "林小舟", album = "夜航"), live))
    }

    @Test
    fun should_knowAnArtist_whoWritesTheNameInTwoScripts() {
        val it = row("7", "泡沫之外", "林小舟")
        assertEquals("7", number(song("泡沫之外", "X.Z.L.林小舟"), it))
        assertEquals("7", number(song("泡沫之外", "X.Z.L.林小舟"), it.copy(artist = "X.Z.L.")))
        assertEquals("7", number(song("泡沫之外", "林小舟"), it.copy(artist = "Xiao Zhou 林小舟")))
        assertNull(number(song("泡沫之外", "DJ林小"), it))
        assertNull(number(song("泡沫之外", "DJ 林小舟"), it.copy(artist = "DJ")), "two letters name nobody")
    }

    @Test
    fun should_wantTheArtist_andTheLength() {
        val plain = song("Hello", "Otto Vale")
        assertNull(number(plain, row("7", "Hello", "Mono Tide")))
        assertNull(number(plain, row("7", "Hello", "Otto Vale", 244)), "four seconds off")
        assertEquals("7", number(plain, row("7", "Hello", "Otto Vale", 243)))
        assertNull(number(plain, row("7", "Hello", "Otto Vale", null)))
        assertNull(number(song("Hello", "Otto Vale", null), row("7", "Hello", "Otto Vale")), "a file without a length")
        // A cover under a name in another script can't be told from the artist's own.
        assertNull(number(song("晴天", "Jay Chou"), row("7", "晴天", "周杰伦")))
        assertNull(number(song("Hello", "Various Artists"), row("7", "Hello", "Various Artists")))
    }

    @Test
    fun should_readTraditionalAndSimplifiedAsOne_whereTheDeviceCan() {
        // Plain equality everywhere; the fold itself is the platform's (TrackMatcher).
        assertEquals("7", number(song("告白气球", "周杰伦", 215), row("7", "告白气球", "周杰伦", 215)))
    }

    @Test
    fun should_goByTheIsrc_beforeTheNames() {
        val playing = song("夜に駆ける", "YOASOBI", 261, isrc = "JPP302000001")
        val other = row("1", "夜に駆ける", "YOASOBI", 261, isrc = "JPP302000009")
        val same = row("2", "Racing into the Night", "ヨアソビ", 258, isrc = "jpp302000001")
        assertEquals("2", number(playing, other, same))
        // A code tagged on the wrong file: the length gives it away.
        assertNull(number(playing, same.copy(durationSec = 200)))
    }

    @Test
    fun should_pickOneNumberByAFixedRule_whenTheSongIsOnSeveralReleases() {
        val single = row("30", "Citron", "Otto Vale", album = "Citron - Single", released = "2018-02-01")
        val album = row("20", "Citron", "Otto Vale", album = "Peel", released = "2018-09-14")
        val best = row("10", "Citron", "Otto Vale", album = "Best Of", released = "2022-01-01")
        for (rows in listOf(arrayOf(single, album, best), arrayOf(best, album, single), arrayOf(album, best, single))) {
            assertEquals("20", number(song("Citron", "Otto Vale", album = "Peel"), *rows), "the album that plays")
            assertEquals("20", number(song("Citron", "Otto Vale", album = "Peel (Deluxe Edition)"), *rows))
            assertEquals("30", number(song("Citron", "Otto Vale"), *rows), "else the first release")
            assertEquals("30", number(song("Citron", "Otto Vale", album = "Somewhere else"), *rows))
        }
        val undated = row("5", "Citron", "Otto Vale")
        assertEquals("30", number(song("Citron", "Otto Vale"), undated, single))
        assertEquals("5", number(song("Citron", "Otto Vale"), undated.copy(number = "11"), undated))
    }

    @Test
    fun should_keepTheWordsTheListenerHears_cleanOrExplicit() {
        val clean = row("1", "Citron", "Otto Vale", released = "2018-01-01")
        val explicit = row("2", "Citron", "Otto Vale", released = "2018-01-01", explicit = true)
        assertEquals("2", number(song("Citron", "Otto Vale", explicit = true), clean, explicit))
        assertEquals("1", number(song("Citron", "Otto Vale", explicit = false), clean, explicit))
        assertEquals("2", number(song("Citron", "Otto Vale"), clean, explicit), "unknown: the song as it was made")
        assertEquals("1", number(song("Citron", "Otto Vale", explicit = true), clean), "the only one there is")
    }

    @Test
    fun should_askForNothing_whenTheSongIsNotNamed() {
        for (unnamed in listOf(
            song("", "Otto Vale"), song("Citron", ""), song("Citron", "Unknown Artist"), song("Citron", "[Unknown Artist]"),
            song("Citron", "<unknown>"), song("Citron", "未知艺术家"), song("Track 01", "Unknown"), song("Citron", "Otto Vale", null),
            song("Citron", "Various Artists"),
        )) {
            assertEquals(false, TideSongMatcher.askable(unnamed), "$unnamed")
        }
        assertEquals(true, TideSongMatcher.askable(song("Citron", "Otto Vale")))
        assertEquals(true, TideSongMatcher.askable(song("Citron", "Otto Vale", null, isrc = "JPP302000001")))
    }

    @Test
    fun should_askTheStoresWhereTheNamesAreWrittenSo_theListenersOwnFirst() {
        assertEquals(listOf("jp", "us"), TideSongMatcher.stores(song("Hello", "Otto Vale"), "jp"))
        assertEquals(listOf("us", "jp"), TideSongMatcher.stores(song("夜の庭", "Otto Vale"), "us"))
        assertEquals(listOf("us", "jp"), TideSongMatcher.stores(song("夜の庭", "白瀬ナギ"), "us"))
        assertEquals(listOf("cn", "jp", "us"), TideSongMatcher.stores(song("夜航", "Otto Vale"), "cn"))
        assertEquals(listOf("cn", "tw", "jp"), TideSongMatcher.stores(song("夜航", "林小舟"), "cn"))
        assertEquals(listOf("jp", "cn", "tw"), TideSongMatcher.stores(song("雨停之前", "陈默然"), "jp"))
        assertEquals(listOf("cn", "kr"), TideSongMatcher.stores(song("봄밤", "린"), "cn"))
        assertEquals(listOf("us"), TideSongMatcher.stores(song("Hello", "Otto Vale"), "us"))
    }
}
