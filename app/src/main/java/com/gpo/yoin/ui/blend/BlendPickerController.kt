package com.gpo.yoin.ui.blend

import com.gpo.yoin.data.blend.BlendAddResult
import com.gpo.yoin.data.blend.BlendProviders
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.holds
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BlendPickerTab {
    PLAYLISTS,
    SONGS,
}

data class BlendPickerAccount(
    val profile: Profile,
    val isSupported: Boolean,
)

data class BlendPickerPlaylistItem(
    val playlist: Playlist,
    val coverUrl: String?,
)

data class BlendPickerTrackItem(
    val track: Track,
    val coverUrl: String?,
)

data class BlendPickerUiState(
    val accounts: List<BlendPickerAccount> = emptyList(),
    val selectedProfileId: String? = null,
    val selectedTab: BlendPickerTab = BlendPickerTab.PLAYLISTS,
    val query: String = "",
    val playlists: List<BlendPickerPlaylistItem> = emptyList(),
    val songs: List<BlendPickerTrackItem> = emptyList(),
    val isLoading: Boolean = false,
    val loadError: Boolean = false,
    val addingKeys: Set<String> = emptySet(),
    val addedKeys: Set<String> = emptySet(),
) {
    val hasUnsupportedSpotify: Boolean
        get() = accounts.any { !it.isSupported && it.profile.provider == MediaId.PROVIDER_SPOTIFY }

    val selectedAccount: BlendPickerAccount?
        get() = accounts.firstOrNull { it.profile.id == selectedProfileId }

    val filteredPlaylists: List<BlendPickerPlaylistItem>
        get() = filterPickerPlaylists(playlists, query)
}

/**
 * Pure controller backing [BlendPickerSheet]. Borrows any profile's [MusicSource] via
 * [withSourceFor] without ever switching `activeProfileId`.
 */
class BlendPickerController(
    private val scope: CoroutineScope,
    profilesFlow: Flow<List<Profile>>,
    private val activeProfileId: () -> String?,
    private val withSourceFor: suspend (profileId: String, block: suspend (MusicSource) -> Unit) -> Boolean,
    private val onAddTrack: suspend (Track, Profile) -> BlendAddResult,
    private val onAddPlaylist: suspend (Playlist, Profile) -> BlendAddResult,
    private val searchDebounceMs: Long = 280L,
) {
    constructor(
        scope: CoroutineScope,
        profileManager: ProfileManager,
        onAddTrack: suspend (Track, Profile) -> BlendAddResult,
        onAddPlaylist: suspend (Playlist, Profile) -> BlendAddResult,
    ) : this(
        scope = scope,
        profilesFlow = profileManager.profiles,
        activeProfileId = { profileManager.activeProfileId.value },
        withSourceFor = { profileId, block ->
            profileManager.withSourceFor(profileId) { source ->
                block(source)
                true
            } ?: false
        },
        onAddTrack = onAddTrack,
        onAddPlaylist = onAddPlaylist,
    )

    private val _state = MutableStateFlow(BlendPickerUiState())
    val state: StateFlow<BlendPickerUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null

    init {
        scope.launch {
            profilesFlow.collect { profiles ->
                val accounts = buildPickerAccounts(profiles)
                val previous = _state.value.selectedProfileId
                val nextProfileId = resolveInitialPickerProfileId(
                    accounts = accounts,
                    currentSelectedId = previous,
                    activeProfileId = activeProfileId(),
                )
                _state.update {
                    it.copy(
                        accounts = accounts,
                        selectedProfileId = nextProfileId,
                        isLoading = it.isLoading || (nextProfileId != null && nextProfileId != previous),
                    )
                }
                if (nextProfileId != null && nextProfileId != previous) {
                    reloadCurrentTab()
                }
            }
        }
    }

    fun selectAccount(profileId: String) {
        val target = _state.value.accounts.firstOrNull { it.profile.id == profileId } ?: return
        if (!target.isSupported) return
        if (_state.value.selectedProfileId == profileId) return
        _state.update {
            it.copy(
                selectedProfileId = profileId,
                playlists = emptyList(),
                songs = emptyList(),
                // Said here, not once the load has started: in between, the state would be "nothing found".
                isLoading = true,
                loadError = false,
            )
        }
        reloadCurrentTab()
    }

    fun selectTab(tab: BlendPickerTab) {
        if (_state.value.selectedTab == tab) return
        _state.update { it.copy(selectedTab = tab, loadError = false, isLoading = it.selectedProfileId != null) }
        reloadCurrentTab()
    }

    fun updateQuery(query: String) {
        _state.update { it.copy(query = query) }
        if (_state.value.selectedTab == BlendPickerTab.SONGS) {
            searchJob?.cancel()
            searchJob = scope.launch {
                if (searchDebounceMs > 0L) delay(searchDebounceMs)
                loadSongs()
            }
        }
    }

    fun retry() {
        reloadCurrentTab()
    }

    fun addPlaylist(playlist: Playlist) {
        val profile = _state.value.selectedAccount?.profile ?: return
        val key = playlistPickerKey(profile.id, playlist.id)
        if (key in _state.value.addingKeys) return
        scope.launch {
            _state.update { it.copy(addingKeys = it.addingKeys + key) }
            val result = runSuspendCatching { onAddPlaylist(playlist, profile) }.getOrNull()
            _state.update { current ->
                current.copy(
                    addingKeys = current.addingKeys - key,
                    addedKeys = if (result is BlendAddResult.Added) {
                        current.addedKeys + key
                    } else {
                        current.addedKeys
                    },
                )
            }
        }
    }

    fun addTrack(track: Track) {
        val profile = _state.value.selectedAccount?.profile ?: return
        val key = trackPickerKey(profile.id, track.id)
        if (key in _state.value.addingKeys) return
        scope.launch {
            _state.update { it.copy(addingKeys = it.addingKeys + key) }
            val result = runSuspendCatching { onAddTrack(track, profile) }.getOrNull()
            _state.update { current ->
                current.copy(
                    addingKeys = current.addingKeys - key,
                    addedKeys = if (result is BlendAddResult.Added) {
                        current.addedKeys + key
                    } else {
                        current.addedKeys
                    },
                )
            }
        }
    }

    private fun reloadCurrentTab() {
        loadJob?.cancel()
        searchJob?.cancel()
        when (_state.value.selectedTab) {
            BlendPickerTab.PLAYLISTS -> loadPlaylists()
            BlendPickerTab.SONGS -> loadSongs()
        }
    }

    private fun loadPlaylists() {
        val profileId = _state.value.selectedProfileId ?: return
        loadJob?.cancel()
        loadJob = scope.launch {
            _state.update { it.copy(isLoading = true, loadError = false) }
            var loaded: List<BlendPickerPlaylistItem>? = null
            val reached = runSuspendCatching {
                withSourceFor(profileId) { source ->
                    val raw = source.library().getPlaylists()
                    loaded = raw.map { playlist ->
                        BlendPickerPlaylistItem(
                            playlist = playlist,
                            coverUrl = playlist.coverArt?.let { source.resolveCoverUrl(it, CoverSizes.rowPx) },
                        )
                    }
                }
            }.getOrDefault(false)
            if (_state.value.selectedProfileId != profileId) return@launch
            val items = loaded
            if (reached && items != null) {
                _state.update { it.copy(playlists = items, isLoading = false, loadError = false) }
            } else {
                _state.update { it.copy(isLoading = false, loadError = true) }
            }
        }
    }

    private fun loadSongs() {
        val profileId = _state.value.selectedProfileId ?: return
        val query = _state.value.query.trim()
        loadJob?.cancel()
        loadJob = scope.launch {
            _state.update { it.copy(isLoading = true, loadError = false) }
            var loaded: List<BlendPickerTrackItem>? = null
            val reached = runSuspendCatching {
                withSourceFor(profileId) { source ->
                    val tracks = fetchPickerSongs(source, query)
                    loaded = tracks.map { track ->
                        BlendPickerTrackItem(
                            track = track,
                            coverUrl = track.coverArt?.let { source.resolveCoverUrl(it, CoverSizes.rowPx) },
                        )
                    }
                }
            }.getOrDefault(false)
            if (_state.value.selectedProfileId != profileId) return@launch
            val items = loaded
            if (reached && items != null) {
                _state.update { it.copy(songs = items, isLoading = false, loadError = false) }
            } else {
                _state.update { it.copy(isLoading = false, loadError = true) }
            }
        }
    }
}

internal fun playlistPickerKey(profileId: String, playlistId: MediaId): String = "pl:$profileId:$playlistId"

internal fun trackPickerKey(profileId: String, trackId: MediaId): String = "tr:$profileId:$trackId"

internal fun buildPickerAccounts(profiles: List<Profile>): List<BlendPickerAccount> =
    profiles
        .sortedWith(
            compareByDescending<Profile> { BlendProviders.isSupported(it.provider) }
                .thenBy { it.createdAt },
        )
        .map { profile ->
            BlendPickerAccount(
                profile = profile,
                isSupported = BlendProviders.isSupported(profile.provider),
            )
        }

internal fun resolveInitialPickerProfileId(
    accounts: List<BlendPickerAccount>,
    currentSelectedId: String?,
    activeProfileId: String?,
): String? {
    val supported = accounts.filter { it.isSupported }
    if (supported.isEmpty()) return null
    if (currentSelectedId != null && supported.any { it.profile.id == currentSelectedId }) {
        return currentSelectedId
    }
    if (activeProfileId != null && supported.any { it.profile.id == activeProfileId }) {
        return activeProfileId
    }
    return supported.first().profile.id
}

internal fun filterPickerPlaylists(
    playlists: List<BlendPickerPlaylistItem>,
    query: String,
): List<BlendPickerPlaylistItem> {
    if (query.isBlank()) return playlists
    val typed = SearchQuery(query)
    return playlists.filter { item -> typed.holds(item.playlist.name, item.playlist.owner) }
}

private suspend fun fetchPickerSongs(source: MusicSource, query: String): List<Track> {
    val library = source.library()
    if (query.isNotEmpty()) {
        val libraryHits = runSuspendCatching { library.searchLibrary(query).tracks }.getOrNull().orEmpty()
        if (libraryHits.isNotEmpty()) return libraryHits
        // A failure reaches the picker, which says so and offers a retry.
        return library.search(query).tracks
    }
    if (Capability.LIBRARY_SONGS in source.capabilities) {
        val librarySongs = runSuspendCatching { library.getLibrarySongs(size = 80, offset = 0) }
            .getOrNull()
            .orEmpty()
        if (librarySongs.isNotEmpty()) return librarySongs
    }
    val starred = runSuspendCatching { library.getStarred().tracks }.getOrNull().orEmpty()
    if (starred.isNotEmpty()) return starred
    return runSuspendCatching { library.getRandomSongs(size = 40) }.getOrNull().orEmpty()
}
