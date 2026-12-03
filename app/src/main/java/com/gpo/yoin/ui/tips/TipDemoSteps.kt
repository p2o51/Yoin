package com.gpo.yoin.ui.tips

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * A tip that teaches several things at once (a redone page, a feature with more than one way in) acts them out
 * one after another on its phone, and says each under it: the step's dot, then its one short line. The script
 * moves [step] on as it goes; the line cross-fades and the dots follow. The tip's own title and line still say
 * the whole; these lines are the demo's captions (decorative to TalkBack, as the phone is).
 */
@Composable
internal fun DemoSteps(
    step: Int,
    @StringRes lines: List<Int>,
    modifier: Modifier = Modifier,
    phone: @Composable () -> Unit,
) {
    val shown = step.coerceIn(0, lines.lastIndex)
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        phone()
        Spacer(modifier = Modifier.height(14.dp))
        StepDots(count = lines.size, current = shown)
        Spacer(modifier = Modifier.height(8.dp))
        AnimatedContent(
            targetState = shown,
            transitionSpec = {
                YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(YoinMotionRole.Standard)
            },
            label = "demoStepLine",
            modifier = Modifier
                .widthIn(max = StepLineMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) { index ->
            Text(
                text = stringResource(lines[index]),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                // Always two lines' room, so the phone above never moves as the line changes.
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** One dot per step; the current one stretches into a short pill in the primary colour. */
@Composable
private fun StepDots(count: Int, current: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { index ->
            val on = index == current
            val width by animateDpAsState(
                targetValue = if (on) StepDotOnWidth else StepDotSize,
                animationSpec = YoinMotion.spatialSpring(),
                label = "stepDotWidth",
            )
            val color by animateColorAsState(
                targetValue = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                animationSpec = YoinMotion.defaultEffectsSpec(),
                label = "stepDotColor",
            )
            Box(modifier = Modifier.size(width = width, height = StepDotSize).background(color, CircleShape))
        }
    }
}

private val StepDotSize = 6.dp
private val StepDotOnWidth = 18.dp
private val StepLineMaxWidth = 340.dp
