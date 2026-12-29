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
 * [restarts]: this player can't add a song and go to it in one go (MusicKit tells the new entry's id only later), so
 * the queue is handed over again from there.
 */
internal fun Player.replaceInQueue(old: MediaId, restarts: Boolean = false, item: () -> MediaItem): Boolean {
    val places = (0 until mediaItemCount).filter { i ->
        getMediaItemAt(i).let { !it.isUserQueued() && it.toTrack().id == old }
    }
    if (places.isEmpty()) return false
    val current = currentMediaItemIndex
    places.filter { it != current }.forEach { replaceMediaItem(it, item()) }
    if (current in places) replaceCurrent(item(), restarts)
    return true
}

private fun Player.replaceCurrent(item: MediaItem, restarts: Boolean) {
    val at = currentMediaItemIndex
    // A queue that has run out stays silent: the new song waits to be played.
    if (playbackState == Player.STATE_ENDED) pause()
    if (!restarts) {
        addMediaItem(at + 1, item)
        seekToDefaultPosition(at + 1)
        removeMediaItem(at)
        return
    }
    val plays = playWhenReady
    // Shuffled, what was played already would come round again: only what is still to come goes along.
    val shuffled = shuffleModeEnabled
    val upcoming = upcomingOrder(currentTimeline, at, shuffled).map(::getMediaItemAt)
    val before = if (shuffled) emptyList() else (0 until at).map(::getMediaItemAt)
    setMediaItems(before + item + upcoming, before.size, C.TIME_UNSET)
    playWhenReady = plays
    prepare()
}
