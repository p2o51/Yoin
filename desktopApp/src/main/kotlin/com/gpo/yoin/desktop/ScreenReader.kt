package com.gpo.yoin.desktop

import com.jetbrains.AccessibleAnnouncer
import com.jetbrains.JBR
import javax.swing.Timer

/**
 * Speaks a line through the running screen reader, for what Compose desktop can't hand it as words (YOI-140).
 *
 * The case: a slider's exact value on macOS when [MacSliderValues] couldn't hook JBR's slider (its fallback). Compose
 * desktop gives the Mac a slider's name and its value as a number, which VoiceOver reads as a percentage of the range
 * (a score of 7.3 as "73%") — Compose's stateDescription isn't bridged and JBR has no AXValueDescription of its own. So
 * after a screen reader changes such a value (increment / decrement / set), the control asks for the exact words here,
 * and VoiceOver speaks them through JBR's [AccessibleAnnouncer] (an AXAnnouncementRequested). Coalesced: a burst of
 * steps speaks only the last value, [DELAY_MS] after it, interrupting the reader's own reading of the number by then.
 *
 * macOS only: on Windows the value reaches NVDA / JAWS (Java Access Bridge) as the exact number already. A no-op off
 * JBR. Tests set [sink] to hear it without a screen reader.
 */
object ScreenReader {
    const val DELAY_MS = 250

    /** Tests: receives each announcement at once instead of the screen reader. */
    @Volatile var sink: ((String) -> Unit)? = null

    private var pending: String? = null
    private val timer = Timer(DELAY_MS) { speakPending() }.apply { isRepeats = false }

    /** Speak [text] shortly, replacing anything still waiting to be spoken. Any thread. */
    fun announce(text: String) {
        sink?.let { it(text); return }
        if (!DesktopOs.isMac) return
        synchronized(this) { pending = text }
        timer.restart()
    }

    private fun speakPending() {
        val text = synchronized(this) { pending.also { pending = null } } ?: return
        runCatching {
            if (JBR.isAccessibleAnnouncerSupported()) {
                JBR.getAccessibleAnnouncer().announce(null, text, AccessibleAnnouncer.ANNOUNCE_WITH_INTERRUPTING_CURRENT_OUTPUT)
            }
        }
    }
}
