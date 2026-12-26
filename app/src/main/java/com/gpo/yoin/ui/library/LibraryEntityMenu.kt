@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3Api::class)

package com.gpo.yoin.ui.library

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.blend.BlendCoverCollage
import com.gpo.yoin.ui.blend.canAddToBlend
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.hidePaced
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.detail.TrackMenuGroup
import com.gpo.yoin.ui.detail.TrackMenuRowItem
import com.gpo.yoin.ui.detail.openInLabel
import com.gpo.yoin.ui.detail.rememberDetailShare
import com.gpo.yoin.ui.detail.rememberDetailWebLink
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What an album's or artist's long-press in Library is about (YOI-63): the item as the cell or tile has it. */
@Immutable
sealed interface LibraryEntityMenuTarget {
    val coverUrl: String?

    /** The key Library lists it under, which a pin holds on to ([LibraryPins]). */
    val pinKey: String

    data class AlbumTarget(val album: Album, override val coverUrl: String?) : LibraryEntityMenuTarget {
        override val pinKey: String get() = LibraryItem.AlbumItem(album).key
    }

    data class ArtistTarget(val artist: Artist, override val coverUrl: String?) : LibraryEntityMenuTarget {
        override val pinKey: String get() = LibraryItem.ArtistItem(artist).key
    }

    data class PlaylistTarget(val playlist: Playlist, override val coverUrl: String?) : LibraryEntityMenuTarget {
        override val pinKey: String get() = LibraryItem.PlaylistItem(playlist).key
    }

    /** A Blend (YOI-162), its covers and what its rows do from Library's [slot]. */
    data class BlendTarget(val blend: BlendSummary, val slot: LibraryBlendSlot) : LibraryEntityMenuTarget {
        override val coverUrl: String? get() = null
        override val pinKey: String get() = LibraryPinKey.blend(blend.id)
    }
}

/**
 * Library's album and artist long-press (its collection and its search results): set by [LibraryScreen], which
 * shows [LibraryEntityMenuSheet]; null elsewhere (no long-press).
 */
internal val LocalLibraryEntityLongClick = staticCompositionLocalOf<((LibraryEntityMenuTarget) -> Unit)?> { null }

/**
 * An album's or artist's long-press sheet, as a song's is ([com.gpo.yoin.ui.detail.TrackMenuSheet]): the item,
 * then 置顶 for what is in the library (YOI-162), 加入收件箱 — so something found by Library's search goes into the Inbox from where it was found — then Share
 * and Open in Spotify / Apple Music where the service has a link. A tap opens the page as before.
 *
 * [listed]: the caller shows it from Library's own lists. Otherwise the library is asked as the menu opens
 * ([com.gpo.yoin.data.repository.YoinRepository.isInLibrary]; on this device, no service call), and what isn't in it
 * (a catalog result, another account's) has no 置顶: a pin only orders Library. One that is pinned can always be
 * unpinned.
 */
@Composable
internal fun LibraryEntityMenuSheet(
    target: LibraryEntityMenuTarget,
    container: AppContainer,
    onDismissRequest: () -> Unit,
    listed: Boolean = false,
    // A Home card's own rows (YOI-163): ahead of the item's in their group, and a group of their own at the end.
    firstRows: List<EntityRow> = emptyList(),
    lastRows: List<EntityRow> = emptyList(),
) {
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val close: (after: () -> Unit) -> Unit = { after ->
        scope.launch { sheetState.hidePaced() }.invokeOnCompletion {
            after()
            if (!sheetState.isVisible) onDismissRequest()
        }
    }
    val (kind, id, title, subtitle) = when (target) {
        is LibraryEntityMenuTarget.AlbumTarget -> Quad(WebLinkKind.Album, target.album.id, target.album.name, target.album.artist)
        is LibraryEntityMenuTarget.ArtistTarget -> Quad(
            WebLinkKind.Artist,
            target.artist.id,
            target.artist.name,
            stringResource(R.string.library_kind_artist),
        )
        is LibraryEntityMenuTarget.PlaylistTarget -> Quad(
            WebLinkKind.Playlist,
            target.playlist.id,
            target.playlist.name,
            target.playlist.owner,
        )
        // Yoin's own: no service has a page for it, so nothing to share or open there.
        is LibraryEntityMenuTarget.BlendTarget -> Quad(
            WebLinkKind.Playlist,
            null,
            target.blend.title,
            pluralStringResource(R.plurals.blend_track_count, target.blend.trackCount, target.blend.trackCount),
        )
    }
    val link = rememberDetailWebLink(container, kind, id?.toString())
    val share = rememberDetailShare(container, kind, id?.toString(), link)
    val context = LocalContext.current
    val openIn = openInLabel(link, context.resources)
    val blendEnabled by container.blendLabsStore.enabled.collectAsState()
    val pin = rememberLibraryPinRow(container, target.pinKey)
    val pinnable by produceState(initialValue = true.takeIf { listed || pin.pinned }, target) {
        if (value == null) {
            value = withTimeoutOrNull(IN_LIBRARY_WAIT_MS) {
                runSuspendCatching { id != null && container.repository.isInLibrary(kind, id) }.getOrDefault(false)
            } ?: false
        }
    }
    // The sheet waits the moment that takes, so no row joins it once it is up.
    val canPin = pinnable ?: return
    val rows = listOfNotNull(
        pin.row.takeIf { canPin },
        (target as? LibraryEntityMenuTarget.PlaylistTarget)
            ?.takeIf { canAddToBlend(blendEnabled, it.playlist.id.provider) }
            ?.let { playlistTarget ->
                EntityRow(stringResource(R.string.blend_menu_add), YoinSymbols.Waves) {
                    container.blendQuickAdd.requestPlaylist(
                        playlist = playlistTarget.playlist,
                        profileId = container.profileManager.activeProfileId.value,
                    )
                }
            },
        if (target is LibraryEntityMenuTarget.AlbumTarget || target is LibraryEntityMenuTarget.ArtistTarget) {
            EntityRow(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater) {
                when (target) {
                    is LibraryEntityMenuTarget.AlbumTarget -> container.inboxQuickAdd.album(target.album)
                    is LibraryEntityMenuTarget.ArtistTarget ->
                        container.inboxQuickAdd.artist(target.artist.id, target.artist.name, target.artist.coverArt)
                    is LibraryEntityMenuTarget.PlaylistTarget, is LibraryEntityMenuTarget.BlendTarget -> Unit
                }
            }
        } else {
            null
        },
        (target as? LibraryEntityMenuTarget.BlendTarget)?.let { blendTarget ->
            EntityRow(stringResource(R.string.blend_menu_rename), YoinSymbols.Edit) { blendTarget.slot.onRename(blendTarget.blend) }
        },
        (target as? LibraryEntityMenuTarget.BlendTarget)?.let { blendTarget ->
            EntityRow(stringResource(R.string.blend_menu_delete), YoinSymbols.Delete) { blendTarget.slot.onDelete(blendTarget.blend) }
        },
        if (target !is LibraryEntityMenuTarget.BlendTarget) {
            EntityRow(stringResource(R.string.track_menu_share), YoinSymbols.Share) { share(title) }
        } else {
            null
        },
        if (openIn != null && link != null) {
            EntityRow(openIn, YoinSymbols.Launch) {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                }
            }
        } else {
            null
        },
    )
    YoinModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) },
    ) {
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LibraryEntityMenuBody(
            target = target,
            title = title,
            subtitle = subtitle,
            rows = firstRows + rows,
            lastRows = lastRows,
            onRowClick = { row ->
                haptics.performContextClick()
                if (row.afterClose) {
                    close(row.onClick)
                } else {
                    row.onClick()
                    close {}
                }
            },
            modifier = Modifier.padding(bottom = 16.dp + navBottom),
        )
    }
}

/** The sheet's content: the item, then its rows. On its own so renders can draw it in place. */
@Composable
internal fun LibraryEntityMenuBody(
    target: LibraryEntityMenuTarget,
    title: String,
    subtitle: String?,
    rows: List<EntityRow>,
    onRowClick: (EntityRow) -> Unit,
    modifier: Modifier = Modifier,
    lastRows: List<EntityRow> = emptyList(),
    // The Tips demo's: names a row for its touch.
    rowModifier: (EntityRow) -> Modifier = { Modifier },
) {
    EntityMenuColumn(
        title = title,
        subtitle = subtitle,
        groups = listOf(rows, lastRows),
        onRowClick = onRowClick,
        modifier = modifier,
        rowModifier = rowModifier,
    ) {
        if (target is LibraryEntityMenuTarget.BlendTarget) {
            BlendCoverCollage(
                coverRefs = target.blend.coverRefs,
                resolver = target.slot.covers,
                size = 56.dp,
                title = target.blend.title,
            )
        } else {
            ExpressiveMediaArtwork(
                model = target.coverUrl,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                shape = if (target is LibraryEntityMenuTarget.ArtistTarget) CircleShape else YoinArtworkShapes.Thumb,
                fallbackIcon = when (target) {
                    is LibraryEntityMenuTarget.ArtistTarget -> YoinSymbols.Artist
                    is LibraryEntityMenuTarget.PlaylistTarget -> YoinSymbols.Playlist
                    else -> YoinSymbols.Album
                },
                tonalElevation = 0.dp,
            )
        }
    }
}

/** A long-press sheet's content, whatever was held: its [cover] and names, then its rows in [groups]. */
@Composable
internal fun EntityMenuColumn(
    title: String,
    subtitle: String?,
    groups: List<List<EntityRow>>,
    onRowClick: (EntityRow) -> Unit,
    modifier: Modifier = Modifier,
    rowModifier: (EntityRow) -> Modifier = { Modifier },
    cover: @Composable () -> Unit,
) {
    val scroll = rememberScrollState()
    Column(
        // A landscape phone is shorter than the rows.
        modifier = Modifier.sheetScrollEdge(scroll).verticalScroll(scroll).then(modifier).fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            cover()
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                // The sheet's album / artist / playlist and its byline scroll rather than ending in "…" (YOI-71).
                val running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced
                MarqueeText(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    running = running,
                )
                subtitle?.takeIf(String::isNotBlank)?.let {
                    MarqueeText(
                        text = it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        running = running,
                    )
                }
            }
        }
        for (group in groups) {
            if (group.isEmpty()) continue
            TrackMenuGroup(count = group.size) { index, shape ->
                val row = group[index]
                TrackMenuRowItem(
                    label = row.label,
                    icon = row.icon,
                    shape = shape,
                    onClick = { onRowClick(row) },
                    modifier = rowModifier(row),
                )
            }
        }
    }
}

/** One row; [afterClose]: it acts once the sheet is away, for what is to be seen behind it. */
internal class EntityRow(
    val label: String,
    val icon: ImageVector,
    val afterClose: Boolean = false,
    val onClick: () -> Unit,
)

/** The most the sheet waits for the library's answer: a read of this device's own copy, a few ms. */
private const val IN_LIBRARY_WAIT_MS = 300L

private data class Quad(val kind: WebLinkKind, val id: MediaId?, val title: String, val subtitle: String?)
