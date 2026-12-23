package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.showYoinSnackbar
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.nowplaying.ActionGlowKind
import com.gpo.yoin.ui.nowplaying.LocalNowPlayingTransportSignal
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingTransportSignal
import com.gpo.yoin.ui.nowplaying.PickerLikedKind
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
import com.gpo.yoin.ui.nowplaying.PlaylistPickerContent
import com.gpo.yoin.ui.nowplaying.PlaylistPickerRow
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
import com.gpo.yoin.ui.nowplaying.SaveHandle
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Hold the heart in Now Playing: the Add to playlist sheet comes up. Tick two playlists, swipe the sheet down,
 * and the line at the foot says where the song went. The page, the sheet's body and the line are the app's own.
 */
@Composable
internal fun HeartToPlaylistDemo(playing: Boolean) {
    val position by rememberDemoPlayhead(playing)
    val signal = remember { NowPlayingTransportSignal() }
    val frame = remember { DemoFrame() }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    val rows = demoPlaylistRows()
    var open by remember { mutableStateOf(false) }
    var picks by remember { mutableStateOf(DemoPicksAtRest) }
    var pullPx by remember { mutableFloatStateOf(0f) }
    // On screen still, its way out included.
    var sheetUp by remember { mutableStateOf(false) }
    // Leaving the sheet writes what was ticked and says so, as the picker's own summary does.
    val leave: () -> Unit = {
        if (open) {
            open = false
            val added = picks.staged.keys.filter { picks.isPending(it) && picks.isOn(it) }.mapNotNull { rows[it]?.name }
            if (added.isNotEmpty()) {
                val message = if (added.size == 1) {
                    resources.getString(R.string.np_msg_added_to, added[0])
                } else {
                    resources.getQuantityString(R.plurals.np_msg_added_to_more, added.size - 1, added[0], added.size - 1)
                }
                scope.launch {
                    // Once the sheet has gone, as in the app.
                    snapshotFlow { sheetUp }.first { !it }
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showYoinSnackbar(
                        message = message,
                        actionLabel = resources.getString(R.string.np_msg_playlist_undo),
                        icon = YoinSymbols.Playlist,
                        duration = SnackbarDuration.Long,
                    )
                }
            }
        }
    }
    DemoPhone(playing = playing, tall = true, ownRoot = true, script = {
        open = false
        snackbar.currentSnackbarData?.dismiss()
        delay(400)
        picks = DemoPicksAtRest
        moveTo("heart")
        delay(150)
        hold {
            signal.glow(ActionGlowKind.GatherInto, frame.rectOf(this, "heart"))
            open = true
        }
        delay(700)
        FirstPicks.forEach { key ->
            moveTo("playlist:$key", fx = 0.7f)
            delay(120)
            tap { picks = picks.toggle(key) }
            delay(250)
        }
        delay(150)
        // Down by the handle: the sheet comes with the finger, and leaves when it lets go.
        moveTo("pickerHandle")
        press.animateTo(1f, tween(80))
        val from = y.value
        y.animateTo(from + SwipeDown, tween(420)) { pullPx = (value - from) * frame.size.height }
        leave()
        press.animateTo(0f, tween(140))
        lift()
        // The message comes once the sheet has gone; none comes when the ticks were put back.
        withTimeoutOrNull(1_500) { snapshotFlow { snackbar.currentSnackbarData }.first { it != null } }
        delay(1_700)
        snackbar.currentSnackbarData?.dismiss()
        delay(300)
    }) {
        DemoFrameReader(frame)
        CompositionLocalProvider(LocalNowPlayingTransportSignal provides signal) {
            DemoNowPlayingScreen(
                playing = playing,
                positionMs = { position },
                stageMode = NowPlayingStageMode.Compact,
                detailPage = NowPlayingDetailPage.Lyrics,
                onAddToPlaylist = {
                    picks = DemoPicksAtRest
                    open = true
                },
            )
        }
        DemoPlaylistSheet(
            open = open,
            rows = rows,
            picks = picks,
            pullPx = { pullPx },
            onPull = { pullPx = it },
            onShown = { sheetUp = it },
            onToggle = { picks = picks.toggle(it) },
            onToggleLiked = { picks = picks.toggleLiked() },
            onDismiss = leave,
        )
        // The shell's snackbar, clear of the bar's reserve.
        YoinSnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = LocalShellChromeInsets.current.calculateBottomPadding(), start = 12.dp, end = 12.dp),
        )
    }
}

/** PlaylistPickerSheet's body (the real one, [PlaylistPickerContent]) in a sheet of the phone's own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.DemoPlaylistSheet(
    open: Boolean,
    rows: Map<String, PlaylistPickerRow>,
    picks: PlaylistPicks,
    pullPx: () -> Float,
    onPull: (Float) -> Unit,
    onShown: (Boolean) -> Unit,
    onToggle: (String) -> Unit,
    onToggleLiked: () -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BottomSheetDefaults.ScrimColor)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.slideInVertically(YoinMotionRole.Expressive) { it },
        exit = YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        DisposableEffect(Unit) {
            onShown(true)
            // Gone: the next one comes up from rest.
            onDispose {
                onPull(0f)
                onShown(false)
            }
        }
        Surface(
            shape = BottomSheetDefaults.ExpandedShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .graphicsLayer { translationY = pullPx() }
                .demoSheetFoot(MaterialTheme.colorScheme.surfaceContainer)
                .draggable(
                    state = rememberDraggableState { onPull((pullPx() + it).coerceAtLeast(0f)) },
                    orientation = Orientation.Vertical,
                    onDragStopped = { velocity ->
                        if (pullPx() > PullToLeave.value || velocity > 0f) onDismiss() else onPull(0f)
                    },
                )
                .fillMaxWidth()
                .topBarsPadding(),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(modifier = Modifier.demoTarget("pickerHandle")) { SaveHandle(onClick = onDismiss) }
                PlaylistPickerContent(
                    state = PlaylistPickerUiState(
                        targets = listOf(MediaId.parse(DemoSongId)),
                        songTitle = DemoTrackTitles[0],
                        songArtist = DemoAlbums[0].artist,
                        likedKind = PickerLikedKind.Favorites,
                        rows = rows,
                        order = rows.keys.toList(),
                        list = PlaylistPickerUiState.ListState.Ready,
                        picks = picks,
                        canCreate = true,
                    ),
                    actions = PlaylistPickerActions(
                        onToggle = onToggle,
                        onToggleLiked = onToggleLiked,
                        onNewPlaylist = {},
                        onUnstageNew = {},
                        onQuery = {},
                        onSort = {},
                        onDismiss = onDismiss,
                    ),
                    modifier = Modifier.fillMaxHeight(),
                )
            }
        }
    }
}

/** The demo's playlists by key, in the sheet's order; the first already holds the song. */
@Composable
private fun demoPlaylistRows(): Map<String, PlaylistPickerRow> {
    val covers = demoCoverUrls()
    return remember(covers) {
        val now = System.currentTimeMillis()
        DemoPlaylistNames.mapIndexed { i, name ->
            PlaylistPickerRow(
                key = "p$i",
                id = MediaId.subsonic("tip-playlist-$i"),
                name = name,
                songCount = 12 + i * 9,
                coverUrl = covers[(i + 1) % covers.size],
                updatedAtMs = now - DemoUpdatedDaysAgo[i] * 86_400_000L,
                libraryIndex = i,
                collaborative = false,
            )
        }.associateBy { it.key }
    }
}

private val DemoPlaylistNames = listOf(
    "Evening walk", // i18n-allow: demo playlist name
    "Slow mornings", // i18n-allow: demo playlist name
    "Rainy day", // i18n-allow: demo playlist name
    "Long drive", // i18n-allow: demo playlist name
    "Reading", // i18n-allow: demo playlist name
    "Kitchen", // i18n-allow: demo playlist name
    "Late train", // i18n-allow: demo playlist name
)

/** When each was last updated, newest first; under two weeks, so the row's words don't turn with the month. */
private val DemoUpdatedDaysAgo = listOf(0, 1, 2, 3, 5, 8, 11)

/** The song is in the first playlist and in Favorites (its heart is on). */
private val DemoPicksAtRest = PlaylistPicks(holding = mapOf("p0" to true), likedInitial = true)

/** The playlists the demo ticks. */
private val FirstPicks = listOf("p1", "p3")

/** How far down the screen the demo swipes the sheet (a fraction of it). */
private const val SwipeDown = 0.3f

/** How far the user's own pull takes before letting go leaves the sheet. */
private val PullToLeave = 56.dp
