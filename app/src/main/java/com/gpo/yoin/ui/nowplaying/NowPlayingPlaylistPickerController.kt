package com.gpo.yoin.ui.nowplaying

import androidx.annotation.StringRes
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.playlist.PlaylistApplyResult
import com.gpo.yoin.data.playlist.PlaylistEdit
import com.gpo.yoin.data.playlist.PlaylistEditApplier
import com.gpo.yoin.data.playlist.PlaylistPickerBackend
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.PlaylistContents
import com.gpo.yoin.shared.playlist.PickerPlaylist
import com.gpo.yoin.shared.playlist.PickerSections
import com.gpo.yoin.shared.playlist.PlaylistEditSummary
import com.gpo.yoin.shared.playlist.PlaylistPickerOrder
import com.gpo.yoin.shared.playlist.PlaylistPickerSort
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.util.runSuspendCatching
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One playlist row of the Add to playlist sheet. [key] is its [MediaId] as a string (the shared picks' id). */
data class PlaylistPickerRow(
    val key: String,
    val id: MediaId,
    val name: String,
    val songCount: Int?,
    val coverUrl: String?,
    val updatedAtMs: Long?,
    val libraryIndex: Int,
    val collaborative: Boolean,
) {
    internal fun forOrder() = PickerPlaylist(key, name, updatedAtMs, libraryIndex)
}

/** What the sheet calls the heart's row: Spotify's Liked Songs, or Favorites (Subsonic's star). */
enum class PickerLikedKind { LikedSongs, Favorites }

/** The Add to playlist sheet ("Saved in", YOI-49), while it is open. */
data class PlaylistPickerUiState(
    val targets: List<MediaId>,
    val songTitle: String? = null,
    val songArtist: String? = null,
    val likedKind: PickerLikedKind? = null,
    val rows: Map<String, PlaylistPickerRow> = emptyMap(),
    /** Every row's key in the sheet's order; fixed while the user works, so rows don't move under a finger. */
    val order: List<String> = emptyList(),
    val list: ListState = ListState.Loading,
    /** Saved in is still being read for some playlists. */
    val checking: Boolean = false,
    val picks: PlaylistPicks = PlaylistPicks(),
    val sort: PlaylistPickerSort = PlaylistPickerSort.Recent,
    val query: String = "",
    val canCreate: Boolean = false,
    /** A short line under the title, said by whoever opened the sheet (Inbox's Add all: songs left out). */
    val note: UiText? = null,
) {
    enum class ListState { Loading, Ready, Failed }

    /** One song: the sheet shows checks and Saved in. Several (an album): adds only, as on the Mac. */
    val single: Boolean get() = targets.size == 1

    /** Whether Recent has times to sort by (else it is the service's own order, labelled "Playlists"). */
    val recentHasTimes: Boolean get() = rows.values.any { it.updatedAtMs != null }

    val sections: PickerSections
        get() = picks.sections(order.mapNotNull { rows[it]?.forOrder() }, query)
}

/** A line for the shell snackbar; [undo] puts the change back. */
data class PlaylistNotice(val text: UiText, val undo: (() -> Unit)? = null)

/**
 * Add to playlist for [NowPlayingViewModel] (every entry point: the heart's long press, song sheets,
 * album / playlist ▾ menus, the Wide column): opens the sheet for a set of songs, reads the
 * playlists the user can add to and which already hold the song (Saved in, through the account's
 * [com.gpo.yoin.data.playlist.PlaylistMembershipIndex]), stages the user's toggles, and on Done
 * writes them ([PlaylistEditApplier]) with one summary line and Undo when the sheet is dismissed
 * (a swipe, the scrim, back: there is no Cancel, Undo is the way back). Nothing staged: it just
 * closes. Same rules as the Mac's popover (`:shared` [PlaylistPicks]).
 *
 * [writeScope] runs the writes and Undo: it must outlive the sheet and its window (the app's scope),
 * so leaving the page right after dismissing can't drop them. [scope] runs the sheet's reads.
 */
internal class NowPlayingPlaylistPickerController(
    private val scope: CoroutineScope,
    private val writeScope: CoroutineScope,
    private val currentSongId: StateFlow<MediaId?>,
    private val currentTrack: () -> Track?,
    private val backend: PlaylistPickerBackend,
    private val onPlaylistMutated: () -> Unit,
) {
    private val applier = PlaylistEditApplier(backend)

    private val _picker = MutableStateFlow<PlaylistPickerUiState?>(null)
    val picker: StateFlow<PlaylistPickerUiState?> = _picker.asStateFlow()

    private val _addToPlaylistMessages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)

    /** One-shot confirmations and errors surfaced by the shell SnackbarHost. */
    val addToPlaylistMessages: SharedFlow<UiText> = _addToPlaylistMessages.asSharedFlow()

    private val _notices = MutableSharedFlow<PlaylistNotice>(extraBufferCapacity = 4)

    /** Done's summary (with Undo) and per-playlist errors. */
    val playlistNotices: SharedFlow<PlaylistNotice> = _notices.asSharedFlow()

    private var session: Job? = null
    private var likedTrack: Track? = null
    private var playlistsById: Map<String, Playlist> = emptyMap()

    /** The user has touched the sheet (toggled, searched, named, sorted): the order stays as it is. */
    private var interacted = false

    /** The order the user last chose, kept for the next sheet. */
    private var lastSort = PlaylistPickerSort.Recent

    fun emitMessage(message: UiText) {
        _addToPlaylistMessages.tryEmit(message)
    }

    fun postMessage(message: String) {
        emitMessage(UiText.Raw(message))
    }

    fun requestAddTracksToPlaylist(trackIds: List<MediaId>, note: UiText? = null) {
        val targets = trackIds.distinct()
        if (targets.isEmpty()) return
        open(targets, note)
    }

    fun requestAddCurrentToPlaylist() {
        val songId = currentSongId.value ?: return
        requestAddTracksToPlaylist(listOf(songId))
    }

    /** Closes the sheet without writing (its reads stop). Leaving through the UI goes through [commit]. */
    private fun close() {
        session?.cancel()
        session = null
        _picker.value = null
    }

    fun toggle(key: String) = edit { it.copy(picks = it.picks.toggle(key)) }

    fun toggleLiked() = edit { it.copy(picks = it.picks.toggleLiked()) }

    fun stageNewPlaylist(name: String) = edit { it.copy(picks = it.picks.stageCreate(name), query = "") }

    fun unstageNewPlaylist(name: String) = edit { it.copy(picks = it.picks.unstageCreate(name)) }

    fun setQuery(query: String) = edit { it.copy(query = query) }

    fun setSort(sort: PlaylistPickerSort) {
        lastSort = sort
        edit { it.copy(sort = sort, order = ordered(it.rows.values, sort)) }
    }

    /**
     * The sheet was dismissed (swipe, scrim, back, the handle): writes what was staged — optimistic, one
     * line with Undo now, errors per playlist after. Nothing staged: it only closes.
     */
    fun commit() {
        val state = _picker.value ?: return
        close()
        val account = backend.account()
        val plan = state.picks.plan(order = state.order)
        if (plan.isEmpty) return
        val likedName = likedName(state.likedKind)
        val edits = buildList {
            plan.creates.forEach { add(PlaylistEdit.Create(it)) }
            plan.adds.forEach { key -> state.rows[key]?.let { add(PlaylistEdit.Add(it.id, it.name)) } }
            plan.removes.forEach { key -> state.rows[key]?.let { add(PlaylistEdit.Remove(it.id, it.name)) } }
            plan.like?.let { add(PlaylistEdit.Like(it, likedName)) }
        }
        if (edits.isEmpty()) return
        val targets = state.targets
        val rawIds = targets.map { it.rawId }
        val like = likedTrack
        // Saved in shows the change at once (and the next sheet opens with it).
        if (account != null) record(account, edits, rawIds)
        val apply: Deferred<PlaylistApplyResult> = writeScope.async {
            applier.apply(edits, targets, like).also { result ->
                if (account != null) {
                    result.failed.forEach { failed -> unrecord(account, failed.edit, rawIds) }
                    result.applied.forEach { done -> done.createdId?.let { backend.membership.recordWrite(account, it, added = rawIds) } }
                }
                if (result.applied.isNotEmpty() || result.failed.any { it.createdId != null }) onPlaylistMutated()
                failureNotice(result)?.let { _notices.tryEmit(PlaylistNotice(it)) }
            }
        }
        summary(edits)?.let { text ->
            _notices.tryEmit(PlaylistNotice(text, undo = { undo(apply, targets, like, account, rawIds) }))
        }
    }

    private fun undo(
        apply: Deferred<PlaylistApplyResult>,
        targets: List<MediaId>,
        like: Track?,
        account: String?,
        rawIds: List<String>,
    ) {
        writeScope.launch {
            val result = runSuspendCatching { apply.await() }.getOrNull() ?: return@launch
            val notUndone = applier.undo(result, targets, like)
            if (account != null) {
                result.applied.forEach { done ->
                    if (done.edit in notUndone) return@forEach
                    when (val edit = done.edit) {
                        is PlaylistEdit.Add -> backend.membership.recordWrite(account, edit.playlistId, removed = rawIds)
                        is PlaylistEdit.Remove -> backend.membership.recordWrite(account, edit.playlistId, added = rawIds)
                        is PlaylistEdit.Create -> done.createdId?.let { backend.membership.forget(account, it) }
                        is PlaylistEdit.Like -> Unit
                    }
                }
            }
            onPlaylistMutated()
            _notices.tryEmit(
                PlaylistNotice(UiText.Res(if (notUndone.isEmpty()) R.string.np_msg_playlist_undone else R.string.np_msg_playlist_undo_partial)),
            )
        }
    }

    private fun open(targets: List<MediaId>, note: UiText? = null) {
        // A sheet still open is left as a dismiss leaves it: its staged changes are written.
        commit()
        session?.cancel()
        interacted = false
        likedTrack = null
        playlistsById = emptyMap()
        val capabilities = backend.capabilities()
        _picker.value = PlaylistPickerUiState(
            targets = targets,
            sort = lastSort,
            canCreate = Capability.PLAYLISTS_WRITE in capabilities,
            note = note,
        )
        session = scope.launch {
            launch { loadSong(targets, capabilities) }
            loadPlaylists(targets)
        }
    }

    /** The song's name and, for one song on a service with favourites, the Liked row (kept current). */
    private suspend fun loadSong(targets: List<MediaId>, capabilities: Set<Capability>) {
        val id = targets.singleOrNull() ?: return
        val track = currentTrack()?.takeIf { it.id == id }
            ?: runSuspendCatching { backend.track(id) }.getOrNull()
            ?: return
        edit(touch = false) { it.copy(songTitle = track.title, songArtist = track.artist) }
        if (Capability.FAVORITES !in capabilities) return
        likedTrack = track
        val kind = if (track.id.provider == MediaId.PROVIDER_SPOTIFY) PickerLikedKind.LikedSongs else PickerLikedKind.Favorites
        scope.launch { runSuspendCatching { backend.refreshFavorite(track) } }
        backend.favorite(track).collect { liked ->
            edit(touch = false) { state ->
                val picks = state.picks
                val staged = picks.likedStaged?.takeIf { it != liked }
                state.copy(likedKind = kind, picks = picks.copy(likedInitial = liked, likedStaged = staged))
            }
        }
    }

    private suspend fun loadPlaylists(targets: List<MediaId>) {
        val account = backend.account()
        val playlists = runSuspendCatching { backend.addablePlaylists() }.getOrElse {
            edit(touch = false) { it.copy(list = PlaylistPickerUiState.ListState.Failed) }
            return
        }
        playlistsById = playlists.associateBy { it.id.toString() }
        val cached = playlists.associateWith { p -> account?.let { backend.membership.peek(it, p) } }
        val rows = playlists.mapIndexed { index, p -> row(p, index, cached[p]?.contents) }.associateBy { it.key }
        val holding = if (targets.size == 1) {
            cached.mapNotNull { (p, c) -> c?.let { p.id.toString() to it.contents.holds(targets.single()) } }.toMap()
        } else {
            emptyMap()
        }
        val stale = account?.let { backend.membership.stale(it, playlists) } ?: emptyList()
        edit(touch = false) { state ->
            state.copy(
                rows = rows,
                order = ordered(rows.values, state.sort),
                list = PlaylistPickerUiState.ListState.Ready,
                checking = stale.isNotEmpty(),
                picks = state.picks.withHolding(holding),
            )
        }
        if (account == null || stale.isEmpty()) return
        // The rows in view come first: the scan goes in the order the sheet shows.
        val inOrder = _picker.value?.order.orEmpty().mapNotNull { playlistsById[it] }
        backend.membership.refresh(account, inOrder, read = backend::playlistContents) { playlist, contents ->
            if (contents == null) return@refresh
            val key = playlist.id.toString()
            edit(touch = false) { state ->
                val old = state.rows[key] ?: return@edit state
                state.copy(
                    rows = state.rows + (key to old.copy(updatedAtMs = updatedAt(playlist, contents))),
                    picks = if (state.single) state.picks.withHolding(mapOf(key to contents.holds(state.targets.single()))) else state.picks,
                )
            }
        }
        edit(touch = false) { state ->
            // A cold scan can only now sort by time; re-order once, unless the user has started.
            state.copy(checking = false, order = if (interacted) state.order else ordered(state.rows.values, state.sort))
        }
    }

    private fun row(playlist: Playlist, index: Int, contents: PlaylistContents?) = PlaylistPickerRow(
        key = playlist.id.toString(),
        id = playlist.id,
        name = playlist.name,
        songCount = playlist.songCount,
        coverUrl = backend.coverUrl(playlist),
        updatedAtMs = updatedAt(playlist, contents),
        libraryIndex = index,
        collaborative = playlist.collaborative && playlist.ownedByMe != true,
    )

    private fun edit(touch: Boolean = true, block: (PlaylistPickerUiState) -> PlaylistPickerUiState) {
        if (touch) interacted = true
        _picker.update { state -> state?.let(block) }
    }

    private fun record(account: String, edits: List<PlaylistEdit>, rawIds: List<String>) = edits.forEach { edit ->
        when (edit) {
            is PlaylistEdit.Add -> backend.membership.recordWrite(account, edit.playlistId, added = rawIds)
            is PlaylistEdit.Remove -> backend.membership.recordWrite(account, edit.playlistId, removed = rawIds)
            else -> Unit
        }
    }

    private fun unrecord(account: String, edit: PlaylistEdit, rawIds: List<String>) = when (edit) {
        is PlaylistEdit.Add -> backend.membership.recordWrite(account, edit.playlistId, removed = rawIds)
        is PlaylistEdit.Remove -> backend.membership.recordWrite(account, edit.playlistId, added = rawIds)
        else -> Unit
    }

    private fun summary(edits: List<PlaylistEdit>): UiText? {
        val added = edits.filter { it is PlaylistEdit.Add || it is PlaylistEdit.Create || (it is PlaylistEdit.Like && it.favorite) }
        val removed = edits.filter { it is PlaylistEdit.Remove || (it is PlaylistEdit.Like && !it.favorite) }
        return when (val s = PlaylistEditSummary.of(added.map { it.name }, removed.map { it.name })) {
            null -> null
            is PlaylistEditSummary.Added -> if (s.more == 0) {
                UiText.Res(R.string.np_msg_added_to, listOf(nameArg(added.first())))
            } else {
                UiText.Plural(R.plurals.np_msg_added_to_more, s.more, listOf(nameArg(added.first()), s.more))
            }
            is PlaylistEditSummary.Removed -> if (s.more == 0) {
                UiText.Res(R.string.np_msg_removed_from, listOf(nameArg(removed.first())))
            } else {
                UiText.Plural(R.plurals.np_msg_removed_from_more, s.more, listOf(nameArg(removed.first()), s.more))
            }
            is PlaylistEditSummary.Updated -> UiText.Plural(R.plurals.np_msg_updated_playlists, s.count, listOf(s.count))
        }
    }

    /** "Couldn't add to X" for one failure; "Couldn't update X, Y" naming each when several fail. */
    private fun failureNotice(result: PlaylistApplyResult): UiText? {
        val failed = result.failed
        if (failed.isEmpty()) return null
        failed.singleOrNull()?.let { only ->
            val name = nameArg(only.edit)
            return when (val edit = only.edit) {
                is PlaylistEdit.Add -> UiText.Res(R.string.np_msg_couldnt_add_to, listOf(name))
                is PlaylistEdit.Remove -> UiText.Res(R.string.np_msg_couldnt_remove_from, listOf(name))
                is PlaylistEdit.Create -> UiText.Res(
                    if (only.createdId != null) R.string.np_msg_created_but_failed else R.string.np_msg_couldnt_create,
                    listOf(edit.name),
                )
                is PlaylistEdit.Like -> UiText.Res(
                    if (edit.favorite) R.string.np_msg_couldnt_save_favorite else R.string.np_msg_couldnt_remove_favorite,
                )
            }
        }
        // Each playlist named; the list separator is copy ("A, B" / "A、B").
        val names = failed.map { nameArg(it.edit) }
        val joined = names.drop(1).fold(listOf<Any>(names.first())) { acc, next ->
            listOf(UiText.Res(R.string.np_msg_list_join, acc + next))
        }.single()
        return UiText.Res(R.string.np_msg_couldnt_update_playlists, listOf(joined))
    }

    private fun nameArg(edit: PlaylistEdit): Any =
        if (edit is PlaylistEdit.Like) UiText.Res(likedNameRes(edit.name)) else edit.name

    private fun likedName(kind: PickerLikedKind?): String = (kind ?: PickerLikedKind.Favorites).name

    private fun likedNameRes(name: String): Int =
        if (name == PickerLikedKind.LikedSongs.name) R.string.cmp_playlist_liked_songs else R.string.cmp_playlist_favorites

    private fun ordered(rows: Collection<PlaylistPickerRow>, sort: PlaylistPickerSort): List<String> =
        PlaylistPickerOrder.sort(rows.map { it.forOrder() }, sort).map { it.id }

    private fun PlaylistContents.holds(track: MediaId): Boolean = track.rawId in trackIds

    private fun updatedAt(playlist: Playlist, contents: PlaylistContents?): Long? =
        epochMs(contents?.latestAddedAt) ?: epochMs(playlist.updatedAt)
}

/** ISO-8601 (`Z` or an offset, with or without fractions) to epoch millis, or null. */
internal fun epochMs(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
}

internal fun userMessage(
    raw: String?,
    @StringRes fallback: Int,
    args: List<Any> = emptyList(),
): UiText = raw?.takeIf { it.isNotBlank() }?.let { UiText.Raw(it) } ?: UiText.Res(fallback, args)
