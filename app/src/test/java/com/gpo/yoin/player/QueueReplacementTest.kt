package com.gpo.yoin.player

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.FakeMediaSourceFactory
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.MediaId
import java.util.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A song put right while its list plays, on the player Navidrome and Plex songs play on. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
class QueueReplacementTest {

    private val player: ExoPlayer = TestExoPlayerBuilder(ApplicationProvider.getApplicationContext<Context>())
        .setMediaSourceFactory(FakeMediaSourceFactory())
        .build()
        .also { it.setShuffleOrder(PlaceKeepingShuffleOrder(Random(5))) }

    @After
    fun tearDown() = player.release()

    @Test
    fun should_swapItUnheard_when_theSongIsStillToCome() {
        start("a", "b", "c", "d", at = 1)
        val playing = player.currentMediaItem

        assertTrue(replace("d", "x"))

        assertEquals(listOf("a", "b", "c", "x"), ids())
        assertEquals(playing, player.currentMediaItem)
        assertTrue(player.isPlaying)
    }

    @Test
    fun should_startTheNewSongFromItsBeginning_when_theOldOnePlays() {
        start("a", "b", "c", at = 1)
        player.seekTo(4_000L)

        assertTrue(replace("b", "x"))

        assertEquals(listOf("a", "x", "c"), ids())
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(0L, player.currentPosition)
        assertTrue(player.playWhenReady)
        assertEquals("c", player.getMediaItemAt(player.nextMediaItemIndex).toTrack().id.rawId)
    }

    @Test
    fun should_stayPaused_when_theListenerHadPausedOnIt() {
        start("a", "b", at = 0)
        player.pause()

        replace("a", "x")

        assertEquals(listOf("x", "b"), ids())
        assertFalse(player.playWhenReady)
    }

    @Test
    fun should_leaveNothingOut_when_theQueueIsShuffled() {
        start("a", "b", "c", "d", "e", "f", at = 2)
        player.shuffleModeEnabled = true
        val before = playOrder()

        replace("c", "x")
        assertEquals(before.map { if (it == "c") "x" else it }, playOrder())
        assertEquals("x", player.currentMediaItem?.toTrack()?.id?.rawId)

        replace("e", "y")
        assertEquals(before.map { if (it == "c") "x" else if (it == "e") "y" else it }, playOrder())
    }

    @Test
    fun should_keepWhatTheListenerQueued_when_itIsTheSameSong() {
        start("a", "b", at = 0)
        player.addMediaItem(1, item("b", userQueued = true))

        replace("b", "x")

        assertEquals(listOf("a", "b", "x"), ids())
    }

    @Test
    fun should_giveEveryPlaceItsOwnEntry_when_theListHasTheSongTwice() {
        start("b", "a", "b", at = 1)

        replace("b", "x")

        assertEquals(listOf("x", "a", "x"), ids())
        assertNotEquals(player.getMediaItemAt(0).queueEntryId(0), player.getMediaItemAt(2).queueEntryId(2))
    }

    @Test
    fun should_doNothing_when_theSongIsNotInTheQueue() {
        start("a", at = 0)

        assertFalse(replace("z", "x"))
        assertEquals(listOf("a"), ids())
    }

    @Test
    fun should_waitToBePlayed_when_theListHasRunOut() {
        start("a", at = 0)
        TestPlayerRunHelper.runUntilPlaybackState(player, Player.STATE_ENDED)

        replace("a", "x")

        assertEquals(listOf("x"), ids())
        assertFalse(player.playWhenReady)
    }

    @Test
    fun should_handTheQueueOverAgain_when_thePlayerCannotGoToANewSongAtOnce() {
        start("a", "b", "c", at = 1)

        player.replaceInQueue(MediaId.subsonic("b"), restarts = true) { item("x") }

        assertEquals(listOf("a", "x", "c"), ids())
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.playWhenReady)
    }

    @Test
    fun should_leaveOutWhatWasPlayed_when_aShuffledQueueIsHandedOverAgain() {
        start("a", "b", "c", "d", at = 0)
        player.shuffleModeEnabled = true
        val order = playOrder()
        player.seekToDefaultPosition(ids().indexOf(order[1]))

        player.replaceInQueue(MediaId.subsonic(order[1]), restarts = true) { item("x") }

        assertEquals(listOf("x", order[2], order[3]), ids())
        assertEquals(0, player.currentMediaItemIndex)
    }

    @Test
    fun should_playTheNewSong_when_theCastDeviceTellsItsQueueLate() {
        start("a", "b", "c", at = 1)
        val cast = LateQueue(player)

        cast.replaceInQueue(MediaId.subsonic("b"), restarts = true) { item("x") }

        assertEquals(listOf("a", "x", "c"), cast.ids())
        assertEquals("x", cast.plays?.toTrack()?.id?.rawId)
        assertTrue(cast.playWhenReady)
    }

    @Test
    fun should_playTheNewSong_when_theCastQueueEndsWithIt_pausedAsItWas() {
        start("a", "b", at = 1)
        val cast = LateQueue(player)
        cast.playWhenReady = false

        cast.replaceInQueue(MediaId.subsonic("b"), restarts = true) { item("x") }

        assertEquals(listOf("a", "x"), cast.ids())
        assertEquals("x", cast.plays?.toTrack()?.id?.rawId)
        assertFalse(cast.playWhenReady)
    }

    @Test
    fun should_replaceEveryPlaceAtOnce_when_theCastQueueHasTheSongTwice() {
        start("b", "a", "b", "c", "b", at = 2)
        val cast = LateQueue(player)

        cast.replaceInQueue(MediaId.subsonic("b"), restarts = true) { item("x") }

        assertEquals(listOf("x", "a", "x", "c", "x"), cast.ids())
        assertEquals("c", cast.after(cast.plays!!)?.toTrack()?.id?.rawId)
    }

    @Test
    fun should_goOnPlaying_when_aSongToComeIsReplacedOnTheCastDevice() {
        start("a", "b", "c", "b", at = 0)
        val cast = LateQueue(player)

        cast.replaceInQueue(MediaId.subsonic("b"), restarts = true) { item("x") }

        assertEquals(listOf("a", "x", "c", "x"), cast.ids())
        assertEquals("a", cast.plays?.toTrack()?.id?.rawId)
        assertEquals("not handed over again", 0, cast.loads)
    }

    /**
     * A queue on another device, as media3's RemoteCastPlayer edits it: what [seen] tells of it stays the old one until
     * the device answers (never, here). Entries are named by what [seen] has at an index; a seek past its end is dropped.
     */
    private class LateQueue(private val seen: ExoPlayer) : Player by seen {
        private var queue = List(seen.mediaItemCount, seen::getMediaItemAt)
        private var playing = true
        var plays: MediaItem? = seen.currentMediaItem
            private set
        var loads = 0
            private set

        fun ids() = queue.map { it.toTrack().id.rawId }
        fun after(item: MediaItem) = queue.getOrNull(at(item) + 1)
        private fun at(item: MediaItem) = queue.indexOfFirst { it === item }

        private fun seenAt(index: Int) = if (index in 0 until seen.mediaItemCount) seen.getMediaItemAt(index) else null

        override fun getPlayWhenReady() = playing
        override fun setPlayWhenReady(playWhenReady: Boolean) {
            playing = playWhenReady
        }

        override fun addMediaItem(index: Int, mediaItem: MediaItem) {
            val at = seenAt(index)?.let(::at) ?: queue.size
            queue = queue.take(at) + mediaItem + queue.drop(at)
        }

        override fun seekToDefaultPosition(mediaItemIndex: Int) {
            seenAt(mediaItemIndex)?.let { plays = it }
        }

        override fun removeMediaItem(index: Int) {
            val gone = seenAt(index) ?: return
            if (plays === gone) plays = after(gone)
            queue = queue.filterNot { it === gone }
        }

        override fun replaceMediaItem(index: Int, mediaItem: MediaItem) {
            addMediaItem(index + 1, mediaItem)
            removeMediaItem(index)
        }

        override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
            queue = mediaItems.toList()
            plays = queue[startIndex]
            loads++
        }
    }

    private fun start(vararg ids: String, at: Int) {
        player.setMediaItems(ids.map { item(it) }, at, 0L)
        player.prepare()
        player.play()
        TestPlayerRunHelper.runUntilPlaybackState(player, Player.STATE_READY)
    }

    private fun replace(old: String, new: String) =
        player.replaceInQueue(MediaId.subsonic(old)) { item(new) }

    private fun ids() = List(player.mediaItemCount) { player.getMediaItemAt(it).toTrack().id.rawId }

    private fun playOrder(): List<String> {
        val ids = ids()
        val first = player.currentTimeline.getFirstWindowIndex(player.shuffleModeEnabled)
        return listOf(ids[first]) + upcomingOrder(player.currentTimeline, first, player.shuffleModeEnabled).map(ids::get)
    }

    private var entries = 0

    private fun item(id: String, userQueued: Boolean = false): MediaItem = MediaItem.Builder()
        .setMediaId("subsonic:$id")
        .setUri("https://music.example/$id")
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(id).setExtras(
                Bundle().apply {
                    putString("media_id", "subsonic:$id")
                    putString("yoin_queue_entry", "e${entries++}")
                    if (userQueued) putBoolean("yoin_user_queued", true)
                },
            ).build(),
        )
        .build()
}
