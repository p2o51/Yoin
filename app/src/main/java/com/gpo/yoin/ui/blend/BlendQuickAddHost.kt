package com.gpo.yoin.ui.blend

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

/** Application-scoped bridge for the contextual "Add to Blend" sheet: asked for on any page, shown by the window in front. */
class BlendQuickAddHost {
    private val _pendingTarget = MutableStateFlow<AddToBlendTarget?>(null)
    val pendingTarget: StateFlow<AddToBlendTarget?> = _pendingTarget.asStateFlow()

    fun requestTrack(track: Track, profileId: String?) {
        _pendingTarget.value = AddToBlendTarget.TrackTarget(track = track, profileId = profileId)
    }

    fun requestPlaylist(playlist: Playlist, profileId: String?) {
        _pendingTarget.value = AddToBlendTarget.PlaylistTarget(playlist = playlist, profileId = profileId)
    }

    fun dismiss() {
        _pendingTarget.value = null
    }
}
