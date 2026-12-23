package com.gpo.yoin.ui.inbox

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.image.ImageSong
import com.gpo.yoin.data.model.MediaId

/** What an opened print does with a song found in it, as the picture's own page does ([entryId], the song's key). */
internal class InboxFoundSongs(private val container: AppContainer) {
    private suspend fun song(entryId: String, key: String): ImageSong? =
        ImageSong.decode(container.inboxCoordinator.repository.image(entryId)?.songsJson).firstOrNull { it.key == key }

    /** False when it couldn't. */
    suspend fun play(entryId: String, key: String): Boolean {
        val song = song(entryId, key) ?: return false
        val profileId = song.profileId ?: return false
        val id = MediaId(song.provider ?: return false, song.mediaId ?: return false)
        return InboxPlayback.playMatch(container, profileId, InboxKind.Song, id, song.title ?: song.candidateTitle)
    }

    suspend fun save(entryId: String, key: String): Boolean {
        val song = song(entryId, key) ?: return false
        val profileId = song.profileId ?: return false
        val id = MediaId(song.provider ?: return false, song.mediaId ?: return false)
        if (container.inboxCoordinator.addSong(profileId, id).isFailure) return false
        container.inboxImages.updateSong(entryId, key) { it?.copy(saved = true, state = ImageSong.FOUND) }
        return true
    }
}

/** [base], or longer where the listener asked for more time to act (Accessibility settings). */
internal fun inboxUndoMillis(context: Context, base: Long): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return base
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return base
    return manager.getRecommendedTimeoutMillis(
        base.toInt(),
        AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_ICONS,
    ).toLong()
}
