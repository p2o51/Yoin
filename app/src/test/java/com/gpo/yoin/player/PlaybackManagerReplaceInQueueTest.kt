package com.gpo.yoin.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicPlayback
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.model.PlaybackHandle
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** [PlaybackManager.replaceInQueue] touches the queue started from its own list, and no other. */
@RunWith(RobolectricTestRunner::class)
class PlaybackManagerReplaceInQueueTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<YoinRepository>(relaxed = true).also {
        every { it.activeProviderId } returns MutableStateFlow(MediaId.PROVIDER_SUBSONIC)
        every { it.currentProviderId() } returns MediaId.PROVIDER_SUBSONIC
    }

    private var fails = false

    private val source = mockk<MusicSource>(relaxed = true).also {
        every { it.id } returns MediaId.PROVIDER_SUBSONIC
        every { it.playback() } returns object : MusicPlayback {
            override suspend fun handleFor(track: Track): PlaybackHandle =
                if (fails) error("no answer") else PlaybackHandle.DirectStream("https://music.example/stream/${track.id.rawId}")
        }
    }

    private var queue: List<MediaItem> = emptyList()
    private val player = mockk<MediaController>(relaxed = true).also {
        every { it.mediaItemCount } answers { queue.size }
        every { it.getMediaItemAt(any()) } answers { queue[firstArg()] }
        every { it.setMediaItems(any<List<MediaItem>>(), any(), any()) } answers { queue = firstArg() }
    }

    private val manager by lazy {
        PlaybackManager(
            context = mockk<Context>(relaxed = true),
            repository = repository,
            castManager = null,
            spotifyClientIdProvider = { "test-client" },
        ).also { it.attachLocalControllerForTest(player) }
    }

    @After
    fun tearDown() = manager.closeForTest()

    @Test
    fun should_putTheNewSongInItsPlace_when_theListStartedTheQueue() {
        manager.play(listOf(track("a"), track("b")), source = source, origin = PICTURE)
        val item = slot<MediaItem>()

        assertTrue(manager.replaceInQueue(PICTURE, MediaId.subsonic("b"), track("x"), source))

        verify { player.replaceMediaItem(1, capture(item)) }
        assertEquals("subsonic:x", item.captured.mediaId)
        assertEquals("https://music.example/stream/x", item.captured.localConfiguration?.uri.toString())
    }

    @Test
    fun should_leaveTheQueueAlone_when_somethingElseStartedIt() {
        manager.play(listOf(track("a"), track("b")), source = source, origin = PICTURE)
        manager.play(listOf(track("a"), track("b")), source = source)

        assertFalse(manager.playsFrom(PICTURE))
        assertFalse(manager.replaceInQueue(PICTURE, MediaId.subsonic("b"), track("x"), source))
        verify(exactly = 0) { player.replaceMediaItem(any(), any()) }
    }

    @Test
    fun should_stillKnowTheListThatPlays_when_anotherStartFails() {
        manager.play(listOf(track("a"), track("b")), source = source, origin = PICTURE)
        fails = true
        manager.play(listOf(track("c")), source = source, origin = "picture:2")

        assertFalse(manager.playsFrom("picture:2"))
        assertTrue("its queue is still the player's", manager.playsFrom(PICTURE))
        fails = false
        manager.play(listOf(track("c")), source = source, origin = "picture:2")
        assertTrue(manager.playsFrom("picture:2"))
    }

    @Test
    fun should_leaveTheQueueAlone_when_theSongIsAnotherServices() {
        manager.play(listOf(track("a")), source = source, origin = PICTURE)

        assertFalse(manager.replaceInQueue(PICTURE, MediaId.spotify("a"), track("x"), source))
    }

    private fun track(rawId: String) = Track(
        id = MediaId.subsonic(rawId),
        title = "Track $rawId",
        artist = "Artist",
        artistId = null,
        album = "Album",
        albumId = null,
        coverArt = null,
        durationSec = 180,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    private companion object {
        const val PICTURE = "picture:1"
    }
}
