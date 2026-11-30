package com.gpo.yoin.wear.ui.rating

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LevelIndicator
import androidx.wear.compose.material3.LevelIndicatorDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.ui.components.CoverGlow
import com.gpo.yoin.wear.ui.components.ScoreEmblem
import com.gpo.yoin.wear.ui.components.crownSteps
import kotlinx.coroutines.delay

/**
 * Rating mode (A′ mock 3), entered by tapping the score emblem: the whole screen is the score, the crown moves
 * it by 0.1 ([WearRatingSteps]; below 0.0 is "not rated"), and 「完成」 — or [IDLE_SAVE_MS] without a turn —
 * keeps it and gives the crown back to the volume. Back (swipe) leaves without saving.
 */
@Composable
fun RatingScreen(
    title: String,
    initialTenths: Int,
    onDone: (tenths: Int) -> Unit,
    modifier: Modifier = Modifier,
    crownEnabled: Boolean = true,
) {
    var tenths by rememberSaveable { mutableIntStateOf(initialTenths) }
    var turns by rememberSaveable { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    // The idle save counts from the last turn; before the first one the screen waits for the user.
    LaunchedEffect(turns) {
        if (turns == 0) return@LaunchedEffect
        delay(IDLE_SAVE_MS)
        onDone(tenths)
    }
    val bump = remember { Animatable(1f) }
    LaunchedEffect(tenths) {
        if (turns == 0) return@LaunchedEffect
        bump.snapTo(1.06f)
        bump.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
    }
    val level by animateFloatAsState(
        (tenths.coerceAtLeast(0)) / WearRatingSteps.MAX.toFloat(),
        spring(stiffness = Spring.StiffnessMedium),
        label = "ratingLevel",
    )
    val base = if (crownEnabled) {
        modifier.crownSteps(focus) { steps ->
            tenths = WearRatingSteps.step(tenths, steps)
            turns++
        }
    } else {
        modifier
    }
    CoverGlow(tint = MaterialTheme.colorScheme.tertiaryDim, modifier = base) {
        LevelIndicator(
            value = { level },
            modifier = Modifier.fillMaxSize(),
            colors = LevelIndicatorDefaults.colors(indicatorColor = MaterialTheme.colorScheme.tertiary),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 28.dp, start = 28.dp, end = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            ScoreEmblem(
                tenths = tenths,
                size = 96.dp,
                fontSize = 36.sp,
                turn = tenths.coerceAtLeast(0) * TURN_PER_TENTH,
                modifier = Modifier.graphicsLayer {
                    scaleX = bump.value
                    scaleY = bump.value
                },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(if (tenths < 0) R.string.wear_rating_hint_unrated else R.string.wear_rating_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            EdgeButton(
                onClick = { onDone(tenths) },
                buttonSize = EdgeButtonSize.ExtraSmall,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary,
                    contentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            ) {
                Icon(YoinSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.wear_rating_done))
            }
        }
    }
}

/** Three seconds without a turn saves (owner, A′). */
const val IDLE_SAVE_MS = 3_000L

/** The cookie turns with the score: a full turn over the scale's hundred steps' worth of 2°. */
private const val TURN_PER_TENTH = 2f
