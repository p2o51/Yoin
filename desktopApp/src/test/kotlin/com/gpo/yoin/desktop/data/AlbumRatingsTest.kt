package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.echoes.EchoWritingKind
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Mac 0.8 WP14: your album score and review kept as Android keeps them (NotesAndMemoriesRepository.setAlbumRating /
 * setAlbumReview: one row, 0 clears the score, the review's own time), the score the page shows (albumScore()), the
 * words counted as the rate sheet counts them, and both reaching 回响 / Echoes and Rediscover.
 */
class AlbumRatingsTest {
    private val nav = Account("nav", AccountKind.SUBSONIC, "Navidrome", "http://nd", "demo")
    private val am = Account("am", AccountKind.APPLE_MUSIC, "Apple Music")

    private fun store() = LocalStore(null).also { s -> s.update { it.copy(accounts = listOf(nav, am), activeAccountId = "nav") } }

    @Test
    fun should_keepTheScoreAsAndroid_with0ClearingIt_andTheRowStaying() {
        val s = store()
        s.setAlbumRating("nav", "subsonic", "al-1", 8.6f, now = 100L)
        assertEquals(AlbumRatingRecord("nav", "subsonic", "al-1", 8.6f, null, null, 100L), s.data.value.albumRatings.single())
        // Out of range is clamped (Android coerceIn(0, 10)).
        s.setAlbumRating("nav", "subsonic", "al-1", 12f, now = 200L)
        assertEquals(10f, s.data.value.albumRatings.single().rating)
        s.setAlbumReview("nav", "subsonic", "al-1", "  A winter record  ", now = 300L)
        // 0 clears the score: the row stays (the clear syncs) and keeps its review.
        s.setAlbumRating("nav", "subsonic", "al-1", 0f, now = 400L)
        val row = s.data.value.albumRatings.single()
        assertEquals(0f, row.rating)
        assertNull(row.score)
        assertEquals("A winter record", row.review)
        assertEquals(300L, row.reviewUpdatedAt, "writing the score never moves the review's time")
        assertEquals(400L, row.updatedAt)
    }

    @Test
    fun should_keepTheReviewsTimeForTheSameWords_andDropItWhenCleared() {
        val s = store()
        s.setAlbumReview("nav", "subsonic", "al-1", "First words", now = 100L)
        s.setAlbumRating("nav", "subsonic", "al-1", 7f, now = 150L)
        assertEquals(7f, s.data.value.albumRatings.single().rating, "one row holds both")
        s.setAlbumReview("nav", "subsonic", "al-1", "First words ", now = 200L)
        assertEquals(100L, s.data.value.albumRatings.single().reviewUpdatedAt, "the same words keep their day")
        assertEquals(200L, s.data.value.albumRatings.single().updatedAt)
        s.setAlbumReview("nav", "subsonic", "al-1", "New words", now = 300L)
        assertEquals(300L, s.data.value.albumRatings.single().reviewUpdatedAt)
        s.setAlbumReview("nav", "subsonic", "al-1", "   ", now = 400L)
        val row = s.data.value.albumRatings.single()
        assertNull(row.review)
        assertNull(row.reviewUpdatedAt)
        assertEquals(7f, row.rating)
    }

    @Test
    fun should_findTheRowByTheAlbumsServiceAccount_inAndroidsIds() {
        val s = store()
        // Apple Music library albums are keyed as Android keys them ("library:<id>"); catalog ids as they are.
        assertEquals("library:l.abc", androidAlbumId(DesktopSource.APPLE_MUSIC, "l.abc"))
        assertEquals("1440", androidAlbumId(DesktopSource.APPLE_MUSIC, "1440"))
        assertEquals("l.abc", macAlbumId(DesktopSource.APPLE_MUSIC, "library:l.abc"))
        assertEquals("al-1", androidAlbumId(DesktopSource.SUBSONIC, "al-1"))
        s.setAlbumRating("am", "applemusic", "library:l.abc", 9f, now = 1L)
        s.setAlbumRating("nav", "subsonic", "al-1", 6f, now = 1L)
        val d = s.data.value
        assertEquals(9f, d.albumRatingOf(DesktopSource.APPLE_MUSIC, "l.abc")?.rating)
        assertEquals(9f, d.shownAlbumScore(itemKey(DesktopSource.APPLE_MUSIC, ItemKind.ALBUM, "l.abc")))
        // Your score wins over the songs' average on Home and the rail.
        s.setAlbumScore(itemKey(DesktopSource.SUBSONIC, ItemKind.ALBUM, "al-1"), 8.2f)
        s.setAlbumScore(itemKey(DesktopSource.SUBSONIC, ItemKind.ALBUM, "al-2"), 7.5f)
        val shown = s.data.value.shownAlbumScores
        assertEquals(6f, shown["subsonic:album:al-1"])
        assertEquals(7.5f, shown["subsonic:album:al-2"])
    }

    @Test
    fun should_showYourScore_elseTheSongsAverage_elseNone() {
        assertEquals(AlbumScore(AlbumScoreKind.USER_RATING, 8.6f), AlbumScore.of(8.6f, 7.0f, 3))
        assertEquals(AlbumScore(AlbumScoreKind.AVERAGE, 7.0f), AlbumScore.of(0f, 7.0f, 3), "a cleared score falls back")
        assertEquals(AlbumScore(AlbumScoreKind.AVERAGE, 7.0f), AlbumScore.of(null, 7.0f, 3))
        assertEquals(AlbumScoreKind.NONE, AlbumScore.of(null, null, 0).kind)
        assertNull(AlbumScore.of(null, null, 0).shown)
    }

    @Test
    fun should_countTheWordsAsTheRateSheet_shortCommentUpTo360() {
        assertEquals(5, AlbumReviewLength.count("hello"))
        // Code points, not UTF-16 units (an emoji is one).
        assertEquals(3, AlbumReviewLength.count("a😀b"))
        // Markdown marks don't count.
        assertEquals(4, AlbumReviewLength.count("**bold**"))
        assertTrue(AlbumReviewLength.isShortComment("x".repeat(360)))
        assertFalse(AlbumReviewLength.isShortComment("x".repeat(361)))
    }

    @Test
    fun should_echoTheAlbumsScoreAndReview_onTheirDays() = runBlocking {
        val zone = ZoneOffset.UTC
        fun at(iso: String) = java.time.Instant.parse(iso).toEpochMilli()
        val d = StoreData(
            accounts = listOf(nav), activeAccountId = "nav",
            albumRatings = listOf(
                AlbumRatingRecord("nav", "subsonic", "al-1", 9.2f, "Written for the walk home along the water.", at("2023-12-05T08:00:00Z"), at("2024-12-05T09:00:00Z")),
                // An album nothing names (not in the library, never played here): left out, as Android's ledger does.
                AlbumRatingRecord("nav", "subsonic", "al-unknown", 8f, null, null, at("2024-12-05T09:00:00Z")),
            ),
        )
        val albums = mapOf("nav" to listOf(LibraryItem("al-1", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono", coverRef = "al-1")))
        val inputs = MacEchoes.inputs(d, albums, zone)
        val kinds = inputs.writings.associate { it.id to it.kind }
        assertEquals(mapOf("album-rating:nav|subsonic|al-1" to EchoWritingKind.AlbumRating, "review:nav|subsonic|al-1" to EchoWritingKind.Review), kinds)
        val day = MacEchoes.day(LocalDate.of(2026, 12, 5), inputs)
        val copy = MacEchoes.Copy.of(day, MacEchoes.English)
        val all = copy.cards + copy.row
        val review = all.single { it.key == "w:review:nav|subsonic|al-1" }
        assertEquals("Harbor Lights", review.title)
        assertEquals("Written for the walk home along the water.", review.words)
        assertEquals("Review · 2023", review.footer)
        val rated = all.single { it.key == "w:album-rating:nav|subsonic|al-1" }
        assertEquals(9.2f, rated.score)
        assertEquals("2 years ago · Rated · 9.2", rated.label)
        assertEquals("nav|subsonic|al-1", rated.albumKey)
    }

    @Test
    fun should_bringBackAnAlbumYouScored_withYourScore() {
        val day = 24L * 60 * 60 * 1000
        val now = 1_000L * day
        val snap = TrackSnapshot("s1", DesktopSource.SUBSONIC, "Song", "Artist", "Album al-1", "al-1", null, "al-1")
        val d = StoreData(
            accounts = listOf(nav), activeAccountId = "nav",
            plays = listOf(PlayRecord(snap, "nav", now - 200 * day)),
            albumRatings = listOf(
                AlbumRatingRecord("nav", "subsonic", "al-1", 9.4f, null, null, now - 300 * day),
                // Reviewed, never played here: a note card.
                AlbumRatingRecord("nav", "subsonic", "al-2", 0f, "Never played on the Mac", now - 400 * day, now - 400 * day),
            ),
        )
        val library = listOf(
            LibraryItem("al-1", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Album al-1", "Artist", songCount = 10),
            LibraryItem("al-2", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Album al-2", "Artist", songCount = 10),
        )
        val (candidates, _) = MacRediscover.inputs(d, nav, DesktopSource.SUBSONIC, library)
        val al1 = candidates.single { it.albumId == "al-1" }
        assertEquals(9.4f, al1.albumRating)
        assertEquals(9.4f, rediscoverScore(al1), "your score, past the songs' coverage gate")
        val al2 = assertNotNull(candidates.singleOrNull { it.albumId == "al-2" })
        assertTrue(al2.hasAlbumReview)
        val shelf = MacRediscover.shelf(d, nav, DesktopSource.SUBSONIC, library, now)
        assertEquals(listOf("album:al-1", "album:al-2"), shelf.map { it.key })
        assertEquals(9.4f, shelf[0].score)
        assertTrue(shelf[1].fromNotes && shelf[1].hasReview)
    }
}
