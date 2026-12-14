package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoPickKind
import com.gpo.yoin.shared.echoes.EchoesHomeMode
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * Mac 0.8 WP13: 回响 / Echoes from the Mac's own rows — song and album notes, scores, library release dates and this
 * Mac's plays become :shared's inputs, and Home's cards and row read as Android words them.
 */
class MacEchoesTest {
    private val zone = ZoneOffset.UTC
    private val nav = Account("nav", AccountKind.SUBSONIC, "Navidrome", "http://nd", "demo")
    private fun at(iso: String) = java.time.Instant.parse(iso).toEpochMilli()

    private fun snap(id: String, album: String, albumName: String, title: String = "Song $id") =
        TrackSnapshot(id, DesktopSource.SUBSONIC, title, "Kiri Ono", albumName, album, null, album)

    private fun play(t: TrackSnapshot, iso: String) = PlayRecord(t, "nav", at(iso))

    private fun album(id: String, title: String, released: String?) =
        LibraryItem(id, ItemKind.ALBUM, DesktopSource.SUBSONIC, title, "Mika Hale", coverRef = id, releaseDate = released)

    private val ferry = snap("t1", "al-1", "Harbor Lights", "Night Ferry")

    private fun data(): StoreData = StoreData(
        accounts = listOf(nav),
        activeAccountId = "nav",
        plays = listOf(
            play(ferry, "2024-12-05T12:00:00Z"),
            play(snap("t5", "al-5", "Slow Water"), "2022-12-05T09:00:00Z"),
            play(snap("t6", "al-5", "Slow Water"), "2022-12-05T09:05:00Z"),
            play(snap("t7", "al-5", "Slow Water"), "2022-12-05T20:00:00Z"),
            play(snap("t8", "al-6", "Other Day"), "2022-12-06T09:00:00Z"),
        ),
        notes = mapOf(
            "subsonic:t1" to listOf(
                Note(id = "n1", atMs = 64_000, text = "The lanterns come in on the second verse", createdAt = at("2024-12-05T10:00:00Z"), accountId = "nav", title = "Night Ferry", artist = "Kiri Ono"),
                // An account that's gone: not counted (Android counts the accounts that still exist).
                Note(id = "n-gone", text = "from an old account", createdAt = at("2021-12-05T10:00:00Z"), accountId = "gone"),
            ),
        ),
        albumNotes = mapOf(
            "subsonic:album:al-2" to listOf(Note(id = "an1", text = "A winter record", createdAt = at("2023-12-05T08:00:00Z"), accountId = "nav", title = "Low Tide", artist = "Kiri Ono")),
        ),
        // The same day's score on the noted song merges into the note (the score shows beside the words).
        localRatings = listOf(LocalRating("nav", "subsonic", "t1", 8.6f, 4, needsSync = false, updatedAt = at("2024-12-05T11:00:00Z"))),
    )

    private val albums = mapOf(
        "nav" to listOf(
            album("al-3", "Anniversary", "2016-12-05"),
            album("al-4", "Month Only", "2016-12"),
            album("al-7", "Later", "2019-12-20"),
        ),
    )

    @Test
    fun should_wordTheDayAsAndroid_withNotesAsCardsAndTheRestInTheRow() = runBlocking {
        val day = MacEchoes.day(LocalDate.of(2026, 12, 5), MacEchoes.inputs(data(), albums, zone))
        val copy = MacEchoes.Copy.of(day, MacEchoes.English)
        assertEquals(EchoesHomeMode.Cards, copy.mode(0))

        val (ferryCard, lowTide) = copy.cards
        assertEquals("2 years ago today · you wrote", ferryCard.eyebrow)
        assertEquals("Night Ferry", ferryCard.title)
        assertEquals("Kiri Ono · Harbor Lights", ferryCard.byline)
        assertEquals("The lanterns come in on the second verse", ferryCard.words)
        assertEquals("Note · 2024", ferryCard.footer)
        assertEquals(8.6f, ferryCard.score)
        assertEquals("2 years ago · Note · 8.6", ferryCard.label)
        assertEquals(true, ferryCard.song)
        // A writing opens its album's scrapbook with the song in view, for the account in use only.
        assertEquals(MacEchoes.AlbumRef("nav", DesktopSource.SUBSONIC, "al-1"), ferryCard.openable("nav"))
        assertEquals("t1", ferryCard.songId)
        assertNull(ferryCard.openable("other"))

        assertEquals("3 years ago today · you wrote", lowTide.eyebrow)
        assertEquals("Low Tide", lowTide.title)
        assertEquals("Kiri Ono", lowTide.byline)
        assertEquals("Note · 2023", lowTide.footer)

        assertEquals(listOf(EchoPickKind.Anniversary, EchoPickKind.Listen), copy.row.map { it.kind })
        val (anniversary, listen) = copy.row
        assertEquals("Turns 10", anniversary.band)
        assertEquals("Anniversary", anniversary.title)
        assertEquals("Mika Hale · 2016", anniversary.subtitle)
        assertEquals("4 years ago", listen.band)
        assertEquals("Slow Water", listen.title)
        assertEquals("3 plays that day", listen.subtitle, "the day's plays of the album, summed")
    }

    @Test
    fun should_echoFebruary29OnACommonYearsFebruary28() = runBlocking {
        val d = StoreData(
            accounts = listOf(nav), activeAccountId = "nav",
            albumNotes = mapOf("subsonic:album:al-9" to listOf(Note(id = "leap", text = "Leap day", createdAt = at("2024-02-29T12:00:00Z"), accountId = "nav", title = "Leap"))),
        )
        val inputs = MacEchoes.inputs(d, emptyMap(), zone)
        assertEquals(1, MacEchoes.day(LocalDate.of(2027, 2, 28), inputs).picks.size)
        assertEquals(0, MacEchoes.day(LocalDate.of(2028, 2, 28), inputs).picks.size, "a leap year has its own Feb 29")
    }

    @Test
    fun should_fallBackOrHide_when_theDayHasNothing() = runBlocking {
        val copy = MacEchoes.Copy.of(MacEchoes.day(LocalDate.of(2026, 7, 1), MacEchoes.inputs(data(), albums, zone)), MacEchoes.English)
        assertEquals(EchoesHomeMode.Fallback, copy.mode(fallbackCount = 2))
        assertEquals(EchoesHomeMode.Hidden, copy.mode(fallbackCount = 0))
    }

    @Test
    fun should_readOnlyDayPreciseReleaseDates() {
        assertEquals(EchoDate(2016, 12, 5), MacEchoes.releaseDay("2016-12-05"))
        assertEquals(EchoDate(2016, 12, 5), MacEchoes.releaseDay("2016-12-05T00:00:00Z"))
        assertNull(MacEchoes.releaseDay("2016-12"))
        assertNull(MacEchoes.releaseDay("2016"))
        assertNull(MacEchoes.releaseDay("2016-02-30"))
    }
}
