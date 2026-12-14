package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistMatch
import com.gpo.yoin.data.inbox.InboxPlaylistMatchProgress
import com.gpo.yoin.data.inbox.InboxPlaylistTrackMatch
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
internal data class InboxPlaylistAccountTab(
    val profileId: String,
    val name: String,
    val provider: String,
    val isActive: Boolean,
    val canSavePlaylist: Boolean,
)

@Immutable
internal data class InboxPlaylistMatchedRow(
    val position: Int,
    val trackId: MediaId,
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Int?,
    val picked: Boolean,
)

@Immutable
internal data class InboxPlaylistUnmatchedRow(
    val position: Int,
    val title: String,
    val artist: String,
    val album: String?,
)

@Immutable
internal data class InboxPlaylistReplaceSearch(
    val position: Int,
    val originalTitle: String,
    val originalArtist: String,
    val query: String,
    val results: List<Track> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

internal sealed interface InboxPlaylistPageState {
    data object Loading : InboxPlaylistPageState
    data object Missing : InboxPlaylistPageState

    @Immutable
    data class Content(
        val entry: InboxEntry,
        val playlist: InboxPlaylist,
        val accounts: List<InboxPlaylistAccountTab>,
        val selectedProfileId: String?,
        val matched: List<InboxPlaylistMatchedRow>,
        val unmatched: List<InboxPlaylistUnmatchedRow>,
        val checkedCount: Int,
        val totalTracks: Int,
        val remainingUnchecked: Int,
        val activeProgress: InboxPlaylistMatchProgress?,
        val saving: Boolean,
        /** The share's own audio (Inbox phase 2): its songs play from the share, before any account has them. */
        val original: InboxOriginalUi? = null,
    ) : InboxPlaylistPageState {
        val selectedAccount: InboxPlaylistAccountTab?
            get() = accounts.firstOrNull { it.profileId == selectedProfileId } ?: accounts.firstOrNull()
    }
}

/**
 * ViewModel for an Inbox shared playlist page (NetEase / QQ Music): shows auto-matched playable songs
 * per account, starts playlist-context playback on any song tap, supports one-tap Save playlist,
 * resuming >300-track matching, and search-replace / delete for unmatched tracks.
 */
internal class InboxPlaylistViewModel(
    private val container: AppContainer,
    private val entryId: String,
) : ViewModel() {
    private val repository = container.inboxCoordinator.repository
    private val matcher = container.inboxPlaylistMatcher

    private val _selectedProfileId = MutableStateFlow<String?>(container.profileManager.activeProfileId.value)
    private val _saving = MutableStateFlow(false)

    private val _replaceSearch = MutableStateFlow<InboxPlaylistReplaceSearch?>(null)
    val replaceSearch: StateFlow<InboxPlaylistReplaceSearch?> = _replaceSearch.asStateFlow()
    private var searchJob: Job? = null

    private data class LoadedSource(val entry: InboxEntry?, val playlist: InboxPlaylist?)

    private val sourceFlow = flow {
        val entry = repository.entry(entryId)
        if (entry == null) {
            emit(LoadedSource(null, null))
            return@flow
        }
        // Lazily fetch songs if only the title was kept initially.
        if (container.shareToInbox.playlistOf(entryId) == null) {
            emit(LoadedSource(entry, null))
        }
        emitAll(
            repository.observePlaylist(entryId).combine(container.profileManager.profiles) { playlist, _ ->
                LoadedSource(repository.entry(entryId) ?: entry, playlist)
            },
        )
    }

    private data class MatchSlice(
        val matches: Map<String, InboxPlaylistMatch>,
        val active: InboxPlaylistMatchProgress?,
        val selectedId: String?,
        val saving: Boolean,
    )

    private val matchSlice = combine(
        repository.observePlaylistMatches(entryId),
        matcher.active,
        _selectedProfileId,
        _saving,
    ) { matches, active, selected, saving ->
        MatchSlice(matches, active, selected, saving)
    }

    val uiState: StateFlow<InboxPlaylistPageState> = combine(
        sourceFlow,
        container.profileManager.profiles,
        container.profileManager.activeProfileId,
        matchSlice,
        repository.observeOriginal(entryId),
    ) { loaded, profiles, activeProfileId, slice, original ->
        val entry = loaded.entry ?: return@combine InboxPlaylistPageState.Missing
        val playlist = loaded.playlist ?: return@combine InboxPlaylistPageState.Missing
        val ordered = profiles.sortedByDescending { it.id == activeProfileId }
        val tabs = ordered.map { profile ->
            InboxPlaylistAccountTab(
                profileId = profile.id,
                name = profile.displayName.ifBlank { profile.provider },
                provider = profile.provider,
                isActive = profile.id == activeProfileId,
                canSavePlaylist = Capability.PLAYLIST_IMPORT in ServiceFeatureCatalog.forProvider(profile.provider).capabilities,
            )
        }
        val selectedId = slice.selectedId?.takeIf { id -> tabs.any { it.profileId == id } }
            ?: tabs.firstOrNull()?.profileId
        val match = selectedId?.let(slice.matches::get)
        val byPos = match?.byPosition.orEmpty()
        val matched = ArrayList<InboxPlaylistMatchedRow>()
        val unmatched = ArrayList<InboxPlaylistUnmatchedRow>()
        playlist.tracks.forEachIndexed { idx, sourceTrack ->
            val m = byPos[idx]
            when {
                m != null && m.isRemoved -> Unit
                m != null && m.isPlayable -> {
                    val mediaId = m.trackId?.let(MediaId::parseOrNull)
                    if (mediaId != null) {
                        matched += InboxPlaylistMatchedRow(
                            position = idx,
                            trackId = mediaId,
                            title = m.title?.takeIf(String::isNotBlank) ?: sourceTrack.title,
                            artist = m.artist?.takeIf(String::isNotBlank) ?: sourceTrack.artists.joinToString(", "),
                            album = m.album ?: sourceTrack.album,
                            durationSec = m.durationSec ?: sourceTrack.durationSec,
                            picked = m.status == InboxPlaylistTrackMatch.STATUS_PICKED,
                        )
                    }
                }
                m != null && m.isUnmatched -> {
                    unmatched += InboxPlaylistUnmatchedRow(
                        position = idx,
                        title = sourceTrack.title,
                        artist = sourceTrack.artists.joinToString(", "),
                        album = sourceTrack.album,
                    )
                }
            }
        }
        val activeForSelected = slice.active?.takeIf { it.entryId == entryId && it.profileId == selectedId }
        val checkedCount = activeForSelected?.done ?: (match?.checkedCount ?: 0)
        val total = playlist.tracks.size
        InboxPlaylistPageState.Content(
            entry = entry,
            playlist = playlist,
            accounts = tabs,
            selectedProfileId = selectedId,
            matched = matched,
            unmatched = unmatched,
            checkedCount = checkedCount,
            totalTracks = total,
            remainingUnchecked = (total - checkedCount).coerceAtLeast(0),
            activeProgress = activeForSelected,
            saving = slice.saving,
            original = original?.let(::originalUi),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxPlaylistPageState.Loading)

    init {
        matcher.enqueue(entryId)
    }

    fun selectAccount(profileId: String) {
        _selectedProfileId.value = profileId
        closeReplaceSearch()
    }

    /** Plays all matched tracks in playlist order on the selected account, starting at [startTrackId] (or 0). */
    fun play(startTrackId: MediaId? = null) {
        val profileId = currentProfileId() ?: return
        viewModelScope.launch {
            InboxPlaylistActions.play(container, entryId, profileId, startTrackId = startTrackId)
        }
    }

    /** The share's own audio from song [index] (Inbox phase 2), as temporary tracks. */
    fun playOriginal(index: Int = 0) {
        viewModelScope.launch { InboxPlayback.of(container, container.appContext).playOriginal(entryId, index) }
    }

    /** Creates a same-named playlist on the selected account holding all matched/picked tracks. */
    fun saveAsPlaylist() {
        val profileId = currentProfileId() ?: return
        if (_saving.value) return
        _saving.value = true
        viewModelScope.launch {
            try {
                InboxPlaylistActions.saveAsPlaylist(container, entryId, profileId)
            } finally {
                _saving.value = false
            }
        }
    }

    /** Resumes matching tracks beyond the initial 300-track auto cap on the selected account. */
    fun continueMatching() {
        val profileId = currentProfileId() ?: return
        matcher.continueMatching(entryId, profileId)
    }

    fun openReplaceSearch(row: InboxPlaylistUnmatchedRow) {
        val initialQuery = listOf(row.title, row.artist).filter(String::isNotBlank).joinToString(" ")
        _replaceSearch.value = InboxPlaylistReplaceSearch(
            position = row.position,
            originalTitle = row.title,
            originalArtist = row.artist,
            query = initialQuery,
            loading = true,
        )
        runSearch(initialQuery, immediate = true)
    }

    fun updateReplaceQuery(query: String) {
        val current = _replaceSearch.value ?: return
        _replaceSearch.value = current.copy(query = query)
        runSearch(query, immediate = false)
    }

    private fun runSearch(query: String, immediate: Boolean) {
        searchJob?.cancel()
        val profileId = currentProfileId() ?: return
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _replaceSearch.value = _replaceSearch.value?.copy(results = emptyList(), loading = false, failed = false)
            return
        }
        searchJob = viewModelScope.launch {
            if (!immediate) delay(SEARCH_DEBOUNCE_MS)
            _replaceSearch.value = _replaceSearch.value?.copy(loading = true, failed = false)
            try {
                val results = container.profileManager.withSourceFor(profileId) { it.library().search(trimmed).tracks }
                _replaceSearch.value = _replaceSearch.value?.copy(
                    results = results.orEmpty(),
                    loading = false,
                    failed = results == null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _replaceSearch.value = _replaceSearch.value?.copy(loading = false, failed = true)
            }
        }
    }

    fun pickReplacement(track: Track) {
        val search = _replaceSearch.value ?: return
        val account = currentAccount() ?: return
        closeReplaceSearch()
        viewModelScope.launch {
            repository.replacePlaylistTrack(
                entryId = entryId,
                profileId = account.profileId,
                provider = account.provider,
                position = search.position,
                track = track,
            )
        }
    }

    fun closeReplaceSearch() {
        searchJob?.cancel()
        _replaceSearch.value = null
    }

    fun removeUnmatched(position: Int) {
        val account = currentAccount() ?: return
        viewModelScope.launch {
            repository.removePlaylistTrack(
                entryId = entryId,
                profileId = account.profileId,
                provider = account.provider,
                position = position,
            )
        }
    }

    private fun currentAccount(): InboxPlaylistAccountTab? =
        (uiState.value as? InboxPlaylistPageState.Content)?.selectedAccount

    private fun currentProfileId(): String? = currentAccount()?.profileId

    class Factory(
        private val container: AppContainer,
        private val entryId: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            InboxPlaylistViewModel(container, entryId) as T
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 320L
    }
}
