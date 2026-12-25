package com.gpo.yoin.ui.inbox

import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxPlaylistMatch
import com.gpo.yoin.data.inbox.InboxPlaylistSaved
import com.gpo.yoin.data.inbox.InboxPlaylistTrackMatch
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Playing and saving an Inbox playlist on an account: what is done, and what is said when it can't be. */
class InboxPlaylistActionsTest {

    private val old = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC)
    private val other = FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY)
    private val activeProfileId = MutableStateFlow<String?>("nav")
    private val activeSource = MutableStateFlow<MusicSource?>(old)
    private val manager = mockk<PlaybackManager>(relaxed = true)
    private val notices = AppNotices()

    /** Whether the other account can be switched to. */
    private var reachable = false

    private val container = mockk<AppContainer>().also { container ->
        val tracks = listOf(InboxPlaylistTrackMatch.fromTrack(0, testTrack(id = MediaId.spotify("t0"))))
        val repository = mockk<InboxRepository>(relaxed = true)
        coEvery { repository.playlistMatch("list", "sp") } returns
            InboxPlaylistMatch("list", "sp", MediaId.PROVIDER_SPOTIFY, 1, 1, tracks, completed = true, updatedAt = 0)
        every { container.inboxCoordinator.repository } returns repository
        every { container.playbackManager } returns manager
        every { container.appNotices } returns notices
        every { container.profileManager.activeProfileId } returns activeProfileId
        every { container.profileManager.activeSource } returns activeSource
        // A switch that fails leaves the account before in use, and returns as one that went through does.
        coEvery { container.profileManager.switchTo("sp") } answers {
            if (reachable) {
                activeSource.value = other
                activeProfileId.value = "sp"
            }
        }
    }

    @Test
    fun should_playNothing_andSaySo_when_theAccountCannotBeSwitchedTo() = runTest {
        assertFalse(InboxPlaylistActions.play(container, "list", "sp"))

        verify(exactly = 0) { manager.play(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertEquals(UiText.Res(R.string.inbox_playlist_play_failed), notices.notices.first().message)
    }

    @Test
    fun should_playOnTheAccountPicked_when_itIsSwitchedTo() = runTest {
        reachable = true
        assertTrue(InboxPlaylistActions.play(container, "list", "sp"))
        verify(exactly = 1) { manager.play(any(), 0, other, any(), any(), any(), any(), any()) }
    }

    @Test
    fun should_notSayItWasSaved_when_noSongGotIntoIt() {
        val none = InboxPlaylistActions.savedNotice(InboxPlaylistSaved("sp", "Weekend", added = 0, requested = 120), "Spotify")
        assertEquals(UiText.Res(R.string.inbox_playlist_save_failed), none.message)
        val whole = InboxPlaylistActions.savedNotice(InboxPlaylistSaved("sp", "Weekend", added = 120, requested = 120), "Spotify")
        assertEquals(UiText.Res(R.string.inbox_playlist_saved, listOf("Spotify", "Weekend", 120)), whole.message)
    }
}
