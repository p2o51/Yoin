package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.shared.openin.YoinMusicLinkService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareElsewhereMatcherTest {

    private val yoru = ShareSubject(
        kind = ShareKind.Track,
        title = "夜に駆ける",
        artist = "YOASOBI",
        album = "THE BOOK",
        durationSec = 261,
        isrc = "JPP301900716",
    )

    private fun track(title: String, artist: String = "YOASOBI", duration: Int? = 261, isrc: String? = null, via: Boolean = false) =
        ShareCandidate(
            service = YoinMusicLinkService.QQMusic,
            kind = ShareKind.Track,
            title = title,
            artist = artist,
            url = "https://y.qq.com/n/ryqq/songDetail/${title.hashCode()}",
            durationSec = duration,
            isrc = isrc,
            viaAggregate = via,
        )

    @Test
    fun should_rateSameRecording_when_isrcMatches() {
        val rated = ShareElsewhereMatcher.rate(yoru, track("夜に駆ける", isrc = "jpp301900716"))
        assertEquals(ShareMatch.SameRecording, rated.match)
    }

    @Test
    fun should_rateLikely_when_catalogueAddsTranslatedSubtitle() {
        val rated = ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (向夜晚奔去)"))
        assertEquals(ShareMatch.Likely, rated.match)
    }

    @Test
    fun should_rateVariant_when_titleNamesAnotherTake() {
        assertEquals(ShareMatch.Variant, ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (伴奏)")).match)
        assertEquals(ShareMatch.Variant, ShareElsewhereMatcher.rate(yoru, track("夜に駆ける - From THE FIRST TAKE", duration = 269)).match)
        assertEquals(ShareMatch.Variant, ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (Live)")).match)
    }

    @Test
    fun should_rateVariant_when_lengthIsOffBeyondTolerance() {
        val rated = ShareElsewhereMatcher.rate(yoru, track("夜に駆ける", duration = 270))
        assertEquals(ShareMatch.Variant, rated.match)
        assertTrue(ShareElsewhereMatcher.durationOff(yoru, rated))
    }

    @Test
    fun should_rateOther_when_anotherArtistsCover() {
        val rated = ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (Piano Cover)", artist = "Animenz", duration = 276))
        assertEquals(ShareMatch.Other, rated.match)
    }

    @Test
    fun should_rateLikely_when_artistIsWrittenInAnotherScript() {
        val subject = yoru.copy(artist = "Hikaru Utada", title = "First Love", durationSec = 257, isrc = null)
        val rated = ShareElsewhereMatcher.rate(subject, track("First Love", artist = "宇多田ヒカル", duration = 257))
        assertEquals(ShareMatch.Likely, rated.match)
    }

    @Test
    fun should_tellMixesApart_when_subjectIsAnotherEdition() {
        val subject = yoru.copy(title = "First Love (2022 Mix)", artist = "宇多田ヒカル", durationSec = 258, isrc = null)
        assertEquals(ShareMatch.Likely, ShareElsewhereMatcher.rate(subject, track("First Love (2022 Mix)", "宇多田ヒカル", 258)).match)
        assertEquals(ShareMatch.Variant, ShareElsewhereMatcher.rate(subject, track("First Love (2014 Remastered)", "宇多田ヒカル", 257)).match)
    }

    @Test
    fun should_trustSongLinkPairing_when_noIsrcToCompare() {
        val rated = ShareElsewhereMatcher.rate(yoru.copy(isrc = null), track("Yoru ni Kakeru", artist = "YOASOBI", via = true))
        assertEquals(ShareMatch.Likely, rated.match)
    }

    @Test
    fun should_orderByMatchThenScore_when_ranking() {
        val ranked = ShareElsewhereMatcher.rank(
            yoru,
            listOf(
                track("夜に駆ける (Piano Cover)", artist = "Animenz", duration = 276),
                track("夜に駆ける (伴奏)"),
                track("夜に駆ける (向夜晚奔去)"),
                track("夜に駆ける", isrc = "JPP301900716"),
            ),
        )
        assertEquals(
            listOf(ShareMatch.SameRecording, ShareMatch.Likely, ShareMatch.Variant, ShareMatch.Other),
            ranked.map { it.match },
        )
    }

    @Test
    fun should_dropDuplicateLinks_when_ranking() {
        val same = track("夜に駆ける")
        assertEquals(1, ShareElsewhereMatcher.rank(yoru, listOf(same, same)).size)
    }

    @Test
    fun should_matchAlbumsByTitleAndArtist() {
        val album = ShareSubject(kind = ShareKind.Album, title = "THE BOOK", artist = "YOASOBI")
        fun a(title: String, artist: String) = ShareCandidate(
            YoinMusicLinkService.NetEaseMusic, ShareKind.Album, title, artist, "https://music.163.com/album?id=${title.hashCode()}",
        )
        assertEquals(ShareMatch.Likely, ShareElsewhereMatcher.rate(album, a("THE BOOK", "YOASOBI")).match)
        assertEquals(ShareMatch.Other, ShareElsewhereMatcher.rate(album, a("THE BOOK 3", "Someone Else")).match)
    }

    @Test
    fun should_matchArtistsByName() {
        val artist = ShareSubject(kind = ShareKind.Artist, title = "YOASOBI")
        fun a(name: String) = ShareCandidate(YoinMusicLinkService.QQMusic, ShareKind.Artist, name, null, "https://y.qq.com/$name")
        assertEquals(ShareMatch.Likely, ShareElsewhereMatcher.rate(artist, a("YOASOBI")).match)
        assertEquals(ShareMatch.Other, ShareElsewhereMatcher.rate(artist, a("幾田りら")).match)
    }

    @Test
    fun should_readAsidesApart_when_scoringTitles() {
        assertEquals("夜に駆ける", ShareElsewhereMatcher.coreTitle("夜に駆ける (向夜晚奔去)"))
        assertEquals("夜に駆ける", ShareElsewhereMatcher.coreTitle("夜に駆ける (伴奏)"))
        assertEquals(setOf("instrumental"), ShareElsewhereMatcher.versionTags("夜に駆ける (伴奏)"))
        assertFalse(ShareElsewhereMatcher.versionTags("Original Mix").contains("mix"))
    }

    @Test
    fun should_rateLikely_when_spotifyWritesTheEditionAfterADash() {
        val subject = yoru.copy(title = "First Love (2022 Mix)", artist = "宇多田ヒカル", durationSec = 258, isrc = null)
        val rated = ShareElsewhereMatcher.rate(subject, track("First Love - 2022 Mix", "宇多田ヒカル", 258))
        assertEquals(ShareMatch.Likely, rated.match)
    }

    @Test
    fun should_markOtherVersion_when_qualifiersDifferAndLengthAgrees() {
        val subject = yoru.copy(title = "First Love (2022 Mix)", artist = "宇多田ヒカル", durationSec = 258, isrc = "JPB602201122")
        val remaster = ShareElsewhereMatcher.rate(subject, track("First Love (2014 Remastered)", "宇多田ヒカル", 257))
        assertTrue(remaster.otherVersion)
        assertEquals(ShareMatch.Variant, remaster.match)
        assertTrue(ShareElsewhereMatcher.rate(subject, track("First Love", "宇多田ヒカル", 257)).otherVersion)
        assertTrue(ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (Acoustic)")).otherVersion)
        assertTrue(ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (TV size)", duration = 90)).otherVersion)
        assertTrue(ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (伴奏)")).otherVersion)
        // The same edition however it is written, a translated aside, or an ISRC match: not another version.
        assertFalse(ShareElsewhereMatcher.rate(subject, track("First Love - 2022 Mix", "Hikaru Utada", 258)).otherVersion)
        assertFalse(ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (向夜晚奔去)")).otherVersion)
        assertFalse(ShareElsewhereMatcher.rate(yoru, track("夜に駆ける (Live)", isrc = "JPP301900716")).otherVersion)
        assertEquals(setOf("remaster 2014"), ShareElsewhereMatcher.versionTags("First Love (2014 Remastered)"))
        assertEquals(ShareElsewhereMatcher.versionTags("Song - Remastered 2014"), ShareElsewhereMatcher.versionTags("Song (2014 Remaster)"))
    }

    @Test
    fun should_neverLeadWithOtherVersion_when_sameVersionCandidateExists() {
        val subject = yoru.copy(title = "First Love (2022 Mix)", artist = "宇多田ヒカル", durationSec = 258, isrc = null)
        val ranked = ShareElsewhereMatcher.rank(
            subject,
            listOf(
                track("First Love (2014 Remastered)", "宇多田ヒカル", 258),
                track("First Love", "宇多田ヒカル", 258),
                // Same edition, but its length is well off: still leads over the other versions.
                track("First Love (2022 Mix)", "宇多田ヒカル", 266),
            ),
        )
        assertEquals("First Love (2022 Mix)", ranked.first().title)
        assertFalse(ranked.first().otherVersion)
        assertTrue(ranked.drop(1).all { it.otherVersion })
    }
}
