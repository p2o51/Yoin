package com.gpo.yoin

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.gpo.yoin.player.continueon.ContinueOnWindows
import com.gpo.yoin.ui.continueon.ContinueOnCard
import com.gpo.yoin.ui.experience.CoveredWindowAnimationGate
import com.gpo.yoin.ui.experience.installCoveredWindowAnimationGate
import com.gpo.yoin.ui.landing.LandingGate
import com.gpo.yoin.ui.landing.LandingHost
import com.gpo.yoin.ui.landing.SharedPrefsLandingStore
import com.gpo.yoin.ui.launch.LaunchSplash
import com.gpo.yoin.ui.launch.SplashMarkFlight
import com.gpo.yoin.ui.navigation.YoinNavHost
import com.gpo.yoin.ui.navigation.keyboard.ShellKeyEvent
import com.gpo.yoin.ui.navigation.keyboard.ShellKeyRoute
import com.gpo.yoin.ui.navigation.keyboard.ShellShortcut
import com.gpo.yoin.ui.navigation.keyboard.ShellShortcutHost
import com.gpo.yoin.ui.navigation.keyboard.ShellShortcutSink
import com.gpo.yoin.ui.navigation.keyboard.chord
import com.gpo.yoin.ui.navigation.keyboard.keepsKeyWhenIdle
import com.gpo.yoin.ui.navigation.keyboard.pressTakenByTouchMode
import com.gpo.yoin.ui.navigation.keyboard.shellKeyRoute
import com.gpo.yoin.widget.WidgetLaunch
import com.gpo.yoin.widget.WidgetDetailRequest
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The app's main shell Activity: hosts Home / Library, the global mini player,
 * and the Now Playing overlay (via [YoinNavHost]). Detail pages (album, artist,
 * playlist, settings) are SEPARATE Activities so they get the device-native
 * cross-Activity predictive back animation — see their `*Activity` classes.
 *
 * Cold start shows the system SplashScreen (`Theme.Yoin.Splash`): the three-arrow
 * mark blooms as the splash's animated icon WHILE the app loads (Gmail-style),
 * then `postSplashScreenTheme` swaps the window to `Theme.Yoin`. The splash is the
 * launcher Activity's only — detail Activities never re-trigger it. It holds until
 * the landing knows whether to show (no account yet), so an existing user never
 * sees the landing flash; its hand-off then keeps it over the app until Home has
 * its feed, and its mark flies into Home's header mark ([LaunchSplash], [SplashMarkFlight]).
 *
 * The first-run landing ([LandingHost]) sits above the shell in the same window,
 * so its pill can become the shell's bar. Settings › About › Welcome guide
 * re-runs it through [welcomeGuideIntent].
 *
 * The playback host lifecycle (Spotify App Remote warm-up) is driven from
 * [YoinApplication] across the whole activity stack, NOT here, so the remote
 * stays connected when a detail Activity comes to the foreground.
 */
class MainActivity : ComponentActivity(), ShellShortcutHost {
    private val landingGate = LandingGate()
    override var shellShortcutSink: ShellShortcutSink? = null

    /** The key whose press a shortcut took: its repeats and release are taken too. */
    private var shortcutKeyDown: Int? = null

    /** The last press that reached [dispatchKeyEvent], by key and down time. */
    private var seenPressKeyCode: Int? = null
    private var seenPressDownTime = 0L

    /** When the window last left touch mode ([SystemClock.uptimeMillis], as key times are). */
    private var leftTouchModeAt: Long? = null
    private lateinit var shellHandoffHostKey: String
    private var pendingWidgetDetail by mutableStateOf<WidgetDetailRequest?>(null)
    private var shellWindowFocused by mutableStateOf(false)

    // Continue On (Android 17): what another device gets when it takes this window's playback over.
    @androidx.annotation.RequiresApi(ContinueOnWindows.API)
    override fun onHandoffActivityDataRequested(
        handoffRequestInfo: android.app.HandoffActivityDataRequestInfo,
    ): android.app.HandoffActivityData = ContinueOnWindows.handoffData(this, handoffRequestInfo)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must be called before super.onCreate(); also applies postSplashScreenTheme.
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        window.decorView.viewTreeObserver.addOnTouchModeChangeListener { inTouchMode ->
            if (!inTouchMode) leftTouchModeAt = SystemClock.uptimeMillis()
        }
        if (savedInstanceState == null && handOverToLiveShell()) return
        liveShells += this
        pendingWidgetDetail = WidgetDetailRequest.parse(
            savedInstanceState?.getString(STATE_WIDGET_DETAIL_ENTITY),
            savedInstanceState?.getString(STATE_WIDGET_DETAIL_ID),
        )
        // A recreated activity keeps whatever the landing was doing (its state is saved): no new check.
        if (savedInstanceState != null) {
            landingGate.restored = true
            landingGate.decided = true
            LaunchSplash.idle()
        } else {
            // A fresh launch: Home's header mark waits for the splash's to fly into it (YOI-74).
            LaunchSplash.begin()
            SplashMarkFlight.install(this, splash)
        }
        var splashReleased = false
        splash.setKeepOnScreenCondition {
            // The system splash holds until the landing is decided. Its hand-off (SplashMarkFlight) then
            // keeps it over the drawing app until Home has its feed: no empty page in between.
            val keep = !landingGate.decided
            if (!keep && !splashReleased) {
                splashReleased = true
                if (savedInstanceState == null) SplashMarkFlight.onReleased(this)
            }
            keep
        }
        lifecycleScope.launch {
            delay(SplashHoldLimitMs)
            if (!landingGate.decided) {
                landingGate.splashTimedOut = true
                landingGate.decided = true
            }
        }
        enableYoinEdgeToEdge()
        // Preserve a logical shell through recreation. Only the first fresh shell after the previous
        // windows are gone clears the process-level pose; a second MainActivity cannot retire a live hand-off.
        shellHandoffHostKey = savedInstanceState?.getString(STATE_SHELL_HANDOFF_HOST) ?: UUID.randomUUID().toString()
        val store = (application as YoinApplication).container.experienceSessionStore
        lifecycleScope.launch {
            store.attachShellHandoffHost(shellHandoffHostKey, restored = savedInstanceState != null)
        }
        // A detail Activity covers the shell but keeps it alive (translucent): freeze its animations meanwhile.
        installCoveredWindowAnimationGate(CoveredWindowAnimationGate.ShellWindowKey)
        // A fresh install holds the shell back until the landing check (a cheap prefs read).
        if (savedInstanceState == null && !SharedPrefsLandingStore(this).isDone()) landingGate.holdShell = true
        handleLandingIntent(intent, fresh = savedInstanceState == null)
        // The clipboard prompt looks once per foreground, when this window has focus (docs/open-in-yoin.md).
        (application as YoinApplication).container.clipboardLinkWatcher.install()
        // Offer this window's playback to another device (Continue On, Android 17), and show the card of a
        // hand-off that started it.
        ContinueOnWindows.install(this)
        if (savedInstanceState == null) ContinueOnWindows.receive(this, intent)
        setContent {
            YoinActivityRoot {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (landingGate.showing) Modifier.clearAndSetSemantics {} else Modifier),
                    ) {
                        if (!landingGate.holdShell) {
                            YoinNavHost(
                                // Wait until the landing no longer covers the focused shell
                                // before handing its window to a detail.
                                widgetDetailRequest = pendingWidgetDetail.takeIf {
                                    !landingGate.showing && shellWindowFocused
                                },
                                onWidgetDetailConsumed = { request ->
                                    if (pendingWidgetDetail == request) {
                                        pendingWidgetDetail = null
                                        true
                                    } else {
                                        false
                                    }
                                },
                            )
                        }
                    }
                    LandingHost(gate = landingGate)
                    // 0.6.4's new question, once, for listeners who finished the landing before it asked.
                    com.gpo.yoin.ui.shareelsewhere.FriendsAppsPromptHost(landingShowing = landingGate.showing)
                    ContinueOnCard(continueOn = (application as YoinApplication).container.continueOn)
                }
            }
        }
        // A home-screen widget tap: open its detail over the shell, or Memories at that memory.
        if (savedInstanceState == null) handleWidgetIntent(intent)
    }

    /**
     * A second shell started on top of the live one in this task (an intent that doesn't match the task's root,
     * e.g. `am start`, the widget's "open Yoin", a notification) would leave whatever page was open — Settings,
     * the add-server page — UNDER Home, so back from Home lands there. Give the intent to the live shell instead
     * (back to its Home, pages above it closed, the intent read in onNewIntent) and step aside.
     */
    private fun handOverToLiveShell(): Boolean {
        if (isTaskRoot || liveShells.none { it.taskId == taskId && !it.isFinishing }) return false
        finish()
        runCatching {
            startActivity(
                Intent(intent).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (!::shellHandoffHostKey.isInitialized) return super.onSaveInstanceState(outState)
        outState.putString(STATE_SHELL_HANDOFF_HOST, shellHandoffHostKey)
        outState.putString(STATE_WIDGET_DETAIL_ENTITY, pendingWidgetDetail?.entity?.name)
        outState.putString(STATE_WIDGET_DETAIL_ID, pendingWidgetDetail?.id?.toString())
        super.onSaveInstanceState(outState)
    }

    /**
     * The shell's keyboard shortcuts ([ShellShortcut]), routed by
     * [shellKeyRoute] before the window: Compose keeps an invisible keyboard
     * focus on a clickable after a Ctrl chord or a return from Settings, and
     * would turn plain Space into a click on it (and Ctrl+arrows into focus
     * moves). Never while a text field takes the keyboard, nor under the
     * landing. Enter and the D-pad still reach the focused control.
     *
     * After a touch the window eats the first Space press to leave touch mode
     * (it hands keyboard focus to the first control), so only its release gets
     * here; that release plays or pauses instead ([pressTakenByTouchMode]).
     */
    // Activity.dispatchKeyEvent is public; lint reads androidx.core's
    // ComponentActivity override, marked library-internal, as the one called.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (down && event.repeatCount == 0) {
            seenPressKeyCode = event.keyCode
            seenPressDownTime = event.downTime
        }
        val pressTaken = event.action == KeyEvent.ACTION_UP &&
            pressTakenByTouchMode(
                releaseDownTime = event.downTime,
                pressSeen = seenPressKeyCode == event.keyCode && seenPressDownTime == event.downTime,
                leftTouchModeAt = leftTouchModeAt,
            )
        val route = shellKeyRoute(
            event = ShellKeyEvent(
                keyCode = event.keyCode,
                down = down,
                repeatCount = event.repeatCount,
                ctrl = event.isCtrlPressed,
                alt = event.isAltPressed,
                shift = event.isShiftPressed,
                meta = event.isMetaPressed,
            ),
            heldKeyCode = shortcutKeyDown,
            typing = (down || pressTaken) && isTypingText(),
            pressTaken = pressTaken,
        )
        when (route) {
            ShellKeyRoute.Swallow -> {
                if (event.action == KeyEvent.ACTION_UP) shortcutKeyDown = null
                return true
            }
            ShellKeyRoute.Window -> return super.dispatchKeyEvent(event)
            is ShellKeyRoute.Shortcut -> {
                val sink = shellShortcutSink
                if (sink == null || landingGate.showing) return super.dispatchKeyEvent(event)
                if (!sink.perform(route.shortcut) && !route.shortcut.keepsKeyWhenIdle) {
                    return super.dispatchKeyEvent(event)
                }
                if (!route.onRelease) shortcutKeyDown = event.keyCode
                return true
            }
        }
    }

    private fun isTypingText(): Boolean =
        getSystemService(InputMethodManager::class.java)?.isAcceptingText == true

    /** The system's shortcut list (Meta + /): iOS's Controls and Go menus. */
    override fun onProvideKeyboardShortcuts(
        data: MutableList<KeyboardShortcutGroup>,
        menu: Menu?,
        deviceId: Int,
    ) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        if (shellShortcutSink == null) return
        val playback = (application as YoinApplication).container.playbackManager.playbackState.value
        fun item(shortcut: ShellShortcut, label: Int): KeyboardShortcutInfo =
            KeyboardShortcutInfo(getString(label), shortcut.chord.keyCode, shortcut.chord.metaState)
        data += KeyboardShortcutGroup(
            getString(R.string.shortcut_group_controls),
            listOf(
                item(ShellShortcut.PlayPause, if (playback.isPlaying) R.string.shortcut_pause else R.string.shortcut_play),
                item(ShellShortcut.Next, R.string.shortcut_next),
                item(ShellShortcut.Previous, R.string.shortcut_previous),
                item(
                    ShellShortcut.Shuffle,
                    if (playback.shuffleEnabled) R.string.shortcut_shuffle_off else R.string.shortcut_shuffle_on,
                ),
                item(ShellShortcut.Like, R.string.shortcut_like),
                item(ShellShortcut.NowPlaying, R.string.shortcut_now_playing),
                item(ShellShortcut.Search, R.string.shortcut_search),
                item(ShellShortcut.Back, R.string.shortcut_back),
                item(ShellShortcut.Settings, R.string.shortcut_settings),
                item(ShellShortcut.Focus, R.string.desktop_focus),
                item(ShellShortcut.WriteNote, R.string.cmp_note_write_bar_cd),
                item(ShellShortcut.ToggleRail, R.string.cmp_bar_cd_library),
            ),
        )
        data += KeyboardShortcutGroup(
            getString(R.string.shortcut_group_go),
            listOf(
                item(ShellShortcut.Home, R.string.shortcut_home),
                item(ShellShortcut.Library, R.string.shortcut_library),
                item(ShellShortcut.AllMemories, R.string.shortcut_all_memories),
            ),
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        shellWindowFocused = hasFocus
        // Only the shell itself reads the clipboard: not under the landing (no account to open a link in yet).
        if (hasFocus && !landingGate.showing && !landingGate.holdShell) {
            (application as YoinApplication).container.clipboardLinkWatcher.onShellFocused()
        }
        // A shortcut that opened another window never sees its key come up here.
        if (!hasFocus) shortcutKeyDown = null
    }

    override fun onDestroy() {
        liveShells -= this
        if (!::shellHandoffHostKey.isInitialized) return super.onDestroy()
        (application as YoinApplication).container.experienceSessionStore
            .detachShellHandoffHost(shellHandoffHostKey, isChangingConfigurations)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLandingIntent(intent, fresh = true)
        handleWidgetIntent(intent)
        ContinueOnWindows.receive(this, intent)
    }

    private fun handleWidgetIntent(intent: Intent?) {
        var detail: WidgetDetailRequest? = null
        if (WidgetLaunch.handle(this, intent, (application as YoinApplication).container) { detail = it }) {
            // A Memories tap supersedes any detail still waiting for the shell.
            pendingWidgetDetail = detail
            setIntent(Intent())
        }
    }

    private fun handleLandingIntent(intent: Intent?, fresh: Boolean) {
        if (fresh && intent?.getBooleanExtra(EXTRA_WELCOME_GUIDE, false) == true) {
            intent.removeExtra(EXTRA_WELCOME_GUIDE)
            landingGate.requestRerun()
        }
    }

    companion object {
        private const val STATE_SHELL_HANDOFF_HOST = "shellHandoffHost"
        private const val STATE_WIDGET_DETAIL_ENTITY = "widgetDetailEntity"
        private const val STATE_WIDGET_DETAIL_ID = "widgetDetailId"

        /** Settings › About › Welcome guide: run the landing again. */
        const val EXTRA_WELCOME_GUIDE = "welcomeGuide"

        /** The splash never waits on the landing longer than this. */
        private const val SplashHoldLimitMs = 1_500L

        /** Shells alive in this process (main thread only), to spot one started on top of another. */
        private val liveShells = mutableSetOf<MainActivity>()

        /**
         * Yoin forward as it is, a landing keeping its step (the Spotoolfy share receiver: the landing picks the file
         * up itself); started when it isn't running.
         */
        fun bringForward(context: Context) {
            // Move Yoin's existing task to front with its back stack intact; FLAG_ACTIVITY_REORDER_TO_FRONT
            // would lift MainActivity above pushed pages (Settings, service setup), stranding them behind Home.
            val task = context.getSystemService(ActivityManager::class.java)?.appTasks?.firstOrNull { task ->
                runCatching { task.taskInfo?.baseActivity?.className == MainActivity::class.java.name }
                    .getOrDefault(false)
            }
            if (task != null && runCatching { task.moveToFront() }.isSuccess) return
            runCatching {
                context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        /**
         * Brings [MainActivity] above any pushed detail/settings Activities so [YoinNavHost]
         * can execute a pending [com.gpo.yoin.data.openin.OpenInRequest] accepted from another page.
         */
        fun bringToFrontForOpenIn(context: Context) {
            runCatching {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }

        fun welcomeGuideIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_WELCOME_GUIDE, true)
    }
}
