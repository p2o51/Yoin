package com.gpo.yoin.player

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.AsyncTask
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.internal.SdkRemoteClientConnector
import com.spotify.android.appremote.internal.SdkRemoteClientConnectorFactory
import com.spotify.android.appremote.internal.SpotifyLocator
import com.spotify.protocol.client.Debug
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Spotify App Remote 0.8.0 still discovers Spotify through GET_SIGNATURES.
 * On newer Android/Spotify signing setups that can fail even when the official
 * app is installed. Resolve the package with modern signing APIs, then hand the
 * verified package name back to the SDK's own connector.
 *
 * It also keeps hold of each attempt's [SdkRemoteClientConnector]. The SDK binds Spotify's
 * service from an AsyncTask, waits up to 30 s for Spotify's handshake and then up to an hour
 * for its WAMP welcome, and only then hands out a [SpotifyAppRemote]: an attempt Yoin gives up
 * on before that has no public handle, so its bind would stay up. The connector's own
 * [SdkRemoteClientConnector.disconnect] unbinds it.
 */
internal object SpotifyAppRemoteCompat {
    private const val TAG = "SpotifyAppRemoteCompat"
    private const val SDK_TAG = "SpotifyAppRemoteSdk"
    private const val LOCAL_CONNECTOR_CLASS = "com.spotify.android.appremote.api.LocalConnector"

    /** Abandoned attempts kept for re-unbinding; most settle within the SDK's 30 s handshake wait. */
    private const val MAX_ABANDONED = 8
    private const val SDK_LOG_MAX_CHARS = 64

    private val nextConnectId = AtomicInteger()
    private val unsettledConnects = AtomicInteger()
    private val sdkLoggerInstalled = AtomicBoolean(false)

    /** Attempts given up on before connecting; their bind may only land after the abort. */
    private val abandoned = ArrayDeque<TrackedConnect>()

    private val knownFingerprintsByPackage = linkedMapOf(
        "com.spotify.music" to setOf(
            "644D12F22FE5AD82A2BF0BEC66E99E699EB0A41608919507C784F648009B9290",
            "6505B181933344F93893D586E399B94616183F04349CB572A9E81A3335E28FFD",
            "3F6A8113086F25779B7316CAEC8B09C89A7EFA56446EC1B8877D3C1CC98FF518",
        ),
        "com.spotify.music.partners" to setOf(
            "7297CBC538FAA3AF7880B3D8B3D451B2E8F5A6BCA1E1F2888F5F80C94DA6DB7C",
        ),
        "com.spotify.music.canary" to setOf(
            "F6D3ED655F76734281ECE3398D18F45EED5F209678EBC2D5A586BBDD3B89148F",
            "7669D9186D3EA41E345925E89EAFCE87E0DBAF7174D2FD331DC29F62F3B0311B",
        ),
    )

    fun connect(
        context: Context,
        params: ConnectionParams,
        listener: Connector.ConnectionListener,
    ): AppRemotePendingConnect {
        installSdkLogger()
        val packageName = findVerifiedPackageName(context)
        if (packageName == null) {
            listener.onFailure(CouldNotFindSpotifyApp())
            return AppRemotePendingConnect {}
        }

        // Only one attempt is ever wanted: unbind any earlier one whose bind landed after its abort.
        abortAbandonedConnects(reason = "new connect")
        val tracked = TrackedConnect(nextConnectId.incrementAndGet())
        Log.d(
            TAG,
            "connect #${tracked.id}: using verified Spotify package $packageName " +
                "(${sdkPoolStats()}, abandoned=${abandonedCount()})",
        )
        val trackedListener = tracked.listener(listener)
        runCatching {
            val connectorClass = Class.forName(LOCAL_CONNECTOR_CLASS)
            val constructor = connectorClass.getDeclaredConstructor(
                SpotifyLocator::class.java,
                SdkRemoteClientConnectorFactory::class.java,
            )
            constructor.isAccessible = true
            val connector = constructor.newInstance(
                FixedSpotifyLocator(packageName),
                CapturingConnectorFactory(onCreated = { tracked.connector = it }),
            ) as Connector
            connector.connect(context, params, trackedListener)
        }.onFailure { error ->
            Log.w(TAG, "connect #${tracked.id}: compat connector failed; falling back to SDK locator", error)
            SpotifyAppRemote.connect(context, params, trackedListener)
        }
        return tracked
    }

    /**
     * Unbinds every abandoned attempt again: one aborted before its AsyncTask reached
     * `bindService` binds afterwards. Re-unbinding is harmless; the SDK ignores an unknown connection.
     */
    fun abortAbandonedConnects(reason: String): Int {
        val stale = synchronized(abandoned) { abandoned.toList() }
        if (stale.isEmpty()) return 0
        Log.d(TAG, "abortAbandonedConnects($reason): unbinding ${stale.map { "#${it.id}" }}")
        stale.forEach(TrackedConnect::unbind)
        return stale.size
    }

    private fun abandonedCount(): Int = synchronized(abandoned) { abandoned.size }

    /** The SDK's connect runs on this pool; queued work here means a connect never even binds. */
    @Suppress("DEPRECATION")
    private fun sdkPoolStats(): String {
        val pool = AsyncTask.THREAD_POOL_EXECUTOR as? ThreadPoolExecutor ?: return "pool=?"
        return "pool active=${pool.activeCount}/${pool.poolSize} queued=${pool.queue.size}"
    }

    /**
     * Routes the SDK's own connection-stage logs (bind requested, service connected, Spotify's
     * replies) to logcat, so a hang shows which step never answered. Player traffic is left out.
     */
    private fun installSdkLogger() {
        if (!sdkLoggerInstalled.compareAndSet(false, true)) return
        // SpotifyAppRemote's static initializer installs its own logger; run it first.
        runCatching { Class.forName(SpotifyAppRemote::class.java.name, true, SpotifyAppRemote::class.java.classLoader) }
        Debug.setLogger(SdkStageLogger)
    }

    private object SdkStageLogger : Debug.Logger {
        override fun e(throwable: Throwable?, format: String?, vararg args: Any?) {
            Log.w(SDK_TAG, render(format, args), throwable)
        }

        override fun d(throwable: Throwable?, format: String?, vararg args: Any?) {
            if (keep(format)) Log.d(SDK_TAG, render(format, args), throwable)
        }

        override fun e(format: String?, vararg args: Any?) {
            Log.w(SDK_TAG, render(format, args))
        }

        override fun d(format: String?, vararg args: Any?) {
            if (keep(format)) Log.d(SDK_TAG, render(format, args))
        }

        // Spotify's messages carry every PlayerState: only the first replies of a pending connect matter.
        private fun keep(format: String?): Boolean =
            format?.startsWith("Message from Spotify") != true || unsettledConnects.get() > 0

        private fun render(format: String?, args: Array<out Any?>): String {
            val text = runCatching { String.format(Locale.US, format.orEmpty(), *args) }.getOrDefault(format.orEmpty())
            return if (text.length > SDK_LOG_MAX_CHARS) text.take(SDK_LOG_MAX_CHARS) + "..." else text
        }
    }

    /** One connect attempt and the SDK connector it created, once [CapturingConnectorFactory] saw it. */
    private class TrackedConnect(val id: Int) : AppRemotePendingConnect {
        @Volatile
        var connector: SdkRemoteClientConnector? = null

        private val startedAt = SystemClock.elapsedRealtime()
        private val unsettled = AtomicBoolean(true).also { unsettledConnects.incrementAndGet() }

        @Volatile
        private var connected = false

        @Volatile
        private var aborted = false

        fun listener(delegate: Connector.ConnectionListener) = object : Connector.ConnectionListener {
            override fun onConnected(spotifyAppRemote: SpotifyAppRemote) {
                if (!connected) {
                    connected = true
                    settle("connected")
                }
                delegate.onConnected(spotifyAppRemote)
            }

            override fun onFailure(throwable: Throwable) {
                if (!connected) {
                    // A failure after the WAMP welcome (not logged in, user status error) leaves the bind up.
                    connector?.disconnect()
                    settle("failed with ${throwable.javaClass.simpleName}")
                }
                delegate.onFailure(throwable)
            }
        }

        override fun abort() {
            if (connected || aborted) return
            aborted = true
            Log.w(
                TAG,
                "connect #$id: abandoned after ${elapsedMs()}ms without an answer; unbinding " +
                    "(sdkConnector=${connector != null}, ${sdkPoolStats()})",
            )
            unbind()
            markSettled()
            synchronized(abandoned) {
                abandoned.addLast(this)
                while (abandoned.size > MAX_ABANDONED) abandoned.removeFirst()
            }
        }

        fun unbind() {
            runCatching { connector?.disconnect() }
                .onFailure { Log.w(TAG, "connect #$id: unbind failed", it) }
        }

        private fun settle(outcome: String) {
            val late = synchronized(abandoned) { abandoned.remove(this) }
            Log.d(TAG, "connect #$id: $outcome after ${elapsedMs()}ms${if (late) " (already abandoned)" else ""}")
            markSettled()
        }

        private fun markSettled() {
            if (unsettled.compareAndSet(true, false)) unsettledConnects.decrementAndGet()
        }

        private fun elapsedMs(): Long = SystemClock.elapsedRealtime() - startedAt
    }

    /** The SDK's own factory, noting the connector it creates so an abandoned attempt can be unbound. */
    private class CapturingConnectorFactory(
        private val onCreated: (SdkRemoteClientConnector) -> Unit,
    ) : SdkRemoteClientConnectorFactory() {
        override fun newConnector(
            context: Context,
            params: ConnectionParams,
            packageName: String,
        ): SdkRemoteClientConnector = super.newConnector(context, params, packageName).also(onCreated)
    }

    /**
     * Opens the verified Spotify app on its own launcher entry: no song, no URI, so whatever
     * it plays or has paused stays as it is. Null when no verified Spotify app is installed.
     */
    fun launchIntent(context: Context): Intent? =
        findVerifiedPackageName(context)?.let(context.packageManager::getLaunchIntentForPackage)

    private fun findVerifiedPackageName(context: Context): String? {
        val packageManager = context.packageManager
        return knownFingerprintsByPackage.firstNotNullOfOrNull { (packageName, knownFingerprints) ->
            if (!packageManager.isLaunchable(packageName)) {
                return@firstNotNullOfOrNull null
            }

            val installedFingerprints = packageManager.signingFingerprints(packageName)
            when {
                installedFingerprints.any { it in knownFingerprints } -> packageName
                installedFingerprints.isEmpty() -> {
                    Log.w(TAG, "findVerifiedPackageName: no signing certificate for $packageName")
                    null
                }
                else -> {
                    Log.w(TAG, "findVerifiedPackageName: unrecognized Spotify signature for $packageName")
                    null
                }
            }
        }
    }

    private fun PackageManager.isLaunchable(packageName: String): Boolean =
        getLaunchIntentForPackage(packageName) != null

    @Suppress("DEPRECATION")
    private fun PackageManager.signingFingerprints(packageName: String): Set<String> =
        runCatching {
            val packageInfo = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                )
                else -> getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            }
            val signatures = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    val signingInfo = packageInfo.signingInfo ?: return@runCatching emptySet()
                    val currentSigners = signingInfo.apkContentsSigners?.toList().orEmpty()
                    val historicalSigners = if (signingInfo.hasMultipleSigners()) {
                        emptyList()
                    } else {
                        signingInfo.signingCertificateHistory?.toList().orEmpty()
                    }
                    currentSigners + historicalSigners
                }
                else -> packageInfo.signatures?.toList().orEmpty()
            }

            signatures
                .map { it.sha256Fingerprint() }
                .toSet()
        }.getOrElse { error ->
            Log.w(TAG, "signingFingerprints: failed to inspect $packageName", error)
            emptySet()
        }

    private fun Signature.sha256Fingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(toByteArray())
        return digest.joinToString(separator = "") { byte ->
            "%02X".format(Locale.US, byte)
        }
    }

    private class FixedSpotifyLocator(
        private val packageName: String,
    ) : SpotifyLocator() {
        override fun isSpotifyInstalled(context: Context): Boolean = true

        override fun getSpotifyBestPackageName(context: Context): String = packageName
    }
}
