package com.gpo.yoin.ui.experience

import androidx.compose.runtime.Composable

/**
 * The touches Yoin can answer with a vibration, by what happened. Android plays them (`AndroidYoinHaptics`, where each
 * is described); a platform without a vibrator keeps these silent defaults, so shared components call them as they are.
 */
interface YoinHaptics {
    fun performPluck(opening: Boolean = true) = Unit
    fun performTensorTap() = Unit
    fun performTensorLand() = Unit
    fun performTensorWave() = Unit
    fun performClick() = Unit
    fun performTick() = Unit
    fun performConfirm() = Unit
    fun performReject() = Unit
    fun performLongPress() = Unit
    fun performContextClick() = Unit
    fun performLightTick() = Unit
    fun performDragStart() = Unit
    fun performSegmentTick() = Unit
    fun performFrequentTick() = Unit
    fun performThreshold() = Unit
    fun performToggle(on: Boolean) = Unit
}

/** The haptics of the window this is composed in. Silent on the desktop. */
@Composable
expect fun rememberYoinHaptics(): YoinHaptics
