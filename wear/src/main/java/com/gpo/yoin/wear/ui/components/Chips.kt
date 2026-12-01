package com.gpo.yoin.wear.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WatchReadiness
import com.gpo.yoin.shared.wear.WearOutputKind
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WatchProblem
import com.gpo.yoin.wear.data.WearNotice

/** A small pill: an icon and one line (the output on Now Playing, or what's wrong). */
@Composable
fun InfoChip(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines: Int = 1,
) {
    Row(
        modifier = modifier
            .widthIn(max = 168.dp)
            .heightIn(min = 22.dp)
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(13.dp))
        Text(
            text = text,
            color = content,
            style = MaterialTheme.typography.labelSmall,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

fun outputIcon(kind: WearOutputKind): ImageVector = when (kind) {
    WearOutputKind.PHONE -> YoinSymbols.Smartphone
    WearOutputKind.HEADPHONES -> YoinSymbols.Headphones
    WearOutputKind.SPEAKER -> YoinSymbols.Speaker
    WearOutputKind.CAST -> YoinSymbols.CastConnected
    WearOutputKind.REMOTE_DEVICE -> YoinSymbols.Devices
}

@Composable
fun noticeText(notice: WearNotice): String = stringResource(
    when (notice) {
        WearNotice.PHONE_UNREACHABLE -> R.string.wear_status_disconnected
        WearNotice.OPEN_PHONE -> R.string.wear_notice_open_phone
        WearNotice.NOTHING_PLAYING -> R.string.wear_notice_nothing_playing
        WearNotice.NO_ACCOUNT -> R.string.wear_notice_no_account
        WearNotice.SWITCH_FAILED -> R.string.wear_notice_switch_failed
        WearNotice.NOTE_SAVED -> R.string.wear_notice_note_saved
        WearNotice.FAILED -> R.string.wear_notice_failed
        WearNotice.WATCH_OFFLINE -> R.string.wear_notice_watch_offline
        WearNotice.WATCH_NEEDS_PHONE -> R.string.wear_notice_watch_needs_phone
        WearNotice.WATCH_SIGNED_OUT -> R.string.wear_notice_watch_signed_out
        WearNotice.WATCH_NOT_FOUND -> R.string.wear_notice_watch_not_found
        WearNotice.WATCH_CANT_MOVE -> R.string.wear_notice_watch_cant_move
    },
)

/** P2: what's wrong with the watch's own playback, as one line. */
@Composable
fun problemText(problem: WatchProblem): String = stringResource(
    when (problem) {
        WatchProblem.OFFLINE -> R.string.wear_problem_offline
        WatchProblem.SIGNED_OUT -> R.string.wear_problem_signed_out
        WatchProblem.NOT_FOUND -> R.string.wear_problem_not_found
        WatchProblem.FAILED -> R.string.wear_problem_failed
    },
)

/** P2: the watch's playback problem as a chip (offline shows the cloud). */
@Composable
fun ProblemChip(problem: WatchProblem, modifier: Modifier = Modifier, maxLines: Int = 1) {
    InfoChip(
        icon = if (problem == WatchProblem.OFFLINE) YoinSymbols.CloudOffline else YoinSymbols.Error,
        text = problemText(problem),
        modifier = modifier,
        container = MaterialTheme.colorScheme.surfaceContainerHigh,
        content = MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
    )
}

/** P2: the watch can stream now, or will after asking the phone for the sign-in. */
val WatchReadiness.watchUsable: Boolean
    get() = this == WatchReadiness.READY || this == WatchReadiness.NEEDS_GRANT

/**
 * P2: where the next start plays — 「手机 | 手表」, a two-way switch (owner: phone by default, the watch one
 * tap away). [watchUsable] dims the watch half when it can't stream now (offline, phone needed to sign in);
 * it can still be picked: the start then says why.
 */
@Composable
fun PlaceToggle(
    place: WearPlace,
    onChoose: (WearPlace) -> Unit,
    modifier: Modifier = Modifier,
    watchUsable: Boolean = true,
    onCover: Boolean = false,
) {
    val description = stringResource(
        R.string.wear_cd_next_place,
        stringResource(if (place == WearPlace.WATCH) R.string.wear_place_watch_short else R.string.wear_place_phone_short),
    )
    val track = if (onCover) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(track)
            .padding(3.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaceSegment(R.string.wear_place_phone_short, place == WearPlace.PHONE, true, onCover) {
            onChoose(WearPlace.PHONE)
        }
        PlaceSegment(R.string.wear_place_watch_short, place == WearPlace.WATCH, watchUsable, onCover) {
            onChoose(WearPlace.WATCH)
        }
    }
}

@Composable
private fun PlaceSegment(label: Int, selected: Boolean, usable: Boolean, onCover: Boolean, onClick: () -> Unit) {
    val effects = spring<Color>(stiffness = Spring.StiffnessMediumLow)
    val container by animateColorAsState(
        when {
            selected && onCover -> Color.White.copy(alpha = 0.92f)
            selected -> MaterialTheme.colorScheme.primary
            else -> Color.Transparent
        },
        effects,
        label = "segment",
    )
    val content by animateColorAsState(
        when {
            selected && onCover -> Color.Black
            selected -> MaterialTheme.colorScheme.onPrimary
            onCover -> Color.White.copy(alpha = if (usable) 0.9f else 0.45f)
            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = if (usable) 1f else 0.45f)
        },
        effects,
        label = "segmentText",
    )
    Box(
        modifier = Modifier
            .heightIn(min = 28.dp)
            .widthIn(min = 52.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(label),
            color = content,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

/** The phone's state as one line, or null when it's connected and there's nothing to say. */
@Composable
fun statusText(status: PhoneStatus): String? = when (status) {
    PhoneStatus.CONNECTED -> null
    PhoneStatus.CHECKING -> stringResource(R.string.wear_status_checking)
    PhoneStatus.DISCONNECTED -> stringResource(R.string.wear_status_disconnected)
    PhoneStatus.NO_PHONE_APP -> stringResource(R.string.wear_status_no_app)
}

/** A notice or the phone's state, as a quiet chip. */
@Composable
fun StatusChip(status: PhoneStatus, notice: WearNotice?, modifier: Modifier = Modifier, maxLines: Int = 1) {
    val text = notice?.let { noticeText(it) } ?: statusText(status) ?: return
    val offline = (notice == null && status != PhoneStatus.CHECKING) || notice == WearNotice.WATCH_OFFLINE
    val icon = when {
        notice == WearNotice.NOTE_SAVED -> YoinSymbols.Check
        offline -> YoinSymbols.CloudOffline
        else -> YoinSymbols.Smartphone
    }
    InfoChip(
        icon = icon,
        text = text,
        modifier = modifier,
        container = MaterialTheme.colorScheme.surfaceContainerHigh,
        content = MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
    )
}
