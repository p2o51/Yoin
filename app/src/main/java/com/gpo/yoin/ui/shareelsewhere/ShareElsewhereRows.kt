package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.handPointer

/* The lines under the tiles: the hint, the nothing-found state. */

@Composable
internal fun HoldHint(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.share_elsewhere_hold_hint),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(top = 4.dp),
    )
}

/** Nothing anywhere (under the tiles, each saying so): a short line, the text-only share, and where to change the words. */
@Composable
internal fun NothingFound(state: ShareElsewhereState, actions: ShareElsewhereActions, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(
                when (state.subject.kind) {
                    ShareKind.Track -> R.string.share_elsewhere_nothing_track
                    ShareKind.Album -> R.string.share_elsewhere_nothing_album
                    ShareKind.Artist -> R.string.share_elsewhere_nothing_artist
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        YoinFilledTonalButton(onClick = actions.onShareTextOnly, modifier = Modifier.handPointer()) {
            Icon(YoinSymbols.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.share_elsewhere_share_text))
        }
        Text(
            text = stringResource(R.string.share_elsewhere_edit_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal val SegmentGap = 2.dp
