package com.gpo.yoin.wear.ui.place

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WatchReadiness
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.ui.components.outputIcon

/**
 * P2 「在哪里播放」 (docs/wear.md), opened from the player's location key: the phone or the watch, the one in use
 * checked. Picking the other one while a song plays moves it there (same song, same moment); otherwise it's where
 * the next start plays. With the watch in use, 「耳机与扬声器」 opens the system output switcher.
 */
@Composable
fun PlaceScreen(
    state: WearUiState,
    onChoose: (WearPlace) -> Unit,
    onChooseOutput: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberTransformingLazyColumnState()
    val current = if (state.nowPlaying != null) state.playingOn else state.nextPlace
    val np = state.nowPlaying?.state
    ScreenScaffold(scrollState = listState, modifier = modifier) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item { ListHeader { Text(stringResource(R.string.wear_place_title)) } }
            item {
                val phoneLine = when {
                    current == WearPlace.PHONE && state.nowPlaying != null -> stringResource(R.string.wear_place_here)
                    state.status != PhoneStatus.CONNECTED -> stringResource(R.string.wear_status_disconnected)
                    else -> null
                }
                PlaceButton(
                    label = stringResource(R.string.wear_play_on_phone),
                    secondary = phoneLine,
                    icon = { Icon(YoinSymbols.Smartphone, contentDescription = null) },
                    selected = current == WearPlace.PHONE,
                    enabled = state.connected || current == WearPlace.PHONE,
                    onClick = { onChoose(WearPlace.PHONE) },
                )
            }
            item {
                val watchLine = when (state.readiness) {
                    WatchReadiness.OFFLINE -> stringResource(R.string.wear_place_offline)
                    WatchReadiness.NEEDS_PHONE -> stringResource(R.string.wear_place_needs_phone)
                    else -> state.headsetName ?: if (state.headsetConnected) {
                        null
                    } else {
                        stringResource(R.string.wear_place_no_headphones)
                    }
                }
                PlaceButton(
                    label = stringResource(R.string.wear_play_on_watch),
                    secondary = watchLine,
                    icon = {
                        Icon(
                            if (state.headsetConnected) YoinSymbols.Headphones else YoinSymbols.Speaker,
                            contentDescription = null,
                        )
                    },
                    selected = current == WearPlace.WATCH,
                    enabled = state.readiness != WatchReadiness.UNSUPPORTED && !state.starting,
                    onClick = { onChoose(WearPlace.WATCH) },
                )
            }
            if (current == WearPlace.WATCH) {
                item {
                    Button(
                        onClick = onChooseOutput,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        icon = {
                            Icon(
                                np?.let { outputIcon(it.outputKind) } ?: YoinSymbols.Headphones,
                                contentDescription = null,
                            )
                        },
                        label = { Text(stringResource(R.string.wear_place_output), maxLines = 2) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaceButton(
    label: String,
    secondary: String?,
    icon: @Composable BoxScope.() -> Unit,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Button(
        // The place in use stays lit (where you are); tapping it again changes nothing.
        onClick = { if (!selected) onClick() },
        enabled = enabled || selected,
        modifier = Modifier.fillMaxWidth(),
        colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
        icon = icon,
        secondaryLabel = secondary?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (selected) Icon(YoinSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp))
        },
    )
}

/**
 * P2: the watch was asked to play with no headphones connected (Google's Wear media guidelines: don't play
 * music on the watch speaker unless the user chooses it, and don't show an error — offer the way to connect).
 * 「连接耳机」 opens the system output switcher (Bluetooth settings where there is none); the song starts by
 * itself once headphones connect, and this screen closes. 「在手机上播放」 moves it to the phone; the speaker is
 * the quiet last choice.
 */
@Composable
fun HeadsetScreen(
    phoneReachable: Boolean,
    onConnect: () -> Unit,
    onPlayOnPhone: () -> Unit,
    onUseSpeaker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState, modifier = modifier) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        YoinSymbols.Headphones,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                    Text(
                        text = stringResource(R.string.wear_headset_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.wear_headset_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            item {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth(),
                    icon = { Icon(YoinSymbols.Headphones, contentDescription = null) },
                    label = { Text(stringResource(R.string.wear_headset_connect), maxLines = 2) },
                )
            }
            item {
                Button(
                    onClick = onPlayOnPhone,
                    enabled = phoneReachable,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    icon = { Icon(YoinSymbols.Smartphone, contentDescription = null) },
                    label = { Text(stringResource(R.string.wear_play_on_phone), maxLines = 2) },
                )
            }
            item {
                Button(
                    onClick = onUseSpeaker,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.childButtonColors(),
                    icon = { Icon(YoinSymbols.Speaker, contentDescription = null) },
                    label = { Text(stringResource(R.string.wear_headset_speaker), maxLines = 2) },
                )
            }
        }
    }
}
