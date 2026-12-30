package com.gpo.yoin.player.applemusic

import com.gpo.yoin.data.profile.ProfileManager.SwitchState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-234: the session lives until its playback is really being ended, not from the first tap on another account. */
class AppleMusicSessionDuringSwitchTest {
    @Test
    fun should_keepTheSession_when_theOtherAccountIsOnlyBeingAsked() {
        assertFalse(SwitchState.Switching("spotify", SwitchState.Stage.Connecting).endsPlayback())
    }

    @Test
    fun should_keepTheSession_when_theOtherAccountTurnedTheSwitchDown() {
        assertFalse(SwitchState.Error("spotify", "expired").endsPlayback())
        assertFalse(SwitchState.Idle.endsPlayback())
    }

    @Test
    fun should_endTheSession_when_theOtherAccountHasAnswered() {
        assertTrue(SwitchState.Switching("spotify", SwitchState.Stage.Preparing).endsPlayback())
    }
}
