package com.gpo.yoin.ui.desktop

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R

/**
 * Settings › Appearance › Desktop layout. Auto follows the window (see
 * [useDesktopShell]); On uses the desktop shell on any window that is big
 * enough, a tablet's full screen included; Off keeps the touch shell.
 */
enum class DesktopLayoutMode(@StringRes val labelRes: Int) {
    Auto(R.string.desktop_layout_auto),
    On(R.string.desktop_layout_on),
    Off(R.string.desktop_layout_off),
}

/** The stored [DesktopLayoutMode], one per install, read into Compose state once per process. */
object DesktopLayoutPreference {
    private const val PREFS_NAME = "yoin_ui_preferences"
    private const val KEY_MODE = "desktop_layout_mode"

    private val state = mutableStateOf(DesktopLayoutMode.Auto)

    @Volatile
    private var loaded = false

    val mode: DesktopLayoutMode get() = state.value

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val stored = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_MODE, null)
            state.value = DesktopLayoutMode.entries.firstOrNull { it.name == stored } ?: DesktopLayoutMode.Auto
            loaded = true
        }
    }

    fun set(context: Context, mode: DesktopLayoutMode) {
        loaded = true
        state.value = mode
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, mode.name)
            .apply()
    }
}

/** The smallest window the desktop shell takes; anything narrower or shorter is the touch shell. */
val DesktopShellMinWidth: Dp = 960.dp
val DesktopShellMinHeight: Dp = 600.dp

/**
 * A desktop window: ChromeOS or an Android PC that is not folded into tablet
 * mode, or any window the system frames with a caption bar (Android 15+
 * desktop windowing, DeX). Input devices never decide it: a mouse or keyboard
 * plugged into a tablet changes hover and shortcuts, not the shell.
 *
 * @param desktopOs FEATURE_PC or ChromeOS's ARC features.
 * @param keyboardHidden the hard keyboard is folded away or detached (a 2-in-1 in tablet mode).
 * @param captionBarTop the caption bar's height in px (0 in full screen and split screen).
 */
internal fun isDesktopWindow(desktopOs: Boolean, keyboardHidden: Boolean, captionBarTop: Int): Boolean {
    val hasDesktopFrame = captionBarTop > 0
    val chromeOsTabletMode = desktopOs && keyboardHidden && !hasDesktopFrame
    return (desktopOs && !chromeOsTabletMode) || hasDesktopFrame
}

/**
 * The decision record (2026-12-03): the full desktop shell (rail, top bar,
 * bottom bar, optional right panel) needs a desktop window AND at least
 * 960 × 600 dp; dragging the window narrower falls back to the touch shell.
 * [DesktopLayoutMode.On] skips the desktop-window test, never the size.
 */
internal fun useDesktopShell(mode: DesktopLayoutMode, desktopWindow: Boolean, width: Dp, height: Dp): Boolean {
    val bigEnough = width >= DesktopShellMinWidth && height >= DesktopShellMinHeight
    return when (mode) {
        DesktopLayoutMode.Off -> false
        DesktopLayoutMode.On -> bigEnough
        DesktopLayoutMode.Auto -> desktopWindow && bigEnough
    }
}

/** True inside the desktop shell: pages read it to take their desktop form (Home's header, the album page). */
val LocalDesktopShell = staticCompositionLocalOf { false }

/**
 * Whether this window shows the desktop shell. The window size is read inside
 * derivedStateOf, so dragging a window edge recomposes only when the answer flips.
 */
@Composable
internal fun rememberDesktopShellActive(): Boolean {
    val context = LocalContext.current
    DesktopLayoutPreference.ensureLoaded(context)
    val mode = DesktopLayoutPreference.mode
    val desktopOs = remember(context) { context.isDesktopOs() }
    val keyboardHidden = LocalConfiguration.current.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_YES
    val density = LocalDensity.current
    val captionBar = WindowInsets.captionBar
    val windowInfo = LocalWindowInfo.current
    val active by remember(mode, desktopOs, keyboardHidden, density, captionBar, windowInfo) {
        derivedStateOf {
            val size = windowInfo.containerSize
            with(density) {
                useDesktopShell(
                    mode = mode,
                    desktopWindow = isDesktopWindow(desktopOs, keyboardHidden, captionBar.getTop(density)),
                    width = size.width.toDp(),
                    height = size.height.toDp(),
                )
            }
        }
    }
    return active
}

private fun Context.isDesktopOs(): Boolean = packageManager.run {
    hasSystemFeature(PackageManager.FEATURE_PC) ||
        hasSystemFeature("org.chromium.arc") ||
        hasSystemFeature("org.chromium.arc.device_management")
}
