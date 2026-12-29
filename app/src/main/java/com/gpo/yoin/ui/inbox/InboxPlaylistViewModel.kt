package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistMatch
import com.gpo.yoin.data.inbox.InboxPlaylistMatchProgress
import com.gpo.yoin.data.inbox.InboxPlaylistOn
import com.gpo.yoin.data.inbox.InboxPlaylistTrackMatch
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.util.runSuspendCatching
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
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
internal data class InboxPlaylistAccountTab(
    val profileId: String,
    val name: String,
    val provider: String,
    val isActive: Boolean,
    val canSavePlaylist: Boolean,
    val face: InboxAccountFace = InboxAccountFace(),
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
    val coverUrl: String? = null,
    /** Put in the account's library from here. */
    val added: Boolean = false,
)

/** The song that may be the one meant: a tap takes it. */
@Immutable
internal data class InboxPlaylistCandidate(val title: String, val artist: String, val coverUrl: String? = null)

@Immutable
internal data class InboxPlaylistUnmatchedRow(
    val position: Int,
    val title: String,
    val artist: String,
    val album: String?,
    val candidate: InboxPlaylistCandidate? = null,
)

@Immutable
internal data class InboxPlaylistReplaceSearch(
    val position: Int,
    val originalTitle: String,
    val originalArtist: String,
    val query: String,
    val results: List<Track> = emptyList(),
    /** The results' covers, by track id. */
    val covers: Map<String, String> = emptyMap(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

/**
 * What the Inbox knows of a playlist before its songs: its page is headed with it from the first frame.
 * [service] and [owner] as its songs will name them, so the line they stand in is there from the start.
 */
@Immutable
internal data class InboxPlaylistHeading(
    val title: String,
    val artworkUrl: String?,
    val service: YoinMusicLinkService? = null,
    val owner: String? = null,
) {
    companion object {
        fun of(title: String, artist: String, artworkUrl: String?, linkUrl: String?): InboxPlaylistHeading {
            // Only a playlist's link says whose it is: beside a list split from text stand its songs' artists.
            val link = linkUrl?.let(YoinMusicLinkParser::parse)?.takeIf { it.kind == YoinMusicLinkKind.Playlist }
            return InboxPlaylistHeading(title, artworkUrl, link?.service, artist.takeIf { link != null })
        }
    }
}

internal sealed interface InboxPlaylistPageState {
    /** Not even its heading is known yet: a page opened from outside the wall, for the moment that takes. */
    data object Loading : InboxPlaylistPageState

    /** Gone from the Inbox. */
    data object Missing : InboxPlaylistPageState

    @Immutable
    data class Content(
        val heading: InboxPlaylistHeading,
        /** Its songs; null while they are read, and when they can't be ([unreadable]). */
        val playlist: InboxPlaylist?,
        val accounts: List<InboxPlaylistAccountTab>,
        val selectedProfileId: String?,
        val matched: List<InboxPlaylistMatchedRow>,
        val unmatched: List<InboxPlaylistUnmatchedRow>,
        val checkedCount: Int,
        val totalTracks: Int,
        val remainingUnchecked: Int,
        val activeProgress: InboxPlaylistMatchProgress?,
        val saving: Boolean,
        /** Made on the selected account as it stands now. */
        val saved: Boolean = false,
        /** The share's own audio (Inbox phase 2): its songs play from the share, before any account has them. */
        val original: InboxOriginalUi? = null,
        /** The places of the songs taken out by hand. */
        val removed: Set<Int> = emptySet(),
        /** Its songs couldn't be read, and nothing is being read now. */
        val unreadable: Boolean = false,
        /** Waiting to be looked for in the selected account for the first time: "Continue" is not the listener's yet. */
        val queued: Boolean = false,
    ) : InboxPlaylistPageState {
        /** Songs an account may have by now, or that a run never came to; none are looked for just now. */
        val refreshable: Boolean
            get() = activeProgress == null && (unmatched.isNotEmpty() || remainingUnchecked > 0)

        val selectedAccount: InboxPlaylistAccountTab?
            get() = accounts.firstOrNull { it.profileId == selectedProfileId } ?: accounts.firstOrNull()

        /** Its own cover, else the first song's found. */
        val coverUrl: String?
            get() = heading.artworkUrl ?: matched.firstNotNullOfOrNull { it.coverUrl }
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
    /** What the wall it was opened from shows of it. */
    private val heading: InboxPlaylistHeading? = null,
) : ViewModel() {
    private val repository = container.inboxCoordinator.repository
    private val matcher = container.inboxPlaylistMatcher

    private val _selectedProfileId = MutableStateFlow<String?>(container.profileManager.activeProfileId.value)
    private val _saving = MutableStateFlow(false)

    /** The songs put in a library here, by account and song. */
    private val addedSongs = MutableStateFlow<Set<String>>(emptySet())

    /** The playlist as it was, or is being, made on each account: from here, or from a page left since. */
    private data class Saves(val tapped: Boolean, val making: Set<InboxPlaylistOn>, val made: Map<InboxPlaylistOn, List<MediaId>>)

    private val saves = combine(_saving, container.inboxCoordinator.making, container.inboxCoordinator.made, ::Saves)

    /** Covers only their own account can draw, by account and cover id; "" where it can't. */
    private val covers = MutableStateFlow<Map<String, String>>(emptyMap())
    private val coversAsked = HashSet<String>()

    /** What the page's writes and plays came to, said on it while it is in front. */
    val notices: AppNotices get() = container.appNotices

    private val _replaceSearch = MutableStateFlow<InboxPlaylistReplaceSearch?>(null)
    val replaceSearch: StateFlow<InboxPlaylistReplaceSearch?> = _replaceSearch.asStateFlow()
    private var searchJob: Job? = null

    private data class LoadedSource(val entry: InboxEntry?, val playlist: InboxPlaylist?, val reading: Boolean = false)

    private val sourceFlow = flow {
        val entry = repository.entry(entryId)
        if (entry == null) {
            emit(LoadedSource(null, null))
            return@flow
        }
        // Lazily fetch songs if only the title was kept initially; the page is headed meanwhile.
        if (!entry.songsKept) emit(LoadedSource(entry, null, reading = true))
        container.shareToInbox.playlistOf(entryId)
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
        val saves: Saves,
        val added: Set<String>,
        val queued: Boolean,
    )

    private val matchSlice = combine(
        repository.observePlaylistMatches(entryId),
        combine(matcher.active, matcher.pendingEntryIds) { active, pending -> active to (entryId in pending) },
        _selectedProfileId,
        saves,
        addedSongs,
    ) { matches, (active, queued), selected, saves, added ->
        MatchSlice(matches, active, selected, saves, added, queued)
    }

    private data class Look(val faces: Map<String, InboxAccountFace>, val covers: Map<String, String>)

    private val look = combine(inboxAccountFaces(container).onStart { emit(emptyMap()) }, covers, ::Look)

    val uiState: StateFlow<InboxPlaylistPageState> = combine(
        sourceFlow,
        container.profileManager.profiles,
        container.profileManager.activeProfileId,
        matchSlice,
        combine(repository.observeOriginal(entryId), look) { original, look -> original to look },
    ) { loaded, profiles, activeProfileId, slice, (original, look) ->
        val entry = loaded.entry ?: return@combine InboxPlaylistPageState.Missing
        val playlist = loaded.playlist
        val ordered = profiles.sortedByDescending { it.id == activeProfileId }
        val tabs = ordered.map { profile -> tabOf(profile, activeProfileId, look.faces[profile.id]) }
        val selectedId = slice.selectedId?.takeIf { id -> tabs.any { it.profileId == id } }
            ?: tabs.firstOrNull()?.profileId
        val match = selectedId?.let(slice.matches::get)
        val byPos = match?.byPosition.orEmpty()
        val seen = selectedId?.let { id -> coversOf(id, match?.tracks.orEmpty(), look.covers) }.orEmpty()
        val matched = ArrayList<InboxPlaylistMatchedRow>()
        val unmatched = ArrayList<InboxPlaylistUnmatchedRow>()
        playlist?.tracks.orEmpty().forEachIndexed { idx, sourceTrack ->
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
                            coverUrl = m.coverKey?.let(seen::get),
                            added = "$selectedId|$mediaId" in slice.added,
                        )
                    }
                }
                m != null && m.isUnmatched -> {
                    unmatched += InboxPlaylistUnmatchedRow(
                        position = idx,
                        title = sourceTrack.title,
                        artist = sourceTrack.artists.joinToString(", "),
                        album = sourceTrack.album,
                        candidate = m.title?.takeIf { m.trackId != null && it.isNotBlank() }?.let { title ->
                            InboxPlaylistCandidate(title, m.artist.orEmpty(), m.coverKey?.let(seen::get))
                        },
                    )
                }
            }
        }
        val activeForSelected = slice.active?.takeIf { it.entryId == entryId && it.profileId == selectedId }
        val checkedCount = activeForSelected?.checked ?: (match?.checkedCount ?: 0)
        val total = playlist?.tracks?.size ?: 0
        val here = selectedId?.let { InboxPlaylistOn(entryId, it) }
        InboxPlaylistPageState.Content(
            heading = headingOf(entry, playlist),
            playlist = playlist,
            accounts = tabs,
            selectedProfileId = selectedId,
            matched = matched,
            unmatched = unmatched,
            checkedCount = checkedCount,
            totalTracks = total,
            remainingUnchecked = (total - checkedCount).coerceAtLeast(0),
            activeProgress = activeForSelected,
            saving = slice.saves.tapped || here in slice.saves.making,
            saved = matched.isNotEmpty() && slice.saves.made[here] == matched.map { it.trackId },
            original = original?.let(::originalUi),
            removed = match?.tracks.orEmpty().filter { it.isRemoved }.mapTo(HashSet()) { it.position },
            unreadable = playlist == null && !loaded.reading,
            queued = slice.queued && match == null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), opening())

    /** The page's first frame: what the wall knew, and the account in use. */
    private fun opening(): InboxPlaylistPageState {
        val heading = heading ?: return InboxPlaylistPageState.Loading
        val account = container.profileManager.activeProfile.value
        return InboxPlaylistPageState.Content(
            heading = heading,
            playlist = null,
            accounts = listOfNotNull(account?.let { tabOf(it, it.id, null) }),
            selectedProfileId = account?.id,
            matched = emptyList(),
            unmatched = emptyList(),
            checkedCount = 0,
            totalTracks = 0,
            remainingUnchecked = 0,
            activeProgress = null,
            saving = false,
        )
    }

    private fun tabOf(profile: Profile, activeProfileId: String?, face: InboxAccountFace?) = InboxPlaylistAccountTab(
        profileId = profile.id,
        name = profile.displayName.ifBlank { profile.provider },
        provider = profile.provider,
        isActive = profile.id == activeProfileId,
        canSavePlaylist = profile.takesPlaylists,
        face = face ?: InboxAccountFace(),
    )

    private fun headingOf(entry: InboxEntry, playlist: InboxPlaylist?): InboxPlaylistHeading {
        val artwork = entry.artworkUrl ?: heading?.artworkUrl
        return if (playlist != null) {
            InboxPlaylistHeading(entry.title, artwork, playlist.service, playlist.owner)
        } else {
            InboxPlaylistHeading.of(entry.title, entry.artist, artwork, entry.linkUrl)
        }
    }

    init {
        matcher.enqueue(entryId)
    }

    /** The covers of [tracks] that can be drawn now, by their keys; the ones only [profileId] knows are asked for. */
    private fun coversOf(profileId: String, tracks: List<InboxPlaylistTrackMatch>, known: Map<String, String>): Map<String, String> {
        val asked = LinkedHashMap<String, CoverRef>()
        val found = HashMap<String, String>()
        tracks.forEach { track ->
            val key = track.coverKey ?: return@forEach
            when (val ref = CoverRef.fromStorageKey(key)) {
                null -> Unit
                is CoverRef.Url -> found[key] = ref.url
                else -> known["$profileId|$key"]?.let { if (it.isNotEmpty()) found[key] = it } ?: run { asked[key] = ref }
            }
        }
        val fresh = asked.filterKeys { coversAsked.add("$profileId|$it") }
        if (fresh.isNotEmpty()) {
            viewModelScope.launch {
                val urls = runSuspendCatching {
                    container.profileManager.withSourceFor(profileId) { source ->
                        fresh.mapValues { (_, ref) -> source.resolveCoverUrl(ref, COVER_PX).orEmpty() }
                    }
                }.getOrNull().orEmpty()
                covers.update { it + urls.mapKeys { (key, _) -> "$profileId|$key" } }
            }
        }
        return found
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
        // The page may be left meanwhile: how it went is said wherever the listener is by then.
        container.backgroundScope.launch {
            try {
                InboxPlaylistActions.saveAsPlaylist(container, entryId, profileId)
            } finally {
                _saving.value = false
            }
        }
    }

    /** Puts one found song in the selected account's library. */
    fun addSong(row: InboxPlaylistMatchedRow) {
        val key = "${currentProfileId() ?: return}|${row.trackId}"
        val profileId = key.substringBefore('|')
        if (key in addedSongs.value) return
        // Said at once, taken back if it didn't go through.
        addedSongs.update { it + key }
        viewModelScope.launch {
            container.inboxCoordinator.addSong(profileId, row.trackId).onFailure {
                addedSongs.update { it - key }
                container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_add_failed)))
            }
        }
    }

    /** Takes the song offered for [row] as the one meant. */
    fun takeCandidate(row: InboxPlaylistUnmatchedRow) {
        val account = currentAccount() ?: return
        viewModelScope.launch {
            val track = repository.playlistMatch(entryId, account.profileId)?.byPosition?.get(row.position)
                ?.copy(status = InboxPlaylistTrackMatch.STATUS_PICKED)?.toTrack() ?: return@launch
            repository.replacePlaylistTrack(entryId, account.profileId, account.provider, row.position, track)
        }
    }

    /** Resumes matching tracks beyond the initial 300-track auto cap on the selected account. */
    fun continueMatching() {
        val profileId = currentProfileId() ?: return
        matcher.continueMatching(entryId, profileId)
    }

    private var refreshing: Job? = null

    /** 重新搜索: the songs the selected account didn't have are looked for again; the found and picked ones stay. */
    fun refresh() {
        val profileId = currentProfileId() ?: return
        if (refreshing?.isActive == true) return
        refreshing = viewModelScope.launch {
            if (!matcher.refresh(entryId, profileId)) {
                container.appNotices.post(AppNotice(UiText.Res(R.string.inbox_file_offline)))
            }
        }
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
                var seen = emptyMap<String, String>()
                val results = container.profileManager.withSourceFor(profileId) { source ->
                    source.library().search(trimmed).tracks.also { tracks ->
                        seen = tracks.mapNotNull { track ->
                            track.coverArt?.let { source.resolveCoverUrl(it, COVER_PX) }?.let { track.id.toString() to it }
                        }.toMap()
                    }
                }
                _replaceSearch.value = _replaceSearch.value?.copy(
                    results = results.orEmpty(),
                    covers = seen,
                    loading = false,
                    failed = results == null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _replaceSearch.value = _replaceSearch.value?.copy(results = emptyList(), loading = false, failed = true)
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
        private val heading: InboxPlaylistHeading? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            InboxPlaylistViewModel(container, entryId, heading) as T
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 320L
        private const val COVER_PX = 256
    }
}
