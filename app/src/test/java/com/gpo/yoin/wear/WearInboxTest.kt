package com.gpo.yoin.wear

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.wear.WearChange
import com.gpo.yoin.shared.wear.WearWrite
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WearInboxTest {

    private fun write(change: WearChange, profileId: String = "p1", trackId: String = "spotify:abc", atMs: Long = 100) =
        WearWrite(id = "w", profileId = profileId, trackId = trackId, change = change, atMs = atMs)

    private suspend fun decide(
        write: WearWrite,
        active: String? = "p1",
        storedAt: Long? = null,
        canFavorite: Boolean = true
    ) = WearInbox.decide(write, active, { storedAt }, canFavorite)

    @Test
    fun should_rateTheTrackItNames_when_theProfileMatches() = runTest {
        val decision = decide(write(WearChange.Rating(8.6f)))
        assertEquals(WearInbox.Decision.Rate(MediaId(MediaId.PROVIDER_SPOTIFY, "abc"), 8.6f), decision)
    }

    @Test
    fun should_clear_when_theRatingIsNull() = runTest {
        assertEquals(
            WearInbox.Decision.Rate(MediaId(MediaId.PROVIDER_SPOTIFY, "abc"), null),
            decide(write(WearChange.Rating(null)))
        )
    }

    @Test
    fun should_skip_when_anotherProfileIsActive() = runTest {
        assertTrue(decide(write(WearChange.Rating(5f)), active = "p2") is WearInbox.Decision.Skip)
        assertTrue(decide(write(WearChange.Rating(5f)), active = null) is WearInbox.Decision.Skip)
    }

    @Test
    fun should_keepThePhonesRating_when_itIsNewerThanTheWatchWrite() = runTest {
        assertTrue(decide(write(WearChange.Rating(5f), atMs = 100), storedAt = 200) is WearInbox.Decision.Skip)
        assertTrue(decide(write(WearChange.Rating(5f), atMs = 300), storedAt = 200) is WearInbox.Decision.Rate)
    }

    @Test
    fun should_setTheHeart_onlyWhereTheServiceHasFavorites() = runTest {
        assertEquals(
            WearInbox.Decision.Favorite(MediaId(MediaId.PROVIDER_SPOTIFY, "abc"), true),
            decide(write(WearChange.Favorite(true))),
        )
        assertTrue(decide(write(WearChange.Favorite(true)), canFavorite = false) is WearInbox.Decision.Skip)
    }

    @Test
    fun should_skip_when_theTrackIdIsUnusable() = runTest {
        assertTrue(decide(write(WearChange.Rating(5f), trackId = "garbage")) is WearInbox.Decision.Skip)
        assertTrue(
            decide(
                write(WearChange.Rating(5f), trackId = "spotify:${WearSnapshots.REMOTE_UNKNOWN_TRACK_ID}")
            ) is WearInbox.Decision.Skip,
        )
    }

    @Test
    fun should_fileTheNote_withItsMoment_when_dictatedOnTheWatch() = runTest {
        val decision =
            decide(
                write(WearChange.Note("  像雾  ", positionMs = 61_000, title = "Satellites", artist = "The Meridians"))
            )
        assertEquals(
            WearInbox.Decision.Note(
                MediaId(MediaId.PROVIDER_SPOTIFY, "abc"),
                "像雾",
                61_000,
                "Satellites",
                "The Meridians"
            ),
            decision,
        )
        assertTrue(decide(write(WearChange.Note("   "))) is WearInbox.Decision.Skip)
    }

    @Test
    fun should_fileAWatchPlay_when_itIsASubsonicSongOfTheActiveAccount() = runTest {
        val played = WearChange.Played(startedAtMs = 1_000L, durationMs = 214_000L, counted = true, title = "Satellites")
        assertEquals(
            WearInbox.Decision.Played(MediaId.subsonic("tr-1"), played),
            decide(write(played, trackId = "subsonic:tr-1")),
        )
        // Another account, another service or an undated play: nothing filed.
        assertTrue(decide(write(played, trackId = "subsonic:tr-1"), active = "p2") is WearInbox.Decision.Skip)
        assertTrue(decide(write(played, trackId = "spotify:abc")) is WearInbox.Decision.Skip)
        assertTrue(decide(write(played.copy(startedAtMs = 0L), trackId = "subsonic:tr-1")) is WearInbox.Decision.Skip)
    }
}
