package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/** When a [desktopClickable] acts (YOI-61, AppKit's split). */
enum class ClickFire {
    /** On mouse-down: selection and navigation (rows, cards, the rail, tabs, chips, popover toggles). */
    Press,

    /** On mouse-up inside the control (it still shows the press at once): commits — play / pause, next, dialog buttons. */
    Release,
}

/** What one press does, by its click count ([desktopClickable]). */
enum class ClickAction { CLICK, DOUBLE, NONE }

/**
 * Click 1 is always [ClickAction.CLICK] — never held back to see whether a second click follows (Compose's
 * `combinedClickable` waits 300 ms for that). With a double-click action the second click of a run is
 * [ClickAction.DOUBLE] and further clicks do nothing; without one every click is a click (Next pressed twice skips twice).
 */
fun clickActionFor(clicks: Int, hasDoubleClick: Boolean): ClickAction = when {
    !hasDoubleClick || clicks <= 1 -> ClickAction.CLICK
    clicks == 2 -> ClickAction.DOUBLE
    else -> ClickAction.NONE
}

/**
 * Counts a run of clicks when the press has no AWT event to read macOS's own count from (UI tests, synthetic input):
 * a press within [timeoutMs] and [slopPx] of the last one continues the run.
 */
class ClickCounter {
    private var lastUptime = Long.MIN_VALUE
    private var lastPosition = Offset.Zero
    private var count = 0

    fun next(uptimeMs: Long, position: Offset, timeoutMs: Long, slopPx: Float): Int {
        val continues = lastUptime != Long.MIN_VALUE && uptimeMs - lastUptime in 0..timeoutMs &&
            (position - lastPosition).getDistance() <= slopPx
        count = if (continues) count + 1 else 1
        lastUptime = uptimeMs
        lastPosition = position
        return count
    }
}

/**
 * The desktop's click (YOI-61), in place of `clickable` / `combinedClickable`: it acts on [ClickFire.Press] (default) or
 * [ClickFire.Release], and a double-click ([onDoubleClick]) is told apart by macOS's click count
 * (`MouseEvent.getClickCount`, the user's own double-click speed) so the first click is never delayed. Built in: the
 * hand cursor ([hand]), the press and hover state layer ([indication], the theme's [LocalIndication] — the desktop's
 * instant 8 % / 12 % tint; pass null where the control draws its own), Tab focus with the keyboard ring on [focusShape],
 * Return / Space to click, and the semantics (a [role], VoiceOver's click). The primary button only: a right-click or
 * a control-click is left to [contextMenu].
 */
@Composable
fun Modifier.desktopClickable(
    enabled: Boolean = true,
    fire: ClickFire = ClickFire.Press,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    interactionSource: MutableInteractionSource? = null,
    indication: Indication? = LocalIndication.current,
    focusShape: Shape? = null,
    hand: Boolean = true,
    onDoubleClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val click by rememberUpdatedState(onClick)
    val double by rememberUpdatedState(onDoubleClick)
    val counter = remember { ClickCounter() }
    val hasDouble = onDoubleClick != null
    return this
        .then(if (enabled && hand) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
        .then(if (focusShape != null) Modifier.focusRing(focusShape) else Modifier)
        // One accessible control, named by what it holds (as `clickable`: the glyph's description names the key).
        .semantics(mergeDescendants = true) {
            role?.let { this.role = it }
            onClick(onClickLabel) {
                if (enabled) click()
                enabled
            }
            if (!enabled) disabled()
        }
        .onKeyEvent { e ->
            if (enabled && e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter || e.key == Key.Spacebar)) {
                click()
                true
            } else {
                false
            }
        }
        .focusable(enabled, source)
        .hoverable(source, enabled)
        .indication(source, indication)
        .pointerInput(enabled, fire, hasDouble) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                val event = currentEvent
                // A right-click (or control-click: macOS's secondary click) belongs to the context menu.
                if (down.type == PointerType.Mouse && (!event.buttons.isPrimaryPressed || event.keyboardModifiers.isCtrlPressed)) {
                    return@awaitEachGesture
                }
                down.consume()
                val counted = counter.next(down.uptimeMillis, down.position, viewConfiguration.doubleTapTimeoutMillis, viewConfiguration.touchSlop)
                val clicks = event.awtEventOrNull?.clickCount?.takeIf { it > 0 } ?: counted
                fun act() {
                    when (clickActionFor(clicks, hasDouble)) {
                        ClickAction.CLICK -> click()
                        ClickAction.DOUBLE -> double?.invoke()
                        ClickAction.NONE -> Unit
                    }
                }
                val press = PressInteraction.Press(down.position)
                source.tryEmit(press)
                var ended = false
                try {
                    if (fire == ClickFire.Press) act()
                    val up = waitForUpOrCancellation()
                    ended = true
                    if (up != null) {
                        up.consume()
                        source.tryEmit(PressInteraction.Release(press))
                        if (fire == ClickFire.Release) act()
                    } else {
                        source.tryEmit(PressInteraction.Cancel(press))
                    }
                } finally {
                    if (!ended) source.tryEmit(PressInteraction.Cancel(press))
                }
            }
        }
}

/**
 * The hand cursor for a Material control (Button, TextButton, Switch… — YOI-61 phase 2): Yoin's own keys get it from
 * [desktopClickable]; Material's draw their own press and hover, so they only need the cursor. A disabled control
 * keeps the arrow. Menu rows keep the arrow too (the macOS convention).
 */
fun Modifier.handCursor(enabled: Boolean = true): Modifier = if (enabled) this.pointerHoverIcon(PointerIcon.Hand) else this
