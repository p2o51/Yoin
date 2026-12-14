package com.gpo.yoin.desktop.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.app.DevHooks
import com.gpo.yoin.desktop.mac.YoinMac

/**
 * macOS's Reduce motion (System Settings › Accessibility › Display), read through the Swift library
 * (`yoin_reduce_motion`, NSWorkspace.accessibilityDisplayShouldReduceMotion). [enabled] is snapshot state: the motion
 * tokens ([com.gpo.yoin.desktop.ported.theme.YoinMotion]) read it, so a change re-composes what animates.
 *
 * Android's rule (MotionProfile.AdaptiveReduced, design.md): reduced motion keeps the animations but takes the
 * movement out — spatial springs settle like effects springs (no overshoot), surfaces fade instead of scaling or
 * sliding in, and ambient motion (Focus's drifting aurora) stands still. Main.kt [refresh]es it when a Yoin window
 * gains focus (the setting is changed in System Settings, then the user comes back) and every few seconds.
 * `-Pyoin.dev.reduceMotion=1|0` overrides it (screenshots, tests).
 */
object ReduceMotion {
    var enabled by mutableStateOf(read())
        private set

    private fun read(): Boolean {
        DevHooks.setting("yoin.dev.reduceMotion")?.let { return it == "1" || it.equals("true", ignoreCase = true) }
        return runCatching { YoinMac.lib?.yoin_reduce_motion() == 1 }.getOrDefault(false)
    }

    fun refresh() {
        val now = read()
        if (now != enabled) enabled = now
    }

    /** Tests: the reduced path without the system setting. */
    fun setForTest(on: Boolean) {
        enabled = on
    }
}
