package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.Test
import kotlin.test.assertEquals

/** The artist page's releases: newest first, explicit / clean twins once (:shared `ExplicitTwins`), Latest on the first. */
class ArtistReleasesTest {
    private fun album(id: String, title: String, date: String, explicit: Boolean = false, clean: Boolean = false) = LibraryItem(
        id = id, kind = ItemKind.ALBUM, source = DesktopSource.SUBSONIC, title = title, subtitle = "Kiri Ono",
        releaseDate = date, songCount = 10, durationSec = 2400, explicit = explicit, clean = clean,
    )

    private val older = album("al-old", "Harbor Lights", "2021-03-01")
    private val explicit = album("al-e", "Night Market", "2024-05-10", explicit = true)
    private val clean = album("al-c", "Night Market", "2024-05-10", clean = true)

    @Test
    fun should_listNewestFirst_andKeepTheExplicitTwin_when_neitherIsPlayedOrRated() {
        val shown = ArtistReleases.shown(listOf(older, clean, explicit))
        assertEquals(listOf("al-e", "al-old"), shown.map { it.id })
        assertEquals(explicit.key, ArtistReleases.latestKey(shown))
    }

    @Test
    fun should_keepTheCleanTwin_when_itIsTheOnePlayedOrRated() {
        val played = ArtistReleases.shown(listOf(older, clean, explicit)) { a ->
            if (a.id == "al-c") ArtistReleases.Engagement(plays = 3, rated = false) else ArtistReleases.Engagement.NONE
        }
        assertEquals(listOf("al-c", "al-old"), played.map { it.id })
        val rated = ArtistReleases.shown(listOf(older, clean, explicit)) { a ->
            when (a.id) {
                "al-c" -> ArtistReleases.Engagement(plays = 0, rated = true)
                "al-e" -> ArtistReleases.Engagement(plays = 9, rated = false)
                else -> ArtistReleases.Engagement.NONE
            }
        }
        assertEquals("al-c", rated.first().id, "a rated edition wins over one played more")
    }

    @Test
    fun should_leaveReleasesAlone_when_noneIsMarked() {
        val plain = listOf(older, album("al-2", "Night Market", "2024-05-10"), album("al-3", "Night Market", "2024-05-10"))
        assertEquals(3, ArtistReleases.shown(plain).size)
        assertEquals(null, ArtistReleases.latestKey(emptyList()))
    }

    @Test
    fun should_countPlaysAndScores_fromTheStore() {
        val data = StoreData(
            plays = List(2) { PlayRecord(TrackSnapshot("s-$it", DesktopSource.SUBSONIC, "Song", "Kiri Ono", albumId = "al-c")) },
        )
        val engagement = ArtistReleases.engagementIn(data)
        assertEquals(ArtistReleases.Engagement(2, false), engagement(clean))
        assertEquals(ArtistReleases.Engagement.NONE, engagement(explicit))
    }
}
