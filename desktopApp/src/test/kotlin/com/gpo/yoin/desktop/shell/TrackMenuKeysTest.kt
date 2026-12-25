package com.gpo.yoin.desktop.shell

import androidx.compose.ui.geometry.Offset
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking

/** ⌘D and ⌘N act on the playing song, so a song's menu names them only when it is that song. */
class TrackMenuKeysTest {
    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    @Test
    fun likeAndWriteNoteNameTheirKeysOnlyForThePlayingSong() = runBlocking {
        val playing = DesktopTrack("s-1", DesktopSource.SUBSONIC, "Night Ferry", "Kiri Ono", "Harbor Lights", durationMs = 240_000)
        val other = DesktopTrack("s-2", DesktopSource.SUBSONIC, "Tidewater", "Kiri Ono", "Low Water", durationMs = 200_000)
        val player = FakeDesktopPlayer(DesktopPlaybackState(queue = listOf(playing), index = 0, isPlaying = true, durationMs = 240_000))
        // A finished scope: nothing is looked up for the song.
        val app = YoinApp(LocalStore(null), InMemorySecretStore(), NoTokens, player, CoroutineScope(Job().apply { cancel() }))
        val labels = menuLabelsNow()
        val queue = listOf(TrackItem(playing), TrackItem(other))
        fun keys(index: Int, label: String) =
            trackMenu(app, labels, Offset.Zero, queue[index], queue, index).groups.flatten().single { it.label == label }.keys

        assertEquals("$CMD D", keys(0, labels.like))
        assertEquals("$CMD N", keys(0, labels.writeNote))
        assertNull(keys(1, labels.like), "⌘D likes the playing song, not this one")
        assertNull(keys(1, labels.writeNote), "⌘N notes the playing song, not this one")
    }
}
