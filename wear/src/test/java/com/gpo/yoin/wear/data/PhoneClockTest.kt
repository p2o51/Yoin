package com.gpo.yoin.wear.data

import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearNowPlaying
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneClockTest {

    @Test
    fun should_readTheOffset_when_thePhoneStampsItsAnswer() {
        // Sent at 10.000 s, answered at 10.200 s; the phone read 70.100 s half way: 60 s ahead.
        assertEquals(60_000L, PhoneClock.offsetOf(sentAtMs = 10_000, phoneTimeMs = 70_100, receivedAtMs = 10_200))
        assertEquals(-45_000L, PhoneClock.offsetOf(sentAtMs = 100_000, phoneTimeMs = 55_050, receivedAtMs = 100_100))
    }

    @Test
    fun should_leaveClocksInStepAlone_when_theyAgreeWithinTheRoundTrip() {
        assertEquals(0L, PhoneClock.offsetOf(sentAtMs = 10_000, phoneTimeMs = 10_700, receivedAtMs = 10_200))
        assertEquals(0L, PhoneClock.offsetOf(sentAtMs = 10_000, phoneTimeMs = 9_400, receivedAtMs = 10_200))
    }

    @Test
    fun should_learnNothing_when_thePhoneIsOld_or_theRoundTripTooSlow() {
        assertNull(PhoneClock.offsetOf(sentAtMs = 10_000, phoneTimeMs = 0, receivedAtMs = 10_200))
        assertNull(PhoneClock.offsetOf(sentAtMs = 10_000, phoneTimeMs = 80_000, receivedAtMs = 15_000))
        assertNull(PhoneClock.offsetOf(sentAtMs = 10_000, phoneTimeMs = 80_000, receivedAtMs = 9_000))
    }

    @Test
    fun should_runTheSongOnTheWatchClock_when_theClocksDisagree() {
        // The phone's clock is 2 min behind the watch's; a new song starts at 0 at the phone's 1_000_000.
        val offset = -120_000L
        val np = WearNowPlaying(
            trackId = "subsonic:tr-2",
            playing = true,
            positionMs = 0,
            durationMs = 240_000,
            snapshotAtMs = 1_000_000,
        )
        val watchNow = 1_123_000L
        // Read on the watch's clock as it is, the song would already be 2 min in: half played.
        assertEquals(123_000L, WearClock.positionAt(np, watchNow))
        val onWatch = np.copy(snapshotAtMs = PhoneClock.toWatch(np.snapshotAtMs, offset))
        assertEquals(3_000L, WearClock.positionAt(onWatch, watchNow))
    }
}
