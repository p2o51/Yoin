package com.gpo.yoin.desktop.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.DesktopOs
import com.gpo.yoin.desktop.app.CrashLog
import com.gpo.yoin.desktop.app.DevHooks
import com.gpo.yoin.desktop.mac.YoinMac
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary

/**
 * The system's reduced motion: macOS's Reduce motion (System Settings › Accessibility › Display), read through the
 * Swift library (`yoin_reduce_motion`, NSWorkspace.accessibilityDisplayShouldReduceMotion); on Windows, Animation
 * effects turned off (Settings › Accessibility › Visual effects), read from user32 (SPI_GETCLIENTAREAANIMATION).
 * [enabled] is snapshot state: the motion tokens ([com.gpo.yoin.desktop.ported.theme.YoinMotion]) read it, so a
 * change re-composes what animates.
 *
 * Android's rule (MotionProfile.AdaptiveReduced, design.md): reduced motion keeps the animations but takes the
 * movement out — spatial springs settle like effects springs (no overshoot), surfaces fade instead of scaling or
 * sliding in, and ambient motion (Focus's drifting aurora) stands still. Main.kt [refresh]es it when a Yoin window
 * gains focus (the setting is changed in System Settings, then the user comes back) and every few seconds.
 * `-Pyoin.dev.reduceMotion=1|0` overrides it (screenshots, tests).
 */
object ReduceMotion {
    private const val SPI_GETCLIENTAREAANIMATION = 0x1042

    @Suppress("FunctionName")
    private interface User32 : StdCallLibrary {
        fun SystemParametersInfoW(action: Int, param: Int, value: IntByReference, winIni: Int): Int
    }

    // Above [enabled]: its first read already asks Windows.
    private val user32: User32? by lazy {
        if (!DesktopOs.isWindows) return@lazy null
        runCatching { Native.load("user32", User32::class.java) }
            .onFailure { CrashLog.warn("motion", "user32 not loaded", it) }.getOrNull()
    }

    var enabled by mutableStateOf(read())
        private set

    private fun read(): Boolean {
        DevHooks.setting("yoin.dev.reduceMotion")?.let { return it == "1" || it.equals("true", ignoreCase = true) }
        if (DesktopOs.isWindows) return windowsAnimations() == false
        return runCatching { YoinMac.lib?.yoin_reduce_motion() == 1 }.getOrDefault(false)
    }

    /** Windows' Animation effects: on, off, or null when Windows didn't say (or this isn't Windows). */
    internal fun windowsAnimations(): Boolean? = runCatching {
        val shown = IntByReference()
        val api = user32 ?: return null
        if (api.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, shown, 0) == 0) null else shown.value != 0
    }.getOrNull()

    fun refresh() {
        val now = read()
        if (now != enabled) enabled = now
    }

    /** Tests: the reduced path without the system setting. */
    fun setForTest(on: Boolean) {
        enabled = on
    }
}
