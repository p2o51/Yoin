package com.gpo.yoin.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.gpo.yoin.data.model.MediaId

/**
 * Puts another song in the place of every [old] the queue was started with (a match put right on an Inbox picture,
 * YOI-226); what the listener queued by hand stays. An upcoming one is swapped where it stands, unheard. The one
 * playing gives way to the new song from its beginning, paused if it was paused. [item] builds the entry (one for each
 * place: an entry's id is its own). False when the queue has no [old].
 *
 * [restarts]: this player can't add a song and go to it in one go, so with the song playing the whole queue is handed
 * over again, from there: MusicKit tells the new entry's id only later, and a Cast device its new queue (until it does, a
 * seek or a removal means the entries of the old one).
 */
internal fun Player.replaceInQueue(old: MediaId, restarts: Boolean = false, item: () -> MediaItem): Boolean {
    val places = (0 until mediaItemCount).filter { i ->
        getMediaItemAt(i).let { !it.isUserQueued() && it.toTrack().id == old }
    }
    if (places.isEmpty()) return false
    val current = currentMediaItemIndex
    if (restarts && current in places) {
        handOverAgain(current) { i -> if (i in places) item() else getMediaItemAt(i) }
        return true
    }
    places.filter { it != current }.forEach { replaceMediaItem(it, item()) }
    if (current in places) {
        // A queue that has run out stays silent: the new song waits to be played.
        if (playbackState == Player.STATE_ENDED) pause()
        addMediaItem(current + 1, item())
        seekToDefaultPosition(current + 1)
        removeMediaItem(current)
    }
    return true
}

/** The queue anew, each entry as [itemAt] says, from the one at [at] on and from its beginning. */
private fun Player.handOverAgain(at: Int, itemAt: (Int) -> MediaItem) {
    val plays = playWhenReady && playbackState != Player.STATE_ENDED
    // Shuffled, what was played already would come round again: only what is still to come goes along.
    val shuffled = shuffleModeEnabled
    val before = if (shuffled) emptyList() else (0 until at).map(itemAt)
    val upcoming = upcomingOrder(currentTimeline, at, shuffled).map(itemAt)
    setMediaItems(before + itemAt(at) + upcoming, before.size, C.TIME_UNSET)
    playWhenReady = plays
    prepare()
}
