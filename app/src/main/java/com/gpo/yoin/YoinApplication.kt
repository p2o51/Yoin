package com.gpo.yoin

import android.app.Activity
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.contentcapture.ContentCaptureManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.window.embedding.RuleController
import androidx.window.embedding.SplitController
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.gpo.yoin.data.backup.PlaylistBackupFollower
import com.gpo.yoin.data.blend.BlendPlaylistFollower
import com.gpo.yoin.data.remote.YoinNetworkCore
import com.gpo.yoin.player.PlayTrace
import com.gpo.yoin.player.applemusic.AppleMusicNativeMemoryPolicy
import com.gpo.yoin.ui.component.ArtworkForegroundRetry
import com.gpo.yoin.ui.component.ArtworkNetworkRecovery
import com.gpo.yoin.ui.component.ArtworkRetrySignal
import com.gpo.yoin.ui.nowplaying.NowPlayingKeepScreenOn
import com.gpo.yoin.ui.component.BackdropPaletteDiskStore
import com.gpo.yoin.ui.component.ExpressiveBackdropPaletteCache
import com.gpo.yoin.ui.theme.FontWarmup
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.wear.WearBridge
import com.gpo.yoin.widget.WidgetRefresher
import kotlinx.coroutines.launch

class YoinApplication : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    /**
     * The ONE app-wide Coil loader. Every `AsyncImage` (which defaults to the
     * singleton) and the palette/theme extraction helpers share it, so a cover
     * decodes once into a single memory cache instead of once per Activity —
     * detail pages are separate Activities, so per-Activity loaders multiplied
     * every cache. Pixel-reading callers (palette/seed extraction) must keep
     * `allowHardware(false)` on their own [coil3.request.ImageRequest]s rather
     * than reach for a separately-configured loader. Built in YoinImageLoader.kt:
     * its own OkHttp client, a disk cache that never stores an error response,
     * and — debug builds only — the YoinPerf image listener
     * (docs/perf/yoinperf-logging.md); release gets no listener.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader = buildYoinImageLoader(context) {
        container.plexSessions.imageCalls(YoinNetworkCore.imageClient)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate() {
        super.onCreate()
        // Home's first frames measure text and paint cover colours: load the typefaces and the colours
        // meanwhile, off the main thread (not under Robolectric, where every test makes an application).
        if (Build.FINGERPRINT != "robolectric") {
            FontWarmup.start(this)
            // Covers' colours from earlier sessions: the first screen's cards wear them in their first frame.
            ExpressiveBackdropPaletteCache.installDiskStore(BackdropPaletteDiskStore.create(this))
        }
        // Compose's content-capture bridge re-walks the semantics tree on every frame whose semantics change —
        // measured ~3 ms of main thread per frame in Now Playing (lyrics scrolling, the playhead), more than its
        // layout and draw together. It only feeds the system's content-capture service (not accessibility,
        // not autofill), which a music player has nothing to give, so it is off app-wide.
        ContentCaptureManager.isEnabled = false
        // JavaCPP's process-memory budget is captured on first MusicKit/Pointer use.
        AppleMusicNativeMemoryPolicy.initialize(this)
        // Settings › Help and about › Export log: from here on, playback events are kept.
        PlayTrace.install(this)
        PlayTrace.log("app launch")
        container = containerOverrideForTests ?: AppContainer(this)
        // Before any window composes: read inside the first composition, the stored choice
        // never reached that composition (Keep screen on came back off after a restart).
        NowPlayingKeepScreenOn.ensureLoaded(this)
        ScreenCorners.install(this)
        com.gpo.yoin.ui.navigation.DetailNav3Transitions.ensureLoaded(this)
        retireLegacyImageDiskCache(cacheDir)
        registerArtworkNetworkRetry()
        ProcessLifecycleOwner.get().lifecycle.addObserver(ArtworkForegroundRetry())
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> PlayTrace.log("app foreground")
                    Lifecycle.Event.ON_STOP -> PlayTrace.log("app background")
                    else -> Unit
                }
            },
        )
        registerHostLifecycle()
        registerActivityEmbeddingRules()
        if (containerOverrideForTests == null) {
            container.clearNeoDbPendingAfterRestore()
            WidgetRefresher.start(this, container)
            com.gpo.yoin.data.echoes.EchoesWork.start(this)
            WearBridge.start(this, container)
            PlaylistBackupFollower.start(container)
            BlendPlaylistFollower.start(container)
            resumeMemoryTransfer()
            container.startBackgroundServices()
        }
    }

    /** A 转移 Memories run cut off with the process goes on once Yoin is in front again (its service may start then). */
    private fun resumeMemoryTransfer() {
        val owner = ProcessLifecycleOwner.get()
        owner.lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) owner.lifecycleScope.launch { container.memoryTransfers.restore() }
            },
        )
    }

    /**
     * Activity Embedding is Settings-only: the Settings list and its account /
     * service setup pages split list-detail in windows >= 840dp
     * (res/xml/main_split_config.xml, ratios in SplitLayout.kt). Detail pages
     * never embed — on Wide + tall windows they open as a column inside the
     * shell window (ui/navigation/pane/), everywhere else they push as their
     * own Activity (docs/adaptive-principles.md §3).
     */
    private fun registerActivityEmbeddingRules() {
        RuleController.getInstance(this)
            .setRules(RuleController.parseRules(this, R.xml.main_split_config))
        // Width-aware Settings ratio and the app background behind the
        // platform's split animations.
        installSplitAttributesCalculator(this, SplitController.getInstance(this))
    }

    /**
     * Never called on a device; Robolectric calls it after each test. The container's work stops
     * here, before Robolectric resets the test's database ([AppContainer.stopForTermination]).
     */
    override fun onTerminate() {
        if (::container.isInitialized) container.stopForTermination()
        super.onTerminate()
    }

    /**
     * Failed artwork retries when the network recovers: a cover that failed
     * offline (Coil then asks only-if-cached and gets a 504) would otherwise
     * wait for the app to come back to the foreground. [ArtworkNetworkRecovery]
     * decides which callbacks are a recovery; the replay of the network current
     * at registration is not one.
     */
    private fun registerArtworkNetworkRetry() {
        val connectivity = getSystemService(ConnectivityManager::class.java) ?: return
        val recovery = ArtworkNetworkRecovery(connectivity.activeNetwork)
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var lastNetwork: Network? = connectivity.activeNetwork

            override fun onAvailable(network: Network) {
                // Before the covers ask: a home server may be near again, or far.
                if (network != lastNetwork) {
                    lastNetwork = network
                    container.plexSessions.onNetworkChanged()
                }
                retryArtworkIf(recovery.onAvailable(network))
                // Plays heard offline, and ratings given offline, go out as soon as there's a network again.
                if (containerOverrideForTests == null) {
                    container.scrobbleReporter.flush()
                    container.retryPendingRatings()
                }
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                retryArtworkIf(recovery.onCapabilitiesChanged(network, validated))
            }

            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                retryArtworkIf(recovery.onBlockedStatusChanged(network, blocked))
            }

            override fun onLost(network: Network) {
                recovery.onLost(network)
            }

            private fun retryArtworkIf(recovered: Boolean) {
                if (recovered) ArtworkRetrySignal.bump()
            }
        }
        // The foreground retry still covers a device that refuses the callback.
        try {
            connectivity.registerDefaultNetworkCallback(callback)
        } catch (error: RuntimeException) {
            Log.w(TAG, "No network callback for artwork retries", error)
        }
    }

    /**
     * Drive the playback host lifecycle (Spotify App Remote warm-up) from the
     * whole activity stack instead of a single Activity. With detail pages as
     * separate Activities, individual hosts can pause or stop during handoffs;
     * counting started activities keeps the remote connected as long as ANY
     * Yoin Activity is foregrounded, and only tears it down when the last one
     * stops (the app is actually backgrounded). Artwork separately observes
     * process resume: a quick return can happen before the Activity stops.
     */
    private fun registerHostLifecycle() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private val started = StartedActivityCounter()
            private val hosts = StartedHosts<Activity>()

            override fun onActivityStarted(activity: Activity) {
                hosts.onStarted(activity)
                if (started.onStarted()) {
                    container.playbackManager.onHostStart(activity)
                    container.cloudSync.onAppForeground()
                    container.trackAlbumLinkEnricher.kick()
                } else {
                    container.playbackManager.onHostChanged(activity)
                }
            }

            override fun onActivityStopped(activity: Activity) {
                hosts.onStopped(activity)
                if (started.onStopped()) {
                    container.playbackManager.onHostStop()
                    container.cloudSync.onAppBackground()
                } else {
                    // The host may have been the Activity that stopped (a widget's
                    // OpenNowPlayingActivity hands over to MainActivity and finishes):
                    // App Remote must not keep reconnecting through a destroyed one.
                    hosts.current?.let(container.playbackManager::onHostChanged)
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    companion object {
        private const val TAG = "YoinApplication"

        @VisibleForTesting
        internal var containerOverrideForTests: AppContainer? = null
    }
}

/**
 * Counts Yoin's started Activities across the whole stack, for
 * [YoinApplication]'s host lifecycle: the first start brings the app to the
 * foreground, the last stop sends it to the background.
 */
internal class StartedActivityCounter {
    private var started = 0

    /** True when this start brings the app to the foreground. */
    fun onStarted(): Boolean = started++ == 0

    /** True when this stop sends the app to the background. */
    fun onStopped(): Boolean = --started == 0
}

/**
 * Yoin's started Activities, newest last: [current] is the one the playback
 * host (Spotify App Remote's connect and auth view) goes through. It used to
 * stay the Activity that brought the app to the foreground, even after that
 * one finished (Gemini review 2026-10-20): a leak, and a reconnect through a
 * destroyed Activity.
 */
internal class StartedHosts<T : Any> {
    private val hosts = ArrayList<T>()

    val current: T? get() = hosts.lastOrNull()

    fun onStarted(host: T) {
        hosts.remove(host)
        hosts += host
    }

    fun onStopped(host: T) {
        hosts.remove(host)
    }
}
