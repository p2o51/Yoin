package com.gpo.yoin.wear.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.ContinueCard
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.ui.components.CoverBackdrop
import com.gpo.yoin.wear.ui.components.CoverGlow
import com.gpo.yoin.wear.ui.components.PlaceToggle
import com.gpo.yoin.wear.ui.components.StatusChip

/**
 * Continue playing — the playback page when the phone has nothing loaded (A′'s 接着听, now 继续播放), drawn
 * like Spotify's idle player: the album or playlist's cover full-bleed, one big play key in the middle (it
 * starts it on the phone), the title under it.
 */
@Composable
fun ContinuePage(
    card: ContinueCard,
    status: PhoneStatus,
    notice: WearNotice?,
    starting: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    /** P2: where the play key plays (null = the phone only: no choice for this account). */
    place: WearPlace? = null,
    watchUsable: Boolean = true,
    onChoosePlace: (WearPlace) -> Unit = {},
) {
    val connected = status == PhoneStatus.CONNECTED
    val onWatch = place == WearPlace.WATCH
    CoverBackdrop(card.cover, modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 30.dp, start = 26.dp, end = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(notice != null || (!connected && !onWatch), label = "label") { problem ->
                Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                    if (problem) {
                        StatusChip(status, notice)
                    } else {
                        Text(
                            text = stringResource(R.string.wear_continue_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                        )
                    }
                }
            }
            // With the 「手机 | 手表」 switch under the title, everything sits a little tighter to fit the round.
            val compact = place != null
            Spacer(Modifier.height(if (compact) 6.dp else 18.dp))
            FilledIconButton(
                onClick = onPlay,
                enabled = (connected || onWatch) && !starting,
                modifier = Modifier.size(if (compact) 64.dp else 72.dp),
                shapes = IconButtonDefaults.animatedShapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.White.copy(alpha = 0.92f),
                    contentColor = Color.Black,
                ),
            ) {
                if (starting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(30.dp),
                        colors = ProgressIndicatorDefaults.colors(indicatorColor = Color.Black),
                        strokeWidth = 3.dp,
                    )
                } else {
                    Icon(
                        YoinSymbols.PlayFilled,
                        stringResource(if (onWatch) R.string.wear_play_on_watch else R.string.wear_play_on_phone),
                        Modifier.size(36.dp),
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 6.dp else 14.dp))
            Text(
                text = card.item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            card.item.subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (place != null) {
                Spacer(Modifier.height(6.dp))
                PlaceToggle(place, onChoosePlace, watchUsable = watchUsable, onCover = true)
            }
        }
    }
}

/** Home before the phone has published anything (or with Yoin missing on it). */
@Composable
fun EmptyPage(status: PhoneStatus, notice: WearNotice?, modifier: Modifier = Modifier) {
    CoverGlow(tint = MaterialTheme.colorScheme.primaryDim, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                YoinSymbols.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.wear_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.wear_empty_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            StatusChip(status, notice, maxLines = 2)
        }
    }
}
