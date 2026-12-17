package com.gpo.yoin.data.repository

import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class LibraryStateKey(val profileId: String, val trackId: MediaId)

/**
 * Cross-account track favorites and library membership actions routed to a specific
 * `targetProfileId` via [ProfileSourceProvider] without switching `activeProfileId`
 * (used during cross-source Blend playback).
 */
internal class CrossAccountTrackActions(
    private val activeProfileId: StateFlow<String?>,
    private val profileSourceProvider: ProfileSourceProvider,
    private val favoriteStateOverlay: FavoriteStateOverlay,
    private val activeFavoriteOverrides: StateFlow<Map<MediaId, Boolean>>,
    private val favoriteMutexes: Array<Mutex>,
    private val libraryStates: MutableStateFlow<Map<LibraryStateKey, LibraryMembership>>,
    private val libraryMutexes: Array<Mutex>,
    private val libraryRevisions: MutableStateFlow<Map<String, Long>>,
    private val clock: () -> Long,
) {
    private val profileFavoriteOverrides =
        MutableStateFlow<Map<FavoriteStateOverlay.Key, Boolean>>(emptyMap())

    fun observeLibraryMembershipForProfile(
        id: MediaId,
        targetProfileId: String,
    ): Flow<LibraryMembership> {
        val key = LibraryStateKey(targetProfileId, id)
        return libraryStates.map { it[key] ?: LibraryMembership.Unknown }.distinctUntilChanged()
    }

    suspend fun updateLibraryMembershipForProfile(
        track: Track,
        targetProfileId: String,
        add: Boolean,
    ): Result<LibraryMembership> {
        val key = LibraryStateKey(targetProfileId, track.id)
        return libraryMutexes[(key.hashCode() and Int.MAX_VALUE) % libraryMutexes.size].withLock {
            val result = profileSourceProvider.withSourceFor(targetProfileId) { source ->
                if (source.id != track.id.provider || Capability.LIBRARY_ADD !in source.capabilities) {
                    return@withSourceFor Result.failure(
                        UnsupportedOperationException("This service cannot add this song to its library"),
                    )
                }
                runSuspendCatching {
                    if (add) {
                        source.writeActions().addToLibrary(track.id)
                    } else {
                        source.writeActions().libraryMembership(track.id)
                    }
                }.fold(
                    onSuccess = { it },
                    onFailure = { Result.failure(it) },
                )
            } ?: Result.failure(IllegalStateException("Account unavailable"))
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            result.onSuccess { membership ->
                val previous = libraryStates.value[key]
                libraryStates.update { it + (key to membership) }
                if (membership == LibraryMembership.Added && previous != LibraryMembership.Added &&
                    (add || previous == LibraryMembership.Pending)
                ) {
                    libraryRevisions.update { it + (targetProfileId to ((it[targetProfileId] ?: 0L) + 1L)) }
                }
            }
            result
        }
    }

    suspend fun setFavoriteForProfile(
        id: MediaId,
        favorite: Boolean,
        targetProfileId: String,
    ): Result<Unit> {
        val key = FavoriteStateOverlay.Key(targetProfileId, id)
        val mutex = favoriteMutexes[(key.hashCode() and Int.MAX_VALUE) % favoriteMutexes.size]
        return mutex.withLock {
            profileFavoriteOverrides.update { it + (key to favorite) }
            val result = profileSourceProvider.withSourceFor(targetProfileId) { source ->
                if (source.id != id.provider || Capability.FAVORITES !in source.capabilities) {
                    return@withSourceFor Result.failure(
                        UnsupportedOperationException("Favorites are unavailable for this account"),
                    )
                }
                runSuspendCatching { source.writeActions().setFavorite(id, favorite) }
                    .fold(onSuccess = { it }, onFailure = { Result.failure(it) })
            } ?: Result.failure(IllegalStateException("Account unavailable"))
            result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
            if (result.isSuccess) {
                favoriteStateOverlay.recordWrite(key, favorite)
            }
            profileFavoriteOverrides.update { it - key }
            result
        }
    }

    fun observeFavoriteStateForProfile(
        track: Track,
        targetProfileId: String,
    ): Flow<FavoriteState> {
        val key = FavoriteStateOverlay.Key(targetProfileId, track.id)
        return combine(
            activeFavoriteOverrides,
            profileFavoriteOverrides,
            favoriteStateOverlay.entries,
            activeProfileId,
        ) { activeOverrides, profileOverrides, learned, currentActiveId ->
            val inFlight = profileOverrides[key]
                ?: activeOverrides[track.id].takeIf { currentActiveId == targetProfileId }
            resolveFavoriteState(
                baseline = track.isStarred,
                inFlight = inFlight,
                entry = learned[key],
                mirrorSaved = null,
                mirrorAtMs = 0L,
                nowMs = clock(),
            )
        }.distinctUntilChanged()
    }

    suspend fun refreshFavoriteStateForProfile(
        track: Track,
        targetProfileId: String,
        minIntervalMs: Long,
    ) {
        val key = FavoriteStateOverlay.Key(targetProfileId, track.id)
        if (favoriteStateOverlay.claimAsks(listOf(key), minIntervalMs).isEmpty()) return
        val answer = profileSourceProvider.withSourceFor(targetProfileId) { source ->
            if (source.id != track.id.provider || Capability.FAVORITES !in source.capabilities) return@withSourceFor null
            runSuspendCatching { source.writeActions().favoriteStates(listOf(track)) }.getOrNull()?.getOrNull()
        } ?: return
        answer[track.id]?.let { saved -> favoriteStateOverlay.recordRemote(key, saved) }
    }
}
