package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.gpo.yoin.desktop.app.KeyPress
import com.gpo.yoin.desktop.app.PlaylistTarget
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.edgeFade
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.action_close
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.playlist_cancel
import com.gpo.yoin.desktop.res.playlist_changes
import com.gpo.yoin.desktop.res.playlist_find
import com.gpo.yoin.desktop.res.playlist_found
import com.gpo.yoin.desktop.res.playlist_liked_pinned
import com.gpo.yoin.desktop.res.playlist_liked_songs
import com.gpo.yoin.desktop.res.playlist_load_failed
import com.gpo.yoin.desktop.res.playlist_loading
import com.gpo.yoin.desktop.res.playlist_name_hint
import com.gpo.yoin.desktop.res.playlist_new
import com.gpo.yoin.desktop.res.playlist_new_named
import com.gpo.yoin.desktop.res.playlist_new_named_hint
import com.gpo.yoin.desktop.res.playlist_new_named_hint_many
import com.gpo.yoin.desktop.res.playlist_new_pending
import com.gpo.yoin.desktop.res.playlist_no_match
import com.gpo.yoin.desktop.res.playlist_none
import com.gpo.yoin.desktop.res.playlist_recent
import com.gpo.yoin.desktop.res.playlist_saved_in
import com.gpo.yoin.desktop.res.playlist_section
import com.gpo.yoin.desktop.res.playlist_sheet_title
import com.gpo.yoin.desktop.res.playlist_songs
import com.gpo.yoin.desktop.res.playlist_toggle_hint
import com.gpo.yoin.desktop.res.playlist_updated_days
import com.gpo.yoin.desktop.res.playlist_updated_in
import com.gpo.yoin.desktop.res.playlist_updated_last_week
import com.gpo.yoin.desktop.res.playlist_updated_today
import com.gpo.yoin.desktop.res.playlist_updated_yesterday
import com.gpo.yoin.shared.playlist.PlaylistPickerOrder
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.symbols.YoinSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Test tags for the Add to playlist popover. */
object PlaylistTags {
    const val SURFACE = "playlists.popover"
    const val SEARCH = "playlists.search"
    const val NEW = "playlists.new"
    const val NAME = "playlists.name"
    const val LIKED = "playlists.liked"
    const val DONE = "playlists.done"
    const val CANCEL = "playlists.cancel"
    const val CLOSE = "playlists.close"
    const val SUMMARY = "playlists.summary"
    const val NOTE = "playlists.note"
    fun row(id: String) = "playlists.row.$id"
    fun created(name: String) = "playlists.created.$name"
}

/** One row of the popover's list. */
sealed interface PlaylistRow {
    data object New : PlaylistRow
    data object Liked : PlaylistRow
    data class Created(val name: String) : PlaylistRow
    data class Item(val playlist: LibraryItem) : PlaylistRow
}

/**
 * The Add to playlist popover's state: the query, the writable playlists (most recently updated first) and which
 * hold the song, what the user staged (toggles, new playlists, Liked Songs), the keyboard highlight and the inline
 * New playlist field. Nothing is written until [commit] (Done, ⌘↩ or a click outside); Esc / Cancel drop it all.
 * The staging rules (toggles, pending, new playlists, Liked Songs, what Done writes) are `:shared`'s
 * [PlaylistPicks], the same ones Android's PlaylistPickerSheet uses.
 */
@Stable
class PlaylistPopoverState(private val app: YoinApp, val target: PlaylistTarget) {
    var query by mutableStateOf("")
        private set
    var playlists by mutableStateOf<Load<List<LibraryItem>>>(Load.Loading)
        private set
    private var items: List<TrackItem>? = target.single?.let { listOf(it) }

    /** How many songs go in (1, or the album's once loaded). */
    var songCount by mutableIntStateOf(if (target.single != null) 1 else 0)
        private set

    /**
     * What the user staged over what the service holds; the heart now (Liked Songs' row) for one song where the
     * service has favorites.
     */
    var picks by mutableStateOf(PlaylistPicks(likedInitial = target.single?.let { (app.heartOf(it) as? Heart.Favorite)?.liked }))
        private set

    /** Playlist id → holds the song (known once read). */
    val holding: Map<String, Boolean> get() = picks.holding

    /** Playlist id → wanted state, for the rows the user toggled. */
    val staged: Map<String, Boolean> get() = picks.staged

    /** New playlists to make on commit, newest first. */
    val creates: List<String> get() = picks.creates

    val likedInitial: Boolean? get() = picks.likedInitial

    var highlight by mutableIntStateOf(-1)
    var naming by mutableStateOf(false)
        private set
    var name by mutableStateOf("")
    private var finished = false

    val searchFocus = FocusRequester()
    val nameFocus = FocusRequester()

    suspend fun load() {
        playlists = Load.Loading
        playlists = try {
            val source = target.single?.track?.source ?: app.library.value?.source
            Load.Ready(if (source == null) emptyList() else app.writablePlaylists(source))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Load.Failed(e)
        }
        val ready = (playlists as? Load.Ready)?.value ?: return
        val single = target.single
        if (single != null) {
            val held = app.playlistsHolding(single, ready)
            picks = picks.withHolding(ready.associate { p -> p.id to (p.id in held) })
        } else if (items == null) {
            items = runCatching { target.load() }.getOrNull()
            songCount = items?.size ?: 0
        }
    }

    fun updateQuery(q: String) {
        query = q
        highlight = if (q.isBlank()) -1 else rows().indexOfFirst { it is PlaylistRow.Item || it is PlaylistRow.Created }.takeIf { it >= 0 } ?: 0
    }

    fun isOn(id: String): Boolean = picks.isOn(id)
    fun isPending(id: String): Boolean = picks.isPending(id)
    val likedOn: Boolean get() = picks.likedOn
    val likedPending: Boolean get() = picks.likedPending

    val changeCount: Int get() = picks.changeCount

    fun rows(): List<PlaylistRow> {
        val q = query.trim()
        val list = (playlists as? Load.Ready)?.value.orEmpty().filter { PlaylistPickerOrder.matches(it.title, q) }
        return buildList {
            add(PlaylistRow.New)
            if (q.isEmpty() && likedInitial != null) add(PlaylistRow.Liked)
            creates.filter { PlaylistPickerOrder.matches(it, q) }.forEach { add(PlaylistRow.Created(it)) }
            list.forEach { add(PlaylistRow.Item(it)) }
        }
    }

    fun toggle(id: String) {
        picks = picks.toggle(id)
    }

    fun toggleLiked() {
        picks = picks.toggleLiked()
    }

    fun startNaming() {
        name = query.trim()
        naming = true
    }

    fun stopNaming() {
        naming = false
        name = ""
    }

    /** Stages a new playlist named [n] (made on commit, with the song in it). */
    fun stageCreate(n: String = name) {
        val t = n.trim()
        picks = picks.stageCreate(t)
        naming = false
        name = ""
        query = ""
        highlight = rows().indexOfFirst { it == PlaylistRow.Created(t) }
    }

    fun activate(row: PlaylistRow) {
        when (row) {
            PlaylistRow.New -> startNaming()
            PlaylistRow.Liked -> toggleLiked()
            is PlaylistRow.Created -> picks = picks.unstageCreate(row.name)
            is PlaylistRow.Item -> toggle(row.playlist.id)
        }
    }

    /** Writes what was staged (once); nothing staged = nothing written. */
    fun commit() {
        if (finished) return
        finished = true
        val plan = picks.plan()
        if (plan.isEmpty) return
        val all = (playlists as? Load.Ready)?.value.orEmpty().associateBy { it.id }
        val edits = buildList {
            plan.creates.forEach { add(YoinApp.PlaylistEdit.Create(it)) }
            plan.adds.forEach { id -> all[id]?.let { add(YoinApp.PlaylistEdit.Add(it)) } }
            plan.removes.forEach { id -> all[id]?.let { add(YoinApp.PlaylistEdit.Remove(it)) } }
        }
        val like = plan.like
        val known = items
        if (known != null) {
            app.commitPlaylistEdits(known, edits, like, target.coverUrl)
        } else {
            app.launch { app.commitPlaylistEdits(target.load(), edits, like, target.coverUrl) }
        }
    }

    fun cancel() {
        finished = true
    }

    /**
     * The popover's keys: ↑ ↓ (wrapping), Home / End, ↩ (or Space off the field) toggles the highlighted row, ⌘↩ = Done,
     * Esc clears the query first, then cancels; ← in a submenu (empty query) goes back to the menu. Letters type.
     */
    fun onKey(k: KeyPress, inSubmenu: Boolean, close: (commit: Boolean) -> Unit, back: () -> Unit): Boolean {
        val rows = rows()
        val n = rows.size
        if (naming) {
            return when (k.key) {
                PopKey.ENTER -> { stageCreate(); runCatching { searchFocus.requestFocus() }; true }
                PopKey.ESCAPE -> { stopNaming(); runCatching { searchFocus.requestFocus() }; true }
                PopKey.CMD_ENTER -> { if (name.isNotBlank()) stageCreate(); close(true); true }
                PopKey.UP, PopKey.DOWN, PopKey.TAB, PopKey.SHIFT_TAB -> true
                else -> false
            }
        }
        return when (k.key) {
            PopKey.DOWN -> { highlight = if (n == 0) -1 else (highlight + 1).mod(n); true }
            PopKey.UP -> { highlight = if (n == 0) -1 else if (highlight < 0) n - 1 else (highlight - 1).mod(n); true }
            PopKey.HOME -> { highlight = if (n == 0) -1 else 0; true }
            PopKey.END -> { highlight = n - 1; true }
            PopKey.ENTER -> {
                rows.getOrNull(highlight)?.let { activate(it) } ?: if (query.isNotBlank()) startNaming() else Unit
                true
            }
            PopKey.CMD_ENTER -> { close(true); true }
            PopKey.ESCAPE -> {
                if (query.isNotEmpty()) updateQuery("") else close(false)
                true
            }
            PopKey.LEFT -> if (inSubmenu && query.isEmpty()) { back(); true } else false
            PopKey.TAB, PopKey.SHIFT_TAB -> true
            else -> false
        }
    }
}

/** "Updated today / yesterday / 3 days ago / last week / in November", from an ISO-8601 time. */
@Composable
fun updatedLabel(iso: String?): String? {
    val at = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val zone = ZoneId.systemDefault()
    val days = ChronoUnit.DAYS.between(at.atZone(zone).toLocalDate(), java.time.LocalDate.now(zone))
    return when {
        days <= 0 -> stringResource(Res.string.playlist_updated_today)
        days == 1L -> stringResource(Res.string.playlist_updated_yesterday)
        days < 7 -> stringResource(Res.string.playlist_updated_days, days.toInt())
        days < 14 -> stringResource(Res.string.playlist_updated_last_week)
        else -> stringResource(Res.string.playlist_updated_in, at.atZone(zone).month.getDisplayName(TextStyle.FULL, Locale.getDefault()))
    }
}

/** The bar's (or ⇧⌘D's) Add to playlist popover, 360 wide, rising from the heart. */
@Composable
fun PlaylistPopover(app: YoinApp, p: Popover.AddToPlaylist, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val state = remember(p) { PlaylistPopoverState(app, p.target) }
    LaunchedEffect(state) {
        if (p.presetQuery.isEmpty() && p.presetToggles.isEmpty()) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { state.playlists }.collect { l ->
            if (l is Load.Ready) {
                kotlinx.coroutines.delay(400)
                p.presetToggles.forEach { if (state.staged[it] == null) state.toggle(it) }
                if (p.presetQuery.isNotEmpty()) state.updateQuery(p.presetQuery)
            }
        }
    }
    val close: (Boolean) -> Unit = { commit ->
        if (commit) state.commit() else state.cancel()
        if (app.popover == p) app.popover = null
    }
    KeyLayerEffect(app, enabled = visible) { k -> state.onKey(k, inSubmenu = false, close = close, back = {}) }
    val overBar = p.anchor.startsWith("bar.")
    AnchoredSurface(
        anchor = anchor,
        side = if (overBar) PopSide.ABOVE_BAR else PopSide.BELOW,
        align = if (overBar) PopAlign.CENTER else PopAlign.END,
        gap = if (overBar) 8.dp else 6.dp,
        visible = visible,
        onGone = { app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased,
        width = 360.dp,
        onOutside = { close(true) },
        modifier = Modifier.testTag(PlaylistTags.SURFACE),
    ) {
        PlaylistPopoverContent(app, state, maxList = 420.dp, close = close)
    }
}

/** The popover's body (also the context menu's Add to playlist › submenu, with a 300 list). */
@Composable
fun PlaylistPopoverContent(app: YoinApp, state: PlaylistPopoverState, maxList: Dp, close: (commit: Boolean) -> Unit) {
    LaunchedEffect(state) { state.load() }
    LaunchedEffect(state) { runCatching { state.searchFocus.requestFocus() } }
    DisposableEffect(state) { onDispose { app.typing = false } }
    val c = MaterialTheme.colorScheme
    Column {
        // Header: title, the song, close.
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.playlist_sheet_title), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface)
                Text(state.target.subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Said in the popover, not on a snack under it (YOI-97: one shown as it opens went unseen).
                state.target.note?.let { note ->
                    Text(
                        note, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp).testTag(PlaylistTags.NOTE),
                    )
                }
            }
            RoundKey(YoinSymbols.Close, stringResource(Res.string.action_close), { close(false) }, keys = "Esc", size = 32.dp, iconSize = 18.dp, modifier = Modifier.testTag(PlaylistTags.CLOSE))
        }
        SearchField(app, state)
        val rows = state.rows()
        val listState = rememberLazyListState()
        LaunchedEffect(state.highlight) { if (state.highlight >= 0) runCatching { listState.animateScrollToItem(itemIndexOf(rows, state, state.highlight)) } }
        Box(Modifier.weight(1f, fill = false)) {
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = maxList).edgeFade(0.dp, 20.dp),
            state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 8.dp, end = 8.dp, bottom = 12.dp),
        ) {
            val q = state.query.trim()
            rows.forEachIndexed { i, row ->
                when (row) {
                    PlaylistRow.New -> item(key = "new") {
                        if (state.naming) NamingRow(app, state) else NewRow(state, q, i == state.highlight) { state.activate(row) }
                    }
                    PlaylistRow.Liked -> {
                        item(key = "liked-label") {
                            Column {
                                Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(c.outlineVariant.copy(alpha = 0.7f)))
                                SectionLabel(stringResource(Res.string.playlist_saved_in))
                            }
                        }
                        item(key = "liked") {
                            ToggleRow(
                                Modifier.testTag(PlaylistTags.LIKED), highlighted = i == state.highlight, on = state.likedOn, pending = state.likedPending,
                                leading = { LikedTile() },
                                title = AnnotatedString(stringResource(Res.string.playlist_liked_songs)),
                                subtitle = {
                                    Icon(YoinSymbols.Pin, null, Modifier.size(12.dp), tint = c.tertiary)
                                    Text(stringResource(Res.string.playlist_liked_pinned), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                },
                            ) { state.highlight = i; state.activate(row) }
                        }
                    }
                    is PlaylistRow.Created -> item(key = "created-${row.name}") {
                        if (i == firstListIndex(rows)) SectionHeader(state)
                        ToggleRow(
                            Modifier.testTag(PlaylistTags.created(row.name)), highlighted = i == state.highlight, on = true, pending = true,
                            leading = { NewTile(Modifier.size(44.dp)) },
                            title = highlightMatch(row.name, q),
                            subtitle = { Text(stringResource(Res.string.playlist_new_pending), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant) },
                        ) { state.highlight = i; state.activate(row) }
                    }
                    is PlaylistRow.Item -> item(key = row.playlist.key) {
                        if (i == firstListIndex(rows)) SectionHeader(state)
                        val p = row.playlist
                        val sub = listOfNotNull(p.songCount?.let { pluralStringResource(Res.plurals.playlist_songs, it, it) }, updatedLabel(p.updatedAt)).joinToString(" · ")
                        ToggleRow(
                            Modifier.testTag(PlaylistTags.row(p.id)), highlighted = i == state.highlight, on = state.isOn(p.id), pending = state.isPending(p.id),
                            leading = { CoverImage(p.coverUrl, Modifier.size(44.dp), YoinArtworkShapes.Thumb, requestSize = 88.dp, fallbackIcon = YoinSymbols.Playlist) },
                            title = highlightMatch(p.title, q),
                            subtitle = { Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        ) { state.highlight = i; state.activate(row) }
                    }
                }
            }
            if (firstListIndex(rows) < 0) {
                item(key = "empty") {
                    if (q.isNotEmpty()) SectionLabel(stringResource(Res.string.playlist_section))
                    val text = when (val l = state.playlists) {
                        Load.Loading -> stringResource(Res.string.playlist_loading)
                        is Load.Failed -> stringResource(Res.string.playlist_load_failed)
                        is Load.Ready -> if (q.isNotEmpty()) stringResource(Res.string.playlist_no_match, q) else stringResource(Res.string.playlist_none)
                    }
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(12.dp))
                }
            }
        }
        FittedScrollbar(listState)
        }
        Footer(state, close)
    }
}

private fun firstListIndex(rows: List<PlaylistRow>) = rows.indexOfFirst { it is PlaylistRow.Item || it is PlaylistRow.Created }

/** The lazy item for row [row] (the Liked row has its label item before it). */
private fun itemIndexOf(rows: List<PlaylistRow>, state: PlaylistPopoverState, row: Int): Int =
    row + if (rows.take(row + 1).any { it == PlaylistRow.Liked }) 1 else 0

@Composable
private fun SectionHeader(state: PlaylistPopoverState) {
    val recent = state.query.isBlank() && (state.playlists as? Load.Ready)?.value.orEmpty().any { it.updatedAt != null }
    SectionLabel(stringResource(if (recent) Res.string.playlist_recent else Res.string.playlist_section))
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun highlightMatch(text: String, q: String): AnnotatedString {
    val i = if (q.isEmpty()) -1 else text.indexOf(q, ignoreCase = true)
    if (i < 0) return AnnotatedString(text)
    val primary = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        append(text.substring(0, i))
        withStyle(SpanStyle(color = primary, fontWeight = FontWeight.Bold)) { append(text.substring(i, i + q.length)) }
        append(text.substring(i + q.length))
    }
}

/** The search pill (36 tall): focused at once, so typing filters straight away; "N found" while a query is in. */
@Composable
private fun SearchField(app: YoinApp, state: PlaylistPopoverState) {
    val c = MaterialTheme.colorScheme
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
            if (state.query.isEmpty()) Text(stringResource(Res.string.playlist_find), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            BasicTextField(
                state.query, { state.updateQuery(it) }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                modifier = Modifier.fillMaxWidth().testTag(PlaylistTags.SEARCH).focusRequester(state.searchFocus)
                    .onFocusChanged { focused = it.isFocused; app.typing = it.isFocused },
            )
        }
        if (state.query.isNotBlank()) {
            val n = state.rows().count { it is PlaylistRow.Item || it is PlaylistRow.Created }
            Text(stringResource(Res.string.playlist_found, n), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun NewTile(modifier: Modifier) {
    Box(modifier.clip(YoinShapeTokens.Medium).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(YoinSymbols.Add, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun LikedTile() {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(44.dp).clip(YoinArtworkShapes.Thumb)
            .background(Brush.linearGradient(listOf(c.tertiaryContainer, lerpTo(c.tertiaryContainer, c.tertiary, 0.4f)))),
        contentAlignment = Alignment.Center,
    ) { Icon(YoinSymbols.FavoriteFilled, null, Modifier.size(20.dp), tint = c.onTertiaryContainer) }
}

@Composable
private fun NewRow(state: PlaylistPopoverState, q: String, highlighted: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    PopRow(Modifier.testTag(PlaylistTags.NEW), highlighted, onClick) {
        NewTile(Modifier.size(44.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                if (q.isEmpty()) stringResource(Res.string.playlist_new) else stringResource(Res.string.playlist_new_named, q),
                style = MaterialTheme.typography.titleSmall, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (q.isNotEmpty()) {
                Text(
                    if (state.songCount > 1) stringResource(Res.string.playlist_new_named_hint_many, state.songCount) else stringResource(Res.string.playlist_new_named_hint),
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                )
            }
        }
    }
}

/** New playlist, named in place: ↩ stages it (made on Done), Esc leaves the field. */
@Composable
private fun NamingRow(app: YoinApp, state: PlaylistPopoverState) {
    val c = MaterialTheme.colorScheme
    LaunchedEffect(Unit) { runCatching { state.nameFocus.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().height(56.dp).clip(YoinShapeTokens.Medium).background(c.onSurface.copy(alpha = 0.08f))
            .padding(start = 6.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NewTile(Modifier.size(44.dp))
        Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (state.name.isEmpty()) Text(stringResource(Res.string.playlist_name_hint), style = MaterialTheme.typography.titleSmall, color = c.onSurfaceVariant)
            BasicTextField(
                state.name, { state.name = it }, singleLine = true,
                textStyle = MaterialTheme.typography.titleSmall.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                modifier = Modifier.fillMaxWidth().testTag(PlaylistTags.NAME).focusRequester(state.nameFocus)
                    .onFocusChanged { app.typing = it.isFocused },
            )
        }
        Kbd(RETURN_KEY)
    }
}

/** A 56-tall row (12 radius = the popover's 20 − its 8 inset): hover tints it, the keyboard highlight rings it. */
@Composable
private fun PopRow(modifier: Modifier, highlighted: Boolean, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        modifier.fillMaxWidth().height(56.dp).clip(YoinShapeTokens.Medium)
            .background(if (highlighted) c.onSurface.copy(alpha = 0.10f) else if (hovered) c.onSurface.copy(alpha = 0.08f) else Color.Transparent)
            .then(if (highlighted) Modifier.border(2.dp, c.primary.copy(alpha = 0.7f), YoinShapeTokens.Medium) else Modifier)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick)
            .padding(start = 6.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun ToggleRow(
    modifier: Modifier,
    highlighted: Boolean,
    on: Boolean,
    pending: Boolean,
    leading: @Composable () -> Unit,
    title: AnnotatedString,
    subtitle: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    PopRow(modifier.semantics { toggleableState = if (on) ToggleableState.On else ToggleableState.Off }, highlighted, onClick) {
        leading()
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { subtitle() }
        }
        CookieToggle(on, pending)
    }
}

/**
 * The toggle (22): an outlined circle; checked, it morphs into the primary 12-sided cookie (same vertex count) on the
 * fast spatial spring while the check spins in. A pending change carries a tertiary dot.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CookieToggle(on: Boolean, pending: Boolean, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val p by animateFloatAsState(if (on) 1f else 0f, YoinMotion.fastSpatialSpring())
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie12Sided) }
    val surface = popColor()
    Box(modifier.size(22.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(22.dp)) {
            val q = p.coerceIn(0f, 1f)
            // The outline circle fades as the filled cookie grows in.
            if (q < 1f) drawCircle(c.outline.copy(alpha = 1f - q), radius = size.minDimension / 2 - 0.875.dp.toPx(), style = Stroke(1.75.dp.toPx()))
            if (q > 0f) {
                val cubics = morph.asCubics(q)
                val path = Path()
                cubics.firstOrNull()?.let { path.moveTo(it.anchor0X, it.anchor0Y) }
                cubics.forEach { path.cubicTo(it.control0X, it.control0Y, it.control1X, it.control1Y, it.anchor1X, it.anchor1Y) }
                path.close()
                path.transform(Matrix().apply { scale(size.width, size.height, 1f) })
                drawPath(path, c.primary.copy(alpha = q.coerceAtMost(1f)))
            }
        }
        Icon(
            YoinSymbols.Check, null, tint = c.onPrimary,
            modifier = Modifier.size(16.dp).scale(0.4f + 0.6f * p).rotate(-20f * (1f - p)).alpha(p.coerceIn(0f, 1f)),
        )
        if (pending) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(0.dp).size(9.dp)
                    .clip(CircleShape).background(surface).padding(1.dp).clip(CircleShape).background(c.tertiary),
            )
        }
    }
}

@Composable
private fun Footer(state: PlaylistPopoverState, close: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val n = state.changeCount
    Row(Modifier.fillMaxWidth().height(60.dp).padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).testTag(PlaylistTags.SUMMARY), verticalAlignment = Alignment.CenterVertically) {
            if (n > 0) {
                Text(pluralStringResource(Res.plurals.playlist_changes, n, n), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Kbd("$CMD $RETURN_KEY")
            } else {
                Text(stringResource(Res.string.playlist_toggle_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        PopTextButton(stringResource(Res.string.playlist_cancel), Modifier.testTag(PlaylistTags.CANCEL)) { close(false) }
        AnimatedVisibility(
            n > 0,
            enter = expandHorizontally(YoinMotion.spatialSpring(), expandFrom = Alignment.Start) + fadeIn(YoinMotion.defaultEffectsSpec()),
            exit = shrinkHorizontally(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Start) + fadeOut(YoinMotion.fastEffectsSpec()),
        ) {
            PopFilledButton(stringResource(Res.string.done), Modifier.padding(start = 4.dp).testTag(PlaylistTags.DONE)) { close(true) }
        }
    }
}

/** Desktop text button (36 tall, primary ink). */
@Composable
fun PopTextButton(label: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(
        modifier.height(36.dp).clip(YoinShapeTokens.Full).background(if (hovered) color.copy(alpha = 0.08f) else Color.Transparent)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = color) }
}

/** Desktop filled button (36 tall). */
@Composable
fun PopFilledButton(
    label: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary,
    focused: Boolean = false,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val ring = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .then(if (focused) Modifier.border(2.dp, ring, YoinShapeTokens.Full).padding(3.dp) else Modifier.padding(3.dp))
            .height(36.dp).clip(YoinShapeTokens.Full).background(if (hovered) lerpTo(container, content, 0.08f) else container)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.labelLarge, color = content) }
}
