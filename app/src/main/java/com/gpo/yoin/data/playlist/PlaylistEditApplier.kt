package com.gpo.yoin.data.playlist

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.PLAYLIST_ADD_BATCH
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The writes Add to playlist makes, behind the repository (and a fake in tests). */
interface PlaylistEditGateway {
    /** Appends [tracks] to [playlistId] in one request (the applier keeps a call to [PLAYLIST_ADD_BATCH]). */
    suspend fun addTracks(playlistId: MediaId, tracks: List<MediaId>): Result<Unit>

    /** Takes every copy of each of [tracks] out of [playlistId], in one request. */
    suspend fun removeTracks(playlistId: MediaId, tracks: List<MediaId>): Result<Unit>

    suspend fun createPlaylist(name: String): Result<Playlist>

    suspend fun deletePlaylist(id: MediaId): Result<Unit>

    suspend fun setFavorite(track: Track, favorite: Boolean): Result<Unit>
}

/** One write the sheet's Done asked for. [name] is what the summary and errors call it. */
sealed interface PlaylistEdit {
    val name: String

    data class Add(val playlistId: MediaId, override val name: String) : PlaylistEdit
    data class Remove(val playlistId: MediaId, override val name: String) : PlaylistEdit
    data class Create(override val name: String) : PlaylistEdit
    data class Like(val favorite: Boolean, override val name: String) : PlaylistEdit
}

/** How one write went. */
sealed interface PlaylistEditOutcome {
    val edit: PlaylistEdit
}

/** A write that went through; [createdId] is the playlist a [PlaylistEdit.Create] made. */
data class AppliedEdit(override val edit: PlaylistEdit, val createdId: MediaId? = null) : PlaylistEditOutcome

/**
 * A write that didn't. [createdId]: a [PlaylistEdit.Create] whose playlist was made but couldn't
 * be filled (it is kept, as the old sheet kept it, and named in the error).
 */
data class FailedEdit(
    override val edit: PlaylistEdit,
    val error: Throwable,
    val createdId: MediaId? = null,
) : PlaylistEditOutcome

data class PlaylistApplyResult(val applied: List<AppliedEdit>, val failed: List<FailedEdit>)

/**
 * Runs Done's writes for [tracks]: batched per playlist — one add request per playlist for up to
 * [batchSize] songs (Spotify takes 100 uris a request, Subsonic as many `songIdToAdd`), one remove
 * request per playlist with every song — a few playlists at a time ([concurrency]). A new playlist is
 * created, then filled. Each playlist succeeds or fails on its own; [undo] puts back what went through.
 */
class PlaylistEditApplier(
    private val gateway: PlaylistEditGateway,
    private val batchSize: Int = PLAYLIST_ADD_BATCH,
    private val concurrency: Int = DEFAULT_CONCURRENCY,
) {
    suspend fun apply(edits: List<PlaylistEdit>, tracks: List<MediaId>, likeTrack: Track?): PlaylistApplyResult {
        val gate = Semaphore(concurrency)
        val outcomes = coroutineScope {
            edits.map { edit -> async { gate.withPermit { applyOne(edit, tracks, likeTrack) } } }.awaitAll()
        }
        return PlaylistApplyResult(
            applied = outcomes.filterIsInstance<AppliedEdit>(),
            failed = outcomes.filterIsInstance<FailedEdit>(),
        )
    }

    /** Reverses [result]'s writes, newest first; returns the ones that couldn't be undone. */
    suspend fun undo(result: PlaylistApplyResult, tracks: List<MediaId>, likeTrack: Track?): List<PlaylistEdit> {
        val failed = mutableListOf<PlaylistEdit>()
        val reversible = result.applied + result.failed.filter { it.createdId != null }.map { AppliedEdit(it.edit, it.createdId) }
        for (done in reversible.asReversed()) {
            val outcome = when (val edit = done.edit) {
                is PlaylistEdit.Add -> gateway.removeTracks(edit.playlistId, tracks)
                is PlaylistEdit.Remove -> addInBatches(edit.playlistId, tracks)
                is PlaylistEdit.Create -> done.createdId?.let { gateway.deletePlaylist(it) } ?: Result.success(Unit)
                is PlaylistEdit.Like -> likeTrack?.let { gateway.setFavorite(it, !edit.favorite) } ?: Result.success(Unit)
            }
            outcome.exceptionOrNull()?.let { if (it is CancellationException) throw it else failed += done.edit }
        }
        return failed
    }

    private suspend fun applyOne(edit: PlaylistEdit, tracks: List<MediaId>, likeTrack: Track?): PlaylistEditOutcome {
        val outcome: Result<MediaId?> = when (edit) {
            is PlaylistEdit.Add -> addInBatches(edit.playlistId, tracks).map { null }
            is PlaylistEdit.Remove -> gateway.removeTracks(edit.playlistId, tracks).map { null }
            is PlaylistEdit.Create -> {
                val created = gateway.createPlaylist(edit.name).getOrElse { error ->
                    if (error is CancellationException) throw error
                    return FailedEdit(edit, error)
                }
                addInBatches(created.id, tracks).fold(
                    onSuccess = { Result.success(created.id) },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        return FailedEdit(edit, error, createdId = created.id)
                    },
                )
            }
            is PlaylistEdit.Like -> likeTrack?.let { gateway.setFavorite(it, edit.favorite).map { null } }
                ?: Result.failure(IllegalStateException("No song to like"))
        }
        return outcome.fold(
            onSuccess = { AppliedEdit(edit, createdId = it) },
            onFailure = { error ->
                if (error is CancellationException) throw error
                FailedEdit(edit, error)
            },
        )
    }

    private suspend fun addInBatches(playlistId: MediaId, tracks: List<MediaId>): Result<Unit> {
        for (batch in tracks.chunked(batchSize)) {
            gateway.addTracks(playlistId, batch).onFailure { return Result.failure(it) }
        }
        return Result.success(Unit)
    }

    companion object {
        const val DEFAULT_CONCURRENCY = 3
    }
}
