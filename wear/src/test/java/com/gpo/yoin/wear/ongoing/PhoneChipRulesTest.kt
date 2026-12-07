package com.gpo.yoin.wear.ongoing

import com.gpo.yoin.shared.wear.WearNowPlaying
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneChipRulesTest {
    private val now = 1_000_000L

    private fun playing(
        playing: Boolean = true,
        positionMs: Long = 60_000L,
        durationMs: Long = 240_000L,
        snapshotAtMs: Long = now,
        connecting: Boolean = false,
    ) = WearNowPlaying(
        trackId = "subsonic:1",
        profileId = "p",
        title = "Song",
        artist = "Artist",
        playing = playing,
        positionMs = positionMs,
        durationMs = durationMs,
        snapshotAtMs = snapshotAtMs,
        connecting = connecting,
    )

    private fun decide(
        nowPlaying: WearNowPlaying?,
        phoneReachable: Boolean = true,
        watchPlaying: Boolean = false,
        systemOpensYoin: Boolean = false,
        shown: Boolean = false,
    ) = PhoneChipRules.decide(nowPlaying, phoneReachable, watchPlaying, systemOpensYoin, shown, now)

    @Test
    fun should_showThePlayingChip_until_theSongEndsPlusSlack_when_thePhonePlays() {
        assertEquals(
            PhoneChipAction.Show("Song", "Artist", playing = true, timeoutMs = 180_000L + PhoneChipRules.END_SLACK_MS),
            decide(playing()),
        )
    }

    @Test
    fun should_countTheTimeSinceTheSnapshot_and_neverGoBelowTheSlack() {
        val later = decide(playing(snapshotAtMs = now - 30_000L)) as PhoneChipAction.Show
        assertEquals(150_000L + PhoneChipRules.END_SLACK_MS, later.timeoutMs)
        val pastTheEnd = decide(playing(snapshotAtMs = now - 600_000L)) as PhoneChipAction.Show
        assertEquals(PhoneChipRules.END_SLACK_MS, pastTheEnd.timeoutMs)
        // A snapshot from a phone clock ahead of the watch's counts as just taken.
        val ahead = decide(playing(snapshotAtMs = now + 30_000L)) as PhoneChipAction.Show
        assertEquals(180_000L + PhoneChipRules.END_SLACK_MS, ahead.timeoutMs)
    }

    @Test
    fun should_waitTheLongTimeout_when_theSongsLengthIsUnknown() {
        val chip = decide(playing(durationMs = 0L)) as PhoneChipAction.Show
        assertEquals(PhoneChipRules.UNKNOWN_LENGTH_TIMEOUT_MS, chip.timeoutMs)
    }

    @Test
    fun should_keepAShownChipForTheGrace_when_thePhonePauses() {
        assertEquals(
            PhoneChipAction.Show("Song", "Artist", playing = false, timeoutMs = PhoneChipRules.PAUSE_GRACE_MS),
            decide(playing(playing = false), shown = true),
        )
    }

    @Test
    fun should_notBringTheChipBack_when_thePhoneIsPaused_or_stillConnecting() {
        assertEquals(PhoneChipAction.Hide, decide(playing(playing = false)))
        assertEquals(PhoneChipAction.Hide, decide(playing(playing = false, connecting = true)))
    }

    @Test
    fun should_hide_when_thePhoneHasNothingLoaded() {
        assertEquals(PhoneChipAction.Hide, decide(null, shown = true))
        assertEquals(PhoneChipAction.Hide, decide(WearNowPlaying(playing = true), shown = true))
    }

    @Test
    fun should_hide_when_thePhoneIsOutOfReach() {
        assertEquals(PhoneChipAction.Hide, decide(playing(), phoneReachable = false, shown = true))
    }

    @Test
    fun should_hide_when_theWatchPlaysItself() {
        // The watch's own media notification is the chip then: never two.
        assertEquals(PhoneChipAction.Hide, decide(playing(), watchPlaying = true, shown = true))
    }

    @Test
    fun should_hide_when_theSystemAlreadyOpensYoin() {
        // Wear OS 7.1 with the phone's session bridged: the system's media chip opens Yoin's player itself.
        assertEquals(PhoneChipAction.Hide, decide(playing(), systemOpensYoin = true, shown = true))
    }

    @Test
    fun should_leaveTheArtistOut_when_itIsBlank() {
        val chip = decide(playing().copy(artist = " ")) as PhoneChipAction.Show
        assertEquals(null, chip.artist)
    }
}
