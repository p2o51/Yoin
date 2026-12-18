package com.gpo.yoin.ui.notes.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.MetaOverflow
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens

/** One @ row as the notes revamp's popup drew it: what the Tips demo shows in its phone. */
@Composable
internal fun MentionRow(row: MentionCandidate, query: String, highlighted: Boolean, onClick: () -> Unit) {
    val kindLabel = stringResource(
        when (row.mention.kind) {
            MentionKind.Track -> R.string.notes_mention_cd_track
            MentionKind.Album -> R.string.notes_mention_cd_album
            MentionKind.Artist -> R.string.notes_mention_cd_artist
        },
        row.mention.title,
    )
    val tint = if (highlighted) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            // Clipped so the ripple keeps the highlight's corners.
            .clip(YoinShapeTokens.Large)
            .background(tint, YoinShapeTokens.Large)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = kindLabel }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressiveMediaArtwork(
            model = row.coverUrl,
            contentDescription = null,
            shape = if (row.mention.kind == MentionKind.Artist) CircleShape else YoinArtworkShapes.Thumb,
            fallbackIcon = when (row.mention.kind) {
                MentionKind.Track -> YoinSymbols.MusicNote
                MentionKind.Album -> YoinSymbols.Album
                MentionKind.Artist -> YoinSymbols.Artist
            },
            modifier = Modifier.size(40.dp),
            tonalElevation = 0.dp,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = highlightMatch(row.mention.title, query),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Artist, then the album muted, as a song row has them: long names share the line and ellipsize.
            val meta = listOfNotNull(row.artist?.let { MetaGroup.Plain(it) }, row.album?.let { MetaGroup.Plain(it, muted = true) })
            if (meta.isNotEmpty()) {
                MetaLine(groups = meta, color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = MetaOverflow.Share)
            }
        }
    }
}

@Composable
private fun highlightMatch(title: String, query: String) = buildAnnotatedString {
    val at = if (query.isBlank()) -1 else title.indexOf(query.trim(), ignoreCase = true)
    if (at < 0) {
        append(title)
        return@buildAnnotatedString
    }
    append(title.substring(0, at))
    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)) {
        append(title.substring(at, at + query.trim().length))
    }
    append(title.substring(at + query.trim().length))
}
