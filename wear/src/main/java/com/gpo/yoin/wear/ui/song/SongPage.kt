package com.gpo.yoin.wear.ui.song

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.data.PhoneStatus
import com.gpo.yoin.wear.data.WearNotice
import com.gpo.yoin.wear.ui.components.CoverGlow
import com.gpo.yoin.wear.ui.components.ScoreEmblem
import com.gpo.yoin.wear.ui.components.StatusChip

/**
 * The song page (top of Home, one swipe down from the player): the playing song's rating — the score emblem,
 * tap for rating mode — and its newest note, with 「说一句」 to dictate one (filed at the moment you start).
 */
@Composable
fun SongPage(
    nowPlaying: WearNowPlaying?,
    status: PhoneStatus,
    notice: WearNotice?,
    onRate: () -> Unit,
    onAddNote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CoverGlow(tint = MaterialTheme.colorScheme.primaryDim, modifier = modifier) {
        if (nowPlaying == null) {
            Text(
                text = stringResource(R.string.wear_song_nothing),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
            return@CoverGlow
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 28.dp, start = 26.dp, end = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedContent(notice, label = "title") { shownNotice ->
                Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) {
                    if (shownNotice != null) {
                        StatusChip(status, shownNotice)
                    } else {
                        Text(
                            text = nowPlaying.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            RatingEmblem(nowPlaying, onRate)
            Spacer(Modifier.height(8.dp))
            Notes(nowPlaying)
        }
        if (nowPlaying.canRate) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                EdgeButton(
                    onClick = onAddNote,
                    buttonSize = EdgeButtonSize.ExtraSmall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Icon(YoinSymbols.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.wear_note_add), maxLines = 1)
                }
            }
        }
    }
}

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
        size = 62.dp,
        fontSize = 20.sp,
        modifier = Modifier
            .graphicsLayer { alpha = if (np.canRate) 1f else 0.38f }
            .clickable(enabled = np.canRate, onClick = onRate)
            .semantics { contentDescription = description },
    )
}

/** The newest note: where in the song it was written, its text (three lines at most), and how many more. */
@Composable
private fun Notes(np: WearNowPlaying) {
    val note = np.notes.firstOrNull()
    if (note == null) {
        Text(
            text = stringResource(R.string.wear_notes_empty),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Top) {
            note.positionMs?.let {
                Text(
                    text = timeLabel(it),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = note.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (np.noteCount > 1) 2 else 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
            )
        }
        val more = np.noteCount - 1
        if (more > 0) {
            Text(
                text = pluralStringResource(R.plurals.wear_notes_more, more, more),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "1:02" — where in the song a note sits. */
internal fun timeLabel(positionMs: Long): String {
    val seconds = (positionMs / 1_000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
