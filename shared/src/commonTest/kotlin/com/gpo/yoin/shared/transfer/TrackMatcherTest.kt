package com.gpo.yoin.shared.transfer

import com.gpo.yoin.shared.data.lyrics.traditionalToSimplified
import com.gpo.yoin.shared.sync.testing.assertEquals
import com.gpo.yoin.shared.sync.testing.assertTrue
import kotlin.test.Test

/** Android's TrackMatcherTest, against [MatchTrack]. */
class TrackMatcherTest {

    @Test
    fun should_match_when_titleArtistAndDurationAgree() {
        val source = track("s", "Bohemian Rhapsody - Remastered 2011", "Queen", 354)
        val candidate = track("t", "Bohemian Rhapsody", "Queen", 355)

        val decision = TrackMatcher.choose(source, listOf(candidate))

        assertEquals(MatchDecision.Matched(candidate, MatchMethod.Search), decision)
    }

    @Test
    fun should_ignoreFeatureCredits_when_comparingTitlesAndArtists() {
        val source = track("s", "Stay (with Justin Bieber)", "The Kid LAROI, Justin Bieber", 141)
        val candidate = track("t", "STAY", "The Kid LAROI & Justin Bieber", 142)

        val decision = TrackMatcher.choose(source, listOf(candidate))

        assertTrue(decision is MatchDecision.Matched)
    }

    @Test
    fun should_preferTheClosestDuration_when_twoCandidatesScoreAlike() {
        val source = track("s", "Lemon", "Kenshi Yonezu", 255)
        val far = track("far", "Lemon", "Kenshi Yonezu", 258)
        val near = track("near", "Lemon", "Kenshi Yonezu", 255)

        val decision = TrackMatcher.choose(source, listOf(far, near))

        assertEquals("near", (decision as MatchDecision.Matched).track.id)
    }

    @Test
    fun should_beUnsure_when_durationIsBeyondTheTolerance() {
        val source = track("s", "Hey Jude", "The Beatles", 431)
        // Same song, a different edit: 7 s off.
        val candidate = track("t", "Hey Jude", "The Beatles", 424)

        val decision = TrackMatcher.choose(source, listOf(candidate))

        assertTrue(decision is MatchDecision.Ambiguous)
    }

    @Test
    fun should_rejectCandidate_when_durationIsFarOff() {
        val source = track("s", "Hey Jude", "The Beatles", 431)
        val candidate = track("t", "Hey Jude", "The Beatles", 200)

        assertEquals(MatchDecision.NotFound, TrackMatcher.choose(source, listOf(candidate)))
    }

    @Test
    fun should_notMatch_when_artistDiffers() {
        val source = track("s", "Hallelujah", "Jeff Buckley", 414)
        val cover = track("t", "Hallelujah", "Pentatonix", 414)

        assertEquals(MatchDecision.NotFound, TrackMatcher.choose(source, listOf(cover)))
    }

    @Test
    fun should_keepLiveAndRemixApart_when_titlesDifferOnlyByThem() {
        val source = track("s", "Yellow", "Coldplay", 266)
        val live = track("t", "Yellow - Live in Buenos Aires", "Coldplay", 266)

        val decision = TrackMatcher.choose(source, listOf(live))

        assertTrue(decision !is MatchDecision.Matched)
    }

    @Test
    fun should_matchCjkTitles_when_widthAndCaseDiffer() {
        val source = track("s", "夜に駆ける", "YOASOBI", 261)
        val candidate = track("t", "夜に駆ける", "Yoasobi", 261)

        assertTrue(TrackMatcher.choose(source, listOf(candidate)) is MatchDecision.Matched)
    }

    @Test
    fun should_match_when_durationIsUnknownButTitleAndArtistAreExact() {
        val source = track("s", "Creep", "Radiohead", null)
        val candidate = track("t", "Creep", "Radiohead", 238)

        assertTrue(TrackMatcher.choose(source, listOf(candidate)) is MatchDecision.Matched)
    }

    @Test
    fun should_offerTheSong_when_itsArtistIsSpelledInAnotherScript() {
        // YOI-179: a text playlist's 周杰伦 on a Japanese Apple Music account.
        val source = track("s", "晴天", "周杰伦", null)
        val song = track("jay", "晴天", "Jay Chou", 269)
        val other = track("other", "晴天娃娃", "Jay Chou", 200)

        assertEquals(MatchDecision.Ambiguous(listOf(song)), TrackMatcher.choose(source, listOf(other, song)))
    }

    @Test
    fun should_notOfferTheSong_when_onlyTheTitleAgrees() {
        // Two Chinese names that differ are two artists; a Latin title says too little; a live take is another recording.
        assertEquals(MatchDecision.NotFound, TrackMatcher.choose(track("s", "晴天", "周杰伦", null), listOf(track("t", "晴天", "刘若英", 269))))
        assertEquals(MatchDecision.NotFound, TrackMatcher.choose(track("s", "Hello", "周杰伦", null), listOf(track("t", "Hello", "Adele", 295))))
        assertEquals(MatchDecision.NotFound, TrackMatcher.choose(track("s", "晴天", "周杰伦", null), listOf(track("t", "晴天 (Live)", "Jay Chou", 269))))
        assertEquals(MatchDecision.NotFound, TrackMatcher.choose(track("s", "晴天", "周杰伦", 269), listOf(track("t", "晴天", "Jay Chou", 120))))
    }

    @Test
    fun should_returnNotFound_when_thereAreNoCandidates() {
        assertEquals(MatchDecision.NotFound, TrackMatcher.choose(track("s", "Creep", "Radiohead", 238), emptyList()))
    }

    @Test
    fun should_preferTheSameAlbum_when_isrcNamesSeveralTracks() {
        val source = track("s", "Entropy", "Beach Bunny", 221, album = "Emotional Creature")
        val compilation = track("c", "Entropy", "Beach Bunny", 221, album = "Indie Hits 2022")
        val original = track("o", "Entropy", "Beach Bunny", 221, album = "Emotional Creature")

        val decision = TrackMatcher.chooseByIsrc(source, listOf(compilation, original))

        assertEquals(MatchDecision.Matched(original, MatchMethod.Isrc), decision)
    }

    @Test
    fun should_skipIsrcCandidate_when_itsDurationIsFarOff() {
        val source = track("s", "Entropy", "Beach Bunny", 221)
        val otherEdit = track("x", "Entropy", "Beach Bunny", 400)

        assertEquals(MatchDecision.NotFound, TrackMatcher.chooseByIsrc(source, listOf(otherEdit)))
    }

    @Test
    fun should_searchBareTitleAndLeadArtist_when_buildingQuery() {
        val source = track("s", "Peaches (feat. Daniel Caesar & Giveon)", "Justin Bieber, Daniel Caesar", 198)

        assertEquals("Peaches Justin Bieber", TrackMatcher.searchQuery(source))
        assertEquals("Peaches", TrackMatcher.titleQuery(source))
    }

    @Test
    fun should_askTheUser_when_theCandidateIsALiveTake() {
        val source = track("s", "BTTB — Track 4", "Big Thief", 60)
        val live = track("t", "BTTB — Track 4 (Live)", "Big Thief", 60)

        val decision = TrackMatcher.choose(source, listOf(live))

        assertEquals(MatchDecision.Ambiguous(listOf(live)), decision)
    }

    @Test
    fun should_match_when_bothSidesAreTheSameRemix() {
        val source = track("s", "Midnight City - Eric Prydz Remix", "M83", 300)
        val candidate = track("t", "Midnight City (Eric Prydz Remix)", "M83", 301)

        assertTrue(TrackMatcher.choose(source, listOf(candidate)) is MatchDecision.Matched)
    }

    @Test
    fun should_match_when_traditionalChineseMatchesSimplifiedTitleAndArtist() {
        val source = track("s", "雨愛", "楊丞琳", 252)
        val candidate = track("t", "雨爱", "杨丞琳", 252)

        if (traditionalToSimplified("雨愛") == "雨爱") {
            assertEquals("雨爱", TrackMatcher.normalizeTitle("雨愛"))
            assertEquals("杨丞琳", TrackMatcher.normalizeArtist("楊丞琳"))
            assertEquals(MatchDecision.Matched(candidate, MatchMethod.Search), TrackMatcher.choose(source, listOf(candidate)))
        }

        val previous = TrackMatcher.traditionalFold
        TrackMatcher.traditionalFold = { text ->
            text.replace('愛', '爱').replace('楊', '杨').replace('艷', '艳')
        }
        try {
            assertEquals("雨爱", TrackMatcher.normalizeTitle("雨愛"))
            assertEquals("杨丞琳", TrackMatcher.normalizeArtist("楊丞琳"))
            assertEquals(
                MatchDecision.Matched(candidate, MatchMethod.Search),
                TrackMatcher.choose(source, listOf(candidate)),
            )
        } finally {
            TrackMatcher.traditionalFold = previous
        }
    }

    @Test
    fun should_askForTheBareAlbumAndItsFirstArtist_when_searchingAnAlbum() {
        assertEquals("Abbey Road The Beatles", TrackMatcher.albumQuery("Abbey Road (Remastered 2009)", "The Beatles, George Martin"))
        assertEquals("Abbey Road", TrackMatcher.albumQuery("Abbey Road", null))
        // Nothing left once the tags are gone: the name as it is.
        assertEquals("(Remastered) Band", TrackMatcher.albumQuery("(Remastered)", "Band"))
    }

    @Test
    fun should_tellVersionsApart_when_oneTitleIsLive() {
        assertTrue(TrackMatcher.sameVersion("Album", "Album (Deluxe Edition)"))
        assertTrue(!TrackMatcher.sameVersion("Album", "Album (Live)"))
    }

    private fun track(
        id: String,
        title: String,
        artist: String,
        durationSec: Int?,
        album: String? = null,
    ) = MatchTrack(id = id, title = title, artist = artist, album = album, durationSec = durationSec, isrc = null)
}
