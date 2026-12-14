package com.gpo.yoin.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.dashedOutline
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.notes.LocalNoteMentions
import com.gpo.yoin.ui.notes.NoteDestination
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.launch

/*
 * Album links on the album page (owner 2026-11-29: "首先是智能提醒，然后是手动绑定"): the scrapbook's dashed hint
 * ([ScrapLinkHint]), the quiet line on a linked page ([ScrapLinkedLine]) and ▾ 链接到…'s picker
 * ([AlbumLinkPickerSheet]). The rules are :shared AlbumLinks; the data is AlbumLinkStore.
 */

/** ▾ 链接到…'s picker: the query and its rows (likely matches first), or [loading] while the list is read. */
@Immutable
data class AlbumLinkPickerState(
    val query: String = "",
    val loading: Boolean = false,
    val rows: List<AlbumLinkPickerRow> = emptyList(),
)

/** One album with records the listener can link to. */
@Immutable
data class AlbumLinkPickerRow(
    val albumId: String,
    val name: String,
    val artist: String,
    val year: Int?,
    val coverUrl: String?,
    val notes: Int,
    val ratings: Int,
    val plays: Int,
    /** A likely match (same release, same name and artist, or the same songs): listed first. */
    val likely: Boolean,
)

/** What the listener left on a copy, as words: "3 notes and a rating" ([list] = false), "3 notes · a rating". */
@Composable
internal fun albumLinkRecords(notes: Int, ratings: Int, plays: Int, list: Boolean = false): String {
    val parts = buildList {
        if (notes > 0) add(pluralStringResource(R.plurals.detail_album_link_notes, notes, notes))
        if (ratings == 1) add(stringResource(R.string.detail_album_link_rating))
        if (ratings > 1) add(pluralStringResource(R.plurals.detail_album_link_ratings, ratings, ratings))
        if (plays > 0) add(pluralStringResource(R.plurals.detail_album_link_plays, plays, plays))
    }
    if (list) return parts.joinToString(" · ")
    val separator = stringResource(R.string.detail_album_link_list_separator)
    return when (parts.size) {
        0 -> ""
        1 -> parts.single()
        else -> stringResource(R.string.detail_album_link_and, parts.dropLast(1).joinToString(separator), parts.last())
    }
}

/**
 * The hint: a dashed outline in the shape of the "write a note" sticky (the page's placeholder language), the
 * link glyph, "You have 3 notes and a rating on another version", the other copy's name, and 不是同一张 / 链接起来.
 * It grows in when it first appears and folds away once answered, before the answer is sent.
 */
@Composable
internal fun ScrapLinkHint(
    piece: ScrapPiece.LinkHint,
    colors: ScrapbookColors,
    onLink: (albumId: String) -> Unit,
    onDismiss: (albumId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hint = piece.hint
    val haptics = rememberYoinHaptics()
    val shown = remember(hint.albumId) { MutableTransitionState(false).apply { targetState = true } }
    var answer by remember(hint.albumId) { mutableStateOf<Boolean?>(null) }
    val latestLink by rememberUpdatedState(onLink)
    val latestDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(shown.isIdle, shown.currentState, answer) {
        val linked = answer ?: return@LaunchedEffect
        if (shown.isIdle && !shown.currentState) {
            if (linked) latestLink(hint.albumId) else latestDismiss(hint.albumId)
        }
    }
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visibleState = shown,
            enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
            exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .scrapLayer(piece.tilt, depth = 0.35f)
                    .seamFade()
                    .clip(StickyShape)
                    .dashedOutline(StickyShape, color = { colors.outline }, width = 1.5.dp, gap = 5.dp)
                    .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = YoinSymbols.Link,
                        contentDescription = null,
                        tint = colors.muted,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.detail_album_link_hint,
                                albumLinkRecords(hint.notes, hint.ratings, hint.plays),
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = listOfNotNull(
                                hint.name,
                                hint.artist.takeIf(String::isNotBlank),
                                hint.year?.toString(),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            if (answer == null) {
                                haptics.performTick()
                                answer = false
                                shown.targetState = false
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.ink),
                        modifier = Modifier.handPointer(),
                    ) {
                        Text(stringResource(R.string.detail_album_link_dismiss))
                    }
                    Spacer(Modifier.width(4.dp))
                    YoinFilledTonalButton(
                        onClick = {
                            if (answer == null) {
                                haptics.performConfirm()
                                answer = true
                                shown.targetState = false
                            }
                        },
                        // The listener's own colour family (the review's paper): linking joins their records.
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.review,
                            contentColor = colors.onReview,
                        ),
                        modifier = Modifier.handPointer(),
                    ) {
                        Text(stringResource(R.string.detail_album_link_action))
                    }
                }
            }
        }
    }
}

/**
 * A linked page's quiet line naming the other copies whose records are shown. Tapping opens that
 * edition directly when one copy is linked, or shows a picker when several copies are linked.
 */
@Composable
internal fun ScrapLinkedLine(
    piece: ScrapPiece.Linked,
    colors: ScrapbookColors,
    modifier: Modifier = Modifier,
    onOpenAlbum: ((MediaId) -> Unit)? = null,
) {
    val mentions = LocalNoteMentions.current
    val context = LocalContext.current
    val haptics = rememberYoinHaptics()
    val opener: ((MediaId) -> Unit)? = onOpenAlbum ?: mentions?.let { controller ->
        { id -> controller.open(context, NoteDestination.AlbumScrapbook(id)) }
    }
    val openable = remember(piece.copies) { piece.copies.filter { it.id != null } }
    val canOpen = opener != null && openable.isNotEmpty()
    var pickerOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier.widthIn(max = 420.dp).seamFade()) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (canOpen) {
                        Modifier
                            .handPointer()
                            .clickable(role = Role.Button) {
                                haptics.performTick()
                                if (openable.size == 1) {
                                    openable.first().id?.let { opener.invoke(it) }
                                } else {
                                    pickerOpen = true
                                }
                            }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = YoinSymbols.Link,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(
                    R.string.detail_album_linked_line,
                    piece.names.joinToString(stringResource(R.string.detail_album_link_list_separator)),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (canOpen) {
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = YoinSymbols.ChevronRight,
                    contentDescription = null,
                    tint = colors.muted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        if (openable.size > 1 && opener != null) {
            YoinDropdownMenu(
                expanded = pickerOpen,
                onDismissRequest = { pickerOpen = false },
            ) {
                openable.forEach { copy ->
                    YoinDropdownMenuItem(
                        text = copy.name,
                        onClick = {
                            pickerOpen = false
                            haptics.performTick()
                            copy.id?.let { opener.invoke(it) }
                        },
                    )
                }
            }
        }
    }
}

/**
 * ▾ 链接到…: a sheet listing the albums the listener left records on (likely matches first, then the rest), with
 * a search field. A pick links this album to it and closes the sheet; the system back closes it as any sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlbumLinkPickerSheet(
    state: AlbumLinkPickerState,
    onQueryChange: (String) -> Unit,
    onPick: (albumId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    // A pick links and closes the picker, which drops the sheet: slide it away first, then link.
    val pickThenLeave: (String) -> Unit = { albumId ->
        if (!leaving) {
            leaving = true
            scope.launch { sheetState.hide() }.invokeOnCompletion { onPick(albumId) }
        }
    }
    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        AlbumLinkPickerContent(state = state, onQueryChange = onQueryChange, onPick = pickThenLeave)
    }
}

/** The picker's body (also drawn on its own by the previews and the review renders). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ColumnScope.AlbumLinkPickerContent(
    state: AlbumLinkPickerState,
    onQueryChange: (String) -> Unit,
    onPick: (albumId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Text(
        text = stringResource(R.string.detail_album_link_picker_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .padding(start = 24.dp, end = 24.dp, top = 8.dp)
            .semantics { heading() },
    )
    Text(
        text = stringResource(R.string.detail_album_link_picker_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 12.dp),
    )
    PickerSearchField(
        query = state.query,
        onQueryChange = onQueryChange,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val likely = state.rows.filter { it.likely }
    val others = state.rows.filterNot { it.likely }
    when {
        state.loading -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 32.dp, bottom = 32.dp + navBottom),
            contentAlignment = Alignment.Center,
        ) {
            LoadingIndicator()
        }
        state.rows.isEmpty() -> Text(
            text = stringResource(
                if (state.query.isBlank()) R.string.detail_album_link_picker_empty else R.string.detail_album_link_picker_no_match,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 32.dp + navBottom),
        )
        else -> {
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier = modifier
                    .padding(top = 8.dp)
                    .heightIn(max = 560.dp),
                contentPadding = PaddingValues(bottom = 16.dp + navBottom),
            ) {
                if (likely.isNotEmpty()) {
                    item("likely") { PickerSection(stringResource(R.string.detail_album_link_picker_likely)) }
                    items(likely, key = { it.albumId }) { row ->
                        PickerRow(row) {
                            haptics.performConfirm()
                            onPick(row.albumId)
                        }
                    }
                }
                if (others.isNotEmpty()) {
                    item("others") { PickerSection(stringResource(R.string.detail_album_link_picker_others)) }
                    items(others, key = { it.albumId }) { row ->
                        PickerRow(row) {
                            haptics.performConfirm()
                            onPick(row.albumId)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { field ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = YoinSymbols.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.detail_album_link_picker_search),
                            style = textStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    field()
                }
            }
        },
    )
}

@Composable
private fun PickerSection(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun PickerRow(row: AlbumLinkPickerRow, onClick: () -> Unit) {
    var coverFailed by remember(row.coverUrl) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .handPointer()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(YoinArtworkShapes.Thumb)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (row.coverUrl != null && !coverFailed) {
                AsyncImage(
                    model = row.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp),
                    onError = { coverFailed = true },
                )
            } else {
                Icon(
                    imageVector = YoinSymbols.Album,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(row.artist.takeIf(String::isNotBlank), row.year?.toString()).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = albumLinkRecords(row.notes, row.ratings, row.plays, list = true),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun previewLinkPickerState() = AlbumLinkPickerState(
    rows = listOf(
        AlbumLinkPickerRow("spotify:a1", "Lover", "Taylor Swift", 2019, null, notes = 3, ratings = 1, plays = 12, likely = true),
        AlbumLinkPickerRow("spotify:a2", "Lover (Live From Paris)", "Taylor Swift", 2023, null, 1, 0, 2, likely = true),
        AlbumLinkPickerRow("spotify:a3", "Midnights", "Taylor Swift", 2022, null, 5, 4, 30, likely = false),
        AlbumLinkPickerRow("spotify:a4", "Charm", "Clairo", 2024, null, 2, 1, 0, likely = false),
    ),
)

@Preview(name = "Link picker", widthDp = 390, heightDp = 640, showBackground = true)
@Composable
private fun AlbumLinkPickerPreview() {
    YoinTheme {
        Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
            AlbumLinkPickerContent(state = previewLinkPickerState(), onQueryChange = {}, onPick = {})
        }
    }
}

/**
 * An album page host's link wiring (the window page and the shell's detail column alike): draws ▾ 链接到…'s picker
 * while it is open and gives the ▾ menu its rows (null until the album has loaded).
 */
@Composable
internal fun rememberAlbumLinkHost(viewModel: AlbumDetailViewModel): DetailAlbumLink? {
    val linked by viewModel.albumLinked.collectAsStateWithLifecycle()
    val canLink by viewModel.canLinkAlbum.collectAsStateWithLifecycle()
    val picker by viewModel.linkPicker.collectAsStateWithLifecycle()
    picker?.let { state ->
        AlbumLinkPickerSheet(
            state = state,
            onQueryChange = viewModel::setLinkPickerQuery,
            onPick = viewModel::linkTo,
            onDismiss = viewModel::closeLinkPicker,
        )
    }
    return remember(viewModel, linked, canLink) {
        if (canLink) DetailAlbumLink(linked, viewModel::openLinkPicker, viewModel::unlinkAlbum) else null
    }
}
