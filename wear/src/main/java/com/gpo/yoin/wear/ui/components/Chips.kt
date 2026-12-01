package com.gpo.yoin.wear.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearOutputKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.PhoneStatus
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
    },
)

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
    val offline = notice == null && status != PhoneStatus.CHECKING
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
