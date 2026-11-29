package com.gpo.yoin.wear.ui.home

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearAge
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.ContinueCard
import com.gpo.yoin.wear.data.MemoryCard
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.ui.components.Cover
import com.gpo.yoin.wear.ui.components.CoverGlow
import com.gpo.yoin.wear.ui.components.StatusChip
import com.gpo.yoin.wear.ui.theme.YoinWearSerif

/** Continue playing (A′ mock 1): Home when the phone has nothing loaded — one cover, one big key. */
@Composable
fun ContinuePage(
    card: ContinueCard,
    status: PhoneStatus,
    notice: WearNotice?,
    starting: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlbumPage(
        label = stringResource(R.string.wear_continue_label),
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cover = card.cover,
        title = card.item.title,
        titleStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        subtitle = card.item.subtitle,
        // The edge button only has room for a word: Play; "on your phone" is said to TalkBack.
        action = stringResource(R.string.wear_play),
        actionDescription = stringResource(R.string.wear_play_on_phone),
        enabled = status == PhoneStatus.CONNECTED,
        starting = starting,
        status = status,
        notice = notice,
        onAction = onPlay,
        modifier = modifier,
    )
}

/**
 * One memory (A′ mock 9), below Home: the album, its written title in the serif, the artist, the score and
 * how long ago it was last heard, and Play (starts the album on the phone).
 */
@Composable
fun MemoryPage(
    card: MemoryCard,
    status: PhoneStatus,
    notice: WearNotice?,
    starting: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    nowMs: Long = System.currentTimeMillis(),
) {
    val memory = card.memory
    val age = ageText(WearAge.of(memory.lastHeardAtMs, nowMs))
    val subtitle = listOfNotNull(
        memory.artistName?.takeIf { it.isNotBlank() },
        memory.score?.let { WearRatingSteps.label(it) },
        age,
    ).joinToString(" · ")
    AlbumPage(
        label = stringResource(R.string.wear_memories_label),
        labelColor = MaterialTheme.colorScheme.primary,
        cover = card.cover,
        title = memory.title ?: memory.albumName,
        titleStyle = TextStyle(fontFamily = YoinWearSerif, fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
        subtitle = subtitle,
        action = stringResource(R.string.wear_memory_play),
        actionDescription = stringResource(R.string.wear_play_on_phone),
        enabled = status == PhoneStatus.CONNECTED,
        starting = starting,
        status = status,
        notice = notice,
        onAction = onPlay,
        modifier = modifier,
    )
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
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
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

@Composable
private fun AlbumPage(
    label: String,
    labelColor: Color,
    cover: ImageBitmap?,
    title: String,
    titleStyle: TextStyle,
    subtitle: String?,
    action: String,
    actionDescription: String,
    enabled: Boolean,
    starting: Boolean,
    status: PhoneStatus,
    notice: WearNotice?,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CoverGlow(tint = MaterialTheme.colorScheme.primaryDim, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 24.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(notice != null || status != PhoneStatus.CONNECTED, label = "label") { problem ->
                    if (problem) {
                        StatusChip(status, notice)
                    } else {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = labelColor,
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Cover(cover, size = 78.dp)
            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) {
            EdgeButton(
                onClick = onAction,
                modifier = Modifier.semantics { contentDescription = actionDescription },
                enabled = enabled && !starting,
                buttonSize = EdgeButtonSize.ExtraSmall,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                if (starting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        colors = ProgressIndicatorDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.size(6.dp))
                Text(if (starting) stringResource(R.string.wear_starting) else action, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ageText(age: WearAge?): String? = when (age) {
    null -> null
    WearAge.Today -> stringResource(R.string.wear_last_heard_today)
    is WearAge.Days -> pluralStringResource(R.plurals.wear_last_heard_days, age.count, age.count)
    is WearAge.Months -> pluralStringResource(R.plurals.wear_last_heard_months, age.count, age.count)
    is WearAge.Years -> pluralStringResource(R.plurals.wear_last_heard_years, age.count, age.count)
}
