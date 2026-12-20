@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/** One cover in the library rail: an album, artist or playlist the listener came back to. */
@Immutable
internal data class DesktopRailItem(
    val key: String,
    val kind: Kind,
    val title: String,
    val subtitle: String,
    val coverUrl: String?,
) {
    enum class Kind { Album, Artist, Playlist }
}

/**
 * The library rail, collapsed to a column of covers (prototype V1): recent
 * albums, artists and playlists, newest first. A cover opens its page in the
 * stage; hovering shows its name; the page in the stage is marked at the
 * rail's edge, and the album playing now wears a small dot.
 */
@Composable
internal fun DesktopRail(
    items: List<DesktopRailItem>,
    openKey: String?,
    playingKey: String?,
    onOpen: (DesktopRailItem) -> Unit,
    modifier: Modifier = Modifier,
    onSecondaryOpen: (DesktopRailItem) -> Unit = onOpen,
    // Opened into a list (Ctrl+B): each cover with its name and what it is.
    expanded: Boolean = false,
    onToggleExpanded: (() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (onToggleExpanded != null) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 18.dp, end = 10.dp),
                contentAlignment = if (expanded) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                BarTool(
                    icon = if (expanded) YoinSymbols.ChevronLeft else YoinSymbols.Library,
                    label = stringResource(R.string.cmp_bar_cd_library),
                    shortcut = "Ctrl B",
                    selected = false,
                    onClick = onToggleExpanded,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            items(items, key = { it.key }) { item ->
                RailCover(
                    item = item,
                    open = item.key == openKey,
                    playing = item.key == playingKey,
                    expanded = expanded,
                    onClick = { onOpen(item) },
                    onDoubleClick = { onSecondaryOpen(item) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RailCover(
    item: DesktopRailItem,
    open: Boolean,
    playing: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    onDoubleClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val lift by animateFloatAsState(
        targetValue = if (hovered) 1.06f else 1f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "railCoverLift",
    )
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(if (expanded) 60.dp else 54.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        // The page in the stage: a short bar on the rail's start edge.
        val markHeight by animateFloatAsState(
            targetValue = if (open) 1f else 0f,
            animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
            label = "railOpenMark",
        )
        Box(
            modifier = Modifier
                .offset(x = 3.dp)
                .width(4.dp)
                .fillMaxHeight(0.6f)
                .graphicsLayer {
                    scaleY = markHeight
                    alpha = markHeight
                }
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.primary),
        )
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Right),
            tooltip = { PlainTooltip { Text(item.title) } },
            state = rememberTooltipState(),
            modifier = Modifier.padding(start = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer {
                        scaleX = lift
                        scaleY = lift
                    }
                    .hoverable(interaction)
                    .handPointer()
                    .combinedClickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                        onDoubleClick = onDoubleClick,
                    )
                    .semantics { contentDescription = "${item.title}, ${item.subtitle}" },
            ) {
                ExpressiveMediaArtwork(
                    model = item.coverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    shape = if (item.kind == DesktopRailItem.Kind.Artist) CircleShape else YoinArtworkShapes.Thumb,
                    fallbackIcon = item.kind.fallbackIcon,
                    fallbackName = item.title.takeIf { item.kind == DesktopRailItem.Kind.Playlist },
                    tonalElevation = 0.dp,
                    requestSizePx = 144,
                )
                if (playing) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp)
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerLow)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(scheme.primary),
                    )
                }
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .padding(start = 76.dp, end = 12.dp)
                    .fillMaxWidth()
                    .handPointer()
                    .clickable(interactionSource = interaction, indication = null, onClick = onClick),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val DesktopRailItem.Kind.fallbackIcon: ImageVector
    get() = when (this) {
        DesktopRailItem.Kind.Album -> YoinSymbols.Album
        DesktopRailItem.Kind.Artist -> YoinSymbols.Artist
        DesktopRailItem.Kind.Playlist -> YoinSymbols.Playlist
    }
