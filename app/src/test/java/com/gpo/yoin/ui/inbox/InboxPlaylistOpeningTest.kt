package com.gpo.yoin.ui.inbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.ui.settings.backup.PlaylistBackupActivity
import com.gpo.yoin.ui.settings.backup.PlaylistBackupActivity.Companion.inboxHeading
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** An Inbox playlist opened from the wall: headed from its first frame, its songs once they are read. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class InboxPlaylistOpeningTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val profile = testProfile(id = "sp", provider = MediaId.PROVIDER_SPOTIFY, displayName = "Spotify")
    private val kept = MutableStateFlow<InboxPlaylist?>(null)
    private val pending = MutableStateFlow(setOf("list"))

    /** The read of the songs, which ends when told to. */
    private val read = CompletableDeferred<InboxPlaylist?>()
    private val songs = InboxPlaylist(
        "list", YoinMusicLinkService.NetEaseMusic, "Mira", null, false, 1, listOf(InboxPlaylistTrack("Harbour", listOf("Mira Sol"), null, 214)), 0,
    )
    private val entry = InboxEntry(
        id = "list", kind = InboxKind.Playlist, title = "Weekend", artist = "Mira", album = null,
        artworkUrl = "https://example.com/c.jpg", coverKey = null, coverProfileId = null, isrc = null, upc = null, durationSec = null,
        origin = InboxOrigin.Shared, originService = null, originProvider = null, originId = null, addedAt = 0, listedAt = 0,
        linkUrl = LINK,
    )
    private val repository = mockk<InboxRepository>(relaxed = true) {
        coEvery { entry("list") } answers { entry.copy(songsKept = kept.value != null) }
        every { observePlaylist("list") } returns kept
        every { observePlaylistMatches("list") } returns flowOf(emptyMap())
        every { observeOriginal("list") } returns flowOf(null)
    }
    private val container = mockk<AppContainer>(relaxed = true) {
        every { inboxCoordinator.repository } returns this@InboxPlaylistOpeningTest.repository
        every { inboxCoordinator.making } returns MutableStateFlow(emptySet())
        every { inboxCoordinator.made } returns MutableStateFlow(emptyMap())
        every { inboxPlaylistMatcher.active } returns MutableStateFlow(null)
        every { inboxPlaylistMatcher.pendingEntryIds } returns pending
        every { profileManager.profiles } returns flowOf(listOf(profile))
        every { profileManager.activeProfile } returns MutableStateFlow(profile)
        every { profileManager.activeProfileId } returns MutableStateFlow("sp")
        every { profileManager.credentialsRevision } returns MutableStateFlow(0)
        every { profileAvatarStore.urls } returns MutableStateFlow(emptyMap())
        every { spotifyProviderStatus } returns MutableStateFlow(mockk(relaxed = true))
        coEvery { shareToInbox.playlistOf("list") } coAnswers { kept.value ?: read.await().also { kept.value = it } }
    }
    private val heading = InboxPlaylistHeading.of("Weekend", "Mira", "https://example.com/c.jpg", LINK)

    private fun TestScope.opened(): Pair<InboxPlaylistViewModel, MutableList<InboxPlaylistPageState>> {
        val page = InboxPlaylistViewModel(container, "list", heading)
        val seen = mutableListOf<InboxPlaylistPageState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { page.uiState.collect { seen += it } }
        return page to seen
    }

    private fun MutableList<InboxPlaylistPageState>.contents() = map { it as InboxPlaylistPageState.Content }

    @Test
    fun should_beHeadedFromTheFirstFrame_andStaySo_when_itsSongsWereNeverRead() = runTest {
        val (_, seen) = opened()
        assertEquals(heading, seen.contents().first().heading)
        assertEquals("the account in use is there too", "sp", seen.contents().first().selectedProfileId)
        assertTrue(seen.contents().all { it.playlist == null && !it.unreadable })

        read.complete(songs)
        assertEquals(songs, seen.contents().last().playlist)
        assertEquals("one heading all along", setOf(heading), seen.contents().map { it.heading }.toSet())
        assertTrue("not the listener's to continue yet", seen.contents().last().queued)
        coVerify(exactly = 1) { container.shareToInbox.playlistOf("list") }
    }

    @Test
    fun should_keepTheHeading_andSayItCannotBeRead_when_theReadFails() = runTest {
        val (_, seen) = opened()
        read.complete(null)
        val last = seen.contents().last()
        assertTrue(last.unreadable)
        assertEquals(heading, last.heading)
    }

    @Test
    fun should_goFromTheHeadingStraightToTheSongs_when_theyAreKept() = runTest {
        kept.value = songs
        val (_, seen) = opened()
        assertFalse(seen.contents().any { it.unreadable })
        assertEquals(songs, seen.contents().last().playlist)
        assertEquals(setOf(heading), seen.contents().map { it.heading }.toSet())
    }

    @Test
    fun should_beMissing_when_itIsNoLongerInTheInbox() = runTest {
        coEvery { repository.entry("list") } returns null
        val (_, seen) = opened()
        assertEquals(InboxPlaylistPageState.Missing, seen.last())
    }

    @Test
    fun should_carryItsHeadingToThePage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(heading, PlaylistBackupActivity.fromWall(context, "list", heading).inboxHeading())
        assertNull(PlaylistBackupActivity.fromWall(context, "list", null).inboxHeading())
    }

    @Test
    fun should_nameNoOwner_when_theListWasSplitFromText() {
        // Beside such a list stand the artists of its songs, not whose it is.
        assertEquals(InboxPlaylistHeading("Weekend", null), InboxPlaylistHeading.of("Weekend", "Mira Sol, Ajala", null, null))
    }

    private companion object {
        const val LINK = "https://music.163.com/playlist?id=1"
    }
}
