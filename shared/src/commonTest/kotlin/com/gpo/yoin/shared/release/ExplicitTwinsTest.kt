package com.gpo.yoin.shared.release

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Fixtures shaped like an Apple Music artist's `albums` relationship (name with Apple's " - Single" / " - EP",
 * artistName, releaseDate, trackCount, contentRating, isSingle), as the owner saw SZA's page on 11-27.
 */
class ExplicitTwinsTest {

    private fun copy(
        name: String,
        rating: ContentRating?,
        date: String? = "2024-12-20",
        tracks: Int? = 15,
        artist: String? = "SZA",
        kind: ReleaseType? = ReleaseType.Album,
    ) = AlbumCopy(name, artist, date, tracks, null, rating, kind)

    private fun release(copy: AlbumCopy, plays: Int = 0, rated: Boolean = false) = TwinCandidate(copy, plays, rated)

    private val lanaE = copy("SOS Deluxe: LANA", ContentRating.Explicit)
    private val lanaC = copy("SOS Deluxe: LANA", ContentRating.Clean)
    private val girlE = copy("girl, get up. - Single", ContentRating.Explicit, "2024-10-11", 1, kind = ReleaseType.Single)
    private val girlC = girlE.copy(rating = ContentRating.Clean)

    @Test
    fun should_pair_when_anExplicitAndACleanEditionShareEverythingElse() {
        assertTrue(ExplicitTwins.areTwins(lanaE, lanaC))
        assertTrue(ExplicitTwins.areTwins(girlC, girlE))
    }

    @Test
    fun should_notPair_when_theRatingsAreTheSameOrUnknown() {
        assertFalse(ExplicitTwins.areTwins(lanaE, lanaE))
        assertFalse(ExplicitTwins.areTwins(lanaE, lanaE.copy(rating = null)))
        // AlbumDuplicates still keeps the two editions apart: that rule is unchanged.
        assertFalse(AlbumDuplicates.likelySameRelease(lanaE, lanaC))
    }

    @Test
    fun should_notPair_when_anotherFieldDiffers() {
        assertFalse(ExplicitTwins.areTwins(lanaE, lanaC.copy(releaseDate = "2024-12-23", trackCount = null)))
        assertFalse(ExplicitTwins.areTwins(lanaE, lanaC.copy(trackCount = 14)))
        assertFalse(ExplicitTwins.areTwins(lanaE, lanaC.copy(name = "SOS")))
        assertFalse(ExplicitTwins.areTwins(lanaE, lanaC.copy(artist = "Doechii")))
        assertFalse(ExplicitTwins.areTwins(girlE, girlC.copy(kind = ReleaseType.EP)))
    }

    @Test
    fun should_pair_when_appleDatesTheCleanEditionADayOrTwoApart() {
        // The owner's tablet: explicit 2025-12-30, clean 2025-12-29.
        assertTrue(ExplicitTwins.areTwins(girlE.copy(releaseDate = "2025-12-30"), girlC.copy(releaseDate = "2025-12-29")))
        assertTrue(ExplicitTwins.twinDates("2025-12-31", "2026-01-01"))
        assertTrue(ExplicitTwins.twinDates("2024-02-28", "2024-03-01"))
        assertFalse(ExplicitTwins.twinDates("2023-02-28", "2023-03-03"))
        assertFalse(ExplicitTwins.twinDates("2024-06-28", "2024-06-25"))
        // Without a full day on both, the shared precision decides, as before.
        assertTrue(ExplicitTwins.twinDates("2025-12", "2025-12-30"))
        assertFalse(ExplicitTwins.twinDates("2025-11", "2025-12-01"))
    }

    @Test
    fun should_pairByTrackCount_when_bothKnowIt() {
        // SZA's "SOS Deluxe: LANA": explicit 38 tracks (2024-12-20) beside clean 42 tracks (2025-02-08).
        val e38 = copy("SOS Deluxe: LANA", ContentRating.Explicit, "2024-12-20", 38)
        val c42 = copy("SOS Deluxe: LANA", ContentRating.Clean, "2025-02-08", 42)
        assertFalse(ExplicitTwins.areTwins(e38, c42))
        // The explicit 42-track edition is the clean one's twin, seven weeks apart: equal counts, dates not compared.
        assertTrue(ExplicitTwins.areTwins(e38.copy(trackCount = 42), c42))
        // Without a count on one side the dates decide, and seven weeks is too far.
        assertFalse(ExplicitTwins.areTwins(e38.copy(trackCount = null), c42))
    }

    @Test
    fun should_compareNamesWithoutTheKindSuffixOrTheEditionBracket() {
        assertEquals("girl, get up.", ExplicitTwins.twinName("girl, get up. - Single"))
        assertEquals("ctrl", ExplicitTwins.twinName("Ctrl (Clean Version)"))
        assertEquals("ctrl (deluxe)", ExplicitTwins.twinName("Ctrl (Deluxe)"))
        assertTrue(ExplicitTwins.areTwins(copy("Ctrl", ContentRating.Explicit), copy("Ctrl [Clean]", ContentRating.Clean)))
    }

    @Test
    fun should_keepTheExplicitEdition_when_theUserHasNoPreferenceOrHistory() {
        assertEquals(listOf(0), ExplicitTwins.collapse(listOf(release(lanaE), release(lanaC)), preferClean = false))
        assertEquals(listOf(1), ExplicitTwins.collapse(listOf(release(lanaC), release(lanaE)), preferClean = false))
        assertEquals(listOf(1), ExplicitTwins.collapse(listOf(release(lanaE), release(lanaC)), preferClean = true))
    }

    @Test
    fun should_keepTheEditionTheUserRatedOrPlayed() {
        assertEquals(listOf(1), ExplicitTwins.collapse(listOf(release(lanaE), release(lanaC, plays = 2)), false))
        assertEquals(
            listOf(0),
            ExplicitTwins.collapse(listOf(release(lanaE, rated = true), release(lanaC, plays = 9)), preferClean = true),
        )
    }

    @Test
    fun should_showEachPairOnce_when_anArtistListsSeveral() {
        val saturn = copy("Saturn - Single", ContentRating.Explicit, "2024-09-27", 1, kind = ReleaseType.Single)
        val list = listOf(release(lanaE), release(lanaC), release(girlE), release(girlC, plays = 1), release(saturn))
        assertEquals(listOf(0, 3, 4), ExplicitTwins.collapse(list, preferClean = false))
    }

    @Test
    fun should_keepTheKeptCopyInItsOwnPlace_when_theListIsSortedByDate() {
        // Tablet 11-30: the explicit 42-track LANA (2024-12-20) kept over the clean one (2025-02-08) must stay
        // under 2024, not take the clean copy's 2025 slot.
        val c42 = copy("SOS Deluxe: LANA", ContentRating.Clean, "2025-02-08", 42)
        val e42 = copy("SOS Deluxe: LANA", ContentRating.Explicit, "2024-12-20", 42)
        val e38 = copy("SOS Deluxe: LANA", ContentRating.Explicit, "2024-12-20", 38)
        val pt = copy("PT Cruiser - Single", ContentRating.Explicit, "2025-10-15", 1, kind = ReleaseType.Single)
        val list = listOf(release(pt), release(c42), release(e42), release(e38))
        assertEquals(listOf(0, 2, 3), ExplicitTwins.collapse(list, preferClean = false))
        assertEquals(listOf(0, 1, 3), ExplicitTwins.collapse(list, preferClean = true))
    }
}
