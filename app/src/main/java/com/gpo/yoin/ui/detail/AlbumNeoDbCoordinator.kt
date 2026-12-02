package com.gpo.yoin.ui.detail

import android.util.Log
import com.gpo.yoin.R
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates NeoDB sync status for the album rate sheet: tracks the latest [AlbumRating] dirty
 * flags, persists unsaved review edits when the sheet closes, and pushes pending changes to NeoDB.
 */
internal class AlbumNeoDbCoordinator(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val currentAlbum: () -> Album?,
    private val currentContent: () -> AlbumDetailUiState.Content?,
    private val clearUnsavedReviewEdits: () -> Unit,
    private val onMessage: (UiText) -> Unit,
) {

    /** The album's rating row as Room last reported it; its NeoDB dirty flags drive [neoDb]. */
    private var ratingRow: AlbumRating? = null

    private val _neoDb = MutableStateFlow(AlbumNeoDbSync.Unknown)

    /** NeoDB sync state shown on the rate sheet's status line. */
    val neoDb: StateFlow<AlbumNeoDbSync> = _neoDb.asStateFlow()

    /** Updates the cached Room rating row without mutating [neoDb] yet. */
    fun setRatingRow(row: AlbumRating?) {
        ratingRow = row
    }

    /**
     * Re-evaluates the sheet's NeoDB line when changes happen while it is open: a score update or
     * review edit transitions a synced/idle row back to [AlbumNeoDbSync.Pending]. Unread, signed-out,
     * in-flight, and failed states keep their own lifecycle transitions.
     */
    fun refreshNeoDbLine() {
        val shown = _neoDb.value
        if (shown != AlbumNeoDbSync.Synced && shown != AlbumNeoDbSync.Idle && shown != AlbumNeoDbSync.Pending) return
        val unsaved = currentContent()?.reviewHasUnsavedEdits == true
        _neoDb.value = if (unsaved) AlbumNeoDbSync.Pending else albumNeoDbSync(configured = true, row = ratingRow)
    }

    /** Reads NeoDB sign-in and sync state when the rate sheet opens. */
    fun onRateSheetOpened() {
        if (_neoDb.value == AlbumNeoDbSync.Syncing) return
        scope.launch {
            _neoDb.value = albumNeoDbSync(neoDbConfigured(), ratingRow)
        }
    }

    /** Persists any unsaved review edits when the rate sheet closes, then syncs pending changes to NeoDB. */
    fun onRateSheetClosed() {
        val album = currentAlbum() ?: return
        val current = currentContent() ?: return
        scope.launch {
            if (current.reviewHasUnsavedEdits) {
                repository.setAlbumReview(album, current.userReview)
                if (currentContent() == null) return@launch
                clearUnsavedReviewEdits()
            }
            syncToNeoDb(album)
        }
    }

    /** Retries a failed NeoDB sync from the rate sheet. */
    fun retryNeoDbSync() {
        val album = currentAlbum() ?: return
        scope.launch { syncToNeoDb(album) }
    }

    private suspend fun neoDbConfigured(): Boolean =
        runSuspendCatching { repository.isNeoDBConfigured() }.getOrDefault(false)

    private suspend fun syncToNeoDb(album: Album) {
        val configured = neoDbConfigured()
        val row = runSuspendCatching { repository.getAlbumRatingRow(album.id) }.getOrDefault(ratingRow)
        val state = albumNeoDbSync(configured, row)
        if (state != AlbumNeoDbSync.Pending) {
            _neoDb.value = state
            return
        }
        _neoDb.value = AlbumNeoDbSync.Syncing
        val result = runSuspendCatching { repository.pushAlbumToNeoDB(album) }
            .getOrElse { error -> Result.failure(error) }
        _neoDb.value = if (result.isSuccess) AlbumNeoDbSync.Synced else AlbumNeoDbSync.Failed
        if (result.isFailure) {
            Log.w(TAG, "NeoDB sync failed for ${album.id}", result.exceptionOrNull())
            onMessage(UiText.Res(R.string.detail_album_neodb_failed))
        }
    }

    private companion object {
        private const val TAG = "AlbumDetailVM"
    }
}

/** Where NeoDB stands for one album, as rendered on the rate sheet's status line. */
enum class AlbumNeoDbSync {
    /** Not read yet: the status line is hidden. */
    Unknown,

    /** No NeoDB account connected: the status line offers sign-in. */
    SignedOut,

    /** Signed in, with nothing written for this album yet. */
    Idle,

    /** A local change is waiting to be pushed when the rate sheet closes. */
    Pending,
    Syncing,
    Synced,
    Failed,
}

/** Computes [row]'s NeoDB state for an account that is [configured] or signed out. */
internal fun albumNeoDbSync(configured: Boolean, row: AlbumRating?): AlbumNeoDbSync = when {
    !configured -> AlbumNeoDbSync.SignedOut
    row != null && (row.ratingNeedsSync || row.reviewNeedsSync) -> AlbumNeoDbSync.Pending
    row != null && (row.rating > 0f || !row.review.isNullOrBlank()) -> AlbumNeoDbSync.Synced
    else -> AlbumNeoDbSync.Idle
}
