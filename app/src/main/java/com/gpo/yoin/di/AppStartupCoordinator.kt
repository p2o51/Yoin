package com.gpo.yoin.di

import android.util.Log
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.gpo.yoin.data.highlight.LazyForegroundLifecycleObserver
import com.gpo.yoin.data.highlight.LyricHighlightProcessor
import com.gpo.yoin.data.integration.neodb.NeoDbRestoreGuard
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.migration.spotoolfy.SpotoolfyImporter
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.remote.applemusic.AppleMusicLegacyAccountStore
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.util.runSuspendCatching
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Orchestrates app-lifetime startup migrations, interrupted-import recovery, post-restore NeoDB
 * cleanup, pending rating retries, and lazy foreground lifecycle observers on [scope].
 *
 * Dependencies are passed as lazy providers so constructing the coordinator during
 * `Application.onCreate()` does not eagerly initialize Room, repositories, or playback graphs.
 */
internal class AppStartupCoordinator(
    private val scope: CoroutineScope,
    private val profiles: () -> Flow<List<Profile>>,
    private val activeSource: () -> Flow<MusicSource?>,
    private val unknownTrackTitle: () -> String,
    private val resumeSpotoolfyImport: suspend (spotifyProfileId: String?, unknownTitle: String) ->
        SpotoolfyImporter.CommitResult?,
    private val kickTrackAlbumLinkEnricher: () -> Unit,
    private val noBackupFilesDir: () -> File,
    private val clearAllNeoDbPending: suspend () -> Unit,
    private val clearPendingRatingsForDeletedProfiles: suspend () -> Unit,
    private val appleMusicValidationStore: () -> AppleMusicLegacyAccountStore,
    private val syncPendingRatings: suspend () -> Unit,
    private val lyricHighlightProcessor: () -> LyricHighlightProcessor,
    private val addProcessLifecycleObserver: (LifecycleObserver) -> Unit = { observer ->
        ProcessLifecycleOwner.get().lifecycle.addObserver(observer)
    },
    private val logWarning: (tag: String, message: String, error: Throwable) -> Unit = { tag, message, error ->
        Log.w(tag, message, error)
    },
) {
    private val _profileStartupDone = MutableStateFlow(false)

    /**
     * True once this launch's profile migrations have finished. First-run landing waits on this
     * because the legacy Apple Music migration can still create a profile.
     */
    val profileStartupDone: StateFlow<Boolean> = _profileStartupDone.asStateFlow()

    /**
     * Commits any staged Spotoolfy import that was interrupted after Spotify connected, outside
     * any screen's lifecycle. No-ops when nothing is staged.
     */
    fun resumeInterruptedSpotoolfyImport(): Job = scope.launch {
        val spotify = profiles().first()
            .filter { it.provider == MediaId.PROVIDER_SPOTIFY }
            .maxByOrNull { it.createdAt }
        val unknownTitle = unknownTrackTitle()
        val result = runSuspendCatching {
            resumeSpotoolfyImport(spotify?.id, unknownTitle)
        }.getOrNull()
        if (result is SpotoolfyImporter.CommitResult.Committed) {
            kickTrackAlbumLinkEnricher()
        }
    }

    /** After a backup restore, drops the old device's NeoDB dirty flags ([NeoDbRestoreGuard]). */
    fun clearNeoDbPendingAfterRestore(): Job = scope.launch {
        runSuspendCatching {
            NeoDbRestoreGuard.clearIfRestored(noBackupFilesDir()) {
                clearAllNeoDbPending()
            }
        }
    }

    /**
     * Registers background startup observers without constructing [LyricHighlightProcessor] (and
     * its repository/database/playback graph) synchronously during `Application.onCreate()`.
     */
    fun startBackgroundServices() {
        startPendingRatingRetries()
        addProcessLifecycleObserver(
            LazyForegroundLifecycleObserver(
                scope = scope,
                factory = lyricHighlightProcessor,
                onForeground = { it.onForeground() },
                onBackground = { it.onBackground() },
            ),
        )
    }

    /**
     * Flushes ratings the active service has not yet accepted (written offline or while the server
     * was unreachable). Invoked on network recovery and whenever an account becomes active.
     */
    fun retryPendingRatings(): Job = scope.launch {
        runSuspendCatching {
            syncPendingRatings()
        }.onFailure { error ->
            // applicationScope has no exception handler; keep failures from terminating the process.
            logWarning(TAG_RATINGS, "Waiting ratings not sent", error)
        }
    }

    /** Retries pending server ratings whenever an active music source becomes available. */
    fun startPendingRatingRetries(): Job = scope.launch {
        activeSource().collect { source ->
            if (source != null) retryPendingRatings()
        }
    }

    /** Runs one-shot profile credential, orphan-rating, and legacy Apple Music migrations. */
    fun runProfileStartupMigrations(manager: ProfileManager): Job = runProfileStartupMigrations(
        runCredentialMigrations = manager::runStartupMigrations,
        migrateAppleMusicValidation = {
            manager.migrateAppleMusicValidation(appleMusicValidationStore())
        },
    )

    internal fun runProfileStartupMigrations(
        runCredentialMigrations: suspend () -> Unit,
        migrateAppleMusicValidation: suspend () -> Unit,
    ): Job = scope.launch {
        try {
            runCredentialMigrations()
            runSuspendCatching { clearPendingRatingsForDeletedProfiles() }
            runSuspendCatching { migrateAppleMusicValidation() }
        } finally {
            _profileStartupDone.value = true
        }
    }

    private companion object {
        const val TAG_RATINGS = "YoinRatings"
    }
}
