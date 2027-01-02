@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.detail

import android.content.Context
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlinx.coroutines.delay

/**
 * The Tips demo's hand on the desktop album page: it selects songs and closes the scrapbook from outside
 * ([ask], as a click would), scrolls the list, and answers a song's menu itself (the real one is a window over the
 * app). While one is provided the page's one-time hint stays unused, and 被提及 reads no database. Null in the app.
 */
internal class AlbumDesktopDemo(val onSongMenu: (songId: String) -> Unit) {
    class Ask(val songId: String?)

    /** The last click: a song (its scrapbook opens), or null for the scrapbook's close button. */
    var ask by mutableStateOf<Ask?>(null)
        private set
    val listState = LazyListState()

    fun select(songId: String?) {
        ask = Ask(songId)
    }
}

internal val LocalAlbumDesktopDemo = staticCompositionLocalOf<AlbumDesktopDemo?> { null }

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
    onToggleKept: () -> Unit,
    scrapbookOpen: Boolean,
    onScrapbookOpenChange: (Boolean) -> Unit,
    selectedSongId: String?,
    onSongSelect: (songId: String) -> Unit,
    scrapbook: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val demo = LocalAlbumDesktopDemo.current
    val listState = demo?.listState ?: rememberLazyListState()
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
                    AlbumDesktopHero(content = content, onEditComment = onEditComment, onToggleKept = onToggleKept)
                },
                footer = { Spacer(Modifier.height(16.dp)) },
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
        // How the list works, once (D8, owner 2026-12-16: it was a permanent line under the songs): the first album
        // page in the desktop layout says it for 3 s; Tips shows it (HomeBubbleTip.DesktopLayout).
        if (demo == null) AlbumDesktopHint(modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

/** The one-time hint: a pill on the inverse surface that rises in, stays [AlbumDesktopHintMs] and sinks away. */
@Composable
private fun AlbumDesktopHint(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!DesktopAlbumHintStore.takeFirstShow(context)) return@LaunchedEffect
        visible = true
        delay(AlbumDesktopHintMs)
        visible = false
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = YoinMotion.slideInVertically(YoinMotionRole.Expressive) { it / 2 } + YoinMotion.fadeIn(YoinMotionRole.Expressive),
        exit = YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it / 2 } + YoinMotion.fadeOut(YoinMotionRole.Standard),
    ) {
        Surface(
            shape = YoinShapeTokens.ExtraLarge,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 6.dp,
            modifier = Modifier
                .testTag(AlbumDesktopHintTag)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(
                text = stringResource(R.string.desktop_album_hint),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

/** How long the one-time hint stays (owner: 「3 秒钟后消失」). */
internal const val AlbumDesktopHintMs = 3_000L

internal const val AlbumDesktopHintTag = "albumDesktop.hint"

/**
 * Whether the album page's one-time hint has been shown, per device (the person learns the mouse, not the account),
 * beside the app's other one-time hints.
 */
internal object DesktopAlbumHintStore {
    private const val PREFS_NAME = "yoin_ui_hints"
    private const val KEY_SHOWN = "desktop_album_hint_shown"

    /** True the first time only: marks it shown as it answers, so a second page opened at once doesn't repeat it. */
    fun takeFirstShow(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SHOWN, false)) return false
        prefs.edit { putBoolean(KEY_SHOWN, true) }
        return true
    }
}

/**
 * The cover and the album's own blocks (score, last play, comment) above the list, scrolling with it:
 * side by side where the list is wide, the blocks under a smaller cover where it is narrow (the panel
 * and the scrapbook both open).
 */
@Composable
private fun AlbumDesktopHero(
    content: AlbumDetailUiState.Content,
    onEditComment: () -> Unit,
    onToggleKept: () -> Unit,
) {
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
                onToggleKept = onToggleKept,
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
