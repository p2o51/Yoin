package com.gpo.yoin.ui.blend

import android.app.Activity
import android.content.Intent
import com.gpo.yoin.AppContainer
import com.gpo.yoin.MainActivity
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Target item queued for the contextual "Add to Blend" chooser sheet. */
sealed interface AddToBlendTarget {
    val profileId: String?

    data class TrackTarget(
        val track: Track,
        override val profileId: String?,
    ) : AddToBlendTarget

    data class PlaylistTarget(
        val playlist: Playlist,
        override val profileId: String?,
    ) : AddToBlendTarget
}

/**
 * Application-scoped bridge for contextual "Add to Blend" sheets and cross-window
 * "Playing from Blend" open requests (when tapped from a standalone detail Activity).
 */
class BlendQuickAddHost {
    private val _pendingTarget = MutableStateFlow<AddToBlendTarget?>(null)
    val pendingTarget: StateFlow<AddToBlendTarget?> = _pendingTarget.asStateFlow()

    private val _openBlendRequest = MutableStateFlow<String?>(null)
    val openBlendRequest: StateFlow<String?> = _openBlendRequest.asStateFlow()

    fun requestTrack(track: Track, profileId: String?) {
        _pendingTarget.value = AddToBlendTarget.TrackTarget(track = track, profileId = profileId)
    }

    fun requestPlaylist(playlist: Playlist, profileId: String?) {
        _pendingTarget.value = AddToBlendTarget.PlaylistTarget(playlist = playlist, profileId = profileId)
    }

    fun dismiss() {
        _pendingTarget.value = null
    }

    fun requestOpenBlend(blendId: String) {
        _openBlendRequest.value = blendId
    }

    fun consumeOpenBlend(blendId: String) {
        if (_openBlendRequest.value == blendId) {
            _openBlendRequest.value = null
        }
    }
}

/** Routes a "Playing from Blend" tap inside a standalone detail Activity back to `MainActivity` to open the Blend. */
internal fun openBlendFromDetailActivity(activity: Activity, container: AppContainer, blendId: String) {
    container.blendQuickAdd.requestOpenBlend(blendId)
    val intent = Intent(activity, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
    activity.startActivity(intent)
    activity.finish()
}
