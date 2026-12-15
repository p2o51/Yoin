package com.gpo.yoin.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.PlayMenuItem
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString

/*
 * YOI-94 design prototype: where the album page offers its About and the listener's review as share images
 * (the images themselves are nowplaying/AlbumShareCards.kt). Three placements are under review; nothing in
 * the app provides [LocalAlbumShareEntry], so none of them is drawn outside the review renders
 * (AlbumShareEntryRenders) until the owner picks one.
 */

/** The placement a review render draws. */
internal enum class AlbumShareEntry {
    /** A: a share glyph on the papers themselves (the About card's header, the review's foot). */
    Inline,

    /** B: two rows at the end of the bar's ▾ menu. */
    Menu,

    /** C: a long-press on a paper opens its small sheet with Share as image; the About sheet gets a Share button. */
    Hold,
}

/** Null everywhere in the app: no placement is drawn. */
internal val LocalAlbumShareEntry = staticCompositionLocalOf<AlbumShareEntry?> { null }

/** A: the share glyph on a paper, in the paper's own ink on a faint disc of it. */
@Composable
internal fun AlbumShareGlyph(label: String, tint: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(YoinSymbols.Share, contentDescription = label, tint = tint, modifier = Modifier.size(16.dp))
    }
}

/** B: the ▾ menu's share rows, after the page's own (each only when the album has it). */
@Composable
internal fun ColumnScope.AlbumShareMenuRows(hasAbout: Boolean, hasReview: Boolean, dismissMenu: () -> Unit) {
    if (hasAbout) PlayMenuItem(stringResource(R.string.album_share_about), YoinSymbols.Article, dismissMenu) {}
    if (hasReview) PlayMenuItem(stringResource(R.string.album_share_review), YoinSymbols.Reviews, dismissMenu) {}
}

/** One row of [AlbumShareHoldSheetBody]. */
internal data class AlbumShareHoldRow(val label: String, val icon: ImageVector)

/**
 * C: the long-pressed paper's sheet, in the About row sheet's style (AboutEntrySheet): the album and the start
 * of the paper's words, then its actions with Share as image last.
 */
@Composable
internal fun AlbumShareHoldSheetBody(title: String, excerpt: String, rows: List<AlbumShareHoldRow>, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = markdownBoldAnnotatedString(excerpt),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        TrackMenuGroup(count = rows.size) { index, shape ->
            val row = rows[index]
            TrackMenuRowItem(label = row.label, icon = row.icon, shape = shape, onClick = {})
        }
    }
}

/** C: the About sheet's Share, a round tonal button as Now Playing's page Share, sized for a sheet header. */
@Composable
internal fun AlbumAboutSheetShareButton(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = YoinSymbols.Share,
            contentDescription = stringResource(R.string.album_share_about),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
        )
    }
}
