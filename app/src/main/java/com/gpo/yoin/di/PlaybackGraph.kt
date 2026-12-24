package com.gpo.yoin.di

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.platform.AndroidUiDispatcher
import com.gpo.yoin.R
import com.gpo.yoin.data.offline.DownloadSettingsStore
import com.gpo.yoin.data.offline.OfflineDownloads
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.subsonic.SubsonicMusicSource
import com.gpo.yoin.data.sync.CloudSyncManager
import com.gpo.yoin.player.AudioVisualizerManager
import com.gpo.yoin.player.CastManager
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.player.SpatialAudioMonitor
import com.gpo.yoin.player.blend.AndroidBlendBackendDriver
import com.gpo.yoin.player.blend.BlendPlaybackCoordinator
import com.gpo.yoin.player.continueon.ContinueOn
import com.gpo.yoin.player.dlna.DlnaManager
import com.gpo.yoin.player.scrobble.FilePendingScrobbleStore
import com.gpo.yoin.player.scrobble.ScrobbleReporter
import com.gpo.yoin.player.scrobble.SourceScrobbleTarget
import com.gpo.yoin.ui.component.PlaybackProgressSmoother
import com.gpo.yoin.ui.experience.ExperienceSessionStore
import com.gpo.yoin.ui.experience.MotionCapabilityProvider
import com.gpo.yoin.ui.theme.PlaybackThemeState
import com.gpo.yoin.widget.WidgetNowPlaying
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Owns playback, cast/DLNA routing, offline downloads, scrobbling, session UI state, and motion
 * capability singletons. Sing/Lyra wiring stays directly on [com.gpo.yoin.AppContainer].
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlaybackGraph(
    private val context: Context,
    private val scope: CoroutineScope,
    private val profileManager: () -> ProfileManager,
    private val repository: () -> YoinRepository,
    private val cloudSync: () -> CloudSyncManager,
    private val spotifyClientId: () -> String,
) {
    val castManager: CastManager by lazy {
        CastManager(context).also { it.initialize() }
    }

    val dlnaManager: DlnaManager by lazy { DlnaManager(context) }

    /** Process-wide system Spatializer state and spatial audio setting monitor. */
    val spatialAudio: SpatialAudioMonitor by lazy { SpatialAudioMonitor(context) }

    /** Subsonic stream cache and offline downloads; started lazily on first access. */
    val offlineDownloads: OfflineDownloads by lazy {
        val profiles = profileManager()
        OfflineDownloads(
            context = context,
            settingsStore = DownloadSettingsStore(context),
            activeProfileId = profiles.activeProfileId,
            activeSubsonic = { profiles.activeSource.value as? SubsonicMusicSource },
            scope = scope,
        ).also { it.ensureStarted() }
    }

    /** Reports Subsonic plays to the server, queueing offline plays under `noBackupFilesDir`. */
    val scrobbleReporter: ScrobbleReporter by lazy {
        val profiles = profileManager()
        ScrobbleReporter(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            store = FilePendingScrobbleStore(File(context.noBackupFilesDir, "scrobble-queue.json")),
            target = { SourceScrobbleTarget.of(profiles.activeSource.value) },
            monotonicMs = SystemClock::elapsedRealtime,
            wallMs = System::currentTimeMillis,
            log = { message, error -> Log.i("YoinScrobble", message, error) },
            targetForProfile = { profileId, block ->
                profiles.withSourceFor(profileId) { source ->
                    val target = SourceScrobbleTarget.of(source) ?: return@withSourceFor false
                    block(target)
                    true
                } ?: false
            },
        ).also { reporter ->
            scope.launch { profiles.activeSource.collect { reporter.flush() } }
        }
    }

    /** Production cross-source Blend playback coordinator (Apple Music + Subsonic/Navidrome). */
    val blendPlaybackCoordinator: BlendPlaybackCoordinator by lazy {
        BlendPlaybackCoordinator(
            driver = AndroidBlendBackendDriver(context = context, profileManager = profileManager()),
            noPlayableMessage = { context.getString(R.string.blend_msg_no_playable) },
        )
    }

    val playbackManager: PlaybackManager by lazy {
        val repo = repository()
        PlaybackManager(
            context = context,
            repository = repo,
            castManager = castManager,
            dlnaManager = dlnaManager,
            spotifyClientIdProvider = spotifyClientId,
            scrobbleReporter = scrobbleReporter,
            blendCoordinator = blendPlaybackCoordinator,
        ).also { playback ->
            WidgetNowPlaying.attach(context, playback) { repo.currentProfileId() }
        }
    }

    val audioVisualizerManager: AudioVisualizerManager by lazy { AudioVisualizerManager() }

    /** Process-wide playback palette shared across all windows. */
    val playbackThemeState: PlaybackThemeState by lazy {
        PlaybackThemeState(CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main))
    }

    val experienceSessionStore: ExperienceSessionStore by lazy { ExperienceSessionStore() }

    /** Cross-device playback handoff (`docs/continue-on.md`). */
    val continueOn: ContinueOn by lazy {
        ContinueOn(
            context = context,
            playback = playbackManager,
            profiles = profileManager(),
            accountKey = { profile -> cloudSync().accountKeys.of(profile) },
            requestNowPlaying = experienceSessionStore::requestNowPlaying,
        )
    }

    /** Mini-player progress interpolator shared across windows. */
    val playbackProgressSmoother: PlaybackProgressSmoother by lazy {
        PlaybackProgressSmoother { playbackManager.playbackState.value.duration }
    }

    val motionCapabilityProvider: MotionCapabilityProvider by lazy {
        MotionCapabilityProvider(context.applicationContext)
    }
}
