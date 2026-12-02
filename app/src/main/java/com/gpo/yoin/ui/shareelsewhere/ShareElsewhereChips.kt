package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.SharePhase
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.settings.settingsSegmentShape
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.launch

/* The service chips (where each service stands) and the pick row (other versions, the re-pick list). */

/** Where every service stands, in one glance: searching, found, not found, failed, or search-in-app. */
@Composable
internal fun ServiceChips(
    state: ShareElsewhereState,
    focused: YoinMusicLinkService?,
    aggregateFocused: Boolean,
    onChip: (YoinMusicLinkService) -> Unit,
    onAggregate: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.aggregateCard != null) {
            item(key = "aggregate") {
                Chip(
                    label = stringResource(R.string.share_elsewhere_aggregate_chip),
                    selected = aggregateFocused,
                    leading = { Icon(YoinSymbols.Link, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    trailing = null,
                    dim = false,
                    onClick = onAggregate,
                )
            }
        }
        // Chips keep the panel's service order (the cards reorder; the chips don't move under the finger).
        items(state.slots, key = { it.service.name }) { slot ->
            val result = slot.result
            Chip(
                label = serviceName(slot.service),
                selected = slot.service == focused,
                leading = { ServiceBadge(slot.service, size = 18.dp) },
                trailing = when (result) {
                    ServiceResult.Loading -> {
                        { CircularProgressIndicator(strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp)) }
                    }
                    is ServiceResult.Failed -> chipGlyph(YoinSymbols.Error, MaterialTheme.colorScheme.tertiary)
                    is ServiceResult.SearchOnWeb -> chipGlyph(YoinSymbols.Launch, MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> null
                },
                dim = result == ServiceResult.Empty,
                stateDescription = when (result) {
                    ServiceResult.Loading -> stringResource(R.string.share_elsewhere_searching, serviceName(slot.service))
                    ServiceResult.Empty -> stringResource(R.string.share_elsewhere_no_results)
                    is ServiceResult.Failed -> stringResource(R.string.share_elsewhere_failed)
                    is ServiceResult.SearchOnWeb -> stringResource(R.string.share_elsewhere_search_on, serviceName(slot.service))
                    is ServiceResult.Found -> null
                },
                onClick = { onChip(slot.service) },
            )
        }
    }
}

private fun chipGlyph(icon: ImageVector, tint: androidx.compose.ui.graphics.Color): @Composable () -> Unit = {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
}

@Composable
private fun Chip(
    label: String,
    selected: Boolean,
    leading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)?,
    dim: Boolean,
    onClick: () -> Unit,
    stateDescription: String? = null,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .handPointer()
            .semantics { stateDescription?.let { description -> this.stateDescription = description } },
    ) {
        Row(
            Modifier
                .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                .alpha(if (dim) 0.5f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            leading()
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            trailing?.invoke()
        }
    }
}

/** A candidate to put on a card (other versions, the re-pick list): its cover, title, artist and facts. */
@Composable
internal fun PickRow(
    candidate: ShareCandidate,
    subject: ShareSubject,
    shape: androidx.compose.ui.graphics.Shape,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = shape,
        modifier = Modifier.fillMaxWidth().handPointer(),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CandidateArt(candidate, 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = candidate.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                CandidateMeta(candidate, subject, withArtist = candidate.kind != ShareKind.Artist, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(8.dp))
            if (selected) {
                Icon(YoinSymbols.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            } else {
                TextButton(onClick = onClick, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.share_elsewhere_use), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

