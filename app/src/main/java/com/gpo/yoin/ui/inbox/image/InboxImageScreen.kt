@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox.image

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.addpanel.addRowHeight
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.inbox.rememberArrival
import com.gpo.yoin.ui.inbox.rememberInboxSprings
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * An Inbox picture, opened (YOI-226): the picture, right under it what can be done with its words, one list of the songs on
 * it, and under the thumb listening to them. Choosing words, putting one right and the playlists only change what is in
 * the same places; nothing leaves the page.
 *
 * [onSongMenu]: a found song was held. [onLink]: a link was tapped; [onLinkMenu]: held.
 */
@Composable
internal fun InboxImageScreen(
    state: InboxImageScreenState,
    actions: InboxImageActions,
    onBack: () -> Unit,
    onLens: () -> Unit,
    does: ImageMenuDoes,
    modifier: Modifier = Modifier,
    onSongMenu: (String) -> Unit = {},
    onLink: (String) -> Unit = {},
    onLinkMenu: (String) -> Unit = {},
) {
    var panel by remember { mutableStateOf<ImagePanel?>(null) }
    LaunchedEffect(state.mode, state.busy) { panel = null }
    ImageModeBack(enabled = panel != null || state.mode != ImageMode.Songs) { if (panel != null) panel = null else actions.showSongs() }
    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        val space = rememberImageSpace(maxWidth.value, maxHeight.value)
        val leave = { if (state.mode != ImageMode.Songs) actions.showSongs() else onBack() }
        if (state.loaded && !state.gone) {
            ImagePage(state, actions, space, panel, { panel = it }, leave, onLens, does, onSongMenu, onLink, onLinkMenu)
        } else {
            PageKeys(state, space, leave) {}
        }
        if (state.gone) {
            Text(
                stringResource(R.string.inbox_image_gone),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
    }
}

@Composable
private fun BoxScope.ImagePage(
    state: InboxImageScreenState,
    actions: InboxImageActions,
    space: ImageSpace,
    panel: ImagePanel?,
    onPanel: (ImagePanel?) -> Unit,
    onBack: () -> Unit,
    onLens: () -> Unit,
    does: ImageMenuDoes,
    onSongMenu: (String) -> Unit,
    onLink: (String) -> Unit,
    onLinkMenu: (String) -> Unit,
) {
    var big by rememberSaveable { mutableStateOf(false) }
    // Where the picture was tapped to be enlarged, a share of its height: that stays in sight.
    var looked by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(state.mode) { if (state.mode != ImageMode.Songs) big = false }
    val folds = state.mode == ImageMode.Words
    val rowHeight = addRowHeight()
    val tools = rememberToolsLook(narrow = !space.wide)
    val printsHeight = imagePrintsHeight()
    val copiedHeight = imageCopiedHeight()
    val listed = rowsOf(state)
    val hung = if (state.mode == ImageMode.Songs || folds) state.hanging else emptyList()
    val plan = placeImage(
        space = space,
        ratios = state.pictures.map { it.ratio },
        wants = ImageWants(
            rows = listed.size,
            rowHeight = rowHeight,
            extra = if (hung.isEmpty()) 0f else printsHeight,
            tools = if (state.busy || state.mode == ImageMode.Playlists) 0f else tools.height,
            bar = state.mode != ImageMode.Fix,
            big = big && state.mode == ImageMode.Songs,
            words = folds,
            dots = state.pictures.size > 1,
            copied = if (state.mode == ImageMode.Songs && state.copied.isNotEmpty()) copiedHeight else 0f,
        ),
    )
    // Folded away the list goes, and comes back with what was put on it.
    val rows = if (plan.folds) emptyList() else listed
    val prints = if (plan.folds) emptyList() else hung
    val extra = if (prints.isEmpty()) 0f else printsHeight
    val live = rememberLivePlan(plan, space)
    val pictures = remember { ImagePictureRow(state, plan) }
    val dropping = rememberDropping(state, folds = plan.folds)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Read as something falls, not as it is drawn: how wide the field under the picture is.
    val field = remember { floatArrayOf(0f) }
    val list = remember { ImageRowList() }
    val barKeys = remember { ImageBarKeys() }
    var landedFrom by remember { mutableFloatStateOf(0f) }
    ImagePictures(
        state = state,
        plan = plan,
        live = live,
        space = space,
        row = pictures,
        big = big,
        looked = looked,
        onTurn = actions::turnTo,
        onSwap = actions::openWords,
        onBig = { at ->
            looked = at
            big = !big
        },
        onPick = actions::pickWords,
    )
    val content: ImageRowContent = { row, shown, swipe, scope ->
        when (row) {
            is ImageRow.Song -> ImageSongRow(row, shown, swipe, scope, actions, onSongMenu)
            is ImageRow.Trouble -> TroubleRow(row.trouble, shown, actions)
            ImageRow.Unread -> ImageWayOnRow(stringResource(R.string.inbox_image_not_read), stringResource(R.string.inbox_image_reread), shown, actions::readUnread)
            is ImageRow.Hit -> ImageHitRow(row.hit, shown, onHear = { actions.hear(row.hit) }) {
                landedFrom = rows.indexOf(row).coerceAtLeast(0).toFloat()
                actions.pickHit(row.hit)
            }
            is ImageRow.List -> ImageListRow(row.list, shown) { actions.addToPlaylist(row.list.key) }
            is ImageRow.Said -> ImageSaidRow(row.text, shown)
            ImageRow.Seeking -> ImageSeekingRow(shown)
        }
    }
    ImageRows(
        list = list,
        rows = rows,
        live = live,
        rowHeight = rowHeight,
        extra = extra,
        underHeight = printsHeight,
        landed = state.landed?.let(::songKey),
        landedFrom = { landedFrom },
        added = state.added,
        dropped = state.dropped,
        nudged = state.nudged,
        under = { ImagePrints(prints, state.nudged, printsHeight, actions) },
        content = content,
    )
    ImageCopiedRow(
        things = if (state.mode == ImageMode.Songs) state.copied else emptyList(),
        live = live,
        nudged = state.nudged,
        onOpen = { thing -> if (thing.kind == ImageCopiedKind.Text) actions.openText(thing.id) else onLink(thing.id) },
        onMenu = { onLinkMenu(it.id) },
    )
    ImageFalling(
        list = list,
        live = live,
        rowHeight = rowHeight,
        fieldLeft = { live.toolsLeft.value + if (rtl) live.toolsWidth.value - field[0] else 0f },
        fieldWidth = { field[0] },
        content = content,
    )
    ImageTools(
        state = state,
        live = live,
        look = tools,
        beside = space.sideBySide,
        more = panel == ImagePanel.More,
        actions = actions,
        onLens = onLens,
        onMore = { onPanel(ImagePanel.More) },
        fieldWidth = { field[0] = it },
    )
    ImageDropping(
        dropping = dropping,
        live = live,
        fieldLeft = { live.toolsLeft.value + if (rtl) live.toolsWidth.value - field[0] else 0f },
        fieldWidth = { field[0] },
    )
    ImageBar(state, live, barKeys, dropping, panel == ImagePanel.Sources, actions) {
        actions.openSources()
        onPanel(ImagePanel.Sources)
    }
    Announced(state)
    PageKeys(state, space, onBack, actions::archive)
    ImageMenu(
        open = panel == ImagePanel.More,
        from = {
            val left = live.toolsLeft.value + if (rtl) 0f else live.toolsWidth.value - tools.key
            Rect(left, live.toolsTop.value, left + tools.key, live.toolsTop.value + tools.key)
        },
        space = space,
        state = state,
        actions = actions,
        does = does,
        onClose = { onPanel(null) },
    )
    ImageSources(
        open = panel == ImagePanel.Sources,
        from = { barKeys.sourceRect(live, rtl) },
        space = space,
        state = state,
        onChoose = actions::chooseSource,
        onClose = { onPanel(null) },
    )
}

/** Why songs weren't looked for, and what helps. */
@Composable
private fun BoxScope.TroubleRow(trouble: ImageLookupTrouble, shown: () -> Float, actions: InboxImageActions) {
    val text = stringResource(if (trouble == ImageLookupTrouble.Offline) R.string.inbox_image_offline else R.string.inbox_image_unlooked)
    when (trouble) {
        ImageLookupTrouble.NoAccount -> ImageWayOnRow(text, stringResource(R.string.inbox_image_add_account), shown, actions::addAccount)
        ImageLookupTrouble.Reconnect -> ImageWayOnRow(text, stringResource(R.string.home_account_reconnect), shown, actions::reconnect)
        ImageLookupTrouble.Offline, ImageLookupTrouble.Unreachable ->
            ImageWayOnRow(text, stringResource(R.string.inbox_image_look_again), shown, actions::lookAgain)
    }
}

private const val SAID_MS = 3_000L

/** What a song looked for came to, said once as it is known: whoever can't see the row change hears it. */
@Composable
private fun Announced(state: InboxImageScreenState) {
    val missing = stringResource(R.string.inbox_image_not_found)
    val there = stringResource(R.string.inbox_image_there)
    val unsure = stringResource(R.string.inbox_image_unsure_state)
    var said by remember { mutableStateOf("") }
    // Sent to the list again while that is out of sight.
    LaunchedEffect(state.nudged) {
        val song = state.songs.firstOrNull { it.key == state.nudged?.key }
        if (song != null && state.mode == ImageMode.Words) said = song.words + ", " + there
    }
    val before = remember { HashMap<String, ImageSongState>() }
    LaunchedEffect(state.songs) {
        val now = state.songs.filter { before[it.key] == ImageSongState.Looking && it.state != ImageSongState.Looking }.mapNotNull { song ->
            when (song.state) {
                ImageSongState.Found -> listOfNotNull(song.title, song.artist).joinToString(", ")
                ImageSongState.Review -> song.words + ", " + unsure
                ImageSongState.NotFound -> song.words + ", " + missing
                else -> null
            }
        }
        before.clear()
        state.songs.associateTo(before) { it.key to it.state }
        if (now.isNotEmpty()) said = now.joinToString(", ")
    }
    // Said, not left standing: nobody should come upon it once the song has gone.
    LaunchedEffect(said) {
        if (said.isEmpty()) return@LaunchedEffect
        delay(SAID_MS)
        said = ""
    }
    Spacer(
        Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = said
        },
    )
}

/** The page's parts on their way to where [ImagePlan] has them, dp. */
@Stable
internal class LivePlan(plan: ImagePlan, var space: ImageSpace) {
    /** The pictures' place: its middle, its top and how high it is; each has its own in it ([LivePicture]). */
    val middle = Animatable(plan.middle)
    val top = Animatable(plan.pictureTop)
    val height = Animatable(plan.pictureHeight)
    val dotsY = Animatable(plan.dotsY)
    val columnLeft = Animatable(plan.columnLeft)
    val columnWidth = Animatable(plan.columnWidth)
    val copiedTop = Animatable(plan.copiedTop)
    val copiedHeight = Animatable(plan.copiedHeight)
    val rowsTop = Animatable(plan.rowsTop)
    val rowsHeight = Animatable(plan.rowsHeight)
    val barTop = Animatable(plan.barTop)

    val toolsLeft = Animatable(plan.toolsLeft)
    val toolsTop = Animatable(plan.toolsTop)
    val toolsWidth = Animatable(plan.toolsWidth)
    val toolsHeight = Animatable(plan.toolsHeight)

    suspend fun go(plan: ImagePlan, spec: FiniteAnimationSpec<Float>?) = coroutineScope {
        fun Animatable<Float, *>.go(to: Float) = launch { if (spec == null) snapTo(to) else if (targetValue != to || value != to) animateTo(to, spec) }
        middle.go(plan.middle)
        top.go(plan.pictureTop)
        height.go(plan.pictureHeight)
        dotsY.go(plan.dotsY)
        columnLeft.go(plan.columnLeft)
        columnWidth.go(plan.columnWidth)
        copiedTop.go(plan.copiedTop)
        // As the keys do.
        if (plan.copiedHeight > 0f) copiedHeight.go(plan.copiedHeight)
        rowsTop.go(plan.rowsTop)
        rowsHeight.go(plan.rowsHeight)
        barTop.go(plan.barTop)
        toolsLeft.go(plan.toolsLeft)
        toolsTop.go(plan.toolsTop)
        toolsWidth.go(plan.toolsWidth)
        // Gone they keep their height: they shrink away as they are.
        if (plan.toolsHeight > 0f) toolsHeight.go(plan.toolsHeight)
    }
}

@Composable
private fun rememberLivePlan(plan: ImagePlan, space: ImageSpace): LivePlan {
    val springs = rememberInboxSprings()
    val live = remember { LivePlan(plan, space) }
    LaunchedEffect(plan) {
        // Another window (turned, folded, resized): everything is there at once. The keyboard is not one.
        val moved = live.space.copy(bottom = 0f) != space.copy(bottom = 0f)
        live.space = space
        live.go(plan, if (moved) null else springs.place)
    }
    return live
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberImageSpace(width: Float, height: Float): ImageSpace {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalYoinWindowInfo.current
    val sides = WindowInsets.safeDrawing
    val bars = WindowInsets.topBars
    val foot = maxOf(WindowInsets.navigationBars.getBottom(density), WindowInsets.imeAnimationTarget.getBottom(density))
    return with(density) {
        ImageSpace(
            width = width,
            height = height,
            top = bars.getTop(density).toDp().value,
            bottom = foot.toDp().value,
            left = sides.getLeft(density, direction).toDp().value,
            right = sides.getRight(density, direction).toDp().value,
            low = window.isCompactHeight,
            hinge = window.hingeBounds?.takeIf { window.layoutMode == LayoutMode.Tabletop }?.let { it.top.toDp().value..it.bottom.toDp().value },
        )
    }
}

/** Where something [width] wide stands at the page's start. */
@Composable
private fun ImageSpace.start(width: Float): Float =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) this.width - right - edge() - width else left + edge()

/** The page's end, from its left. */
@Composable
private fun ImageSpace.end(): Float =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) left + edge() + 48f else width - right - edge()

/** Exactly here and this large, dp, read as it is laid out. */
internal fun Modifier.at(x: () -> Float, y: () -> Float, width: () -> Float, height: () -> Float): Modifier = layout { measurable, _ ->
    val placeable = measurable.measure(
        Constraints.fixed(width().dp.roundToPx().coerceAtLeast(0), height().dp.roundToPx().coerceAtLeast(0)),
    )
    layout(placeable.width, placeable.height) { placeable.place(x().dp.roundToPx(), y().dp.roundToPx()) }
}

/** What is pressed on the page without being asked for first: the prototype's quiet primary. */
internal val ColorScheme.imageQuiet: Color
    get() = lerp(surfaceContainerLow, primaryContainer, if (surface.luminance() < .5f) .34f else .6f)

/** 0 until [from], 1 from [to] on, smoothly between. */
internal fun step(from: Float, to: Float, at: Float): Float {
    val t = ((at - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 1 while pressed. */
@Composable
internal fun rememberPress(source: MutableInteractionSource): () -> Float {
    val springs = rememberInboxSprings()
    val pressed by source.collectIsPressedAsState()
    val value = animateFloatAsState(if (pressed) 1f else 0f, springs.quick, label = "inboxImagePress")
    return { value.value }
}

@Composable
internal fun ImageRoundButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    shown: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val there = rememberArrival(shown)
    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    if (!shown && there.value < .01f) return
    Box(
        modifier
            .graphicsLayer {
                val s = (there.value * (1f - .08f * press())).coerceAtLeast(0f)
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .handPointer(enabled = shown)
            .clickable(source, null, enabled = shown, role = Role.Button) {
                haptics.performClick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = scheme.onSurface, modifier = Modifier.size(24.dp))
    }
}

/** The two round keys over the picture: back, and into the archive. */
@Composable
private fun BoxScope.PageKeys(state: InboxImageScreenState, space: ImageSpace, onBack: () -> Unit, onArchive: () -> Unit) {
    val y = space.top + if (space.wide) 8f else 6f
    val start = space.start(48f)
    val end = space.end() - 48f
    ImageRoundButton(
        YoinSymbols.Back,
        stringResource(R.string.inbox_full_back),
        Modifier.align(AbsoluteAlignment.TopLeft).at({ start }, { y }, { 48f }, { 48f }),
        onClick = onBack,
    )
    ImageRoundButton(
        YoinSymbols.Folder,
        stringResource(R.string.inbox_archive),
        Modifier.align(AbsoluteAlignment.TopLeft).at({ end }, { y }, { 48f }, { 48f }),
        shown = state.loaded && !state.gone && state.mode == ImageMode.Songs,
        onClick = onArchive,
    )
}
