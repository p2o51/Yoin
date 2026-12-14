package com.gpo.yoin.ui.launch

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import com.gpo.yoin.BuildConfig

/*
 * The launch splash's hand-off to Home (YOI-74, owner: zero flash on the way in).
 *
 * 1. The splash stays until Home's feed is drawn, not just until the landing check: no stretch of empty
 *    page between the two. The system splash lets go at the landing check as before (so the app draws
 *    meanwhile); its hand-off, ours from then on, keeps it over the app until Home is ready ([homeReady]).
 * 2. On the way out the splash's mark flies into the small mark Home's header blooms on a cold start,
 *    landing on its exact box, then hands over: Home's own intro carries on from it (its arms already
 *    open) and turns into the "Home" title. The splash surface fades meanwhile.
 * 3. Anything else — Home not on screen, no header mark, reduced motion, the system skipping the exit
 *    listener — fades the splash and lets Home play its own bloom ([Phase.Skipped]).
 *
 * Main thread only. MainActivity drives the phases; Home reports through [onHomeShown], [onHomeReady] and
 * [reportMark].
 */
internal object LaunchSplash {

    enum class Phase {
        /** No launch splash to hand over from (a recreated activity, a warm return): Home plays as ever. */
        Idle,

        /** The splash is up (or flying out): Home's header mark waits for it, unseen. */
        Waiting,

        /** The flown mark sits on Home's: Home's mark shows from here and its intro carries on. */
        Landed,

        /** No flight this time: Home's mark plays its own bloom. */
        Skipped,
    }

    /** Where Home's header mark is (window px, its 1024 box) and the colours its three arms wear. */
    data class MarkTarget(val box: Rect, val armColors: List<Int>, val lineColor: Int)

    var phase by mutableStateOf(Phase.Idle)
        private set

    /** Home is composed in the shell: worth holding the splash for its feed. */
    @Volatile
    var homeShown: Boolean = false
        private set

    /** Home has something to show — its feed composed, or its error page. */
    @Volatile
    var homeReady: Boolean = false
        private set

    /** Something stands over Home as it comes up (the one-off Friends' apps question): no mark to land on. */
    @Volatile
    var homeCovered: Boolean = false
        private set

    /** Home's header mark, while it waits for the hand-off. */
    var markTarget: MarkTarget? = null
        private set

    private var startedAt = 0L

    /** A fresh launch shows the splash: Home's mark waits for it. */
    fun begin() {
        phase = Phase.Waiting
        homeShown = false
        homeReady = false
        homeCovered = false
        markTarget = null
        startedAt = SystemClock.uptimeMillis()
    }

    /** No splash to wait for (a recreated activity). */
    fun idle() {
        if (phase == Phase.Waiting) phase = Phase.Idle
    }

    /** How long since the launch began. */
    fun sinceLaunchMs(now: Long = SystemClock.uptimeMillis()): Long = now - startedAt

    /** The splash still covers Home (up, or on its way out). */
    val coversHome: Boolean get() = phase == Phase.Waiting

    fun onHomeShown() {
        if (!homeShown) debugLog("home.shown")
        homeShown = true
    }

    fun onHomeReady() {
        if (!homeReady) debugLog("home.ready")
        homeReady = true
    }

    internal fun debugLog(message: String) {
        if (BuildConfig.DEBUG) {
            Log.d("YoinSplash", "$message phase=$phase ms=${SystemClock.uptimeMillis() - startedAt}")
        }
    }

    fun onHomeCovered() {
        if (!homeCovered) debugLog("home.covered")
        homeCovered = true
    }

    fun reportMark(target: MarkTarget?) {
        if (phase != Phase.Waiting) return
        if (target?.box != markTarget?.box) debugLog("mark ${target?.box}")
        markTarget = target
    }

    fun land() {
        if (phase == Phase.Waiting) phase = Phase.Landed
        markTarget = null
    }

    fun skip() {
        if (phase == Phase.Waiting) phase = Phase.Skipped
        markTarget = null
    }

    /** The longest the splash waits for Home's feed, counted from the launch ([sinceLaunchMs]). */
    const val HoldLimitMs = 2_500L
    const val MemoryGraceMs = 250L
}
