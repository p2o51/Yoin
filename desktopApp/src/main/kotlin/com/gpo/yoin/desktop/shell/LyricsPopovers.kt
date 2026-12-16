package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.providerName
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.ported.component.edgeFade
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.action_close
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.lyrics_apply
import com.gpo.yoin.desktop.res.lyrics_edit
import com.gpo.yoin.desktop.res.lyrics_edit_hint
import com.gpo.yoin.desktop.res.lyrics_find
import com.gpo.yoin.desktop.res.lyrics_find_footer
import com.gpo.yoin.desktop.res.lyrics_find_hint
import com.gpo.yoin.desktop.res.lyrics_in_use
import com.gpo.yoin.desktop.res.lyrics_no_results
import com.gpo.yoin.desktop.res.lyrics_none_found
import com.gpo.yoin.desktop.res.lyrics_paste_more
import com.gpo.yoin.desktop.res.lyrics_search_failed
import com.gpo.yoin.desktop.res.lyrics_searching
import com.gpo.yoin.shared.data.lyrics.LyricsCandidate
import com.gpo.yoin.shared.data.lyrics.ProviderSection
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

object FindLyricsTags {
    const val SURFACE = "lyrics.find"
    const val FIELD = "lyrics.find.field"
    const val PASTE = "lyrics.find.paste"
    fun section(provider: String) = "lyrics.find.section.$provider"
    fun row(provider: String, songId: String) = "lyrics.find.row.$provider.$songId"
}

object EditLyricsTags {
    const val SURFACE = "lyrics.edit"
    const val FIELD = "lyrics.edit.field"
    const val APPLY = "lyrics.edit.apply"
    const val CANCEL = "lyrics.edit.cancel"
}

/** Which side of its anchor a lyric popover opens on: above the panel's pill (at the panel's foot), below anything else. */
internal fun lyricsPopSide(anchorId: String) = if (anchorId == Anchors.LYRICS_TOOLS_PANEL) PopSide.ABOVE else PopSide.BELOW

/**
 * Find lyrics' state (Android `LyricsSearchState`): the query, each provider's section (placeholders while searching),
 * the candidate being applied, the keyboard's highlight (an index into [candidates]).
 */
@Stable
class FindLyricsState(private val app: YoinApp, val item: TrackItem, private val scope: CoroutineScope) {
    var query by mutableStateOf(app.lyricTools.searchQueryFor(item))
    var searchedFor by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var sections by mutableStateOf<List<ProviderSection>>(emptyList())
        private set
    var applying by mutableStateOf<LyricsCandidate?>(null)
        private set
    var highlight by mutableIntStateOf(-1)
    val field = FocusRequester()
    private var job: Job? = null

    val candidates: List<LyricsCandidate> get() = sections.flatMap { it.candidates }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        searchedFor = q
        loading = true
        failed = false
        highlight = -1
        sections = app.lyricTools.providerNames.map { ProviderSection(it, emptyList(), null) }
        job = scope.launch {
            val r = app.lyricTools.search(q)
            if (searchedFor != q) return@launch
            loading = false
            r.onSuccess { sections = it }.onFailure { failed = true; sections = emptyList() }
        }
    }

    fun apply(c: LyricsCandidate) {
        if (applying != null) return
        applying = c
        scope.launch {
            val ok = app.lyricTools.apply(item, c.providerName, c.songId)
            applying = null
            if (ok && app.popover.let { it is Popover.FindLyrics && it.item.key == item.key }) app.popover = null
        }
    }

    fun move(by: Int) {
        val n = candidates.size
        if (n == 0) return
        highlight = if (highlight < 0) (if (by > 0) 0 else n - 1) else (highlight + by + n) % n
    }
}

/** Find lyrics (Android's lyrics search sheet, as a popover on the lyric tools). */
@Composable
fun FindLyricsPopover(app: YoinApp, p: Popover.FindLyrics, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember(p) { FindLyricsState(app, p.item, scope) }
    fun close() {
        if (app.popover == p) app.popover = null
    }
    KeyLayerEffect(app, enabled = visible) { k ->
        when (k.key) {
            PopKey.ESCAPE -> { close(); true }
            PopKey.DOWN -> { state.move(1); true }
            PopKey.UP -> { state.move(-1); true }
            PopKey.ENTER, PopKey.CMD_ENTER -> {
                val c = state.candidates.getOrNull(state.highlight)
                if (c != null) state.apply(c) else state.search()
                true
            }
            else -> false
        }
    }
    LaunchedEffect(state) {
        state.search()
        delay(60)
        runCatching { state.field.requestFocus() }
    }
    DisposableEffect(state) { onDispose { app.typing = false } }
    AnchoredSurface(
        anchor = anchor, side = lyricsPopSide(p.anchor), visible = visible, align = PopAlign.CENTER,
        onGone = { app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 380.dp,
        onOutside = { close() },
        modifier = Modifier.testTag(FindLyricsTags.SURFACE),
    ) {
        FindLyricsContent(app, state, ::close)
    }
}

@Composable
private fun FindLyricsContent(app: YoinApp, state: FindLyricsState, close: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column {
        PopHeader(stringResource(Res.string.lyrics_find), songLine(state.item), close)
        // The query: the song's title and artist to start; ↵ searches again.
        var focused by remember { mutableStateOf(false) }
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 6.dp).fillMaxWidth().height(36.dp)
                .clip(YoinShapeTokens.Full).background(c.surfaceContainerHighest)
                .then(if (focused) Modifier.border(2.dp, c.primary, YoinShapeTokens.Full) else Modifier)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(YoinSymbols.Search, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (state.query.isEmpty()) Text(stringResource(Res.string.lyrics_find_hint), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                BasicTextField(
                    state.query, { state.query = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                    cursorBrush = SolidColor(c.primary),
                    modifier = Modifier.fillMaxWidth().testTag(FindLyricsTags.FIELD).focusRequester(state.field)
                        .onFocusChanged { focused = it.isFocused; app.typing = it.isFocused },
                )
            }
            if (state.loading) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Kbd(RETURN_KEY)
            }
        }
        val listState = rememberLazyListState()
        val inUse = app.lyricTools.inUse(state.item)
        Box(Modifier.weight(1f, fill = false)) {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 380.dp).edgeFade(0.dp, 20.dp),
                state = listState,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 8.dp, end = 8.dp, bottom = 12.dp),
            ) {
                if (state.failed) {
                    item(key = "failed") { StatusLine(stringResource(Res.string.lyrics_search_failed), error = true) }
                } else if (!state.loading && state.searchedFor != null && state.candidates.isEmpty() && state.sections.all { it.errorMessage == null }) {
                    item(key = "none") { StatusLine(stringResource(Res.string.lyrics_none_found)) }
                } else {
                    var index = 0
                    state.sections.forEach { section ->
                        item(key = "h:" + section.providerName) {
                            Text(
                                stringResource(providerName(section.providerName)),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = c.primary,
                                modifier = Modifier.testTag(FindLyricsTags.section(section.providerName))
                                    .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                            )
                        }
                        when {
                            section.errorMessage != null -> item(key = "e:" + section.providerName) { StatusLine(stringResource(Res.string.lyrics_search_failed), error = true) }
                            section.candidates.isEmpty() && state.loading -> item(key = "l:" + section.providerName) { StatusLine(stringResource(Res.string.lyrics_searching), loading = true) }
                            section.candidates.isEmpty() -> item(key = "n:" + section.providerName) { StatusLine(stringResource(Res.string.lyrics_no_results)) }
                            else -> section.candidates.forEach { cand ->
                                val i = index++
                                item(key = "c:" + cand.providerName + ":" + cand.songId) {
                                    CandidateRow(
                                        cand,
                                        highlighted = i == state.highlight,
                                        applying = state.applying == cand,
                                        inUse = inUse?.first == cand.providerName && inUse.second == cand.songId,
                                        enabled = state.applying == null,
                                    ) { state.highlight = i; state.apply(cand) }
                                }
                            }
                        }
                    }
                }
            }
            FittedScrollbar(listState)
        }
        // How it works, and the way to lyrics no service has.
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(Res.string.lyrics_find_footer), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            PopTextButton(stringResource(Res.string.lyrics_paste_more), Modifier.testTag(FindLyricsTags.PASTE)) {
                app.popover = Popover.EditLyrics(state.item, (app.popover as? Popover.FindLyrics)?.anchor ?: Anchors.LYRICS_TOOLS_PANEL)
            }
        }
    }
}

@Composable
private fun PopHeader(title: String, subtitle: String, close: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoundKey(YoinSymbols.Close, stringResource(Res.string.action_close), close, keys = "Esc", size = 32.dp, iconSize = 18.dp)
    }
}

private fun songLine(item: TrackItem) = listOf(item.track.title, item.track.artist).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun StatusLine(text: String, loading: Boolean = false, error: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (loading) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One result (52 tall): title, artist; "In use" on the one the song shows now, a spinner while it is applied. */
@Composable
private fun CandidateRow(cand: LyricsCandidate, highlighted: Boolean, applying: Boolean, inUse: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().height(52.dp).testTag(FindLyricsTags.row(cand.providerName, cand.songId)).clip(YoinShapeTokens.Medium)
            .background(if (highlighted) c.onSurface.copy(alpha = 0.10f) else if (hovered && enabled) c.onSurface.copy(alpha = 0.08f) else Color.Transparent)
            .then(if (highlighted) Modifier.border(2.dp, c.primary.copy(alpha = 0.7f), YoinShapeTokens.Medium) else Modifier)
            .hoverable(source).then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(source, null, enabled = enabled, onClick = onClick)
            .padding(start = 12.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(cand.title, style = MaterialTheme.typography.bodyLarge, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(cand.artist, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            applying -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            inUse -> Box(Modifier.clip(YoinShapeTokens.Full).background(c.secondaryContainer).padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(stringResource(Res.string.lyrics_in_use), style = MaterialTheme.typography.labelSmall, color = c.onSecondaryContainer)
            }
        }
    }
}

/** Edit lyrics (Android's LRC editor `LyricsApplyDialog`, as a popover): the song's lyrics as text; Apply keeps them for it. */
@Composable
fun EditLyricsPopover(app: YoinApp, p: Popover.EditLyrics, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var text by remember(p) { mutableStateOf(app.lyricTools.editableText(p.item)) }
    var busy by remember(p) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    fun close() {
        if (app.popover == p) app.popover = null
    }
    fun apply() {
        if (text.isBlank() || busy) return
        busy = true
        scope.launch {
            if (app.lyricTools.applyText(p.item, text)) close()
            busy = false
        }
    }
    KeyLayerEffect(app, enabled = visible) { k ->
        when (k.key) {
            PopKey.ESCAPE -> { close(); true }
            PopKey.CMD_ENTER -> { apply(); true }
            else -> false
        }
    }
    LaunchedEffect(p) {
        delay(60)
        runCatching { focus.requestFocus() }
    }
    DisposableEffect(p) { onDispose { app.typing = false } }
    AnchoredSurface(
        anchor = anchor, side = lyricsPopSide(p.anchor), visible = visible, align = PopAlign.CENTER,
        onGone = { app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 440.dp,
        onOutside = { close() },
        modifier = Modifier.testTag(EditLyricsTags.SURFACE),
    ) {
        Column {
            PopHeader(stringResource(Res.string.lyrics_edit), songLine(p.item), ::close)
            var focused by remember { mutableStateOf(false) }
            val scroll = rememberScrollState()
            Box(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(260.dp).clip(YoinShapeTokens.Medium)
                    .background(c.surfaceContainerHighest)
                    .then(if (focused) Modifier.border(2.dp, c.primary, YoinShapeTokens.Medium) else Modifier)
                    .verticalScroll(scroll).padding(12.dp),
            ) {
                if (text.isEmpty()) Text(stringResource(Res.string.lyrics_edit_hint), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                BasicTextField(
                    text, { text = it },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                    cursorBrush = SolidColor(c.primary),
                    modifier = Modifier.fillMaxWidth().testTag(EditLyricsTags.FIELD).focusRequester(focus)
                        .onFocusChanged { focused = it.isFocused; app.typing = it.isFocused },
                )
            }
            Row(
                Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (text.isNotEmpty()) {
                    Text(
                        stringResource(Res.string.lyrics_edit_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                PopFilledButton(stringResource(Res.string.dialog_cancel), Modifier.testTag(EditLyricsTags.CANCEL), container = c.secondaryContainer, content = c.onSecondaryContainer) { close() }
                val can = text.isNotBlank() && !busy
                Tip(stringResource(Res.string.lyrics_apply), "$CMD $RETURN_KEY") {
                    PopFilledButton(
                        stringResource(Res.string.lyrics_apply), Modifier.testTag(EditLyricsTags.APPLY),
                        container = if (can) c.primary else c.onSurface.copy(alpha = 0.12f),
                        content = if (can) c.onPrimary else c.onSurface.copy(alpha = 0.38f),
                    ) { apply() }
                }
            }
        }
    }
}
