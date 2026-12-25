package com.gpo.yoin.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The motion shared components run on, by what moves. Each app still has its own motion file (Android `Motion.kt`, the
 * desktop's `YoinShapesMotion.kt`) and hands the specs in here; once Android's files move to :ui:core this stays only
 * for what the desktop does differently on purpose.
 */
interface YoinMotionSpecs {
    /** Colour and alpha. */
    @Composable
    fun <T> effects(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultEffectsSpec()

    /** A shape turning into another under a press. */
    @Composable
    fun <T> shapeMorph(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastSpatialSpec()

    /** The playhead between two of the player's reports: it keeps pace with the song, so it is linear, not a spring. */
    fun playhead(): FiniteAnimationSpec<Float> =
        // motion-allow: an even sweep at the song's own pace
        tween(durationMillis = 300, easing = LinearEasing)
}

private object ThemeMotionSpecs : YoinMotionSpecs

/** The app's motion, provided by its theme. */
val LocalYoinMotionSpecs = staticCompositionLocalOf<YoinMotionSpecs> { ThemeMotionSpecs }
