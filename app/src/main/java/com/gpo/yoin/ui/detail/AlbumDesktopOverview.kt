@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * The album page in the desktop shell (owner 2026-12-03): the track list
 * has the page; there is no scrapbook until a song is clicked. A click
 * selects the song and opens the scrapbook beside the list, scrolled to
 * that song's pieces; the scrapbook scrolls on its own and closes with its
 * button. A double click plays, a right click opens the song's menu.
 */
@Composable
internal fun AlbumDesktopOverview(
    content: AlbumDetailUiState.Content,
    accent: Color,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    highlightedSongId: String?,
    onSongPlay: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    trackMenu: TrackMenuHost?,
    onEditComment: () -> Unit,
    scrapbookOpen: Boolean,
    onScrapbookOpenChange: (Boolean) -> Unit,
    selectedSongId: String?,
    onSongSelect: (songId: String) -> Unit,
    scrapbook: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val scrapbookWidth = desktopScrapbookWidth(maxWidth)
        Row(modifier = Modifier.fillMaxSize()) {
            AlbumTrackList(
                content = content,
                accent = accent,
                notedSongIds = notedSongIds,
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                highlightedSongId = highlightedSongId,
                onSongClick = onSongSelect,
                onSongDoubleClick = onSongPlay,
                selectedSongId = selectedSongId.takeIf { scrapbookOpen },
                onToggleStar = onToggleStar,
                trackMenu = trackMenu,
                listState = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 24.dp, end = 16.dp),
                header = {
                    AlbumDesktopHero(content = content, onEditComment = onEditComment)
                },
                footer = {
                    Text(
                        text = stringResource(R.string.desktop_album_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 16.dp),
                    )
                },
            )
            AnimatedVisibility(
                visible = scrapbookOpen,
                enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                Box(
                    modifier = Modifier
                        .width(scrapbookWidth)
                        .fillMaxHeight()
                        .padding(end = 12.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f)),
                ) {
                    scrapbook(Modifier.fillMaxSize())
                    FilledTonalIconButton(
                        onClick = { onScrapbookOpenChange(false) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .size(36.dp)
                            .handPointer(),
                    ) {
                        Icon(
                            imageVector = YoinSymbols.Close,
                            contentDescription = stringResource(R.string.desktop_close_scrapbook),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The cover and the album's own blocks (score, last play, comment) above the list, scrolling with it:
 * side by side where the list is wide, the blocks under a smaller cover where it is narrow (the panel
 * and the scrapbook both open).
 */
@Composable
private fun AlbumDesktopHero(content: AlbumDetailUiState.Content, onEditComment: () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 20.dp)) {
        val stacked = maxWidth < AlbumDesktopHeroRowMinWidth
        val cover: @Composable () -> Unit = {
            ExpressiveMediaArtwork(
                model = content.coverArtUrl,
                contentDescription = content.albumName,
                modifier = Modifier.size(if (stacked) AlbumDesktopStackedCoverSide else AlbumDesktopCoverSide),
                shape = YoinArtworkShapes.Hero,
                fallbackIcon = YoinSymbols.Album,
                tonalElevation = 3.dp,
                requestSizePx = 600,
            )
        }
        val blocks: @Composable (Modifier) -> Unit = { blocksModifier ->
            AlbumHeroMetaBlocks(
                content = content,
                interactive = true,
                onEditComment = onEditComment,
                onTapBun = onEditComment,
                modifier = blocksModifier,
            )
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                cover()
                blocks(Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                cover()
                blocks(Modifier.weight(1f, fill = false).widthIn(max = 460.dp))
            }
        }
    }
}

/**
 * The scrapbook's width beside the list: a little over half the page, kept readable, and never so wide
 * that the list gets less than [AlbumDesktopListMinWidth] (it gives way first, down to 280).
 */
internal fun desktopScrapbookWidth(pageWidth: Dp): Dp =
    minOf((pageWidth * 0.54f).coerceIn(340.dp, 640.dp), pageWidth - AlbumDesktopListMinWidth).coerceAtLeast(280.dp)

/** Below this the hero stacks the blocks under the cover. */
private val AlbumDesktopHeroRowMinWidth = 520.dp
private val AlbumDesktopStackedCoverSide = 160.dp
private val AlbumDesktopListMinWidth = 340.dp

private val AlbumDesktopCoverSide = 200.dp
