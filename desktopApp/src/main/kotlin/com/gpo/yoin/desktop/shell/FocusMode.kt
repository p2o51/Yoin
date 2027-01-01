package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.areAnyPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Whole-window Focus (⌘L, prototype dkFocus V1): the aurora and dot matrix in the cover's colours, the
 * cover with artist and title on the left, the lyrics large on the right. It opens with no keys on it; the bar (with the
 * key that leaves; Esc leaves too) comes at the bottom edge and the lyric tools at the top one, and both go again by
 * [FocusEdges]. What is hidden isn't there: nothing to click, to Tab to or to read out. [endInset] is the room Windows'
 * caption buttons take at the top right.
 */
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
    // YOI-61 phase 3: the pointer moving over Focus recomposes nothing; only reaching or leaving an edge writes state.
    val bar = rememberEdgeKeys(
        wanted = app.popover?.anchor in BarAnchors,
        busy = app.popover != null || app.menu != null || app.lyricTools.previewMs != null,
    )
    val tools = rememberEdgeKeys(
        wanted = app.lyricTools.selecting || app.popover?.anchor == Anchors.LYRICS_TOOLS_FOCUS,
        busy = app.popover != null || app.menu != null,
    )
    val root = remember { FocusRequester() }
    val barFocus = remember { FocusRequester() }
    // Focus takes the keyboard from whatever was under it (a search field kept typing there).
    LaunchedEffect(Unit) { root.requestFocus() }
    val settled = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) {
        delay(FocusEdges.ENTRY_MS)
        settled[0] = true
    }
    val tabbing = rememberCoroutineScope()
    val ly by app.lyrics.collectAsState()
    val pos = rememberPositionState(app.playback)
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .focusRequester(root)
            // Tab brings the keys and goes to the first of them; once they are there it walks on as anywhere.
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || e.key != Key.Tab || bar.shown || tools.shown) return@onKeyEvent false
                bar.call()
                tabbing.launch {
                    withFrameNanos { }
                    withFrameNanos { }
                    barFocus.requestFocus(FocusDirection.Enter)
                }
                true
            }
            .focusable()
            .pointerInput(Unit) { watchEdges(bar, tools) { settled[0] } },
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
        val meta = item?.let { FocusTitle(it.track.title, it.track.artist) }
        if (item != null) {
            if (columns) {
                val leftW = (0.42f * w).coerceIn(260f, 640f)
                val cover = minOf(leftW - margin - 8f, h * 0.52f)
                val oneLine = meta!!.fits(cover)
                val rw = w - leftW - 2 * margin
                val fs = (0.052f * rw).coerceIn(22f, 46f)
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(leftW.dp).fillMaxHeight().padding(start = margin.dp), contentAlignment = Alignment.CenterStart) {
                        CoverMeta(item.track.coverUrl, meta, cover, oneLine)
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
                        anchor = ((h / 2f - FocusTitleRule.height(oneLine) / 2f) / h).coerceIn(0.4f, 0.5f),
                        linePadding = 10.dp,
                        fadeTop = (h * 0.16f).dp,
                        fadeBottom = (h * 0.2f).dp,
                        horizontalPadding = margin.dp,
                        translations = mine.translations,
                        showTranslation = app.showTranslation,
                        following = app.lyricTools.following,
                        recenterTick = app.lyricTools.recenterTick,
                        onUserScroll = app.lyricTools::userScrolled,
                        selection = rememberLyricsSelection(app, mine),
                    )
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val cover = minOf(h * 0.5f, 520f)
                    CoverMeta(item.track.coverUrl, meta!!, cover, meta.fits(cover), centred = true)
                }
            }
        }
        // The lyric tools, top right, clear of Windows' caption buttons and keeping their own presses (YOI-167).
        EdgeKeysBox(tools, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 16.dp + endInset.dp).titleKeys(LocalTitleBar.current)) {
            if (item != null) {
                LyricsToolPill(
                    app, item, Anchors.LYRICS_TOOLS_FOCUS, hasLines = lyrics != null, synced = lyrics?.synced == true,
                    container = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.8f), keySize = 40.dp, iconSize = 20.dp, tipAbove = false,
                )
            }
        }
        // V1 keeps its own bar in Focus (translucent over the aurora).
        EdgeKeysBox(bar, Modifier.align(Alignment.BottomCenter).fillMaxWidth().focusRequester(barFocus)) { BottomBar(app, m, inFocus = true) }
    }
}

/** What the bar's keys open: a popover hanging there keeps, or brings, the bar. */
private val BarAnchors = setOf(Anchors.HEART, Anchors.QUEUE, Anchors.DEVICES)

/** One edge's keys: shown while [pointer] is at the edge, the keyboard is in them or something [wanted] them, and [FocusEdges.STAY_MS] after. */
private class EdgeKeys {
    var pointer by mutableStateOf(false)
    var keyboard by mutableStateOf(false)
    var shown by mutableStateOf(false)
    private var calls by mutableIntStateOf(0)
    val called: Int get() = calls

    /** Shows them as if the pointer had just been there. */
    fun call() {
        shown = true
        calls++
    }
}

/** [busy]: something opened from them is up, so they stay; it doesn't bring them. */
@Composable
private fun rememberEdgeKeys(wanted: Boolean, busy: Boolean): EdgeKeys {
    val keys = remember { EdgeKeys() }
    val used = keys.pointer || keys.keyboard || wanted
    LaunchedEffect(used, busy, keys.called) {
        if (used) {
            keys.shown = true
        } else if (!busy) {
            delay(FocusEdges.STAY_MS)
            keys.shown = false
        }
    }
    return keys
}

@Composable
private fun EdgeKeysBox(keys: EdgeKeys, modifier: Modifier, content: @Composable () -> Unit) {
    // Read only in the layer (draw) and through `there`: the fade itself recomposes nothing.
    val fade = animateFloatAsState(if (keys.shown) 1f else 0f, YoinMotion.slowEffectsSpec())
    val there by remember { derivedStateOf { fade.value > 0.01f } }
    if (!keys.shown && !there) return
    DisposableEffect(keys) { onDispose { keys.keyboard = false } }
    Box(modifier.onFocusChanged { keys.keyboard = it.hasFocus }.focusGroup().graphicsLayer { alpha = fade.value }) { content() }
}

/**
 * Which edge the pointer is at ([FocusEdges]); every event ends here, so none goes through to the window underneath
 * (a click beside the lyrics opened an album on the hidden Home). A drag keeps the edge it began at.
 */
private suspend fun PointerInputScope.watchEdges(bar: EdgeKeys, tools: EdgeKeys, settled: () -> Boolean) {
    var last: Offset? = null
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            val at = e.changes.first().position
            val moved = last != null && last != at
            last = at
            val edge = if (e.type == PointerEventType.Exit) null else FocusEdges.at(at.y.toDp().value, size.height.toDp().value)
            val dragging = e.type == PointerEventType.Move && e.buttons.areAnyPressed
            if (!dragging && (edge == null || settled() && (moved || e.type == PointerEventType.Press))) {
                bar.pointer = edge == FocusEdges.Edge.BOTTOM
                tools.pointer = edge == FocusEdges.Edge.TOP
            }
        }
    }
}

/** The playing song's title and artist in Focus, measured: whether they share a line under a cover. */
private class FocusTitleText(val title: String, val artist: String, val titleStyle: TextStyle, val artistStyle: TextStyle, private val titleWidth: Float, private val artistWidth: Float) {
    fun fits(room: Float) = FocusTitleRule.oneLine(titleWidth, artistWidth, room)
}

@Composable
private fun FocusTitle(title: String, artist: String): FocusTitleText {
    val titleStyle = MaterialTheme.typography.headlineMedium.copy(fontFamily = GoogleSansFlexRounded, fontWeight = FontWeight.SemiBold)
    // A size up from the small line over a title: beside one it has to hold its own.
    val artistStyle = MaterialTheme.typography.titleMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(title, artist, titleStyle, artistStyle, measurer, density) {
        fun width(text: String, style: TextStyle) = with(density) { measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toDp().value }
        FocusTitleText(title, artist, titleStyle, artistStyle, width(title, titleStyle), width(artist, artistStyle))
    }
}

@Composable
private fun CoverMeta(url: String?, meta: FocusTitleText, size: Float, oneLine: Boolean, centred: Boolean = false) {
    Column(horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        AnimatedContent(url, transitionSpec = { fadeIn(YoinMotion.slowEffectsSpec()) togetherWith fadeOut(YoinMotion.defaultEffectsSpec()) }) { u ->
            CoverImage(
                u, Modifier.size(size.dp).shadow(24.dp, YoinArtworkShapes.NowPlayingCover, clip = false),
                YoinArtworkShapes.NowPlayingCover, requestSize = (size * 1.2f).dp,
            )
        }
        val artist = MaterialTheme.colorScheme.onSurfaceVariant
        val title = MaterialTheme.colorScheme.onSurface
        if (oneLine) {
            // The title from the cover's left edge, the artist to its right one, on one baseline.
            Row(Modifier.padding(top = 20.dp).width(size.dp).testTag(FocusTags.ONE_LINE), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(meta.title, style = meta.titleStyle, color = title, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
                Text(meta.artist, style = meta.artistStyle, color = title.copy(alpha = 0.8f), maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
            }
        } else {
            Text(
                meta.artist, style = MaterialTheme.typography.titleSmall, color = artist,
                modifier = Modifier.padding(top = 20.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                meta.title, style = meta.titleStyle, color = title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                // Centred under a centred cover with its artist (no lyrics), else it sat flush left under a centred artist.
                textAlign = if (centred) TextAlign.Center else null,
                modifier = Modifier.width(size.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** Test tags of Focus. */
object FocusTags {
    const val ONE_LINE = "focus.title.oneLine"
    const val LEAVE = "focus.leave"
}
