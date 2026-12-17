package com.gpo.yoin.debug

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.gpo.yoin.data.model.MediaId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class MixedPlaylistProbePlayerTest {
    @Test
    fun should_reportIdle_when_transitioningWithEmptyPlaylist() {
        val player = MixedPlaylistProbePlayer { Futures.immediateVoidFuture() }
        try {
            player.wantsPlay = true
            player.transitioning = true
            player.publish()

            assertEquals(Player.STATE_IDLE, player.playbackState)
        } finally {
            player.release()
        }
    }

    @Test
    fun should_reportBuffering_when_transitioningWithPopulatedPlaylist() {
        val player = MixedPlaylistProbePlayer { Futures.immediateVoidFuture() }
        try {
            player.entries = listOf(
                MixedPlaylistProbeEntry(
                    entryId = "A",
                    provider = MediaId.PROVIDER_APPLE_MUSIC,
                    profileId = "profile-1",
                    profileLabel = "apple:profile",
                    item = MediaItem.Builder().setMediaId("applemusic:1698276083").build(),
                )
            )
            player.wantsPlay = true
            player.transitioning = true
            player.publish()

            assertEquals(Player.STATE_BUFFERING, player.playbackState)
        } finally {
            player.release()
        }
    }
}
