package com.gpo.yoin.wear.ui.nowplaying

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.LevelIndicator
import androidx.wear.compose.material3.LevelIndicatorDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.shared.wear.WearVolume
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.NowPlayingCard
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.ui.VolumeLevel
import com.gpo.yoin.wear.ui.components.CoverGlow
import com.gpo.yoin.wear.ui.components.InfoChip
import com.gpo.yoin.wear.ui.components.ScoreEmblem
import com.gpo.yoin.wear.ui.components.StatusChip
import com.gpo.yoin.wear.ui.components.outputIcon
import kotlinx.coroutines.delay

/** Callbacks of Now Playing; the crown (volume) is the host's, see [NowPlayingPage]'s `volumeShown`. */
class NowPlayingActions(
    val onTogglePlaying: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onRate: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
)

/**
 * Now Playing on the watch (A′ mock 2 and 4): the output, title and artist, transport, the score emblem
 * (tap → rating mode) and the heart, the progress running round the edge. While the crown turns the volume
 * ([volumeShown]), the page steps back and the volume with its edge arc takes the middle (mock 4).
 */
@Composable
fun NowPlayingPage(
    card: NowPlayingCard,
    status: PhoneStatus,
    notice: WearNotice?,
    volume: VolumeLevel?,
    volumeShown: Boolean,
    actions: NowPlayingActions,
    modifier: Modifier = Modifier,
    nowMs: (() -> Long)? = null,
) {
    val np = card.state
    val connected = status == PhoneStatus.CONNECTED
    val pageAlpha by animateFloatAsState(
        if (volumeShown) 0.1f else 1f,
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "page"
    )
    val volumeAlpha by animateFloatAsState(
        if (volumeShown) 1f else 0f,
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "volume"
    )
    CoverGlow(tint = MaterialTheme.colorScheme.primaryDim, modifier = modifier) {
        ProgressRing(np, nowMs, Modifier.graphicsLayer { alpha = 1f - volumeAlpha })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 14.dp, start = 22.dp, end = 22.dp)
                .graphicsLayer { alpha = pageAlpha },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                if (notice != null || !connected) {
                    StatusChip(status, notice)
                } else {
                    InfoChip(
                        icon = outputIcon(np.outputKind),
                        text = np.outputName ?: stringResource(R.string.wear_output_phone),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = np.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = np.artist.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Transport(np, connected, actions)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                RatingEmblem(np, actions.onRate)
                if (np.canFavorite) Heart(np.favorite, actions.onToggleFavorite)
            }
        }
        if (volume != null) VolumeOverlay(volume, np, Modifier.graphicsLayer { alpha = volumeAlpha })
    }
}

@Composable
private fun Transport(np: WearNowPlaying, connected: Boolean, actions: NowPlayingActions) {
    val side = Modifier.size(44.dp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(
            onClick = actions.onPrevious,
            enabled = connected,
            modifier = side,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) {
            Icon(YoinSymbols.SkipPreviousFilled, stringResource(R.string.wear_cd_previous), Modifier.size(22.dp))
        }
        FilledIconButton(
            onClick = actions.onTogglePlaying,
            enabled = connected,
            modifier = Modifier.size(64.dp),
            shapes = IconButtonDefaults.animatedShapes(),
        ) {
            AnimatedContent(
                targetState = when {
                    np.connecting -> PlayKey.Connecting
                    np.playing -> PlayKey.Pause
                    else -> PlayKey.Play
                },
                transitionSpec = {
                    val enter = scaleIn(spring(stiffness = Spring.StiffnessMedium), initialScale = 0.6f) + fadeIn(spring())
                    enter togetherWith
                        (scaleOut(spring(stiffness = Spring.StiffnessMedium), targetScale = 0.6f) + fadeOut(spring()))
                },
                label = "playKey",
            ) { key ->
                when (key) {
                    PlayKey.Connecting -> CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        colors = ProgressIndicatorDefaults.colors(indicatorColor = MaterialTheme.colorScheme.onPrimary),
                        strokeWidth = 3.dp,
                    )
                    PlayKey.Pause -> Icon(
                        YoinSymbols.PauseFilled,
                        stringResource(R.string.wear_cd_pause),
                        Modifier.size(32.dp)
                    )
                    PlayKey.Play -> Icon(
                        YoinSymbols.PlayFilled,
                        stringResource(R.string.wear_cd_play),
                        Modifier.size(32.dp)
                    )
                }
            }
        }
        FilledTonalIconButton(
            onClick = actions.onNext,
            enabled = connected,
            modifier = side,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
        ) {
            Icon(YoinSymbols.SkipNextFilled, stringResource(R.string.wear_cd_next), Modifier.size(22.dp))
        }
    }
}

private enum class PlayKey { Connecting, Play, Pause }

@Composable
private fun RatingEmblem(np: WearNowPlaying, onRate: () -> Unit) {
    val tenths = WearRatingSteps.tenthsOf(np.rating)
    val description = if (tenths < 0) {
        stringResource(R.string.wear_cd_unrated)
    } else {
        stringResource(R.string.wear_cd_rating, WearRatingSteps.label(tenths))
    }
    ScoreEmblem(
        tenths = tenths,
        size = 46.dp,
        fontSize = 15.sp,
        modifier = Modifier
            .graphicsLayer { alpha = if (np.canRate) 1f else 0.38f }
            .clickable(enabled = np.canRate, onClick = onRate)
            .semantics { contentDescription = description },
    )
}

@Composable
private fun Heart(favorite: Boolean, onToggle: () -> Unit) {
    val scale by animateFloatAsState(
        if (favorite) 1f else 0.92f,
        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "heart"
    )
    FilledTonalIconButton(
        onClick = onToggle,
        modifier = Modifier.size(44.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (favorite) {
                MaterialTheme.colorScheme.tertiary
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
        ),
    ) {
        Icon(
            imageVector = if (favorite) YoinSymbols.FavoriteFilled else YoinSymbols.Favorite,
            contentDescription = stringResource(
                if (favorite) R.string.wear_cd_remove_favorite else R.string.wear_cd_add_favorite
            ),
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )
    }
}

/**
 * The song's progress round the screen's edge, run by the watch from the phone's last snapshot
 * ([WearClock]): one tick a second, only while playing and the app is resumed (never in ambient or behind
 * another app), smoothed between ticks; a jump (seek, new song) springs instead.
 */
@Composable
private fun ProgressRing(np: WearNowPlaying, nowMs: (() -> Long)?, modifier: Modifier = Modifier) {
    val clock = nowMs ?: System::currentTimeMillis
    var now by remember { mutableLongStateOf(clock()) }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(np, lifecycle) {
        now = clock()
        if (!np.playing || np.connecting || nowMs != null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = clock()
                delay(TICK_MS)
            }
        }
    }
    val target = WearClock.progressAt(np, now)
    // The clock running on glides a second at a time; anything else (a seek, a new song) springs.
    val previous = remember { FloatArray(1) { target } }
    val running = np.playing && target >= previous[0] && target - previous[0] < RUNNING_STEP
    SideEffect { previous[0] = target }
    val progress by animateFloatAsState(
        targetValue = target,
        animationSpec = if (running) {
            tween(
                TICK_MS.toInt(),
                easing = LinearEasing
            )
        } else {
            spring(stiffness = Spring.StiffnessLow)
        },
        label = "progress",
    )
    CircularProgressIndicator(
        progress = { progress },
        modifier = modifier
            .fillMaxSize()
            .padding(2.dp),
        strokeWidth = 5.dp,
        colors = ProgressIndicatorDefaults.colors(
            indicatorColor = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
        ),
    )
}

private const val TICK_MS = 1_000L
private const val RUNNING_STEP = 0.05f

/** The crown's volume (mock 4): the number in the middle, the output under it, the level on the edge. */
@Composable
private fun VolumeOverlay(volume: VolumeLevel, np: WearNowPlaying, modifier: Modifier = Modifier) {
    val percent = WearVolume.percent(volume.level, volume.max)
    val fraction by animateFloatAsState(
        WearVolume.fraction(volume.level, volume.max),
        spring(stiffness = Spring.StiffnessMedium),
        label = "level",
    )
    val description = stringResource(R.string.wear_volume_cd, percent)
    Box(modifier.fillMaxSize().semantics { contentDescription = description }) {
        LevelIndicator(
            value = { fraction },
            modifier = Modifier.fillMaxSize(),
            colors = LevelIndicatorDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primary),
        )
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = if (volume.level == 0) YoinSymbols.VolumeMute else YoinSymbols.VolumeUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = percent.toString(),
                style = MaterialTheme.typography.numeralMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = np.outputName ?: stringResource(R.string.wear_output_phone),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
