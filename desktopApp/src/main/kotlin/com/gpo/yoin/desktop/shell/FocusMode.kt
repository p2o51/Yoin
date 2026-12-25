package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.FocusBackdrop
import com.gpo.yoin.desktop.ported.component.LyricsList
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.focus_leave
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** Focus's controls fade after this long without the pointer moving (SPEC item 6). */
const val FocusIdleMs = 4_000L

/** The artist and title under Focus's cover (20 dp gap + two lines + 8 dp), for levelling the lyrics with the cover. */
private const val FocusMetaHeight = 92f

/**
 * Whole-window Focus (⌘L, prototype dkFocus V1): the aurora and dot matrix in the cover's colours, the
 * cover with artist and title on the left, the lyrics large on the right; the bottom bar and the leave
 * key fade out after [FocusIdleMs] at ease and come back when the pointer moves. [endInset] is the room Windows'
 * caption buttons take at the top right.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FocusMode(app: YoinApp, m: ShellLayout.Metrics, endInset: Float = LocalTitleBar.current?.rightInset ?: 0f) {
    // Counted always (an atomic increment): the latency probe and the tests read how often this recomposes.
    androidx.compose.runtime.SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("focus") }
    // YOI-61 phase 4: slice playback to (current, isPlaying) and read position directly from the StateFlow inside
    // produceState so 4 Hz player position updates recompose FocusMode 0 times/s too.
    val playingPair by remember(app) { app.playback.map { it.current to it.isPlaying }.distinctUntilChanged() }
        .collectAsState(app.playback.value.current to app.playback.value.isPlaying)
    val item = remember(playingPair.first) { playingPair.first?.let(app::itemFor) }
    val isPlaying = playingPair.second
    // YOI-61 phase 3: the pointer moving only nudges a channel (no state write), so moving the mouse over Focus
    // recomposes nothing; `idle` changes only when the controls actually fade out or come back.
    val activity = remember { Channel<Unit>(Channel.CONFLATED) }
    var idle by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(activity) {
        activity.trySend(Unit)
        activity.receiveAsFlow().collectLatest {
            idle = false
            delay(FocusIdleMs)
            idle = true
        }
    }
    // Read only in layers (draw) and through `barShown`: the fade itself recomposes nothing either.
    val chrome = animateFloatAsState(if (idle) 0f else 1f, YoinMotion.slowEffectsSpec())
    val barShown by remember { derivedStateOf { chrome.value > 0.01f } }
    val ly by app.lyrics.collectAsState()
    val pos = rememberPositionState(app.playback)
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onPointerEvent(PointerEventType.Move) { activity.trySend(Unit) }
            .onPointerEvent(PointerEventType.Press) { activity.trySend(Unit) },
    ) {
        FocusBackdrop(isPlaying)
        val w = maxWidth.value
        val h = maxHeight.value
        val mine = ly?.takeIf { it.first == item?.key }?.second
        val lyrics = mine?.lyrics?.takeIf { it.lines.isNotEmpty() }
        // Two columns with lyrics, the cover alone in the middle without. While a song's lyrics are looked up the layout
        // stays as it was (the column empty), so changing songs doesn't throw the cover to the middle and back.
        val lastColumns = remember { booleanArrayOf(true) }
        val columns = if (mine == null) lastColumns[0] else lyrics != null
        androidx.compose.runtime.SideEffect { lastColumns[0] = columns }
        val margin = (0.06f * w).coerceIn(24f, 56f)
        if (item != null) {
            if (columns) {
                val leftW = (0.42f * w).coerceIn(260f, 640f)
                val cover = minOf(leftW - margin - 8f, h * 0.52f)
                val rw = w - leftW - 2 * margin
                val fs = (0.052f * rw).coerceIn(22f, 46f)
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(leftW.dp).fillMaxHeight().padding(start = margin.dp), contentAlignment = Alignment.CenterStart) {
                        CoverMeta(item.track.coverUrl, item.track.artist, item.track.title, cover)
                    }
                    if (lyrics == null) return@Row
                    // The 5 Hz position reaches the lyrics only when it changes the line.
                    // YOI-70: while the progress bar is dragged, the line at the drag.
                    val line by remember(lyrics) { derivedStateOf { lyrics.lineIndexAt(app.lyricTools.previewMs ?: pos.value) } }
                    LyricsList(
                        lines = lyrics.lines,
                        songKey = item.key,
                        currentIndex = line,
                        onSeek = { app.lyricTools.follow(); app.player.seekTo(it) },
                        // Lyrics, not a title: the static text cut at every size (D2's display cut is for titles), so a line
                        // keeps its width when it becomes current in the rounded cut.
                        lineStyle = MaterialTheme.typography.headlineMedium.copy(
                            fontFamily = GoogleSansFlex, fontSize = fs.sp, lineHeight = (fs * 1.3f).sp, fontWeight = FontWeight.Medium,
                        ),
                        // The current line level with the cover's middle (the cover block, title under it, is
                        // centred in the window), as Android / iPad Focus (YOI-43: it sat near the bottom).
                        modifier = Modifier.weight(1f).fillMaxHeight().padding(end = margin.dp),
                        anchor = ((h / 2f - FocusMetaHeight / 2f) / h).coerceIn(0.4f, 0.5f),
                        linePadding = 10.dp,
                        fadeTop = (h * 0.16f).dp,
                        fadeBottom = (h * 0.2f).dp,
                        horizontalPadding = margin.dp,
                        translations = mine?.translations.orEmpty(),
                        showTranslation = app.showTranslation,
                        following = app.lyricTools.following,
                        recenterTick = app.lyricTools.recenterTick,
                        onUserScroll = app.lyricTools::userScrolled,
                        selection = rememberLyricsSelection(app, mine),
                    )
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CoverMeta(item.track.coverUrl, item.track.artist, item.track.title, minOf(h * 0.5f, 520f), centred = true)
                }
            }
        }
        // The leave key, top right, with the lyric tools before it; they fade with the bar (not while lines are picked).
        // Clear of Windows' caption buttons, and keeping their own presses (YOI-167: the system's close button lay
        // over the leave key, so leaving Focus quit Yoin).
        androidx.compose.foundation.layout.Row(
            Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 16.dp + endInset.dp)
                .titleKeys(LocalTitleBar.current)
                .graphicsLayer { alpha = if (app.lyricTools.selecting) 1f else chrome.value },
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item != null) {
                LyricsToolPill(
                    app, item, Anchors.LYRICS_TOOLS_FOCUS, hasLines = lyrics != null, synced = lyrics?.synced == true,
                    container = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f), keySize = 40.dp, iconSize = 20.dp, tipAbove = false,
                )
            }
            Box(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f))) {
                RoundKey(YoinSymbols.CloseFullscreen, stringResource(Res.string.focus_leave), { app.focusMode = false }, keys = "Esc", size = 44.dp, iconSize = 20.dp)
            }
        }
        // V1 keeps its own bar in Focus (translucent over the aurora), fading at ease.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .graphicsLayer { alpha = chrome.value; translationY = (1f - chrome.value) * YoinMotion.offsetFrom(24.dp.toPx()) },
        ) {
            if (barShown) BottomBar(app, m, translucent = true)
        }
    }
}

@Composable
private fun CoverMeta(url: String?, artist: String, title: String, size: Float, centred: Boolean = false) {
    val rounded = GoogleSansFlexRounded
    Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        AnimatedContent(url, transitionSpec = { fadeIn(YoinMotion.slowEffectsSpec()) togetherWith fadeOut(YoinMotion.defaultEffectsSpec()) }) { u ->
            CoverImage(
                u, Modifier.size(size.dp).shadow(24.dp, YoinArtworkShapes.NowPlayingCover, clip = false),
                YoinArtworkShapes.NowPlayingCover, requestSize = (size * 1.2f).dp,
            )
        }
        Text(
            artist, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 20.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            title, style = MaterialTheme.typography.headlineMedium.copy(fontFamily = rounded, fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
            // Centred under a centred cover with its artist (no lyrics), else it sat flush left under a centred artist.
            textAlign = if (centred) androidx.compose.ui.text.style.TextAlign.Center else null,
            modifier = Modifier.width(size.dp),
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
    }
}
