@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.library.LibraryHeadTool
import com.gpo.yoin.ui.library.floatingBottomGroupContentPadding
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.demoTarget
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What a row does with an entry's own audio and the versions its accounts found (Inbox phase 2): the cover's ▶,
 * 播原件, a destination's row, 改名, 下载到手机文件 and 打开原链接. No-ops by default (previews, renders).
 */
@Stable
internal class InboxOriginalActions(
    val play: (rowId: String) -> Unit = {},
    val playOriginal: (rowId: String) -> Unit = {},
    val playOn: (rowId: String, profileId: String) -> Unit = { _, _ -> },
    val rename: (rowId: String, title: String, artist: String) -> Unit = { _, _, _ -> },
    val download: (rowId: String) -> Unit = {},
    val openLink: (rowId: String) -> Unit = {},
    /** 识别 on a file's own audio (YOI-146); null where the build can't recognize files. */
    val recognize: ((rowId: String) -> Unit)? = null,
    /** Where a file's 识别 is; null before it has been asked. */
    val recognition: (rowId: String) -> InboxFileRecognition? = { null },
)

/** The accounts' panel on an opened card. */
private val PanelInset = 8.dp

/** Now, a minute at a time: the rows' "12 分钟前". */
@Composable
internal fun rememberInboxNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(MINUTE_MS)
            now = System.currentTimeMillis()
        }
    }
    return now
}

private const val MINUTE_MS = 60_000L

/**
 * The Inbox chip's view in Library (Inbox v3.1): the wall ([InboxWall]) or, with nothing in it, one drawing; the add
 * button in the corner, and beside it for a few seconds the piece that left last ([InboxUndoPill]). What flies over
 * the page and what is opened are drawn by the page's [InboxStage]; without one the pane draws its own.
 *
 * No count up top (owner 12-04: counting pushes); a full Inbox shows only by its oldest piece dissolving (and the red
 * mark by the chip). The one count is the small footnote at the wall's end.
 */
@Composable
internal fun InboxPane(
    state: InboxUiState,
    onAddToLibrary: (rowId: String, profileId: String?) -> Unit,
    onResearch: (rowId: String, profileId: String) -> Unit,
    onAddClick: () -> Unit,
    onCapacityClick: () -> Unit,
    modifier: Modifier = Modifier,
    onArchive: (rowId: String) -> Unit = {},
    onUnarchive: (rowId: String) -> Unit = {},
    onArchiveNoteDismiss: () -> Unit = {},
    onOpen: (rowId: String) -> Unit = {},
    onPlayPlaylist: (rowId: String, profileId: String) -> Unit = { _, _ -> },
    onSavePlaylist: (rowId: String, profileId: String) -> Unit = { _, _ -> },
    actions: InboxOriginalActions = InboxOriginalActions(),
    now: Long = rememberInboxNow(),
    scrollState: ScrollState = rememberScrollState(),
    initiallyExpanded: String? = null,
    initiallyArchiveOpen: Boolean = false,
    // The opened entry held outside (the tip page's demo opens one on cue); null = the pane keeps its own.
    expandedOverride: (() -> String?)? = null,
    // Debug builds: the capacity page (its debug switch) stays one link away even when the Inbox has no cap.
    debugCapacityLink: Boolean = false,
    // A recognized song flying in from the "+" sheet (听歌识曲's 加入收件箱): its piece hides its cover until it lands.
    landing: InboxLanding? = null,
    landingTarget: InboxLandingTarget? = null,
    onLandingShown: () -> Unit = {},
    // The kind the Inbox chip's split pill picked (YOI-92); null = every kind.
    kindFilter: InboxKind? = null,
    // The "+" shows (not while its sheet is up, which it opens).
    addVisible: Boolean = true,
    // A picture opened: its own page (its songs, 选词搜索, Google Lens).
    onOpenImage: (rowId: String) -> Unit = {},
    // A song found in a picture, opened from it: played, or put in the library of the account that found it.
    onPlayFound: (rowId: String, songKey: String) -> Unit = { _, _ -> },
    onSaveFound: (rowId: String, songKey: String) -> Unit = { _, _ -> },
    // An entry Library search found (YOI-97: the Inbox is searched there, with everything else), opened here: a listed
    // one opens in place, an archived one opens the archive. [onRevealed] once taken.
    reveal: String? = null,
    onRevealed: () -> Unit = {},
    // The piece that left last, for as long as it can be called back.
    undo: InboxUndoUi? = null,
    onUndo: (InboxUndoUi) -> Unit = {},
) {
    val ownStage = rememberInboxStage()
    val shared = LocalInboxStage.current
    val stage = shared ?: ownStage
    val springs = rememberInboxSprings()
    val haptics = rememberYoinHaptics()
    var archiveOpen by rememberSaveable { mutableStateOf(initiallyArchiveOpen) }
    var archiveTop by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val goToArchive: () -> Unit = {
        archiveOpen = true
        scope.launch { scrollState.animateScrollTo(archiveTop, springs.place) }
    }
    val rows = remember(state.rows, kindFilter) { if (kindFilter == null) state.rows else state.rows.filter { it.kind == kindFilter } }
    val archived = remember(state.archived, kindFilter) {
        if (kindFilter == null) state.archived else state.archived.filter { it.kind == kindFilter }
    }

    // ── What is open ────────────────────────────────────────────────────────────────────────────────
    var openId by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val currentRows by rememberUpdatedState(state.rows)

    suspend fun show(id: String, still: Boolean) {
        val row = currentRows.firstOrNull { it.id == id } ?: return
        // Its node is there a frame after its row.
        repeat(2) { if (stage.wall[id] == null) withFrameNanos { } }
        val node = stage.wall[id] ?: return
        val view = scrollState.viewportSize
        if (!still && view > 0 && (node.slot.y < scrollState.value || node.slot.y + node.slot.k > scrollState.value + view)) {
            scrollState.animateScrollTo((node.slot.y - view / 4).roundToInt().coerceAtLeast(0), springs.place)
        }
        if (stage.open?.id != id) stage.open(InboxCard(row, node), springs, still)
    }
    // An entry kept a moment ago (选音频文件's file) is revealed before the list has it: wait for its row to arrive.
    LaunchedEffect(reveal, state.loaded, state.rows, state.archived) {
        val id = reveal ?: return@LaunchedEffect
        if (!state.loaded) return@LaunchedEffect
        when {
            state.rows.any { it.id == id } -> show(id, still = false)
            state.archived.any { it.id == id } -> goToArchive()
            else -> return@LaunchedEffect
        }
        onRevealed()
    }
    // Opened before the page was made again (a turned tablet, a process that went): open still.
    LaunchedEffect(state.loaded) {
        val id = openId ?: return@LaunchedEffect
        if (state.loaded && expandedOverride == null) show(id, still = true)
    }
    if (expandedOverride != null) {
        val asked = expandedOverride()
        LaunchedEffect(asked) { if (asked != null) show(asked, still = false) else stage.open?.let { stage.close(it, springs) } }
    }
    LaunchedEffect(stage) {
        snapshotFlow { stage.open?.let { card -> card.song?.entryId ?: card.id } }.drop(1).collect { openId = it }
    }
    val onLeft: (InboxWallNode, Int) -> Unit = { node, direction -> if (direction < 0) onAddToLibrary(node.id, null) else onArchive(node.id) }
    val currentOnLeft by rememberUpdatedState(onLeft)
    val currentSaveFound by rememberUpdatedState(onSaveFound)
    val byId = remember(state.rows) { state.rows.associateBy { it.id } }
    SideEffect {
        stage.host = InboxHost(
            rows = byId,
            now = now,
            actions = actions,
            addToLibrary = onAddToLibrary,
            research = onResearch,
            open = onOpen,
            openImage = onOpenImage,
            playPlaylist = onPlayPlaylist,
            savePlaylist = onSavePlaylist,
            playFound = onPlayFound,
            leave = { card, direction, from ->
                haptics.performConfirm()
                val song = card.song
                if (song != null) currentSaveFound(song.entryId, song.key)
                val gone = stage.leaveCard(card, direction, from, springs)
                if (song == null && gone != null) currentOnLeft(gone, direction)
            },
        )
    }
    DisposableEffect(stage) {
        stage.layer = { InboxOverlay(stage, rememberInboxSprings()) }
        onDispose {
            // The page goes (another chip): what is open goes back into it, over whatever comes.
            stage.open?.let { stage.close(it, springs, away = true) }
        }
    }

    val bottom = floatingBottomGroupContentPadding()
    val empty = state.loaded && state.isEmpty
    BoxWithConstraints(modifier.onGloballyPositioned { stage.pageAt = it }) {
        val width = maxWidth
        val height = maxHeight
        SideEffect { stage.beside = width >= InboxBesideWidth }
        // Under the wall: the first piece that comes lands on it as it draws back.
        InboxEmptyArt(shown = empty, stage = stage, springs = springs, modifier = Modifier.fillMaxSize().padding(bottom = bottom / 2))
        if (state.loaded) {
            InboxWall(
                rows = rows,
                oldest = state.rows.lastOrNull()?.id?.takeIf { state.full },
                now = now,
                stage = stage,
                springs = springs,
                scroll = scrollState,
                width = width,
                height = height,
                bottom = bottom,
                extras = InboxWallExtras(
                    note = {
                        AnimatedVisibility(
                            visible = state.archiveNote,
                            enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard) +
                                YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                            exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard) +
                                YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                        ) {
                            InboxArchiveNote(onDismiss = onArchiveNoteDismiss, modifier = Modifier.padding(top = 8.dp))
                        }
                    },
                    // Every view of Library has its tools under its chips (YOI-92); the Inbox's is its archive.
                    tool = if (archived.isEmpty()) {
                        null
                    } else {
                        {
                            LibraryHeadTool(
                                label = stringResource(R.string.inbox_archived),
                                icon = YoinSymbols.Folder,
                                onClick = {
                                    haptics.performTick()
                                    goToArchive()
                                },
                                endAligned = true,
                            )
                        }
                    },
                    foot = {
                        AnimatedVisibility(
                            visible = (state.limit != null || debugCapacityLink) && rows.isNotEmpty(),
                            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                        ) {
                            InboxCapacityFootnote(count = state.load, limit = state.limit, onLearnMore = onCapacityClick)
                        }
                        if (archived.isNotEmpty()) {
                            InboxArchive(archived, archiveOpen, { archiveOpen = it }, scrollState, springs, onUnarchive, onTop = { archiveTop = it })
                        }
                    },
                ),
                onLeft = onLeft,
                landing = landing,
                landingTarget = landingTarget,
                onLandingShown = onLandingShown,
            )
        }
        InboxUndoPill(
            undo = undo,
            stage = stage,
            springs = springs,
            onUndo = onUndo,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = AddButtonEnd + AddButtonSize + 8.dp, bottom = bottom),
        )
        val addFocus = rememberFocusOnReturn(addVisible)
        AnimatedVisibility(
            visible = addVisible,
            enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                YoinMotion.scaleIn(role = YoinMotionRole.Standard, initialScale = 0.8f),
            exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard) +
                YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = AddButtonEnd, bottom = bottom)
                .onGloballyPositioned { stage.buttonAt = it },
        ) {
            InboxAddButton(
                onClick = {
                    haptics.performTick()
                    onAddClick()
                },
                // An opened piece has it now, as its close key, on the very same spot.
                hidden = { stage.cards.isNotEmpty() || stage.key.value > 0.001f },
                modifier = Modifier
                    .focusRequester(addFocus)
                    .demoTarget("inboxAdd"),
            )
        }
        if (shared == null) InboxStageLayer(stage)
    }
}

private val AddButtonSize = 64.dp
private val AddButtonEnd = 16.dp

/** The add button: a plus. */
@Composable
private fun InboxAddButton(onClick: () -> Unit, hidden: () -> Boolean, modifier: Modifier = Modifier) {
    val press = remember { MutableInteractionSource() }
    val gone by remember { derivedStateOf(hidden) }
    val label = stringResource(R.string.inbox_add_fab)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(AddButtonSize)
            .graphicsLayer { alpha = if (gone) 0f else 1f }
            .elasticPress(press)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(press, ripple(), enabled = !gone, onClickLabel = null, role = Role.Button, onClick = onClick)
            .handPointer(),
    ) {
        Icon(YoinSymbols.Add, contentDescription = label, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
    }
}

/** The archive at the wall's end: its folded line, and its rows, only those in view composed. */
@Composable
private fun InboxArchive(
    rows: List<InboxRowUi>,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    scroll: ScrollState,
    springs: InboxSprings,
    onUnarchive: (String) -> Unit,
    onTop: (Int) -> Unit,
) {
    val density = LocalDensity.current
    val type = MaterialTheme.typography
    val rowHeight = with(density) { maxOf(56.dp, type.titleSmall.lineHeight.toDp() + type.bodySmall.lineHeight.toDp() + 16.dp).toPx() }
    val unfold = remember { Animatable(if (open) 1f else 0f) }
    LaunchedEffect(open) { unfold.to(if (open) 1f else 0f, springs.place) }
    var top by remember { mutableIntStateOf(0) }
    Column(Modifier.onPlaced { onTop(it.positionInParent().y.roundToInt()) }) {
        InboxArchivedHeader(count = rows.size, open = open, onOpenChange = onOpenChange)
        val inView by remember(rows, rowHeight) {
            derivedStateOf {
                if (unfold.value <= 0f) return@derivedStateOf IntRange.EMPTY
                val from = ((scroll.value - top) / rowHeight).toInt() - 4
                from.coerceAtLeast(0)..(from + (scroll.viewportSize / rowHeight).toInt() + 10).coerceAtMost(rows.lastIndex)
            }
        }
        Box(
            Modifier
                .onPlaced { top = (it.parentLayoutCoordinates?.positionInParent()?.y ?: 0f).roundToInt() + it.positionInParent().y.roundToInt() }
                .clipToBounds()
                .layout { measurable, constraints ->
                    val height = (rows.size * rowHeight * unfold.value.coerceIn(0f, 1f)).roundToInt()
                    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    layout(constraints.maxWidth, height) { placeable.place(0, 0) }
                },
        ) {
            inView.forEach { i ->
                val row = rows[i]
                key(row.id) {
                    val y = remember { Animatable(i * rowHeight) }
                    LaunchedEffect(i, rowHeight) { y.to(i * rowHeight, springs.place) }
                    InboxArchivedRow(row, onUnarchive = { onUnarchive(row.id) }, modifier = Modifier.graphicsLayer { translationY = y.value })
                }
            }
        }
    }
}

/** The free Inbox's one-time note after a first archive: calm, on the list's top, gone once read. */
@Composable
private fun InboxArchiveNote(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                YoinSymbols.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.inbox_archive_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.inbox_archive_note_ok))
            }
        }
    }
}

/** 已归档 · N, folded until tapped (the unlimited Inbox). */
@Composable
private fun InboxArchivedHeader(count: Int, open: Boolean, onOpenChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val turn by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "inboxArchivedChevron",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clickable(role = Role.Button) {
                haptics.performTick()
                onOpenChange(!open)
            }
            .handPointer()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.inbox_archived),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.weight(1f),
        )
        Icon(
            YoinSymbols.ChevronDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
        )
    }
}

/** An archived entry: quieter, with the way back to the top of the list. */
@Composable
private fun InboxArchivedRow(row: InboxRowUi, onUnarchive: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).graphicsLayer { alpha = 0.72f }) {
            WidgetBackdropArtwork(
                model = row.coverUrl,
                kind = row.kind.shapeKind(),
                contentDescription = rowTitle(row),
                extractBackdropColors = true,
                requestSizePx = 200,
                pressMorph = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                rowTitle(row),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(bylineOf(row), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(
            onClick = {
                haptics.performClick()
                onUnarchive()
            },
            modifier = Modifier.handPointer(),
        ) {
            Icon(
                YoinSymbols.Undo,
                contentDescription = stringResource(R.string.inbox_unarchive),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The list's last word, small and out of the way (owner 12-04): "7/10", and under it, smaller, an underlined
 * link to the capacity page (the same page the red mark opens). Nothing up top counts; only this footnote does.
 */
@Composable
internal fun InboxCapacityFootnote(count: Int, limit: Int?, onLearnMore: () -> Unit, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // No cap (the unlimited Inbox, reached here only in a debug build): no count, the link alone.
        if (limit != null) {
            val countDescription = stringResource(R.string.inbox_footnote_count_cd, count, limit)
            Text(
                text = stringResource(R.string.inbox_footnote_count, count, limit),
                style = MaterialTheme.typography.labelSmall,
                color = muted.copy(alpha = 0.8f),
                modifier = Modifier.semantics { contentDescription = countDescription },
            )
        }
        Text(
            text = stringResource(R.string.inbox_footnote_learn),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, textDecoration = TextDecoration.Underline),
            color = muted,
            modifier = Modifier
                .clip(YoinShapeTokens.Full)
                .clickable(role = Role.Button, onClick = onLearnMore)
                .handPointer()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/** The row's title; a link not read yet is named by its service ("Spotify link"). */
@Composable
internal fun rowTitle(row: InboxRowUi): String = when {
    row.pending -> stringResource(R.string.inbox_source_link, row.originService.orEmpty()).trim()
    // A picture has no title of its own: "微博截图", "照片" (YOI-97).
    row.kind == InboxKind.Image && row.title.isBlank() ->
        row.image?.let { imageName(it) } ?: stringResource(R.string.inbox_kind_image)
    else -> row.title
}

/** The cover's shape for a kind: a song's circle, an album's bun, a playlist's and an artist's own, as in Library. */
internal fun InboxKind.shapeKind(): WidgetShapeKind = when (this) {
    InboxKind.Song -> WidgetShapeKind.Song
    InboxKind.Album -> WidgetShapeKind.Album
    InboxKind.Playlist -> WidgetShapeKind.Playlist
    InboxKind.Artist -> WidgetShapeKind.Artist
    InboxKind.Image -> WidgetShapeKind.Album
}

/** The kind's word ("Album", "Playlist"); null for a song, whose line starts with its artist. */
@Composable
internal fun kindLabel(kind: InboxKind): String? = when (kind) {
    InboxKind.Song -> null
    InboxKind.Album -> stringResource(R.string.inbox_kind_album)
    InboxKind.Playlist -> stringResource(R.string.inbox_kind_playlist)
    InboxKind.Artist -> stringResource(R.string.inbox_kind_artist)
    InboxKind.Image -> stringResource(R.string.inbox_kind_image)
}

@Composable
internal fun bylineOf(row: InboxRowUi) = buildAnnotatedString {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val quieter = muted.copy(alpha = 0.72f)
    if (row.pending) {
        withStyle(SpanStyle(color = muted)) { append(stringResource(R.string.share_inbox_match_later)) }
        return@buildAnnotatedString
    }
    val kindWord = kindLabel(row.kind)
    withStyle(SpanStyle(color = muted)) {
        append(kindWord ?: row.artist)
    }
    // Album · artist, Playlist · curator, Artist; a song's artist · album.
    val second = if (kindWord != null) row.artist else row.album
    if (!second.isNullOrBlank()) {
        withStyle(SpanStyle(color = quieter)) {
            append("   ")
            append(second)
        }
    }
}

/** The tiny line: the way in, its age, and a glyph per account (dim where it isn't found). */
@Composable
internal fun InboxMarkLine(row: InboxRowUi, now: Long, ink: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val muted = ink
    val original = row.original
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(original?.let(::originalIcon) ?: originIcon(row.origin), contentDescription = null, tint = muted, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            // Audio of its own (Inbox phase 2): where it is from, then whether it plays ("Navidrome 分享  可直接播").
            if (original != null) {
                Text(
                    text = originalSourceLabel(original),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = originalStateLabel(original),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (original.expired) MaterialTheme.colorScheme.error.copy(alpha = 0.8f) else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = ageLabel(((now - row.listedAt) / MINUTE_MS).toInt()),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted.copy(alpha = 0.72f),
                    maxLines = 1,
                )
                return@Row
            }
            Text(
                text = originLabel(row.origin, row.originService),
                style = MaterialTheme.typography.labelSmall,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = ageLabel(((now - row.listedAt) / MINUTE_MS).toInt()),
                style = MaterialTheme.typography.labelSmall,
                color = muted.copy(alpha = 0.72f),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (row.playlistAccounts.isNotEmpty()) {
            row.playlistAccounts.forEach { account ->
                val found = account.foundCount > 0
                Icon(
                    imageVector = providerGlyph(account.provider),
                    contentDescription = null,
                    tint = if (found) muted else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 3.dp).size(12.dp),
                )
            }
        } else {
            row.accounts.forEach { account ->
                val found = account.state is InboxAccountState.Found
                Icon(
                    imageVector = providerGlyph(account.provider),
                    contentDescription = null,
                    tint = if (found) muted else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 3.dp).size(12.dp),
                )
            }
        }
    }
}

/**
 * Where it is, account by account: found (as that account has it, with its own Add), already in that
 * library, not found (tap: search again), or searching. For shared NetEase/QQ playlists, shows each
 * account's matched track count with direct Play and Save playlist actions.
 */
@Composable
internal fun InboxMatchPanel(
    accounts: List<InboxAccountUi>,
    playlistAccounts: List<InboxPlaylistAccountUi> = emptyList(),
    onAdd: (InboxAccountUi) -> Unit,
    onResearch: (InboxAccountUi) -> Unit,
    onPlayPlaylist: (profileId: String) -> Unit = {},
    onSavePlaylist: (profileId: String) -> Unit = {},
    onArchive: (() -> Unit)?,
    onOpen: (() -> Unit)? = null,
) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(start = PanelInset, end = PanelInset, bottom = 8.dp),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            if (accounts.isNotEmpty() || playlistAccounts.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.inbox_matches_header),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 2.dp),
                )
            }
            accounts.forEach { account ->
                InboxMatchRow(account, onAdd = { onAdd(account) }, onResearch = { onResearch(account) })
            }
            playlistAccounts.forEach { account ->
                InboxPlaylistAccountRow(
                    account = account,
                    onPlay = { onPlayPlaylist(account.profileId) },
                    onSave = { onSavePlaylist(account.profileId) },
                )
            }
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // A shared entry opens from its link (InboxViewModel.open): a song or album on its service's account, else
                // searched in the one in use; a playlist or artist on its service's account, else its songs' page (a
                // NetEase / QQ Music playlist) or the link outside Yoin, never searched by its name.
                if (onOpen != null) {
                    TextButton(onClick = onOpen, modifier = Modifier.handPointer()) {
                        Icon(
                            if (playlistAccounts.isNotEmpty()) YoinSymbols.Playlist else YoinSymbols.Launch,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(
                                if (playlistAccounts.isNotEmpty()) R.string.inbox_playlist_view else R.string.inbox_open_in_yoin,
                            ),
                        )
                    }
                }
                // 归档 as a button too, for those who don't pull.
                if (onArchive != null) {
                    TextButton(onClick = onArchive, modifier = Modifier.handPointer()) {
                        Icon(YoinSymbols.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.inbox_archive))
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxPlaylistAccountRow(
    account: InboxPlaylistAccountUi,
    onPlay: () -> Unit,
    onSave: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = providerGlyph(account.provider),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtext = when {
                account.isMatching -> stringResource(
                    R.string.inbox_playlist_matching_count,
                    account.checkedCount,
                    account.totalCount,
                )
                account.isQueued -> stringResource(R.string.inbox_playlist_queued)
                account.foundCount > 0 -> stringResource(
                    R.string.inbox_playlist_found_count,
                    account.foundCount,
                    account.totalCount,
                )
                account.checkedCount > 0 -> stringResource(R.string.inbox_playlist_none_found)
                else -> stringResource(R.string.inbox_playlist_queued)
            }
            Text(
                text = subtext,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (account.foundCount > 0) {
            YoinFilledTonalButton(
                onClick = {
                    haptics.performConfirm()
                    onPlay()
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp).handPointer(),
            ) {
                Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.inbox_playlist_play), style = MaterialTheme.typography.labelMedium)
            }
            if (account.canSavePlaylist) {
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = {
                        haptics.performConfirm()
                        onSave()
                    },
                    enabled = !account.savingPlaylist,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp).handPointer(),
                ) {
                    Text(stringResource(R.string.inbox_playlist_save), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun InboxMatchRow(account: InboxAccountUi, onAdd: () -> Unit, onResearch: () -> Unit) {
    val haptics = rememberYoinHaptics()
    val state = account.state
    val research = {
        haptics.performTick()
        onResearch()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (state is InboxAccountState.NotFound) Modifier.clickable(onClick = research) else Modifier)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = providerGlyph(account.provider),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AnimatedContent(
                targetState = state,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                contentKey = { it::class },
                label = "inboxMatchLine",
            ) { shown ->
                Text(
                    text = when (shown) {
                        is InboxAccountState.Found -> foundLine(shown)
                        InboxAccountState.NotFound -> stringResource(R.string.inbox_match_not_found)
                        InboxAccountState.Searching -> stringResource(R.string.inbox_match_searching)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (shown is InboxAccountState.NotFound) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when (state) {
            is InboxAccountState.Found -> if (state.inLibrary) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                    Icon(
                        YoinSymbols.LibraryAdded,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.inbox_match_in_library),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                Surface(
                    onClick = onAdd,
                    shape = YoinShapeTokens.Full,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(end = 4.dp).handPointer(),
                ) {
                    Row(
                        Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(YoinSymbols.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.inbox_match_add), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            InboxAccountState.NotFound -> IconButton(onClick = research, modifier = Modifier.handPointer()) {
                Icon(
                    YoinSymbols.Refresh,
                    contentDescription = stringResource(R.string.inbox_match_not_found),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            InboxAccountState.Searching -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                YoinLoadingIndicator(size = 24.dp)
            }
        }
    }
}

/** "Title · album" for a song; "Title · year · 14 songs" for an album. */
@Composable
private fun foundLine(found: InboxAccountState.Found): String {
    val count = found.trackCount?.let { pluralStringResource(R.plurals.inbox_match_tracks, it, it) }
    val parts = if (count != null || found.year != null && found.detail.isNullOrBlank()) {
        listOfNotNull(found.title, found.year?.toString(), count)
    } else {
        listOfNotNull(found.title, found.detail)
    }
    return parts.filter(String::isNotBlank).joinToString(" · ")
}

@Composable
internal fun originLabel(origin: InboxOrigin, service: String?): String = when (origin) {
    InboxOrigin.Recognized -> stringResource(R.string.inbox_source_recognized)
    InboxOrigin.Scanned -> stringResource(R.string.inbox_source_scanned)
    InboxOrigin.Searched -> stringResource(R.string.inbox_source_searched)
    InboxOrigin.Shared -> stringResource(R.string.inbox_source_shared, service.orEmpty())
    InboxOrigin.Link -> stringResource(R.string.inbox_source_link, service.orEmpty())
    InboxOrigin.Added -> stringResource(R.string.inbox_source_added)
    InboxOrigin.Text -> stringResource(R.string.inbox_source_text)
    InboxOrigin.File -> service?.let { stringResource(R.string.inbox_original_file_from, it) }
        ?: stringResource(R.string.inbox_original_file)
    InboxOrigin.Picked -> stringResource(R.string.inbox_source_picked)
    InboxOrigin.Pasted -> stringResource(R.string.inbox_source_pasted)
    InboxOrigin.Camera -> stringResource(R.string.inbox_source_camera)
    InboxOrigin.Typed -> stringResource(R.string.inbox_source_typed)
}

internal fun originIcon(origin: InboxOrigin): ImageVector = when (origin) {
    InboxOrigin.Recognized -> YoinSymbols.Waves
    InboxOrigin.Scanned -> YoinSymbols.Qr
    InboxOrigin.Searched -> YoinSymbols.Search
    InboxOrigin.Shared -> YoinSymbols.Share
    InboxOrigin.Link -> YoinSymbols.Link
    InboxOrigin.Added -> YoinSymbols.Add
    InboxOrigin.Text -> YoinSymbols.Article
    InboxOrigin.File -> YoinSymbols.MusicNote
    InboxOrigin.Picked -> YoinSymbols.Image
    InboxOrigin.Pasted -> YoinSymbols.Copy
    InboxOrigin.Camera -> YoinSymbols.Camera
    InboxOrigin.Typed -> YoinSymbols.Keyboard
}

/** How long ago something was listed: "Just now" under a minute (never "1 min ago" for something just in). */
@Composable
internal fun ageLabel(minutes: Int): String = when {
    minutes < 1 -> stringResource(R.string.inbox_time_now)
    minutes < 60 -> stringResource(R.string.inbox_time_minutes, minutes)
    minutes < 60 * 24 -> stringResource(R.string.inbox_time_hours, minutes / 60)
    minutes < 60 * 48 -> stringResource(R.string.inbox_time_yesterday)
    minutes < 60 * 24 * 7 -> stringResource(R.string.inbox_time_days, minutes / (60 * 24))
    else -> stringResource(R.string.inbox_time_weeks, minutes / (60 * 24 * 7))
}

internal fun providerGlyph(provider: String): ImageVector = when (provider) {
    MediaId.PROVIDER_SPOTIFY -> ProviderKind.SPOTIFY.serviceIdentity.glyph
    MediaId.PROVIDER_APPLE_MUSIC -> ProviderKind.APPLE_MUSIC.serviceIdentity.glyph
    else -> ProviderKind.SUBSONIC.serviceIdentity.glyph
}

@Preview(showBackground = true, widthDp = 412, heightDp = 600)
@Composable
private fun InboxPanePreview() {
    YoinTheme {
        InboxPane(
            state = InboxUiState(
                rows = listOf(
                    InboxRowUi(
                        id = "e1", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective",
                        album = "Where I'm Meant to Be", coverUrl = null, origin = InboxOrigin.Searched,
                        originService = null, listedAt = 0L,
                        accounts = listOf(
                            InboxAccountUi(
                                "sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true,
                                state = InboxAccountState.Found("Ajala", "Where I'm Meant to Be", null, null, false),
                            ),
                        ),
                    ),
                ),
                loaded = true,
            ),
            onAddToLibrary = { _, _ -> },
            onResearch = { _, _ -> },
            onAddClick = {},
            onCapacityClick = {},
            now = 12 * MINUTE_MS,
        )
    }
}
