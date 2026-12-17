package com.gpo.yoin.player

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The buttons Yoin's own media sessions (Subsonic via [PlaybackService], Apple Music via
 * `AppleMusicPlaybackService`) add to the notification, lock screen and Bluetooth / car
 * controllers: a shuffle toggle and the service's save action — the heart where the
 * service has favorites, library add for Apple Music. Previous / next aren't listed:
 * the platform draws them from the player's own commands, and these sit in the two
 * custom slots beside them.
 *
 * Taps go through the same [PlaybackManager] / [YoinRepository] calls Now Playing uses,
 * so both surfaces read one state (the remembered play mode, [YoinRepository.favoriteOverrides],
 * library membership).
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class SessionQuickActions(
    private val context: Context,
    private val playbackManager: () -> PlaybackManager,
    private val repository: () -> YoinRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The heart a tap asked for, until its write settles; also blocks a second tap mid-write. */
    private val favoriteWrites = MutableStateFlow<Map<MediaId, Boolean>>(emptyMap())
    private val libraryWrites = MutableStateFlow<Set<MediaId>>(emptySet())
    private var attached: Job? = null

    /**
     * Session callback with the quick-action commands. To add more, forward
     * onConnect and onCustomCommand to it from a callback of your own — not
     * with `by`: MediaSession.Callback's members are Java default methods,
     * which Kotlin's delegation never forwards (see CatalogItemsCallback).
     */
    val callback: MediaSession.Callback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ConnectionResult {
            val commands = ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SHUFFLE)
                .add(FAVORITE)
                .add(LIBRARY_ADD)
                .build()
            return ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                SHUFFLE.customAction -> toggleShuffle()
                FAVORITE.customAction -> toggleFavorite()
                LIBRARY_ADD.customAction -> addToLibrary()
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    /** Keeps [session]'s buttons in step with playback until [detach]. Call before releasing it. */
    fun attach(session: MediaSession) {
        attached?.cancel()
        attached = scope.launch {
            launch { refreshLibraryMembership() }
            buttons().collect(session::setMediaButtonPreferences)
        }
    }

    fun detach() {
        attached?.cancel()
        attached = null
    }

    fun release() = scope.cancel()

    private sealed interface SaveState {
        data class Favorite(val starred: Boolean) : SaveState
        data class Library(val membership: LibraryMembership) : SaveState
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun buttons(): Flow<List<CommandButton>> {
        val manager = playbackManager()
        val repository = repository()
        val shuffle = manager.playbackState
            .map { it.playMode.shuffle }
            .distinctUntilChanged()
        val trackAndOwner = manager.playbackState
            .map { it.currentTrack to it.currentTrackProfileId }
            .distinctUntilChanged { (oldT, oldP), (newT, newP) ->
                oldT?.id == newT?.id && oldT?.isStarred == newT?.isStarred && oldP == newP
            }
        val save = combine(trackAndOwner, repository.capabilities, ::Pair)
            .flatMapLatest { (pair, activeCaps) ->
                val (track, ownerProfileId) = pair
                val capabilities = if (track != null && ownerProfileId != null) {
                    com.gpo.yoin.data.source.ServiceFeatureCatalog.forProvider(track.id.provider).capabilities
                } else {
                    activeCaps
                }
                when {
                    track == null || !track.isSavable() -> flowOf(null)
                    Capability.LIBRARY_ADD in capabilities ->
                        if (ownerProfileId != null) {
                            repository.observeLibraryMembershipForProfile(track.id, ownerProfileId).map(SaveState::Library)
                        } else {
                            repository.observeLibraryMembership(track.id).map(SaveState::Library)
                        }
                    Capability.FAVORITES in capabilities ->
                        if (ownerProfileId != null) {
                            combine(
                                favoriteWrites,
                                repository.observeFavoriteStateForProfile(track, ownerProfileId),
                            ) { writes, state ->
                                SaveState.Favorite(writes[track.id] ?: state.isStarred)
                            }
                        } else {
                            combine(favoriteWrites, repository.favoriteOverrides) { writes, overrides ->
                                SaveState.Favorite(writes[track.id] ?: overrides[track.id] ?: track.isStarred)
                            }
                        }
                    else -> flowOf(null)
                }
            }
        return combine(shuffle, save) { shuffled, saveState ->
            listOfNotNull(shuffleButton(shuffled), saveState?.let(::saveButton))
        }.distinctUntilChanged()
    }

    private fun shuffleButton(on: Boolean) = button(
        icon = if (on) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
        drawable = if (on) R.drawable.ic_media_shuffle_on else R.drawable.ic_media_shuffle_off,
        label = if (on) R.string.player_action_shuffle_off else R.string.player_action_shuffle_on,
        command = SHUFFLE,
    )

    private fun saveButton(state: SaveState) = when (state) {
        is SaveState.Favorite -> button(
            icon = if (state.starred) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
            drawable = if (state.starred) R.drawable.ic_media_favorite_filled else R.drawable.ic_media_favorite,
            label = if (state.starred) R.string.np_cd_remove_favorite else R.string.np_cd_add_favorite,
            command = FAVORITE,
        )
        is SaveState.Library -> when (state.membership) {
            // Apple Music has no remove-from-library API; the filled check is a state, its tap a no-op.
            LibraryMembership.Added, LibraryMembership.Pending -> button(
                icon = CommandButton.ICON_CHECK_CIRCLE_FILLED,
                drawable = R.drawable.ic_media_library_added,
                label = R.string.player_action_in_library,
                command = LIBRARY_ADD,
            )
            else -> button(
                icon = CommandButton.ICON_PLUS_CIRCLE_UNFILLED,
                drawable = R.drawable.ic_media_library_add,
                label = R.string.player_action_add_to_library,
                command = LIBRARY_ADD,
            )
        }
    }

    // [icon] tells controllers what the button means (Android Auto, Wear draw their own); [drawable] is
    // what the system media controls show: Yoin Symbols, sized to sit beside the system's own glyphs.
    private fun button(icon: Int, @DrawableRes drawable: Int, @StringRes label: Int, command: SessionCommand) =
        CommandButton.Builder(icon)
            .setCustomIconResId(drawable)
            .setDisplayName(context.getString(label))
            .setSessionCommand(command)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()

    private fun toggleShuffle() {
        val manager = playbackManager()
        val state = manager.playbackState.value
        // Only the shuffle axis: repeat one stays repeat one.
        manager.setPlayMode(state.playMode.withShuffle(!state.playMode.shuffle))
    }

    private fun toggleFavorite() {
        val repository = repository()
        val state = playbackManager().playbackState.value
        val track = state.currentTrack ?: return
        val ownerProfileId = state.currentTrackProfileId
        val capabilities = if (ownerProfileId != null) {
            com.gpo.yoin.data.source.ServiceFeatureCatalog.forProvider(track.id.provider).capabilities
        } else {
            repository.currentCapabilities()
        }
        if (!track.isSavable() || Capability.FAVORITES !in capabilities) return
        if (track.id in favoriteWrites.value) return
        scope.launch {
            val current = if (ownerProfileId != null) {
                repository.observeFavoriteStateForProfile(track, ownerProfileId).first().isStarred
            } else {
                repository.favoriteOverrides.value[track.id] ?: track.isStarred
            }
            val next = !current
            favoriteWrites.update { it + (track.id to next) }
            try {
                val result = if (ownerProfileId != null) {
                    repository.setFavoriteForProfile(track, next, ownerProfileId)
                } else {
                    repository.setFavorite(track, next)
                }
                result.onFailure {
                    toast(if (next) R.string.np_msg_couldnt_save_favorite else R.string.np_msg_couldnt_remove_favorite)
                }
            } finally {
                favoriteWrites.update { it - track.id }
            }
        }
    }

    private fun addToLibrary() {
        val repository = repository()
        val state = playbackManager().playbackState.value
        val track = state.currentTrack ?: return
        val ownerProfileId = state.currentTrackProfileId
        val capabilities = if (ownerProfileId != null) {
            com.gpo.yoin.data.source.ServiceFeatureCatalog.forProvider(track.id.provider).capabilities
        } else {
            repository.currentCapabilities()
        }
        if (!track.isSavable() || Capability.LIBRARY_ADD !in capabilities) return
        if (track.id in libraryWrites.value) return
        libraryWrites.update { it + track.id }
        scope.launch {
            try {
                val membership = if (ownerProfileId != null) {
                    repository.observeLibraryMembershipForProfile(track.id, ownerProfileId).first()
                } else {
                    repository.observeLibraryMembership(track.id).first()
                }
                if (membership == LibraryMembership.Added || membership == LibraryMembership.Pending) return@launch
                val result = if (ownerProfileId != null) {
                    repository.addToLibraryForProfile(track, ownerProfileId)
                } else {
                    repository.addToLibrary(track)
                }
                result.onFailure { toast(R.string.np_msg_couldnt_add_apple) }
            } finally {
                libraryWrites.update { it - track.id }
            }
        }
    }

    /**
     * Now Playing checks membership when the song changes, but only while its ViewModel
     * lives; with the task swiped away the session would show "add" for songs already in
     * the library. Waits a beat first so the usual Now Playing check answers instead.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun refreshLibraryMembership() {
        val repository = repository()
        playbackManager().playbackState
            .map { it.currentTrack }
            .distinctUntilChanged { old, new -> old?.id == new?.id }
            .flatMapLatest { track ->
                if (track == null || !track.isSavable()) flowOf(null)
                else repository.observeLibraryMembership(track.id).map { track to it }
            }
            .collectLatest { pair ->
                val (track, membership) = pair ?: return@collectLatest
                if (membership != LibraryMembership.Unknown) return@collectLatest
                if (Capability.LIBRARY_ADD !in repository.currentCapabilities()) return@collectLatest
                delay(MEMBERSHIP_CHECK_DELAY_MS)
                if (repository.observeLibraryMembership(track.id).first() == LibraryMembership.Unknown) {
                    repository.refreshLibraryMembership(track)
                }
            }
    }

    private fun toast(@StringRes message: Int) =
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    /** Externally started tracks can arrive without a usable id; writing one would 4xx. */
    // A temporary track (an Inbox entry's own audio) is kept from the Inbox or Now Playing, not saved here.
    private fun Track.isSavable() = id.rawId.isNotBlank() && !isTemporary

    private companion object {
        const val MEMBERSHIP_CHECK_DELAY_MS = 1_500L
        val SHUFFLE = SessionCommand("com.gpo.yoin.session.SHUFFLE", Bundle.EMPTY)
        val FAVORITE = SessionCommand("com.gpo.yoin.session.FAVORITE", Bundle.EMPTY)
        val LIBRARY_ADD = SessionCommand("com.gpo.yoin.session.LIBRARY_ADD", Bundle.EMPTY)
    }
}
