package com.gpo.yoin.desktop

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.onLongClick
import com.sun.jna.Callback
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.util.concurrent.ConcurrentHashMap
import javax.accessibility.AccessibleAction

/**
 * The words VoiceOver says for a slider's value, where a number won't do (YOI-140: a score of 7.3, not "73%").
 *
 * VoiceOver reads an AXSlider's AXValue as a percentage of its range unless the element has an AXValueDescription.
 * JBR's slider peer (`SliderAccessibility` in libawt_lwawt) has none, and Compose desktop doesn't pass a node's
 * stateDescription on. So [install] adds `accessibilityValueDescription` to that class through the Objective-C
 * runtime (over JNA): it answers with the words [set] for the slider's name (its AXLabel, Compose's
 * contentDescription), and nil — VoiceOver's own reading — for any other slider.
 *
 * Contained on purpose: one method added to one JBR class, public runtime calls only, nothing replaced. If the class
 * is gone (another JBR) or the method is already there, [active] stays false and callers fall back to carrying the
 * value in the name and announcing changes ([ScreenReader]). Keyed by name, so a slider using it needs a name of its
 * own while on screen (Yoin's two scores: the bar's ring, the album's bar). The method runs on the AppKit thread and
 * asks the element for its AXLabel, which JBR answers from the EDT, as it does every attribute VoiceOver reads.
 */
object MacSliderValues {
    private val words = ConcurrentHashMap<String, String>()

    /** The hook is in: a slider named in [set] reads as its words. Tests may set it. */
    @Volatile var active: Boolean = false

    /** The slider named [name] reads as [value] ("7.3", "Not rated"). Any thread. */
    fun set(name: String, value: String) {
        words[name] = value
    }

    /** What VoiceOver gets for the slider named [name]; null: its own reading. */
    fun wordsFor(name: String?): String? = name?.let(words::get)

    /** Adds the method to JBR's slider (macOS only; once). Logs and stays inactive on any failure. */
    @Synchronized
    fun install() {
        if (active || !DesktopOs.isMac) return
        runCatching {
            // JBR's accessibility classes live in libawt_lwawt, loaded with the toolkit.
            java.awt.Toolkit.getDefaultToolkit()
            val cls = objc.getFunction("objc_getClass").invokePointer(arrayOf("SliderAccessibility"))
                ?: error("no SliderAccessibility class")
            val added = objc.getFunction("class_addMethod")
                .invoke(Byte::class.javaObjectType, arrayOf(cls, sel("accessibilityValueDescription"), Imp, "@@:")) as Byte
            check(added.toInt() != 0) { "accessibilityValueDescription already defined" }
            active = true
        }.onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("a11y", "slider value words unavailable: ${it.message}") }
    }

    private val objc by lazy { NativeLibrary.getInstance("objc") }
    private val msgSend: Function by lazy { objc.getFunction("objc_msgSend") }
    private val selCache = ConcurrentHashMap<String, Pointer>()

    private fun sel(name: String): Pointer =
        selCache.getOrPut(name) { objc.getFunction("sel_registerName").invokePointer(arrayOf(name)) }

    private fun nsString(p: Pointer?): String? =
        p?.let { msgSend.invokePointer(arrayOf(it, sel("UTF8String"))) }?.getString(0, "UTF-8")

    private fun nsString(s: String): Pointer? {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val c = Memory(bytes.size + 1L).apply { write(0, bytes, 0, bytes.size); setByte(bytes.size.toLong(), 0) }
        val cls = objc.getFunction("objc_getClass").invokePointer(arrayOf("NSString"))
        // Copied (and autoreleased) by NSString: the buffer may go after.
        return msgSend.invokePointer(arrayOf(cls, sel("stringWithUTF8String:"), c))
    }

    /** `- (NSString *)accessibilityValueDescription` on JBR's slider: called on the AppKit thread. */
    private object Imp : Callback {
        @Suppress("unused") // Called by the Objective-C runtime.
        fun callback(self: Pointer?, @Suppress("UNUSED_PARAMETER") cmd: Pointer?): Pointer? = runCatching {
            val name = nsString(msgSend.invokePointer(arrayOf(self, sel("accessibilityLabel"))))
            wordsFor(name)?.let(::nsString)
        }.getOrNull()
    }
}

/**
 * A slider's increment / decrement for VoiceOver (YOI-140), the only way Compose desktop (1.13) can hand them to JBR.
 *
 * JBR's slider (`SliderAccessibility`) offers AXIncrement / AXDecrement only if the node's AccessibleAction list has
 * actions described "increment" / "decrement", and then performs them as actions 0 and 1 by index. Compose desktop
 * builds that list from five semantics actions in a fixed order — OnClick (always described "click", so AXPress),
 * OnLongClick, Expand, Collapse, Dismiss — each described by its label. So: no OnClick (a slider has no press; VoiceOver's
 * VO-Space does nothing), OnLongClick labelled "increment" first, Dismiss labelled "decrement" second (Dismiss changes no
 * other accessible state; Expand / Collapse would make it read "collapsed"). Desktop only: Android's sliders are
 * Android's own. Tests perform [SliderIncrement] / [SliderDecrement].
 */
fun SemanticsPropertyReceiver.sliderSteps(onStep: (Int) -> Boolean) {
    onLongClick(label = AccessibleAction.INCREMENT) { onStep(+1) }
    dismiss(label = AccessibleAction.DECREMENT) { onStep(-1) }
}

/** The semantics action VoiceOver's increment performs on a [sliderSteps] slider. */
val SliderIncrement = SemanticsActions.OnLongClick

/** The semantics action VoiceOver's decrement performs on a [sliderSteps] slider. */
val SliderDecrement = SemanticsActions.Dismiss
