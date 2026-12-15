package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.mac.YoinMac
import com.gpo.yoin.desktop.mac.YoinMacLib
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What came of asking for the Spotify app in the background ([SpotifyAppHost.launchHidden]). */
enum class SpotifyAppLaunch {
    /** Yoin started it now, hidden and not brought forward. */
    STARTED,

    /** It was running already (the user's own Spotify): left exactly as it is. */
    ALREADY_RUNNING,
    NOT_INSTALLED,
    FAILED,
}

/** The running Spotify app as the user sees it ([SpotifyAppHost.state]). */
data class SpotifyAppState(val hidden: Boolean, val active: Boolean, val windowOnScreen: Boolean) {
    /** It came forward or put a window on screen. */
    val showing: Boolean get() = active || windowOnScreen
}

/**
 * The Spotify app on this computer, for Settings › "Play through Spotify in the background": the Mac's is
 * [MacSpotifyAppHost] (the Swift library's BackgroundApp.swift); elsewhere [NoSpotifyAppHost] does nothing.
 */
interface SpotifyAppHost {
    /** This computer can start Spotify hidden (a Mac with the Swift library). False hides the setting. */
    val supported: Boolean

    fun installed(): Boolean

    /** Starts Spotify without activating it or showing a window, if it isn't running. Blocks briefly. */
    fun launchHidden(): SpotifyAppLaunch

    /** null when Spotify isn't running. */
    fun state(): SpotifyAppState?

    /** ⌘H for Spotify: its windows go, the Dock icon stays. */
    fun hide()

    /** Seconds since the user last clicked or pressed a key anywhere on the computer. */
    fun secondsSinceUserInput(): Double
}

/** Windows, or a Mac without the Swift library: the setting is hidden and nothing here runs. */
object NoSpotifyAppHost : SpotifyAppHost {
    override val supported = false
    override fun installed() = false
    override fun launchHidden() = SpotifyAppLaunch.NOT_INSTALLED
    override fun state(): SpotifyAppState? = null
    override fun hide() = Unit
    override fun secondsSinceUserInput() = Double.POSITIVE_INFINITY
}

/** The Spotify app through libYoinMacPlayer (NSWorkspace / NSRunningApplication; public AppKit only). */
class MacSpotifyAppHost(private val lib: YoinMacLib) : SpotifyAppHost {
    override val supported = true

    override fun installed() = call(false) { it.yoin_app_installed(BUNDLE_ID) == 1 }

    override fun launchHidden() = call(SpotifyAppLaunch.FAILED) {
        when (it.yoin_app_launch_hidden(BUNDLE_ID, LAUNCH_TIMEOUT_MS)) {
            1 -> SpotifyAppLaunch.STARTED
            2 -> SpotifyAppLaunch.ALREADY_RUNNING
            0 -> SpotifyAppLaunch.NOT_INSTALLED
            else -> SpotifyAppLaunch.FAILED
        }
    }

    override fun state(): SpotifyAppState? = call(null) {
        val bits = it.yoin_app_state(BUNDLE_ID)
        if ((bits and 1) == 0) null else SpotifyAppState(hidden = (bits and 2) != 0, active = (bits and 4) != 0, windowOnScreen = (bits and 8) != 0)
    }

    override fun hide() = call(Unit) { it.yoin_app_hide(BUNDLE_ID); Unit }

    override fun secondsSinceUserInput() = call(Double.POSITIVE_INFINITY) { it.yoin_seconds_since_input() }

    /** An older library without these symbols throws on the call: treated as "can't". */
    private inline fun <T> call(otherwise: T, block: (YoinMacLib) -> T): T = try {
        block(lib)
    } catch (e: Throwable) {
        otherwise
    }

    companion object {
        const val BUNDLE_ID = "com.spotify.client"
        private const val LAUNCH_TIMEOUT_MS = 15_000

        /** The Mac's host when the Swift library loaded and has the calls, else [NoSpotifyAppHost]. */
        fun orNone(): SpotifyAppHost {
            val lib = YoinMac.lib ?: return NoSpotifyAppHost
            val ok = runCatching { lib.yoin_app_installed(BUNDLE_ID) }.isSuccess
            return if (ok) MacSpotifyAppHost(lib) else NoSpotifyAppHost
        }
    }
}

/**
 * When Yoin hides the Spotify app again, after starting it hidden. Spotify may bring itself forward or open its
 * window while it starts up; the user may also switch to it on purpose. The rule:
 *
 * 1. Only a Spotify that **Yoin started** ([SpotifyAppLaunch.STARTED]) is ever hidden — never one that was already
 *    running, and never because of the setting alone.
 * 2. Only in the **launch window**: the first [launchWindowMs] after Yoin started it. After that Spotify is the user's
 *    like any app (a Dock click, ⌘-Tab, a notification all show it).
 * 3. Not when the user just **did something outside Yoin**: a click or key press anywhere on the computer within the
 *    last [userInputGraceS] seconds, made after the launch, that Yoin's own window didn't get (a Dock click, ⌘-Tab, a
 *    click on a Spotify window). Watching stops there: what the user opened stays open.
 * 4. At most [maxHides] times per launch (a Spotify that keeps coming back is left alone).
 * 5. Anything the user asks Yoin to show Spotify for (Open Spotify, Open in Spotify) ends the window at once.
 */
data class SpotifyHideRule(
    val launchWindowMs: Long = 20_000,
    val userInputGraceS: Double = 1.5,
    /** Yoin's own last click / key within this of the computer's last one: the input went to Yoin. */
    val sameInputS: Double = 0.15,
    val maxHides: Int = 3,
) {
    enum class Step { WATCH, HIDE, STOP }

    /**
     * [inputAgeS]: seconds since the computer's last click / key; [yoinInputAgeS]: since Yoin's own window got one
     * (infinite when unknown).
     */
    fun next(
        state: SpotifyAppState?,
        sinceLaunchMs: Long,
        inputAgeS: Double,
        yoinInputAgeS: Double,
        hides: Int,
        /** Whether the watch has seen the app running yet (a launch may not be listed for a moment). */
        seenRunning: Boolean = true,
    ): Step = when {
        sinceLaunchMs >= launchWindowMs -> Step.STOP
        // Right after the launch the app may not be listed yet: keep looking until it is; once seen, gone = quit.
        state == null -> if (seenRunning) Step.STOP else Step.WATCH
        !state.showing -> Step.WATCH
        userActedElsewhere(sinceLaunchMs, inputAgeS, yoinInputAgeS) -> Step.STOP
        hides >= maxHides -> Step.STOP
        else -> Step.HIDE
    }

    private fun userActedElsewhere(sinceLaunchMs: Long, inputAgeS: Double, yoinInputAgeS: Double): Boolean {
        if (inputAgeS >= userInputGraceS) return false
        // The click that played the song (or anything before the launch) isn't a switch to Spotify.
        if (inputAgeS * 1_000 >= sinceLaunchMs) return false
        return kotlin.math.abs(inputAgeS - yoinInputAgeS) > sameInputS
    }
}

/**
 * Settings › "Play through Spotify in the background (hidden)" (Mac only): starts the Spotify app hidden when Yoin
 * needs it to play ([launch]), then keeps it hidden by [SpotifyHideRule] for a while. [SpotifyConnectPlayer] decides
 * when (no active device, or This Mac picked in Devices) and plays on it once its Connect device shows up.
 */
class SpotifyBackground(
    private val scope: CoroutineScope,
    val host: SpotifyAppHost,
    private val enabled: () -> Boolean,
    private val rule: SpotifyHideRule = SpotifyHideRule(),
    /** Seconds since Yoin's own window got a click or key press (infinite when unknown). */
    private val yoinInputAgeS: () -> Double = { Double.POSITIVE_INFINITY },
    private val watchEveryMs: Long = 200,
    /** After a hide, how long Spotify gets to go before it's looked at again (the hide lands on the main thread). */
    private val hideSettleMs: Long = 800,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    @Volatile
    private var watchJob: Job? = null

    /** Times the last launch's watch hid Spotify (tests, logs). */
    @Volatile
    var hides = 0
        private set

    val supported: Boolean get() = host.supported

    /** The setting is on, this computer can do it, and Spotify is installed: [SpotifyConnectPlayer] may [launch]. */
    fun ready(): Boolean = host.supported && enabled() && host.installed()

    /** Starts Spotify hidden (if it isn't running) and, when Yoin started it, keeps it hidden by the rule. */
    suspend fun launch(): SpotifyAppLaunch {
        val result = try {
            withContext(io) { host.launchHidden() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            SpotifyAppLaunch.FAILED
        }
        com.gpo.yoin.desktop.app.CrashLog.info("spotify-bg", "launch: $result")
        if (result == SpotifyAppLaunch.STARTED) watch()
        return result
    }

    /** The user asked to see Spotify (Open Spotify, Open in Spotify): it's never hidden again for this launch. */
    fun stopHiding() {
        watchJob?.cancel()
        watchJob = null
    }

    val watching: Boolean get() = watchJob?.isActive == true

    private fun watch() {
        watchJob?.cancel()
        hides = 0
        val startedAt = clock()
        watchJob = scope.launch(io) {
            var seenRunning = false
            while (isActive) {
                val state = host.state()
                if (state != null) seenRunning = true
                val step = rule.next(
                    state, clock() - startedAt, host.secondsSinceUserInput(), yoinInputAgeS(), hides, seenRunning,
                )
                when (step) {
                    SpotifyHideRule.Step.STOP -> {
                        com.gpo.yoin.desktop.app.CrashLog.info("spotify-bg", "watch stops after ${clock() - startedAt} ms, hides=$hides")
                        return@launch
                    }
                    SpotifyHideRule.Step.HIDE -> {
                        com.gpo.yoin.desktop.app.CrashLog.info("spotify-bg", "hide #${hides + 1} at ${clock() - startedAt} ms")
                        host.hide()
                        hides++
                        delay(hideSettleMs)
                    }
                    SpotifyHideRule.Step.WATCH -> delay(watchEveryMs)
                }
            }
        }
    }
}
