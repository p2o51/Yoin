package com.gpo.yoin.player.applemusic

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicKitReplacementTest {

    @Test
    fun should_addAfterTheCurrentSong_when_theNextOneIsReplaced() {
        assertEquals(MusicKitReplacement.AfterCurrent(3, 4), MusicKitReplacement.of(from = 3, to = 4, current = 2, size = 8))
    }

    @Test
    fun should_bringTheRestBackBehindIt_when_aLaterSongIsReplaced() {
        assertEquals(MusicKitReplacement.Tail(from = 5, rest = 6), MusicKitReplacement.of(from = 5, to = 6, current = 2, size = 8))
        assertEquals(MusicKitReplacement.Tail(from = 7, rest = 8), MusicKitReplacement.of(from = 7, to = 8, current = 2, size = 8))
    }

    @Test
    fun should_leaveItAlone_when_itWasPlayedOrPlaysNow() {
        assertEquals(MusicKitReplacement.None, MusicKitReplacement.of(from = 1, to = 2, current = 2, size = 8))
        assertEquals(MusicKitReplacement.None, MusicKitReplacement.of(from = 2, to = 3, current = 2, size = 8))
        assertEquals(MusicKitReplacement.None, MusicKitReplacement.of(from = 8, to = 9, current = 2, size = 8))
    }
}
