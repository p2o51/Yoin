package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.gpo.yoin.shared.ondevice.AboutFollowUpPrompt
import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.component.isImeOnScreen
import com.gpo.yoin.ui.component.pointerPressPreview
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.QuickPrompts
import com.gpo.yoin.ui.component.heldWhile
import com.gpo.yoin.ui.component.isImeStaying
import com.gpo.yoin.ui.component.quickPromptsFor
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import androidx.graphics.shapes.RoundedPolygon
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.PopupProperties
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import kotlin.math.roundToInt

@Composable
internal fun AskGeminiBar(
    askState: AskBarState,
    // The question and what the listener attached to it with @.
    onSubmit: (String, Set<AskAttachment>) -> Unit,
    onFocus: () -> Unit,
    onCollapseRequest: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    // What was already asked about this song: those quick prompts aren't offered again.
    asked: List<String> = emptyList(),
    // Visible About rows for on-device follow-up question suggestions (empty / unavailable falls back to static).
    aboutEntries: List<SongAboutEntry> = emptyList(),
    // The open card's height: [AskBarFocusedHeight], or less where the layout
    // has less room (landscape, over the keyboard).
    focusedHeight: Dp = AskBarFocusedHeight,
    // What the song has to attach with the open card's @ button (YOI-94); empty hides the button.
    attachable: Set<AskAttachment> = emptySet(),
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    var draft by remember { mutableStateOf(TextFieldValue()) }
    val demo = LocalAskAttachDemo.current
    val attach = demo ?: remember { AskAttachState() }

    // The tips' demo never asks a model for questions of its own.
    val preview = LocalInspectionMode.current || demo != null
    val context = LocalContext.current
    val followUpGenerator = remember(context, preview) {
        if (preview) null else (context.applicationContext as? YoinApplication)?.container?.aboutFollowUpGenerator
    }
    var nanoFollowUps by remember(aboutEntries, asked, followUpGenerator) {
        mutableStateOf(
            followUpGenerator?.peekCached(aboutEntries, asked).orEmpty(),
        )
    }
    LaunchedEffect(aboutEntries, asked, followUpGenerator) {
        if (followUpGenerator == null || aboutEntries.isEmpty()) {
            nanoFollowUps = emptyList()
            return@LaunchedEffect
        }
        val suggested = followUpGenerator.suggest(aboutEntries, asked)
        nanoFollowUps = suggested
    }

    // Idle after a Loading → answer landed, reset the draft so the bar is
    // empty on next tap.
    LaunchedEffect(askState) {
        if (askState is AskBarState.Idle) {
            draft = TextFieldValue()
            attach.attached = emptySet()
        }
    }

    // Collapse Focused → Idle when the user dismisses the IME without
    // submitting (back button, swipe-down). We can't hook onFocusChanged
    // because BasicTextField fires a false on first compose, which flips
    // us back before the keyboard ever shows. Instead, watch the IME
    // inset directly and debounce: only fire on a visible → hidden
    // transition, not on the initial hidden state when Focused is entered.
    // It counts as hidden from the start of its way out, so the card shrinks
    // as it rides down, in one move.
    val imeStaying = isImeStaying()
    var imeHasOpened by remember(askState) { mutableStateOf(false) }
    LaunchedEffect(imeStaying, askState) {
        if (askState is AskBarState.Focused) {
            if (imeStaying) {
                imeHasOpened = true
            } else if (imeHasOpened) {
                onCollapseRequest()
            }
        }
    }

    val quickPrompts = quickPromptsFor(asked)
    val prompts = remember(nanoFollowUps, quickPrompts, asked) {
        AboutFollowUpPrompt.mergeWithFallback(
            suggested = nanoFollowUps,
            fallback = quickPrompts,
            asked = asked,
        )
    }

    val targetHeight = when (askState) {
        // 30% taller than idle still easily covers the hero above, and
        // both values land on a 4dp grid so vertical spacing agrees with
        // the rest of the screen. Corner radius stays pinned at 28dp —
        // Idle (56dp) is a pill (radius = height/2); Focused (252dp)
        // is a rounded rectangle with the same 28dp radius.
        AskBarState.Focused -> focusedHeight
        else -> AskBarRestHeight
    }
    // Read at layout only: the spring moves the bar without composing it again.
    val barHeight = animateDpAsState(
        targetValue = targetHeight,
        animationSpec = if (LocalMotionProfile.current == MotionProfile.AdaptiveReduced) {
            snap()
        } else {
            YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive)
        },
        label = "askBarHeight",
    )

    // The bar's words are the field's placeholder: one text that moves between the two places with the bar's
    // height, drawn over both layouts only on the way. Not when something else was in the field, or being asked.
    val opened = animateFloatAsState(
        targetValue = if (askState is AskBarState.Focused) 1f else 0f,
        animationSpec = YoinMotion.spatialSpring(visibilityThreshold = 0.002f, role = YoinMotionRole.Expressive),
        label = "askWordsPlace",
    )
    val wordsOnly = remember { booleanArrayOf(true) }
    when (askState) {
        AskBarState.Focused -> wordsOnly[0] = draft.text.isEmpty() && attach.attached.isEmpty()
        AskBarState.Idle -> Unit
        else -> wordsOnly[0] = false
    }
    val between by remember(askState) {
        val end = if (askState is AskBarState.Focused) 1f else 0f
        derivedStateOf { opened.value != end }
    }
    val wordsMove = between && wordsOnly[0] && LocalMotionProfile.current != MotionProfile.AdaptiveReduced

    // The AI's colour role is tertiary (docs/design.md: About and Ask are the AI's, the listener's own
    // words primary). While the AI thinks, the bar lightens toward the page so it sits in the pastel wash
    // above instead of reading as a dark slab under it (gradient lab, owner 2026-11-03). Effects spring: a
    // colour change.
    val scheme = MaterialTheme.colorScheme
    val barColor by animateColorAsState(
        targetValue = if (askState is AskBarState.Loading) {
            lerp(scheme.tertiaryContainer, scheme.background, 0.45f)
        } else {
            scheme.tertiaryContainer
        },
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Expressive),
        label = "askBarColor",
    )

    Surface(
        modifier = modifier
            .then(attach.part(AskBarTag))
            .fillMaxWidth()
            .liveHeight { barHeight.value },
        shape = RoundedCornerShape(AskBarCornerRadius),
        // Tertiary, softened: the AI's own role. onTertiaryContainer gives
        // the "Ask <AI>" label enough contrast without fighting the title.
        color = barColor,
        // No shadow: the bar is a solid colour block over a gradient;
        // an elevation shadow would fake depth that isn't earned.
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        // The row and the open card trade places while the bar's height moves over them, both laid out at their
        // own height from its top: nothing slides or squashes, and the words of one are gone before the other's come.
        AnimatedContent(
            targetState = askState is AskBarState.Focused,
            transitionSpec = { YoinMotion.outThenIn(AskWordsMs) },
            modifier = Modifier.fillMaxSize(),
            label = "askBarContent",
        ) { open ->
            // The one on its way out keeps what it showed and takes no taps.
            val live = open == (askState is AskBarState.Focused)
            if (open) {
                val held = heldWhile(live, focusedHeight)
                // Tapped open again before it closed: the field is still here and takes the keyboard back.
                var left by remember { mutableStateOf(false) }
                var focused by remember { mutableStateOf(false) }
                // Unseen after its words, the field stays until the keyboard is down: one that loses its field
                // on the way lays itself out anew, taller, over the bar.
                val keyboard = LocalSoftwareKeyboardController.current
                val imeOnScreen = isImeOnScreen()
                transition.animateFloat(
                    // motion-allow: nothing is drawn with it; it only holds the field for as long as a keyboard takes.
                    transitionSpec = { tween(KeyboardWayOutMs) },
                    label = "askFieldHeld",
                ) { if (it == EnterExitState.PostExit) 0f else 1f }
                LaunchedEffect(live, imeOnScreen) {
                    if (!live) {
                        left = true
                        attach.menuOpen = false
                        // Only its own: a note may be being written by now.
                        if (focused && !imeOnScreen) focusManager.clearFocus()
                    } else if (left && demo == null) {
                        left = false
                        if (focused) keyboard?.show() else focusRequester.requestFocus()
                    }
                }
                FocusedLayout(
                    draft = heldWhile(live, draft),
                    onDraftChange = { if (live) draft = it },
                    prompts = heldWhile(live, prompts),
                    focusRequester = focusRequester,
                    autoFocus = demo == null,
                    attachable = heldWhile(live, attachable),
                    attached = heldWhile(live, attach.attached intersect attachable),
                    attach = attach,
                    showPlaceholder = !wordsMove,
                    onSubmit = {
                        val text = draft.text.trim()
                        if (live && text.isNotEmpty()) {
                            focusManager.clearFocus()
                            onSubmit(text, attach.attached intersect attachable)
                        }
                    },
                    modifier = Modifier
                        .onFocusChanged { focused = it.hasFocus }
                        .wrapContentHeight(Alignment.Top, unbounded = true)
                        .liveHeight { maxOf(barHeight.value, held) }
                        .then(if (live) Modifier else Modifier.retreatInput { 1f }),
                )
            } else {
                // One row for idle, asking and a failed ask: the leading circle stays put and turns into the
                // loading indicator while the AI answers (and back).
                val shown = heldWhile(live, askState)
                RestLayout(
                    message = (shown as? AskBarState.Error)?.message?.asString(),
                    loadingTitle = (shown as? AskBarState.Loading)?.title,
                    showLabel = !wordsMove,
                    onTap = when {
                        !live -> null
                        shown is AskBarState.Error -> onDismissError
                        // Fire the state transition directly — don't try to
                        // requestFocus on a FocusRequester that isn't
                        // attached yet (it's scoped to the Focused layout
                        // which hasn't composed). Once the state flips,
                        // FocusedLayout's LaunchedEffect handles focusing.
                        shown is AskBarState.Idle -> onFocus
                        else -> null
                    },
                    modifier = Modifier
                        .wrapContentHeight(Alignment.Top, unbounded = true)
                        .height(AskBarRestHeight),
                )
            }
        }
        // One mark for both, so it never fades: it only settles by the 2dp between their two layouts.
        AskMark(
            loading = askState is AskBarState.Loading,
            modifier = Modifier
                .wrapContentSize(Alignment.TopStart)
                .offset {
                    val opened = ((barHeight.value - AskBarRestHeight) / (focusedHeight - AskBarRestHeight).coerceAtLeast(1.dp))
                        .coerceIn(0f, 1f)
                    IntOffset(AskSidePadding.roundToPx(), lerp((AskBarRestHeight - AskMarkSize) / 2, AskCardPadding, opened).roundToPx())
                }
                .testTag(AskMarkTag),
        )
        if (wordsMove) AskMovingWords { opened.value.coerceIn(0f, 1f) }
    }
}

/**
 * The bar's words on their way between its row (0) and the open card's field (1): they start and end exactly on
 * those two texts, and fade to the placeholder's strength as they go. Sideways last on the way in, first on the way
 * back, so they go round the mark, not over it.
 */
@Composable
private fun AskMovingWords(opened: () -> Float) {
    Text(
        text = aiString(R.string.ai_ask_provider),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clearAndSetSemantics { testTag = AskMovingWordsTag }
            .layout { measurable, constraints ->
                val side = AskSidePadding.roundToPx()
                val rowStart = side + AskMarkSize.roundToPx() + AskMarkGap.roundToPx()
                val words = measurable.measure(
                    Constraints(maxWidth = (constraints.maxWidth - rowStart - side).coerceAtLeast(0)),
                )
                val rowTop = ((AskBarRestHeight.roundToPx() - words.height) / 2f).roundToInt()
                val fieldTop = AskCardPadding.roundToPx() + AskMarkSize.roundToPx() + AskFieldGap.roundToPx()
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val toEnd = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
                    words.placeRelativeWithLayer(0, 0) {
                        val at = opened()
                        translationX = toEnd * lerp(rowStart.toFloat(), side.toFloat(), at * at * at)
                        translationY = lerp(rowTop.toFloat(), fieldTop.toFloat(), at)
                        alpha = lerp(1f, AskPlaceholderAlpha, at)
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                }
            },
    )
}

/** The open card's @: whether its menu is up, and what is attached to the question. */
@Stable
internal class AskAttachState(
    /** The tips' demo only: the keyboard it draws, standing in for the window's under the card. */
    val keyboard: WindowInsets? = null,
    /** A part's modifier by its tag (the bar, the @, a menu row, a chip): the tips' demo finds them by it. */
    val part: (tag: String) -> Modifier = { Modifier },
) {
    var menuOpen by mutableStateOf(false)
    var attached by mutableStateOf(emptySet<AskAttachment>())
}

/**
 * The tips' demo of the @ button: its own [AskAttachState], so its script can press the button, and a card that
 * neither raises the keyboard nor asks the on-device model for questions. Null everywhere in the app itself.
 */
internal val LocalAskAttachDemo = staticCompositionLocalOf<AskAttachState?> { null }

private val AskBarCornerRadius = 28.dp

/** The bar at rest (a pill) and open for typing. */
internal val AskBarRestHeight = 56.dp
internal val AskBarFocusedHeight = 252.dp

/** Above and below the open card's content. */
private val AskCardPadding = 16.dp

/** Before and after the row's and the card's content. */
private val AskSidePadding = 20.dp

/** From the mark to the words in the row, and down to the field in the card. */
private val AskMarkGap = 16.dp
private val AskFieldGap = 12.dp

/** The words as the empty field's placeholder. */
private const val AskPlaceholderAlpha = 0.6f

/** The bar's words changing for others in the same place: the old ones out, then the new ones in. */
private const val AskWordsMs = YoinMotion.FILL_IN_PLACE_MS

/** Longer than the system takes to slide a keyboard down (about 285 ms). */
private const val KeyboardWayOutMs = 450

@Composable
private fun RestLayout(
    message: String?,
    // Non-null while asking: the question (or, blank, the AI's name) beside the indicator.
    loadingTitle: String?,
    // False while the bar draws the words itself ([AskMovingWords]).
    showLabel: Boolean,
    onTap: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (onTap != null) {
                    Modifier
                        .pointerPressPreview(interactionSource)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onTap,
                        )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = AskSidePadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        // The bar draws its mark over this row and the open card.
        Spacer(modifier = Modifier.size(AskMarkSize))
        Spacer(modifier = Modifier.size(AskMarkGap))
        AnimatedContent(
            targetState = RestLabel(
                text = message ?: loadingTitle?.takeIf { it.isNotBlank() } ?: aiString(R.string.ai_ask_provider),
                error = message != null,
            ),
            transitionSpec = { YoinMotion.outThenIn(AskWordsMs) },
            modifier = Modifier.drawnWhile(showLabel),
            contentAlignment = Alignment.CenterStart,
            label = "askBarLabel",
        ) { label ->
            Text(
                text = label.text,
                style = MaterialTheme.typography.titleMedium,
                color = if (label.error) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onTertiaryContainer
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Laid out and read out, but drawn only while [drawn]. */
private fun Modifier.drawnWhile(drawn: Boolean): Modifier = drawWithContent { if (drawn) drawContent() }

/** What the row says; the colour goes with its words. */
private data class RestLabel(val text: String, val error: Boolean)

@Composable
private fun FocusedLayout(
    draft: TextFieldValue,
    onDraftChange: (TextFieldValue) -> Unit,
    prompts: List<String>,
    focusRequester: FocusRequester,
    autoFocus: Boolean,
    attachable: Set<AskAttachment>,
    attached: Set<AskAttachment>,
    attach: AskAttachState,
    // False while the bar draws the words itself ([AskMovingWords]).
    showPlaceholder: Boolean,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Request focus once when this layout first composes — the tap
    // handler on Idle flipped state to Focused; the TextField is now in
    // the tree so the requester is attached and can legally focus.
    LaunchedEffect(Unit) { if (autoFocus) focusRequester.requestFocus() }

    // The column pads only top and bottom so the quick prompts can scroll edge to edge.
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(vertical = AskCardPadding),
    ) {
        AskHeader(
            attachable = attachable,
            attached = attached,
            attach = attach,
            modifier = Modifier.padding(horizontal = AskSidePadding),
        )
        Spacer(modifier = Modifier.height(AskFieldGap))
        BasicTextField(
            value = draft,
            onValueChange = onDraftChange,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = AskSidePadding)
                .then(if (autoFocus) Modifier else Modifier.focusProperties { canFocus = false })
                .focusRequester(focusRequester),
            // Inherit the themed style (Google Sans Flex + its tracking) —
            // a bare TextStyle here fell back to the system font.
            textStyle = MaterialTheme.typography.titleMedium.copy(
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
            singleLine = false,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSubmit() }),
            decorationBox = { inner ->
                Box {
                    if (draft.text.isEmpty()) {
                        Text(
                            text = aiString(R.string.ai_ask_provider),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = AskPlaceholderAlpha),
                            modifier = Modifier.drawnWhile(showPlaceholder),
                        )
                    }
                    // The cursor waits for the words: on its own it stood where they had left.
                    Box(Modifier.drawnWhile(showPlaceholder)) { inner() }
                }
            },
        )
        // Quick questions while the field is empty (owner 2026-11-02); a tap fills the field, the
        // keyboard's Send asks it. Ones already asked about this song aren't offered.
        AnimatedVisibility(
            visible = draft.text.isEmpty() && prompts.isNotEmpty(),
            enter = YoinMotion.expandVertically(YoinMotionRole.Standard) + YoinMotion.fadeIn(YoinMotionRole.Standard),
            exit = YoinMotion.shrinkVertically(YoinMotionRole.Standard) + YoinMotion.fadeOut(YoinMotionRole.Standard),
        ) {
            QuickPrompts(
                prompts = prompts,
                container = MaterialTheme.colorScheme.surface,
                content = MaterialTheme.colorScheme.onSurface,
                onPick = { prompt -> onDraftChange(TextFieldValue(prompt, TextRange(prompt.length))) },
                modifier = Modifier.padding(top = 8.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
            )
        }
    }
}

/**
 * The open card's top line: the mark, what is attached (small chips, a tap takes one off), and at the end the
 * @ button with its menu (YOI-94). As tall as the mark, so the card's layout is the same with or without them.
 */
@Composable
private fun AskHeader(
    attachable: Set<AskAttachment>,
    attached: Set<AskAttachment>,
    attach: AskAttachState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(AskMarkSize),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(modifier = Modifier.size(AskMarkSize))
        AskAttachment.entries.filter { it in attached }.forEach { item ->
            Spacer(modifier = Modifier.width(8.dp))
            AttachedChip(item = item, onRemove = { attach.attached = attached - item })
        }
        Spacer(modifier = Modifier.weight(1f))
        if (attachable.isNotEmpty()) {
            // A 28dp slot whose 40dp touch target overhangs it, so the line keeps the mark's height.
            Box(modifier = Modifier.size(AskMarkSize), contentAlignment = Alignment.Center) {
                // Opens only: a tap on @ while the menu is up already closes it as a tap outside.
                IconButton(
                    onClick = { attach.menuOpen = true },
                    modifier = Modifier
                        .requiredSize(40.dp)
                        .then(attach.part(AskAttachButtonTag))
                        .testTag(AskAttachButtonTag),
                ) {
                    Icon(
                        imageVector = YoinSymbols.At,
                        contentDescription = stringResource(R.string.np_ask_attach_cd),
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                // Not focusable: the question's field keeps the keyboard while the menu is open.
                YoinDropdownMenu(
                    expanded = attach.menuOpen,
                    onDismissRequest = { attach.menuOpen = false },
                    properties = PopupProperties(focusable = false),
                ) {
                    AskAttachment.entries.filter { it in attachable }.forEach { item ->
                        val on = item in attached
                        YoinDropdownMenuItem(
                            text = stringResource(item.menuLabel),
                            onClick = {
                                attach.attached = if (on) attached - item else attached + item
                                attach.menuOpen = false
                            },
                            leadingIcon = { Icon(item.icon, contentDescription = null) },
                            trailingIcon = if (on) {
                                { Icon(YoinSymbols.Check, contentDescription = null) }
                            } else {
                                null
                            },
                            modifier = Modifier.then(attach.part(askAttachOptionTag(item))).testTag(askAttachOptionTag(item)),
                        )
                    }
                }
            }
        }
    }
}

/** An attached item in the open card: its name and a ×; a tap takes it off the question. */
@Composable
private fun AttachedChip(item: AskAttachment, onRemove: () -> Unit) {
    val label = stringResource(item.chipLabel)
    val removeLabel = stringResource(R.string.np_ask_attached_remove_cd, label)
    Surface(
        onClick = onRemove,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .height(AskMarkSize)
            .semantics { contentDescription = removeLabel }
            .testTag(askAttachedChipTag(item)),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                modifier = Modifier.clearAndSetSemantics {},
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(YoinSymbols.Close, contentDescription = null, modifier = Modifier.size(16.dp))
        }
    }
}

private val AskAttachment.menuLabel: Int
    get() = when (this) {
        AskAttachment.Lyrics -> R.string.np_ask_attach_lyrics
        AskAttachment.Notes -> R.string.np_ask_attach_notes
    }

private val AskAttachment.chipLabel: Int
    get() = when (this) {
        AskAttachment.Lyrics -> R.string.np_ask_attached_lyrics
        AskAttachment.Notes -> R.string.np_ask_attached_notes
    }

private val AskAttachment.icon: ImageVector
    get() = when (this) {
        AskAttachment.Lyrics -> YoinSymbols.Lyrics
        AskAttachment.Notes -> YoinSymbols.Note
    }

internal const val AskBarTag = "ask_bar"
internal const val AskMarkTag = "ask_mark"
internal const val AskMovingWordsTag = "ask_moving_words"
internal const val AskAttachButtonTag = "ask_attach"
internal fun askAttachOptionTag(item: AskAttachment) = "ask_attach_option_${item.name}"
internal fun askAttachedChipTag(item: AskAttachment) = "ask_attached_${item.name}"

/** What was already asked about the song on show, for the quick prompts to leave out. */
internal fun AboutUiState.askedQuestions(): List<String> =
    (this as? AboutUiState.Ready)?.entries.orEmpty()
        .filter { it.kind == SongAboutEntry.KIND_ASK || it.kind == SongAboutEntry.KIND_OWN }
        .mapNotNull { row -> (row.promptText ?: row.titleText)?.takeIf(String::isNotBlank) }

/**
 * The bar's leading mark: a plain filled circle that becomes the M3 Expressive loading indicator while the
 * AI answers (owner 2026-11-26: the circle back, no wand). The indicator's shape sequence starts on that very
 * circle, drawn at the circle's size, so the first frame of asking IS the resting circle and it morphs on
 * from there (Circle → Soft burst → Cookie → …, the official LoadingIndicator); when the answer lands the
 * indicator fades away around the circle on the effects spring.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AskMark(loading: Boolean, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.tertiary
    Box(modifier = modifier.size(AskMarkSize), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = loading,
            transitionSpec = {
                if (targetState) {
                    // The indicator's first frame is the circle itself: no fade in.
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    // The circle is whole at once; what the indicator has outside it fades.
                    EnterTransition.None togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                } using null
            },
            contentAlignment = Alignment.Center,
            label = "askMark",
        ) { busy ->
            if (busy) {
                LoadingIndicator(
                    color = color,
                    polygons = AskMarkPolygons,
                    // Unbounded: the indicator's box is larger than the circle it starts as.
                    modifier = Modifier
                        .wrapContentSize(unbounded = true)
                        .size(AskIndicatorBox),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(AskMarkSize)
                        .clip(CircleShape)
                        .background(color),
                )
            }
        }
    }
}

/** The resting circle. */
private val AskMarkSize = 28.dp

/** The indicator morphs from the circle through the official indeterminate shapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal val AskMarkPolygons = listOf(MaterialShapes.Circle.normalized()) + LoadingIndicatorDefaults.IndeterminateIndicatorPolygons

/**
 * The indicator's box, so that the circle it draws first is exactly [AskMarkSize]: the indicator draws its
 * shapes at [loadingIndicatorShapeFraction] of its box.
 */
private val AskIndicatorBox = AskMarkSize / loadingIndicatorShapeFraction(AskMarkPolygons)

/**
 * The fraction of a LoadingIndicator's box its shapes are drawn at — the component's own sizing: the active
 * indicator ([LoadingIndicatorDefaults.IndicatorSize] of the [LoadingIndicatorDefaults.ContainerWidth]
 * container) times the scale that makes every shape in the sequence look the same size (each shape's
 * bounds over the bounds it sweeps when rotated; the smallest wins).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun loadingIndicatorShapeFraction(polygons: List<RoundedPolygon>): Float {
    val active = LoadingIndicatorDefaults.IndicatorSize.value /
        minOf(LoadingIndicatorDefaults.ContainerWidth.value, LoadingIndicatorDefaults.ContainerHeight.value)
    var scale = 1f
    val bounds = FloatArray(4)
    val maxBounds = FloatArray(4)
    polygons.forEach { polygon ->
        val normalized = polygon.normalized()
        normalized.calculateBounds(bounds)
        normalized.calculateMaxBounds(maxBounds)
        val sx = (bounds[2] - bounds[0]) / (maxBounds[2] - maxBounds[0])
        val sy = (bounds[3] - bounds[1]) / (maxBounds[3] - maxBounds[1])
        scale = minOf(scale, maxOf(sx, sy))
    }
    return active * scale
}
