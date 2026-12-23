@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.ui.addpanel.AddSprings
import com.gpo.yoin.ui.addpanel.addPanelColors
import com.gpo.yoin.ui.addpanel.mix
import com.gpo.yoin.ui.addpanel.ramp
import com.gpo.yoin.ui.landing.MascotFigure
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val MascotWidth = 88.dp

/** Its lines, in the order they come; the first whenever it is hard to hear. */
private val Sayings = listOf(R.string.inbox_listen_say_closer, R.string.inbox_listen_say_familiar, R.string.inbox_listen_say_almost)
private const val FirstSayingMs = 1_500L
private const val SayingMs = 2_100L
private const val BetweenSayingsMs = 1_800L

/** How loud it has to be, on average, not to be asked closer. */
private const val Audible = .3f

/**
 * The mascot listening along at the screen's own bottom corner, outside the panel: it puts its head in, leans toward the
 * music, its fins going with what is heard ([visuals]), and says something short now and then. [quiet]: hard to hear.
 * It is company, not information: TalkBack, whose voice the microphone would hear, passes it by.
 */
@Composable
internal fun BoxScope.InboxCornerMascot(listening: Boolean, matching: Boolean, visuals: RecognizeVisuals, quiet: Boolean, reduced: Boolean) {
    val up = remember { Animatable(0f) }
    val near = remember { Animatable(0f) }
    val speech = remember { Animatable(0f) }
    var line by remember { mutableStateOf(Sayings.first()) }
    var time by remember { mutableFloatStateOf(0f) }
    val quietNow by rememberUpdatedState(quiet)
    val here = listening || matching
    LaunchedEffect(here, reduced) {
        if (here) delay(220)
        if (reduced) up.snapTo(if (here) 1f else 0f) else up.animateTo(if (here) 1f else 0f, AddSprings.move())
    }
    LaunchedEffect(here, reduced) {
        if (!here || reduced) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (isActive) {
            val now = withFrameNanos { it }
            time += ((now - last) / 1e9f).coerceIn(0f, .05f)
            last = now
        }
    }
    LaunchedEffect(here) {
        suspend fun say(value: Animatable<Float, *>, target: Float, slow: Boolean = false) {
            if (reduced) value.snapTo(target) else value.animateTo(target, if (slow) AddSprings.slow() else AddSprings.fast())
        }
        if (!here) {
            launch { say(near, 0f, slow = true) }
            say(speech, 0f)
            return@LaunchedEffect
        }
        delay(FirstSayingMs)
        var next = 1
        while (isActive) {
            val far = quietNow || visuals.haloLevel.value < Audible
            line = if (far) Sayings[0] else Sayings[next].also { next = if (next == Sayings.lastIndex) 1 else next + 1 }
            launch { say(near, if (far) 1f else .4f, slow = true) }
            launch { say(speech, 1f) }
            delay(SayingMs)
            launch { say(near, 0f, slow = true) }
            say(speech, 0f)
            delay(BetweenSayingsMs)
        }
    }
    if (up.value < .01f && !here) return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val side = if (rtl) -1f else 1f
    // Above the navigation bar where that one takes taps of its own.
    val bar = WindowInsets.tappableElement
    val colors = addPanelColors()
    val scheme = MaterialTheme.colorScheme
    fun level() = visuals.haloLevel.value.coerceIn(0f, 1f)
    fun found() = visuals.gather.value.coerceIn(0f, 1f)
    MascotFigure(
        pink = { (14f + 6f * sin(time * 1.7f) + 20f * level() + 24f * found()).coerceIn(0f, 38f) },
        violet = { (-2f + 4f * level()).coerceIn(-6f, 4f) },
        navy = { (-6f - 16f * level() - 22f * found()).coerceIn(-28f, 0f) },
        modifier = Modifier.align(Alignment.BottomStart).width(MascotWidth).graphicsLayer {
            // Its middle, from the corner.
            val p = up.value
            val x = mix(-60f, 42f + 3f * near.value, p) - 44f
            val y = mix(64f, -17f - 2f * level(), p) + size.height / density / 2f
            translationX = side * x * density
            translationY = y * density - bar.getBottom(this)
            rotationZ = side * mix(64f, 20f + 5f * near.value + 2.5f * sin(time * 1.3f) + 3f * level(), p)
            transformOrigin = TransformOrigin(.5f, 500f / 1040f)
            scaleX = 1f + .03f * level()
            scaleY = 1f - .04f * level() + .02f * sin(time * 2f)
        },
    )
    Text(
        stringResource(line),
        style = MaterialTheme.typography.labelLarge,
        color = if (colors.dark) scheme.onPrimaryContainer else scheme.onSurface,
        modifier = Modifier
            .align(Alignment.BottomStart)
            .graphicsLayer {
                translationX = side * (98f + 3f * near.value) * density
                translationY = (-20f - 2f * level()) * density - bar.getBottom(this)
                transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 1f)
                scaleX = speech.value.coerceAtLeast(0f)
                scaleY = scaleX
                alpha = ramp(0f, .2f, speech.value)
            }
            .background(
                if (colors.dark) scheme.primaryContainer else scheme.surfaceContainerLowest,
                RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 6.dp),
            )
            .widthIn(max = 240.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clearAndSetSemantics {},
    )
}
