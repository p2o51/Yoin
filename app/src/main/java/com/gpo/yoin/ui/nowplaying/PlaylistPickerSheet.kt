@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.playlist.PlaylistPickerSort
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.MorphProgressShape
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.sheetScrollEdge
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

/** What the sheet hands back. Every call but [onDismiss] is a staged change; [onDismiss] writes them. */
class PlaylistPickerActions(
    val onToggle: (key: String) -> Unit,
    val onToggleLiked: () -> Unit,
    val onNewPlaylist: (name: String) -> Unit,
    val onUnstageNew: (name: String) -> Unit,
    val onQuery: (String) -> Unit,
    val onSort: (PlaylistPickerSort) -> Unit,
    val onDismiss: () -> Unit,
)

/**
 * Add to playlist as Spotify's "Saved in" sheet (YOI-49; the Mac's popover is the same staged
 * model). The title row ("Saved in", a small loading indicator beside it while Saved in is still
 * being read, New playlist at the end); Liked Songs (the heart) and the playlists that already hold
 * the song, checked; Find a playlist and Sort; then every playlist the user can add to, each a toggle.
 * Several at once. There is no Cancel / Done (owner 2026-12-07): leaving the sheet — a swipe down, the
 * scrim, back, or the handle — writes what was staged, and the summary's Undo is the way back. Nothing
 * staged: it just closes. One song shows checks; several (an album) only add.
 *
 * Phones get a full-height sheet; Medium and wider windows the same sheet in a 560dp column (a
 * dialog-width column, not a stretched list). Rows are checkboxes to TalkBack ("checked", "not
 * checked"), with "Changes when you're done" on a staged row; the handle reads "Close and save".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistPickerSheet(state: PlaylistPickerUiState, actions: PlaylistPickerActions) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    var leaving by remember { mutableStateOf(false) }
    // The handle (TalkBack's "Close and save"): slide away first, then write, as a swipe does.
    val leave: () -> Unit = {
        if (!leaving) {
            leaving = true
            scope.launch { sheetState.hide() }.invokeOnCompletion { actions.onDismiss() }
        }
    }
    // Medium and wider: a 560dp column (a dialog's width), not a list stretched across a tablet.
    val wide = LocalYoinWindowInfo.current.isWidthAtLeastMedium
    YoinModalBottomSheet(
        // A swipe, the scrim or back: the staged changes are written (dismiss = Done).
        onDismissRequest = actions.onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = if (wide) WideSheetWidth else BottomSheetDefaults.SheetMaxWidth,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        // The nav-bar inset goes into the list's padding (QueueSheet's convention): the list runs to the edge.
        contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) },
        dragHandle = { SaveHandle(onClick = leave) },
    ) {
        PlaylistPickerContent(
            state = state,
            actions = PlaylistPickerActions(
                onToggle = { haptics.performTick(); actions.onToggle(it) },
                onToggleLiked = { haptics.performTick(); actions.onToggleLiked() },
                onNewPlaylist = { haptics.performConfirm(); actions.onNewPlaylist(it) },
                onUnstageNew = { haptics.performTick(); actions.onUnstageNew(it) },
                onQuery = actions.onQuery,
                onSort = actions.onSort,
                onDismiss = leave,
            ),
            modifier = Modifier.fillMaxHeight(),
        )
    }
}

@Composable
internal fun PlaylistPickerContent(state: PlaylistPickerUiState, actions: PlaylistPickerActions, modifier: Modifier = Modifier) {
    var naming by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier) {
        TitleRow(state, onNewPlaylist = { naming = true })
        state.note?.let { note ->
            // Said here, not on a snackbar: one shown as the sheet opens sits behind it.
            Text(
                text = note.asString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
            )
        }
        val listState = rememberLazyListState()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .imePadding()
                .sheetScrollEdge(listState),
            contentPadding = PaddingValues(bottom = 24.dp + navBottom),
        ) {
            pickerItems(state, actions)
        }
    }
    if (naming) {
        NewPlaylistDialog(
            initial = state.query.trim(),
            onDismiss = { naming = false },
            onCreate = { name ->
                naming = false
                actions.onNewPlaylist(name)
            },
        )
    }
}

private fun LazyListScope.pickerItems(state: PlaylistPickerUiState, actions: PlaylistPickerActions) {
    val query = state.query.trim()
    val sections = state.sections
    val creates = state.picks.creates.filter { query.isEmpty() || it.contains(query, ignoreCase = true) }
    creates.forEach { name ->
        item(key = "new:$name") {
            CreatedRow(name, onClick = { actions.onUnstageNew(name) }, modifier = Modifier.animateItem())
        }
    }
    val liked = state.likedKind
    if (state.single && liked != null && query.isEmpty()) {
        item(key = "liked") {
            LikedRow(
                kind = liked,
                on = state.picks.likedOn,
                pending = state.picks.likedPending,
                onToggle = actions.onToggleLiked,
                modifier = Modifier.animateItem(),
            )
        }
    }
    if (state.single) {
        sections.savedIn.forEach { key ->
            val row = state.rows[key] ?: return@forEach
            item(key = key) { PlaylistRow(row, state.picks, onToggle = { actions.onToggle(key) }, modifier = Modifier.animateItem()) }
        }
    }
    item(key = "find") {
        FindAndSort(state, actions, Modifier.animateItem())
    }
    val others = if (state.single) sections.others else sections.savedIn + sections.others
    others.forEach { key ->
        val row = state.rows[key] ?: return@forEach
        item(key = key) { PlaylistRow(row, state.picks, onToggle = { actions.onToggle(key) }, modifier = Modifier.animateItem()) }
    }
    val message = when {
        state.list == PlaylistPickerUiState.ListState.Loading -> R.string.cmp_playlist_loading
        state.list == PlaylistPickerUiState.ListState.Failed -> R.string.cmp_playlist_load_failed
        state.rows.isEmpty() && creates.isEmpty() -> R.string.cmp_playlist_none
        query.isNotEmpty() && others.isEmpty() && creates.isEmpty() -> R.string.cmp_playlist_no_match
        else -> null
    }
    if (message != null) {
        item(key = "message") {
            Text(
                text = if (message == R.string.cmp_playlist_no_match) stringResource(message, query) else stringResource(message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .animateItem()
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            )
        }
    }
}

/**
 * The sheet's head, fixed above the list: "Saved in" (one song; "Add to playlist" for several), a small
 * loading indicator just right of it while Saved in is still being read, and New playlist at the end.
 */
@Composable
private fun TitleRow(state: PlaylistPickerUiState, onNewPlaylist: () -> Unit) {
    val checkingLabel = stringResource(R.string.cmp_playlist_checking)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 24.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(if (state.single) R.string.cmp_playlist_saved_in else R.string.cmp_playlist_sheet_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Unweighted: the title is short, and the indicator sits right after it, not pushed to the end.
            modifier = Modifier.semantics { heading() },
        )
        AnimatedVisibility(
            visible = state.checking,
            enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
        ) {
            YoinLoadingIndicator(
                size = CheckingIndicatorSize,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .semantics { contentDescription = checkingLabel },
            )
        }
        Spacer(Modifier.weight(1f))
        if (state.canCreate) {
            TextButton(onClick = onNewPlaylist, modifier = Modifier.handPointer()) {
                Icon(YoinSymbols.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.cmp_playlist_new), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/**
 * M3's drag handle, but saying what leaving does: TalkBack reads "Close and save", and a double tap
 * closes the sheet and writes, as a swipe does.
 */
@Composable
internal fun SaveHandle(onClick: () -> Unit) {
    val label = stringResource(R.string.cmp_playlist_close_and_save)
    Box(
        modifier = Modifier
            .padding(top = 12.dp, bottom = 4.dp)
            .size(width = 48.dp, height = 24.dp)
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                onClick(label = label) {
                    onClick()
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(width = 32.dp, height = 4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
        )
    }
}

@Composable
private fun FindAndSort(state: PlaylistPickerUiState, actions: PlaylistPickerActions, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val find = stringResource(R.string.cmp_playlist_find)
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainerHighest)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(YoinSymbols.Search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (state.query.isEmpty()) {
                    Text(find, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1)
                }
                BasicTextField(
                    value = state.query,
                    onValueChange = actions.onQuery,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = find },
                )
            }
            if (state.query.isNotEmpty()) {
                IconButton(onClick = { actions.onQuery("") }, modifier = Modifier.handPointer()) {
                    Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.cmp_playlist_clear_find), modifier = Modifier.size(18.dp))
                }
            } else {
                Spacer(Modifier.height(48.dp))
            }
        }
        SortButton(state.sort, actions.onSort)
    }
}

@Composable
private fun SortButton(sort: PlaylistPickerSort, onSort: (PlaylistPickerSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainerHighest)
                .handPointer()
                .clickable(onClickLabel = stringResource(R.string.library_sort_action), role = Role.DropdownList) { expanded = true }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(YoinSymbols.Sort, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(
                text = sort.label(),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
                modifier = Modifier.padding(vertical = 14.dp),
            )
        }
        YoinDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PlaylistPickerSort.entries.forEach { option ->
                YoinDropdownMenuItem(
                    text = option.label(),
                    onClick = {
                        expanded = false
                        if (option != sort) onSort(option)
                    },
                    trailingIcon = if (option == sort) {
                        { Icon(YoinSymbols.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun PlaylistPickerSort.label(): String = when (this) {
    PlaylistPickerSort.Recent -> stringResource(R.string.cmp_playlist_sort_recent)
    PlaylistPickerSort.Alphabetical -> stringResource(R.string.library_sort_alphabetical)
}

@Composable
private fun PlaylistRow(row: PlaylistPickerRow, picks: PlaylistPicks, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val songs = row.songCount?.let { pluralStringResource(R.plurals.cmp_playlist_song_count, it, it) }
    val meta = listOfNotNull(
        row.collaborative.takeIf { it }?.let { MetaGroup.Kind(stringResource(R.string.cmp_playlist_collaborative), accent = true) },
        songs?.let { MetaGroup.Plain(it) },
        updatedLabel(row.updatedAtMs)?.let { MetaGroup.Plain(it, muted = true) },
    )
    ToggleRow(
        title = row.name,
        meta = meta,
        on = picks.isOn(row.key),
        pending = picks.isPending(row.key),
        onToggle = onToggle,
        modifier = modifier,
    ) { PlaylistCover(row.coverUrl) }
}

@Composable
private fun LikedRow(kind: PickerLikedKind, on: Boolean, pending: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    ToggleRow(
        title = stringResource(if (kind == PickerLikedKind.LikedSongs) R.string.cmp_playlist_liked_songs else R.string.cmp_playlist_favorites),
        meta = emptyList(),
        on = on,
        pending = pending,
        onToggle = onToggle,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(CoverSize)
                .clip(YoinArtworkShapes.Thumb)
                .background(Brush.linearGradient(listOf(colors.tertiaryContainer, lerp(colors.tertiaryContainer, colors.tertiary, 0.4f)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.FavoriteFilled, contentDescription = null, tint = colors.onTertiaryContainer, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun CreatedRow(name: String, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    ToggleRow(
        title = name,
        meta = listOf(MetaGroup.Plain(stringResource(R.string.cmp_playlist_new_pending))),
        on = true,
        pending = true,
        onToggle = onClick,
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(CoverSize)
                .clip(YoinArtworkShapes.Thumb)
                .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(YoinSymbols.Add, contentDescription = null, tint = colors.onPrimaryContainer)
        }
    }
}

/** A row that is one checkbox to TalkBack: tap anywhere on it to toggle. */
@Composable
private fun ToggleRow(
    title: String,
    meta: List<MetaGroup>,
    on: Boolean,
    pending: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit,
) {
    val pendingText = stringResource(R.string.cmp_playlist_pending_change)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .handPointer()
            .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { if (pending) stateDescription = pendingText }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp),
        ) {
            Text(
                text = title,
                style = rowTitleStyle(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) {
                MetaLine(
                    groups = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        PickerToggleMark(on = on, pending = pending)
    }
}

@Composable
private fun PlaylistCover(url: String?) {
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(CoverSize)
            .clip(YoinArtworkShapes.Thumb)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(CoverSize),
                onError = { failed = true },
            )
        } else {
            Icon(YoinSymbols.Playlist, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * The row's mark (the Mac's cookie toggle, Spotify's ⊕): off, an outlined circle with a plus; on,
 * the circle morphs into the primary 12-sided cookie on the spatial spring while the check grows in.
 * A staged change carries a tertiary dot.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PickerToggleMark(on: Boolean, pending: Boolean) {
    val colors = MaterialTheme.colorScheme
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie12Sided) }
    val progress = remember { Animatable(if (on) 1f else 0f) }
    val spring = YoinMotion.spatialSpring<Float>()
    LaunchedEffect(on) { progress.animateTo(if (on) 1f else 0f, spring) }
    val fill by animateColorAsState(
        targetValue = if (on) colors.primary else Color.Transparent,
        animationSpec = YoinMotion.effectsSpring(),
        label = "pickerMarkFill",
    )
    Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer { rotationZ = 30f * progress.value }
                .background(fill, remember(morph, progress) { MorphProgressShape(morph) { progress.value } })
                .border(
                    width = 1.75.dp,
                    color = colors.onSurfaceVariant.copy(alpha = (1f - progress.value).coerceIn(0f, 1f)),
                    shape = CircleShape,
                ),
        )
        Icon(
            imageVector = YoinSymbols.Add,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer { alpha = (1f - progress.value).coerceIn(0f, 1f) },
        )
        Icon(
            imageVector = YoinSymbols.Check,
            contentDescription = null,
            tint = colors.onPrimary,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                    val s = progress.value.coerceIn(0f, 1f)
                    scaleX = 0.4f + 0.6f * s
                    scaleY = 0.4f + 0.6f * s
                    alpha = s
                },
        )
        if (pending) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainer)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(colors.tertiary),
            )
        }
    }
}

@Composable
private fun NewPlaylistDialog(initial: String, onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val valid = name.trim().isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cmp_playlist_new_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.cmp_playlist_name_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (valid) onCreate(name.trim()) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name.trim()) },
                enabled = valid,
                modifier = Modifier.handPointer(enabled = valid),
            ) { Text(stringResource(R.string.cmp_playlist_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) { Text(stringResource(R.string.cmp_playlist_cancel)) }
        },
    )
}

/** "Updated today / yesterday / 3 days ago / last week / in November" (the Mac's `updatedLabel`). */
@Composable
private fun updatedLabel(atMs: Long?): String? {
    if (atMs == null) return null
    val locale = LocalLocale.current.platformLocale
    val zone = ZoneId.systemDefault()
    val at = Instant.ofEpochMilli(atMs).atZone(zone)
    val days = ChronoUnit.DAYS.between(at.toLocalDate(), LocalDate.now(zone))
    return when {
        days <= 0 -> stringResource(R.string.cmp_playlist_updated_today)
        days == 1L -> stringResource(R.string.cmp_playlist_updated_yesterday)
        days < 7 -> pluralStringResource(R.plurals.cmp_playlist_updated_days, days.toInt(), days.toInt())
        days < 14 -> stringResource(R.string.cmp_playlist_updated_last_week)
        else -> stringResource(R.string.cmp_playlist_updated_in, at.month.getDisplayName(TextStyle.FULL, locale))
    }
}

private val CoverSize = 56.dp
private val CheckingIndicatorSize = 28.dp

/**
 * A playlist's name at Spotify's size (owner 2026-12-07, 7774.png: ~17sp regular): bodyLarge's face
 * and line, one step up (bodyLarge is 16sp; titleMedium's 16sp is medium weight).
 */
@Composable
private fun rowTitleStyle(): androidx.compose.ui.text.TextStyle {
    val body = MaterialTheme.typography.bodyLarge
    return body.copy(fontSize = body.fontSize * RowTitleScale, lineHeight = body.lineHeight * RowTitleScale)
}

private const val RowTitleScale = 17f / 16f
private val WideSheetWidth = 560.dp

private fun previewState(): PlaylistPickerUiState {
    val rows = listOf(
        PlaylistPickerRow("s:1", MediaId.subsonic("1"), "Blued Grilled girl's", 27, null, System.currentTimeMillis(), 0, false),
        PlaylistPickerRow("s:2", MediaId.subsonic("2"), "玉山公园", 6, null, System.currentTimeMillis() - 86_400_000L * 3, 1, false),
        PlaylistPickerRow("s:3", MediaId.subsonic("3"), "Road Trip", 18, null, null, 2, true),
    )
    return PlaylistPickerUiState(
        targets = listOf(MediaId.subsonic("t")),
        songTitle = "blade bird",
        songArtist = "Oklou",
        likedKind = PickerLikedKind.LikedSongs,
        rows = rows.associateBy { it.key },
        order = rows.map { it.key },
        list = PlaylistPickerUiState.ListState.Ready,
        checking = true,
        picks = PlaylistPicks(holding = mapOf("s:2" to true), likedInitial = true).toggle("s:1"),
        canCreate = true,
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, heightDp = 760)
@Composable
private fun PlaylistPickerContentPreview() {
    YoinTheme {
        PlaylistPickerContent(
            state = previewState(),
            actions = PlaylistPickerActions({}, {}, {}, {}, {}, {}, {}),
            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer),
        )
    }
}
