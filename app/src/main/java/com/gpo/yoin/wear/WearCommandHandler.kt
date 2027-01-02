package com.gpo.yoin.wear

import android.content.Context
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.shared.wear.WearCommand
import com.gpo.yoin.shared.wear.WearCommandResult
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearError
import com.gpo.yoin.shared.wear.WearTrackInfo
import com.gpo.yoin.ui.home.HomeSwitchOutcome
import com.gpo.yoin.ui.home.switchFromHome
import com.gpo.yoin.widget.EntityPlayback
import com.gpo.yoin.widget.WidgetEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Runs a watch command through [com.gpo.yoin.player.PlaybackManager] — the same calls Now Playing's buttons
 * make, so Subsonic, Apple Music (MusicKit) and Spotify started from Yoin answer alike, with their connection
 * states — and answers with the phone's media volume.
 */
internal class WearCommandHandler(private val context: Context, private val container: AppContainer) {

    suspend fun handle(command: WearCommand): WearCommandResult = withContext(Dispatchers.Main.immediate) {
        val audio = PhoneAudio(context)
        val playback = container.playbackManager
        val state = playback.playbackState.value
        var track: WearTrackInfo? = null
        val error: WearError? = when (command) {
            is WearCommand.SetPlaying -> whenLoaded(state) {
                if (command.playing) playback.resume() else playback.pause()
            }
            WearCommand.Next -> whenLoaded(state) { playback.skipNext() }
            WearCommand.Previous -> whenLoaded(state) { playback.skipPrevious() }
            is WearCommand.AdjustVolume -> {
                audio.adjust(command.steps)
                null
            }
            is WearCommand.Start -> start(command)
            is WearCommand.SwitchProfile -> switchProfile(command.profileId)
            WearCommand.Refresh -> {
                WearBridge.requestRefresh()
                null
            }
            is WearCommand.DescribeTrack -> {
                track = describe(command)
                if (track == null) WearError.NO_ACCOUNT else null
            }
        }
        val volume = audio.volume()
        WearCommandResult(
            ok = error == null,
            error = error,
            volume = volume.level,
            maxVolume = volume.max,
            track = track,
            phoneTimeMs = System.currentTimeMillis(),
        )
    }

    /**
     * P2: the rating, heart and notes the phone keeps for a song the watch streams itself — only for the active
     * account's service (another account's id means nothing here).
     */
    private suspend fun describe(command: WearCommand.DescribeTrack): WearTrackInfo? {
        val repository = container.repository
        val id = MediaId.parseOrNull(command.trackId) ?: return null
        if (repository.currentProfileId() == null || id.provider != repository.currentProviderId()) return null
        val baseline = Track(
            id = id,
            title = null,
            artist = null,
            artistId = null,
            album = null,
            albumId = null,
            coverArt = null,
            durationSec = null,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
            isStarred = command.starred,
        )
        val notes = repository.observeNotes(id).first()
        return WearTrackInfo(
            trackId = command.trackId,
            rating = repository.getRating(id).first()?.rating,
            favorite = repository.observeFavoriteState(baseline).first().isStarred,
            canFavorite = Capability.FAVORITES in repository.currentCapabilities(),
            notes = WearSnapshots.notes(notes),
            noteCount = notes.size,
        )
    }

    private inline fun whenLoaded(state: PlaybackState, action: () -> Unit): WearError? {
        if (WearSnapshots.shownTrack(state) == null) return WearError.NOTHING_PLAYING
        action()
        return null
    }

    /** Home's account-card path: ProfileManager stops playback, switches, and Home / Settings follow. */
    private suspend fun switchProfile(profileId: String): WearError? {
        if (container.profileManager.activeProfileId.value == profileId) return null
        return when (container.profileManager.switchFromHome(profileId)) {
            HomeSwitchOutcome.Landed -> null
            is HomeSwitchOutcome.Failed, HomeSwitchOutcome.TurnedAway -> WearError.SWITCH_FAILED
        }
    }

    private suspend fun start(command: WearCommand.Start): WearError? {
        val id = MediaId.parseOrNull(command.id) ?: return WearError.UNSUPPORTED
        if (container.repository.currentProfileId() == null) return WearError.NO_ACCOUNT
        val entity = when (command.entity) {
            WearEntity.ALBUM -> WidgetEntity.ALBUM
            WearEntity.PLAYLIST -> WidgetEntity.PLAYLIST
        }
        // From the background a foreground-service start or Spotify's App Remote (it needs a Yoin Activity)
        // can be refused: the watch then asks to open Yoin on the phone.
        val startTrackId = command.startTrackId?.let(MediaId::parseOrNull)
        val started = EntityPlayback.start(
            container = container,
            entity = entity,
            id = id,
            title = command.title,
            subtitle = command.subtitle,
            startTrackId = startTrackId,
            positionMs = command.positionMs,
            shuffle = command.shuffle,
        )
        return if (started) null else WearError.OPEN_PHONE
    }
}
