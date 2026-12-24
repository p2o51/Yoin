package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.player.sing.SingMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SingModeForTest {
    @Test
    fun should_showSingOff_when_theSongIsFromSpotify() {
        assertEquals(SingMode.Off, singModeFor(MediaId.PROVIDER_SPOTIFY, SingMode.Ready))
    }

    @Test
    fun should_keepTheMode_when_theSongCanBeSungOrIsntKnownYet() {
        assertEquals(SingMode.Ready, singModeFor(MediaId.PROVIDER_SUBSONIC, SingMode.Ready))
        assertEquals(SingMode.Ready, singModeFor(null, SingMode.Ready))
    }
}
