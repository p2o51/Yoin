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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButton
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.LevelIndicator
import androidx.wear.compose.material3.LevelIndicatorDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearClock
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearVolume
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.NowPlayingCard
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WatchUi
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.ui.VolumeLevel
import com.gpo.yoin.wear.ui.components.CoverBackdrop
import com.gpo.yoin.wear.ui.components.ProblemChip
import com.gpo.yoin.wear.ui.components.StatusChip
import com.gpo.yoin.wear.ui.components.outputIcon
import kotlinx.coroutines.delay

/** Callbacks of the playback page; the crown (volume) is the host's, see [NowPlayingPage]'s `volumeShown`. */
class NowPlayingActions(
    val onTogglePlaying: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onRate: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    /** The output key: shows the volume (the crown turns it). */
    val onShowVolume: () -> Unit = {},
    /** P2: the location key (Subsonic accounts): 「在哪里播放」. */
    val onChoosePlace: () -> Unit = {},
)

/** P2: where the page's song plays, for the location key and the watch's own problems. */
data class PlaceInfo(val playingOn: WearPlace, val canChoose: Boolean, val watch: WatchUi?)

/**
 * The playback page (the middle of Home, where the app opens): laid out like Spotify's watch player — the
 * cover full-bleed and dimmed, title and artist on top, previous / play-pause / next across the middle, the
 * output (volume) and the heart under them, the progress round the edge. The score and notes are on the page
 * above. While the crown turns the volume ([volumeShown]), the page steps back and the volume takes the middle.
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
    place: PlaceInfo = PlaceInfo(WearPlace.PHONE, canChoose = false, watch = null),
) {
    val np = card.state
    val onWatch = place.playingOn == WearPlace.WATCH
    // The watch's own song answers the watch's controls, phone or no phone.
    val connected = status == PhoneStatus.CONNECTED || onWatch
    val problem = place.watch?.problem?.takeIf { onWatch }
    val pageAlpha by animateFloatAsState(
        if (volumeShown) 0.1f else 1f,
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "page",
    )
    val volumeAlpha by animateFloatAsState(
        if (volumeShown) 1f else 0f,
        spring(stiffness = Spring.StiffnessMediumLow),
        label = "volume",
    )
    CoverBackdrop(card.cover, modifier) {
        ProgressRing(np, nowMs, Modifier.graphicsLayer { alpha = 1f - volumeAlpha })
        // The play key sits on the dial's centre: the title above and the keys below get bands of equal height.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 26.dp)
                .graphicsLayer { alpha = pageAlpha },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                modifier = Modifier.height(SideBand),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
            val line = when {
                notice != null || !connected -> StatusLine.Status
                problem != null -> StatusLine.Problem
                else -> StatusLine.Title
            }
            AnimatedContent(line, label = "status") { shown ->
                Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                    if (shown == StatusLine.Status) {
                        StatusChip(status, notice)
                    } else if (shown == StatusLine.Problem && problem != null) {
                        ProblemChip(problem)
                    } else {
                        Text(
                            text = np.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Text(
                text = np.artist.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            }
            Spacer(Modifier.height(6.dp))
            Transport(np, connected, actions)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.height(SideBand), contentAlignment = Alignment.TopCenter) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (place.canChoose) PlaceKey(np, onWatch, actions.onChoosePlace) else OutputKey(np, actions.onShowVolume)
                    if (np.canFavorite) Heart(np.favorite, actions.onToggleFavorite)
                }
            }
        }
        if (volume != null) VolumeOverlay(volume, np, onWatch, Modifier.graphicsLayer { alpha = volumeAlpha })
    }
}

@Composable
private fun Transport(np: WearNowPlaying, connected: Boolean, actions: NowPlayingActions) {
    // Previous / next as bare glyphs on the cover (Spotify's), the play key a light disc in the middle.
    val bare = IconButtonDefaults.iconButtonColors(contentColor = Color.White)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.onPrevious, enabled = connected, modifier = Modifier.size(52.dp), colors = bare) {
            Icon(YoinSymbols.SkipPreviousFilled, stringResource(R.string.wear_cd_previous), Modifier.size(34.dp))
        }
        FilledIconButton(
            onClick = actions.onTogglePlaying,
            enabled = connected,
            modifier = Modifier.size(68.dp),
            shapes = IconButtonDefaults.animatedShapes(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = Color.White.copy(alpha = 0.92f),
                contentColor = Color.Black,
            ),
        ) {
            AnimatedContent(
                targetState = when {
                    np.connecting -> PlayKey.Connecting
                    np.playing -> PlayKey.Pause
                    else -> PlayKey.Play
                },
                transitionSpec = {
                    val pop = spring<Float>(stiffness = Spring.StiffnessMedium)
                    val enter = scaleIn(pop, initialScale = 0.6f) + fadeIn(spring())
                    enter togetherWith
                        (scaleOut(pop, targetScale = 0.6f) + fadeOut(spring()))
                },
                label = "playKey",
            ) { key ->
                when (key) {
                    PlayKey.Connecting -> CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        colors = ProgressIndicatorDefaults.colors(indicatorColor = Color.Black),
                        strokeWidth = 3.dp,
                    )
                    PlayKey.Pause -> Icon(
                        YoinSymbols.PauseFilled,
                        stringResource(R.string.wear_cd_pause),
                        Modifier.size(34.dp)
                    )
                    PlayKey.Play -> Icon(
                        YoinSymbols.PlayFilled,
                        stringResource(R.string.wear_cd_play),
                        Modifier.size(34.dp)
                    )
                }
            }
        }
        IconButton(onClick = actions.onNext, enabled = connected, modifier = Modifier.size(52.dp), colors = bare) {
            Icon(YoinSymbols.SkipNextFilled, stringResource(R.string.wear_cd_next), Modifier.size(34.dp))
        }
    }
}

private enum class PlayKey { Connecting, Play, Pause }

private enum class StatusLine { Title, Status, Problem }

/**
 * P2's location key (a Subsonic account, so the song can play on either): where the sound is — the phone's
 * output, or the watch's headphones / speaker — with 「手机」 / 「手表」 under the icon's meaning; tap for 「在哪里播放」.
 */
@Composable
private fun PlaceKey(np: WearNowPlaying, onWatch: Boolean, onClick: () -> Unit) {
    val where = stringResource(if (onWatch) R.string.wear_place_watch_short else R.string.wear_place_phone_short)
    val description = stringResource(R.string.wear_cd_place, where)
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier
            .height(40.dp)
            .semantics { contentDescription = description },
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = Color.White.copy(alpha = 0.16f),
            contentColor = Color.White,
        ),
    ) {
        Icon(outputIcon(np.outputKind), contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(where, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Where the phone plays (headphones, speaker, the phone): tap for the volume, the crown turns it. */
@Composable
private fun OutputKey(np: WearNowPlaying, onShowVolume: () -> Unit) {
    FilledTonalIconButton(
        onClick = onShowVolume,
        modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = Color.White.copy(alpha = 0.16f),
            contentColor = Color.White,
        ),
    ) {
        Icon(outputIcon(np.outputKind), stringResource(R.string.wear_cd_output), Modifier.size(20.dp))
    }
}

@Composable
private fun Heart(favorite: Boolean, onToggle: () -> Unit) {
    val scale by animateFloatAsState(
        if (favorite) 1f else 0.92f,
        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "heart",
    )
    FilledTonalIconButton(
        onClick = onToggle,
        modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = if (favorite) MaterialTheme.colorScheme.tertiary else Color.White.copy(alpha = 0.16f),
            contentColor = if (favorite) MaterialTheme.colorScheme.onTertiary else Color.White,
        ),
    ) {
        Icon(
            imageVector = if (favorite) YoinSymbols.FavoriteFilled else YoinSymbols.Favorite,
            contentDescription = stringResource(
                if (favorite) R.string.wear_cd_remove_favorite else R.string.wear_cd_add_favorite
            ),
            modifier = Modifier
                .size(20.dp)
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
private fun VolumeOverlay(volume: VolumeLevel, np: WearNowPlaying, onWatch: Boolean, modifier: Modifier = Modifier) {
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
                text = np.outputName
                    ?: stringResource(if (onWatch) R.string.wear_output_watch_speaker else R.string.wear_output_phone),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The height of the title band above the transport and the keys band below it (equal, so the play key is centred). */
private val SideBand = 52.dp
