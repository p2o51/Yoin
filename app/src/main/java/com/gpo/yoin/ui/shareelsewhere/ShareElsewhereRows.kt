package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.tips.demoTarget

/* Under the tiles: the services Yoin can't search, the hint, the nothing-found state. */

/**
 * The services Yoin can't search, as one group of full-width rows under the tiles (owner 2026-12-16, YOI-99): each
 * its mark, its name and "去平台里搜", opening the service's own search for the words. Final from the first frame.
 */
@Composable
internal fun WebSearchRows(slots: List<ServiceSlot>, actions: ShareElsewhereActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
        slots.forEachIndexed { i, slot ->
            val url = (slot.result as? ServiceResult.SearchOnWeb)?.url
            val name = serviceName(slot.service)
            Surface(
                onClick = { url?.let(actions.onOpen) },
                enabled = url != null,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = settingsSegmentShape(i, slots.size),
                // The Tips demo and the stillness test find a row by its service.
                modifier = Modifier.fillMaxWidth().handPointer().demoTarget("shareRow-${slot.service.name}"),
            ) {
                Row(
                    Modifier.padding(horizontal = TileInset, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ServiceBadge(slot.service, size = 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.share_elsewhere_search_in_apps),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        YoinSymbols.Launch,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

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
