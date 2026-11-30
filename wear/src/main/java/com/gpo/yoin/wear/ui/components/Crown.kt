package com.gpo.yoin.wear.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewConfiguration
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.truncate

/**
 * Turns rotary input into whole steps: a bezel (or the emulator's rotary control) sends one scroll unit per
 * click, which is one step; a continuous crown sends fractions, summed until they make a step. The unit is
 * the platform's scroll factor, so the feel follows the device's own lists.
 *
 * Tuned on the emulator only: [CROWN_UNITS_PER_STEP] needs a real Pixel Watch crown (docs/wear.md).
 */
class CrownSteps(private val unitPx: Float) {
    private var carry = 0f

    /** Whole steps in [pixels] (positive = clockwise / up); the remainder waits for the next event. */
    fun steps(pixels: Float): Int {
        val units = pixels / unitPx
        val discrete = abs(units) >= 1f && abs(units - units.roundToInt()) < 0.01f
        if (discrete) {
            carry = 0f
            return units.roundToInt()
        }
        carry += units / CROWN_UNITS_PER_STEP
        val whole = truncate(carry)
        carry -= whole
        return whole.toInt()
    }

    companion object {
        const val CROWN_UNITS_PER_STEP = 0.5f
    }
}

/**
 * The crown for this screen: focus (re-requested whenever the screen is resumed, so coming back from the
 * rating screen gives it back) and every turn as whole steps, each with a tick.
 */
@Composable
fun Modifier.crownSteps(focusRequester: FocusRequester, onSteps: (Int) -> Unit): Modifier {
    val view = LocalView.current
    return crownInput(focusRequester) { _, steps ->
        if (steps != 0) {
            view.stepTick()
            onSteps(steps)
        }
    }
}

/**
 * The crown for a screen that uses it in more than one way (Home: volume on the player, the list's scroll on
 * the Library page): every turn as raw pixels and as whole [CrownSteps]. Focus as [crownSteps].
 */
@Composable
fun Modifier.crownInput(focusRequester: FocusRequester, onTurn: (pixels: Float, steps: Int) -> Unit): Modifier {
    val context = LocalContext.current
    val crown = remember(context) { CrownSteps(ViewConfiguration.get(context).scaledVerticalScrollFactor) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(focusRequester, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { runCatching { focusRequester.requestFocus() } }
    }
    return this
        .onRotaryScrollEvent { event ->
            onTurn(event.verticalScrollPixels, crown.steps(event.verticalScrollPixels))
            true
        }
        .focusRequester(focusRequester)
        .focusable()
}

/** One detent's tick. */
fun View.stepTick() {
    val feedback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
    } else {
        HapticFeedbackConstants.CLOCK_TICK
    }
    performHapticFeedback(feedback)
}
