package com.gpo.yoin.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.snapshotFlow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.ui.notes.editor.EchoGuard
import com.gpo.yoin.ui.notes.editor.NoteEditorState
import com.gpo.yoin.ui.notes.editor.noteEditorColors
import com.gpo.yoin.ui.notes.editor.NoteFormatToolbar
import com.gpo.yoin.ui.notes.editor.NoteMarkupField
import com.gpo.yoin.ui.notes.editor.noteEditorContainer
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.roomInk
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * How a track's notes are ordered in the Note panes.
 * - [Timeline]: by the song-position anchor ([SongNote.positionMs]),
 *   un-anchored notes last — for call-guide / listen-along reading.
 * - [Created]: by when the user wrote them (oldest first) — a journal.
 */
enum class NoteSortMode { Timeline, Created }

fun sortNotes(notes: List<SongNote>, mode: NoteSortMode): List<SongNote> = when (mode) {
    NoteSortMode.Timeline -> notes.sortedWith(
        compareBy<SongNote, Long?>(nullsLast()) { it.positionMs }.thenBy { it.createdAt },
    )
    NoteSortMode.Created -> notes.sortedBy { it.createdAt }
}

/**
 * The note the playhead is currently "inside": the latest anchored note whose
 * position is at or before [positionMs] — same rule as the lyrics current
 * line. Returns null when nothing is anchored yet or the playhead sits before
 * the first anchor. Order of [notes] doesn't matter.
 */
fun currentAnchoredNoteId(notes: List<SongNote>, positionMs: Long): String? {
    var best: SongNote? = null
    for (note in notes) {
        val anchor = note.positionMs ?: continue
        if (anchor <= positionMs && (best?.positionMs ?: -1L) <= anchor) best = note
    }
    return best?.id
}

fun formatNotePosition(ms: Long): String {
    val totalSeconds = TimeUnit.MILLISECONDS.toSeconds(ms.coerceAtLeast(0L))
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

/** How loudly a [NoteLine] is drawn. */
enum class NoteLineEmphasis {
    /**
     * The collapsed window: lines read at a glance, like the compact lyrics —
     * strong distance falloff and the lyric shrink away from the current line.
     */
    Glance,

    /** The expanded Note page: every line stays legible; the current one lights up. */
    Page,
}

/**
 * Row opacity. [distance] is how many rows away the current note is; null
 * when the playhead is inside no note at all.
 */
internal fun noteLineAlpha(isActive: Boolean, distance: Int?, emphasis: NoteLineEmphasis): Float = when {
    isActive -> 1f
    emphasis == NoteLineEmphasis.Page -> if (distance == null) 0.86f else 0.62f
    distance == null -> 0.28f
    distance <= 1 -> 0.55f
    distance == 2 -> 0.40f
    else -> 0.28f
}

/** How far a glance line away from the current one steps back. */
private const val GlanceRestScale = 0.94f

/** Fixed width of the time-stamp column, so every note's words start on one edge. */
val NoteStampColumnWidth = 40.dp

/**
 * One note, read like a lyric line: its song moment in a fixed stamp column,
 * then the words. The line the playhead is inside ([isActive]) lights up in
 * primary; the others recede by [emphasis]. A legacy note with no moment
 * shows a small hollow dot in the stamp column. [meta] is an optional small
 * line under the words (the date, in the journal order).
 *
 * Shared by the collapsed Note window and the expanded Note page, so a note
 * looks the same in both — no cards, no rail, no per-row buttons. [text] is
 * the stored note (light Markdown and mentions, [NoteMarkupText]); a mention
 * opens what it names (or [onMentionClick]) and peeks on a long press.
 * [interactive] false (the collapsed window) draws the same but takes no
 * touch at all: a tap anywhere goes to the host, which expands (owner 2026-11-24).
 */
@Composable
fun NoteLine(
    stamp: String?,
    text: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    emphasis: NoteLineEmphasis = NoteLineEmphasis.Page,
    distance: Int? = 0,
    meta: String? = null,
    onMentionClick: ((NoteMention) -> Unit)? = null,
    onToggleChecklist: ((lineIndex: Int) -> Unit)? = null,
    interactive: Boolean = true,
) {
    val glance = emphasis == NoteLineEmphasis.Glance
    // The scheme's own, but for the two-column player's page over a pale room.
    val ink = roomInk()
    // Colours are read at draw time (ColorProducer): a highlight hand-over
    // repaints the two lines involved, it doesn't recompose them per frame.
    val textColor = animateColorAsState(
        targetValue = when {
            isActive -> ink.accent
            glance -> ink.quiet
            else -> ink.strong
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteLineColor",
    )
    val stampColor = animateColorAsState(
        targetValue = if (isActive) ink.accent else ink.quiet,
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteLineStamp",
    )
    val alpha = animateFloatAsState(
        targetValue = ink.restAlpha(noteLineAlpha(isActive, distance, emphasis)),
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteLineAlpha",
    )
    val scale = animateFloatAsState(
        targetValue = when {
            isActive -> 1f
            glance -> GlanceRestScale
            else -> 0.97f
        },
        animationSpec = YoinMotion.spatialSpring(),
        label = "noteLineScale",
    )
    val bodyStyle = when {
        glance && !isActive -> MaterialTheme.typography.bodyMedium
        else -> MaterialTheme.typography.bodyLarge
    }
    // Glance: the current line's words are set a size larger. Their drawn size (in units of the small style)
    // springs, and the layer below takes the style's own step back out, so they grow instead of jumping.
    val currentSize = MaterialTheme.typography.bodyLarge.fontSize.value / MaterialTheme.typography.bodyMedium.fontSize.value
    val wordSize = animateFloatAsState(
        targetValue = if (glance && isActive) currentSize else GlanceRestScale,
        animationSpec = YoinMotion.spatialSpring(),
        label = "noteLineWords",
    )
    val styleSize = if (isActive) currentSize else 1f
    val typography = MaterialTheme.typography
    val density = LocalDensity.current
    val glanceWords = remember(text, density, typography) {
        with(density) { GlanceWords(typography.bodyMedium.lineHeight.toPx(), typography.bodyLarge.lineHeight.toPx()) }
    }
    val stampStyle = if (glance) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium
    val firstLineHeight = with(LocalDensity.current) { bodyStyle.lineHeight.toDp() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = if (glance) 4.dp else 6.dp)
            .graphicsLayer {
                this.alpha = alpha.value
                scaleX = scale.value
                scaleY = scale.value
                transformOrigin = TransformOrigin(0f, 0.5f)
            },
        verticalAlignment = Alignment.Top,
    ) {
        if (stamp != null) {
            BasicText(
                text = stamp,
                style = stampStyle.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = { stampColor.value },
                maxLines = 1,
                modifier = Modifier
                    .width(NoteStampColumnWidth)
                    .alignByBaseline(),
            )
        } else {
            // No moment (a legacy note): a quiet hollow dot on the first line.
            Box(
                modifier = Modifier
                    .width(NoteStampColumnWidth)
                    .height(firstLineHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 2.dp)
                        .size(6.dp)
                        .border(width = 1.5.dp, color = ink.quiet, shape = CircleShape),
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .alignByBaseline()
                .then(
                    if (glance) {
                        Modifier.layout { measurable, constraints ->
                            // As wide as the words, to know how much of a step the other weight is.
                            val words = measurable.measure(constraints.copy(minWidth = 0))
                            val firstBaseline = words[FirstBaseline]
                            val baseline = firstBaseline.takeIf { it != AlignmentLine.Unspecified } ?: 0
                            glanceWords.measured(isActive, words.width, words.height, baseline)
                            // The row's height goes with the words, or the notes below hop as the style changes.
                            val grown = { (wordSize.value - GlanceRestScale) / (currentSize - GlanceRestScale) }
                            val glides = glanceWords.sameLines
                            val height = if (glides) glanceWords.height(grown()) else words.height
                            val line = if (glides) glanceWords.baseline(grown()) else baseline
                            // Where the words begin: the right edge in a right-to-left layout.
                            val rtl = layoutDirection == LayoutDirection.Rtl
                            val lineStart = if (rtl) 1f else 0f
                            val width = constraints.constrainWidth(words.width)
                            val lines = buildMap<AlignmentLine, Int> { if (firstBaseline != AlignmentLine.Unspecified) put(FirstBaseline, line) }
                            layout(width, height, lines) {
                                words.placeWithLayer(if (rtl) width - words.width else 0, line - baseline) {
                                    // From the first baseline, which the stamp shares; the row scales them both.
                                    val size = if (glides && glanceWords.oneLine) {
                                        glanceWords.width(grown()) / words.width.coerceAtLeast(1)
                                    } else {
                                        wordSize.value / styleSize
                                    }
                                    val s = size / scale.value
                                    scaleX = s
                                    scaleY = s
                                    transformOrigin = TransformOrigin(lineStart, baseline / words.height.coerceAtLeast(1).toFloat())
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            // The stored Markdown drawn: headings, lists, to-dos, bold / italic and mentions.
            NoteMarkupBody(
                text = text,
                mentionColor = ink.accent,
                onMentionClick = onMentionClick,
                onToggleChecklist = onToggleChecklist,
                interactive = interactive,
                style = bodyStyle.copy(
                    fontWeight = when {
                        glance && isActive -> FontWeight.Bold
                        glance -> FontWeight.Medium
                        isActive -> FontWeight.SemiBold
                        else -> FontWeight.Normal
                    },
                ),
                color = { textColor.value },
            )
            if (meta != null) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.quiet,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * One Glance line's words in both of its styles, the resting (0) and the current one (1), as they were last laid
 * out. The style changes in one frame, its weight, width and line height with it; between the two the line is drawn
 * and given room in proportion to how far it has [grown][width]. Until both are known, or where they break into
 * different lines, there is nothing to go between.
 */
private class GlanceWords(restLine: Float, currentLine: Float) {
    private val lineHeights = floatArrayOf(restLine, currentLine)
    private val widths = IntArray(2)
    private val heights = IntArray(2)
    private val baselines = IntArray(2)

    fun measured(current: Boolean, width: Int, height: Int, baseline: Int) {
        val at = if (current) 1 else 0
        widths[at] = width
        heights[at] = height
        baselines[at] = baseline
    }

    private fun lines(at: Int): Int = (heights[at] / lineHeights[at]).roundToInt()

    val sameLines: Boolean get() = heights[0] > 0 && heights[1] > 0 && lines(0) == lines(1)
    val oneLine: Boolean get() = lines(0) == 1

    /** The words' width as drawn: at rest they are drawn a little smaller than laid out. */
    fun width(grown: Float): Float = lerp(widths[0] * GlanceRestScale, widths[1].toFloat(), grown)

    fun height(grown: Float): Int = lerp(heights[0].toFloat(), heights[1].toFloat(), grown.coerceIn(0f, 1f)).roundToInt()

    fun baseline(grown: Float): Int = lerp(baselines[0].toFloat(), baselines[1].toFloat(), grown.coerceIn(0f, 1f)).roundToInt()
}

/**
 * The Timeline ⇄ Created order switch on the expanded Note page: a micro
 * segmented pill in the product's capsule language.
 */
@Composable
fun NoteSortToggle(
    mode: NoteSortMode,
    onModeChange: (NoteSortMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Surface(
        modifier = modifier,
        shape = YoinShapeTokens.Full,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
    ) {
        Row(modifier = Modifier.padding(3.dp)) {
            NoteSortOption(
                label = stringResource(R.string.cmp_note_sort_timeline),
                selected = mode == NoteSortMode.Timeline,
                onClick = {
                    if (mode != NoteSortMode.Timeline) {
                        haptics.performTick()
                        onModeChange(NoteSortMode.Timeline)
                    }
                },
            )
            NoteSortOption(
                label = stringResource(R.string.cmp_note_sort_created),
                selected = mode == NoteSortMode.Created,
                onClick = {
                    if (mode != NoteSortMode.Created) {
                        haptics.performTick()
                        onModeChange(NoteSortMode.Created)
                    }
                },
            )
        }
    }
}

@Composable
private fun NoteSortOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val container by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0f)
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteSortOption",
    )
    val content by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteSortOptionText",
    )
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .clip(YoinShapeTokens.Full)
            .background(container)
            .pointerPressPreview(interaction)
            .noRippleClickable(interactionSource = interaction, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = content,
        )
    }
}

/** Sizes of [NoteWriteBar] the host lays its slot out with. */
object NoteWriteBarDefaults {
    /** The resting capsule. */
    val IdleHeight = 56.dp

    /** Space the host leaves above the bar inside its accessory slot. */
    val TopGap = 12.dp

    internal val IdleCorner = 28.dp
    internal val OpenCorner = 20.dp
    internal val PaddingStart = 10.dp
    internal val PaddingEnd = 14.dp
    internal val PaddingVertical = 10.dp
    internal val ItemGap = 10.dp
    internal val FooterGap = 8.dp
    internal val FooterInset = 4.dp
    internal const val OpenMinLines = 2
    internal const val OpenMaxLines = 6
    internal const val InlineMaxLines = 3
}

/**
 * The write bar's state, hoisted to the Now Playing layout that hosts it: the
 * Write pill asks it for the keyboard ([requestWriting]), the layout reads
 * [open] and [height] to size the accessory slot and to step the title aside.
 * The words themselves live in [draftState] (the screen-wide draft).
 */
@Stable
class NoteWriteBarState internal constructor(val draftState: NoteDraftState) {
    /** The field holds focus. */
    var focused: Boolean by mutableStateOf(false)
        internal set

    /** Going back to the capsule with the keyboard still on its way out; the field gives up focus only after it. */
    internal var folding: Boolean by mutableStateOf(false)

    /** Writing: focused, or words waiting in the draft (the keyboard went down mid-sentence). */
    val open: Boolean
        get() = noteWriteBarOpen(focused = focused && !folding, draftText = draftState.draft.text)

    internal var openHeightPx: Int by mutableIntStateOf(0)

    internal var pendingFocus: Boolean by mutableStateOf(false)

    /** The bar's height for the host's slot (without [NoteWriteBarDefaults.TopGap]). */
    fun height(density: Density): Dp {
        if (!open || openHeightPx <= 0) return NoteWriteBarDefaults.IdleHeight
        return with(density) { openHeightPx.toDp() }.coerceAtLeast(NoteWriteBarDefaults.IdleHeight)
    }

    /** The Write pill: take focus (and the keyboard) once the bar's page has landed. */
    fun requestWriting() {
        pendingFocus = true
    }

    /** The request is void: the reader left the Note page before it landed. */
    fun cancelPendingFocus() {
        pendingFocus = false
    }
}

@Composable
fun rememberNoteWriteBarState(draftState: NoteDraftState): NoteWriteBarState =
    remember(draftState) { NoteWriteBarState(draftState) }

/** 记下 is live with words to file. */
internal val NoteDraft.canSave: Boolean get() = text.isNotBlank()

/** The bar is open while it has focus or holds unsaved words. */
internal fun noteWriteBarOpen(focused: Boolean, draftText: String): Boolean = focused || draftText.isNotEmpty()

/**
 * The keyboard went down (back, or swiped away) after it had come up for the
 * bar, and nothing was written: the bar returns to its capsule.
 */
internal fun shouldCollapseNoteWriteBar(imeWasShown: Boolean, imeVisible: Boolean, draftEmpty: Boolean): Boolean =
    imeWasShown && !imeVisible && draftEmpty

/** The stamp's realign glyph appears once the playhead has moved this far from the draft's moment. */
internal const val NoteRealignHintDriftMs = 2_000L

internal fun showNoteRealignHint(anchorMs: Long?, positionMs: Long): Boolean =
    anchorMs != null && abs(positionMs - anchorMs) >= NoteRealignHintDriftMs

/**
 * Now Playing's one note writer, docked in the bottom accessory slot of the
 * Note page (where Lyrics keeps its tools and About its Ask bar).
 *
 * At rest it is a 56dp capsule: the live playhead in a stamp, "记录笔记".
 * Writing (focus, or words waiting) opens it into a card that grows with the
 * words (2–6 lines, then it scrolls inside). The stamp is the card's first
 * column: the moment the note will be filed at, so the card reads like the
 * line it becomes. Tapping the stamp re-aligns that moment to "now"; the
 * stamp itself shows when it can (no hint line). 记下 saves and keeps the
 * keyboard up for the next line.
 *
 * The words live in [NoteWriteBarState.draftState]: bound to the song and
 * moment writing began on, they survive a page switch, a collapse and a skip
 * (a carried-over draft shows its song's cover in the stamp). When the keyboard goes
 * down over an empty draft the bar returns to its capsule — the system back
 * that closed the keyboard needs no handler of its own.
 *
 * The card takes the height its host gives it (the slot animates to
 * [NoteWriteBarState.height]); however short the slot (mid-animation, or a
 * landscape keyboard), the words keep at least a line — they scroll inside —
 * and the footer fades in only as room opens under them.
 * [inline] (the landscape phone, where the keyboard leaves little height)
 * puts 记下 at the end of the line and keeps the card to 3 lines (no footer).
 * [focusGate] holds a pending [NoteWriteBarState.requestWriting] until the
 * host's page has landed.
 *
 * At rest the capsule is the listener's own colour, filled ([filledAtRest], Now Playing's Note page:
 * primary, the live moment in tabular digits so it never jitters as the seconds tick); writing, the card
 * turns back to the light veil it is written on. Editing a saved note is the note menu's job (a long press
 * on the note), not the bar's.
 */
@Composable
fun NoteWriteBar(
    state: NoteWriteBarState,
    current: NoteTarget,
    positionMs: () -> Long,
    onSave: (NoteSaveRequest) -> Unit,
    modifier: Modifier = Modifier,
    inline: Boolean = false,
    focusGate: Boolean = true,
    filledAtRest: Boolean = false,
    // False on its way out with its page: an open card leaves as the card, though it has lost focus.
    live: Boolean = true,
) {
    val draftState = state.draftState
    val draft = draftState.draft
    val open = heldWhile(live, state.open)
    val currentTarget by rememberUpdatedState(current)
    val latestPosition by rememberUpdatedState(positionMs)
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val startWriting = {
        if (state.folding) {
            // The field still has the focus: asking for it again brings no keyboard.
            state.folding = false
            keyboard?.show()
        } else {
            focusRequester.requestFocus()
        }
    }
    val haptics = rememberYoinHaptics()
    val scheme = MaterialTheme.colorScheme
    // The editor holds the words the field edits (stored Markdown, mention links); the draft
    // follows it, and a draft changed elsewhere (cleared by a save, discarded) moves it. A new
    // editor starts at the draft's end, so writing continues the draft.
    val editor = remember(draftState) { NoteEditorState(draftState.draft.text) }
    // The bar's own writes into the draft come back as echoes; only a change from elsewhere moves the field.
    val echoes = remember(draftState) { EchoGuard() }
    LaunchedEffect(editor) {
        snapshotFlow { draftState.draft.text }.collect { text ->
            if (!echoes.isEcho(text) && text != editor.text) editor.setText(text)
        }
    }
    LaunchedEffect(editor) {
        snapshotFlow { editor.text }.collect { text ->
            if (text != draftState.draft.text) {
                echoes.sent(text)
                draftState.edit(text, currentTarget, latestPosition())
            }
        }
    }
    var lineCount by remember { mutableIntStateOf(1) }
    var lineHeightPx by remember { mutableIntStateOf(0) }

    // Every note gets a song-moment anchor — recording the moment IS the
    // default. An empty draft is seeded here and follows the song; words keep
    // the song they were started on.
    LaunchedEffect(current.songId) {
        draftState.followIfEmpty(current, positionMs())
    }
    // A pager page holding the focused bar can be disposed mid-swipe, before
    // the field reports losing focus: the bar is not writing once it's gone.
    DisposableEffect(state) {
        onDispose {
            state.focused = false
            state.folding = false
        }
    }
    LaunchedEffect(state.pendingFocus, focusGate) {
        if (state.pendingFocus && focusGate) {
            state.pendingFocus = false
            startWriting()
        }
    }
    // Keyboard dismissed (back, swipe) over an empty draft → back to the
    // capsule. Watch the IME itself: a focus change fires before the keyboard
    // ever shows, and a hardware keyboard never shows one at all.
    // From the start of its way out, so the card folds as it rides down, in one move. The focus goes only once the
    // keyboard is off the screen: without a field it lays itself out anew, taller, in the middle of its slide.
    val imeVisible = isImeStaying()
    val imeOnScreen = isImeOnScreen()
    var imeShown by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible, state.focused) {
        when {
            !state.focused -> {
                imeShown = false
                state.folding = false
            }
            imeVisible -> {
                imeShown = true
                state.folding = false
            }
            else -> {
                if (shouldCollapseNoteWriteBar(imeShown, imeVisible, draftState.draft.text.isEmpty())) {
                    state.folding = true
                }
                imeShown = false
            }
        }
    }
    LaunchedEffect(state.folding, imeOnScreen) {
        if (state.folding && !imeOnScreen) {
            if (draftState.draft.text.isEmpty()) focusManager.clearFocus() else state.folding = false
        }
    }

    val save: () -> Unit = {
        val request = draftState.takeSaveRequest(currentTarget, latestPosition())
        if (request != null) {
            haptics.performConfirm()
            onSave(request)
        }
    }
    val corner = animateDpAsState(
        targetValue = if (open) NoteWriteBarDefaults.OpenCorner else NoteWriteBarDefaults.IdleCorner,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
        label = "noteWriteBarCorner",
    )
    val carried = draft.isForOtherTrack(current)
    val minLines = if (open && !inline) NoteWriteBarDefaults.OpenMinLines else 1
    val maxLines = when {
        !open -> 1
        inline -> NoteWriteBarDefaults.InlineMaxLines
        else -> NoteWriteBarDefaults.OpenMaxLines
    }
    val cardInteraction = remember { MutableInteractionSource() }
    val writeBarLabel = stringResource(R.string.cmp_note_write_bar_cd)
    // Filled at rest (the listener's own colour), the light veil while writing; a colour change, so the
    // effects spring.
    val filled = filledAtRest && !open
    val barColor by animateColorAsState(
        targetValue = if (filled) scheme.primary else scheme.surfaceContainerHigh.copy(alpha = 0.92f),
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteWriteBarColor",
    )
    val barContent by animateColorAsState(
        targetValue = if (filled) scheme.onPrimary else scheme.onSurface,
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteWriteBarContent",
    )
    val hintStrength by animateFloatAsState(
        targetValue = if (filled) 1f else NoteHintAlpha,
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteWriteBarHint",
    )

    // How much of the open card's own keys shows. Closing, the footer stays until this is gone (the capsule's
    // pencil comes in as it goes); opened again on the way, it turns round where it is.
    val keys = animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteWriteBarKeys",
    )
    val keysShow by remember { derivedStateOf { keys.value > 0f } }
    val pencilShows by remember { derivedStateOf { keys.value < 1f } }
    // 记下 leaves as it was drawn.
    val lastSavable = remember { booleanArrayOf(false) }
    if (open) lastSavable[0] = draft.canSave
    val savable = lastSavable[0]

    val stampSlot: @Composable () -> Unit = {
        NoteStampChip(
            open = open,
            anchorMs = draft.anchorMs,
            carriedCoverUrl = draft.target?.coverArtUrl?.takeIf { carried },
            carried = carried,
            hasWords = draft.text.isNotBlank(),
            positionMs = positionMs,
            onFilled = filled,
            onClick = {
                if (open) {
                    haptics.performTick()
                    draftState.realign(currentTarget, latestPosition())
                } else {
                    startWriting()
                }
            },
        )
    }
    val fieldSlot: @Composable () -> Unit = {
        NoteMarkupField(
            state = editor,
            modifier = Modifier
                .focusRequester(focusRequester)
                .onFocusChanged { focus ->
                    if (state.focused != focus.isFocused) state.focused = focus.isFocused
                    // The moment writing begins is the moment the note means —
                    // bind the song + playhead then.
                    if (focus.isFocused) draftState.followIfEmpty(currentTarget, latestPosition())
                },
            textStyle = MaterialTheme.typography.bodyLarge,
            colors = noteEditorColors(text = barContent),
            caret = !state.folding,
            placeholder = stringResource(R.string.cmp_note_placeholder),
            // On the filled capsule "Write a note" is its label, read in full.
            placeholderColor = barContent.copy(alpha = barContent.alpha * hintStrength),
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = minLines, maxHeightInLines = maxLines),
            onTextLayout = { layout ->
                lineCount = layout.lineCount
                lineHeightPx = (layout.getLineBottom(0) - layout.getLineTop(0)).roundToInt()
            },
        )
    }
    val trailingSlot: @Composable () -> Unit = {
        if (!open || pencilShows) {
            Icon(
                imageVector = YoinSymbols.Edit,
                contentDescription = null,
                tint = if (filledAtRest) barContent else scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).graphicsLayer {
                    // 保存 comes to this end of the card, inline to this very spot: the pencil is gone before that.
                    alpha = (1f - keys.value * 2f).coerceIn(0f, 1f)
                },
            )
        }
    }
    val leavingKeys = if (open) {
        Modifier
    } else {
        Modifier.clearAndSetSemantics { testTag = NoteWriteBarKeysLeavingTag }.takesNoTaps()
    }
    val footerSlot: @Composable () -> Unit = {
        if ((open || keysShow) && inline) {
            // 保存 alone, at the end of the line.
            Box(modifier = leavingKeys) { NoteSavePill(enabled = savable, onClick = save) }
        } else if (open || keysShow) {
            // The formatting row (@, B, I, H, list, to-do) beside 保存.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = leavingKeys) {
                // The row takes what 保存 leaves and scrolls if even that is short (a phone).
                NoteFormatToolbar(
                    state = editor,
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                )
                Spacer(modifier = Modifier.width(8.dp))
                NoteSavePill(enabled = savable, onClick = save)
            }
        }
    }

    // One field instance in a fixed slot: switching between the capsule and
    // the card (or inline) only moves it, so focus and the IME survive.
    Layout(
        contents = listOf(stampSlot, fieldSlot, trailingSlot, footerSlot),
        modifier = modifier
            // The whole card (stamp, formatting row, 记下) is the field, for @ mode.
            .noteEditorContainer(editor)
            .graphicsLayer {
                shape = RoundedCornerShape(corner.value)
                clip = true
            }
            // Over the aurora: a light veil while writing, not another solid grey block.
            .background(barColor)
            .pointerPressPreview(cardInteraction, enabled = !open)
            .noRippleClickable(
                interactionSource = cardInteraction,
                enabled = !open,
                onClickLabel = writeBarLabel,
                onClick = { startWriting() },
            ),
    ) { measurables, constraints ->
        val (stampM, fieldM, trailingM, footerM) = measurables
        val padStart = NoteWriteBarDefaults.PaddingStart.roundToPx()
        val padEnd = NoteWriteBarDefaults.PaddingEnd.roundToPx()
        val padV = NoteWriteBarDefaults.PaddingVertical.roundToPx()
        val itemGap = NoteWriteBarDefaults.ItemGap.roundToPx()
        val footerGap = NoteWriteBarDefaults.FooterGap.roundToPx()
        val footerInset = NoteWriteBarDefaults.FooterInset.roundToPx()
        val idlePx = NoteWriteBarDefaults.IdleHeight.roundToPx()
        val width = constraints.maxWidth

        val stamp = stampM.firstOrNull()?.measure(Constraints())
        val trailing = trailingM.firstOrNull()?.measure(Constraints())
        val keysPlaced = footerM.firstOrNull()?.measure(
            Constraints(maxWidth = (width - padStart - footerInset - padEnd).coerceAtLeast(0)),
        )
        val pill = keysPlaced?.takeIf { inline }
        val footer = keysPlaced?.takeIf { !inline }
        val stampW = stamp?.width ?: 0
        val stampH = stamp?.height ?: 0
        // The end of the line belongs to 保存 (inline) while open, to the pencil at rest; the one fading out over
        // the other takes no room from the words.
        val lineEnd = if (open) pill else trailing
        val pillH = pill?.takeIf { open }?.height ?: 0
        // A footer on its way out takes no room either.
        val footerBlock = footer?.takeIf { open }?.let { footerGap + it.height } ?: 0
        val fieldW = (width - padStart - stampW - itemGap - padEnd - (if (lineEnd != null) lineEnd.width + itemGap else 0))
            .coerceAtLeast(0)
        // The first line sits centred on the stamp.
        val lineOffset = ((stampH - lineHeightPx) / 2).coerceAtLeast(0)
        val boundedHeight = if (constraints.hasBoundedHeight) constraints.maxHeight else null
        val rowRoom = boundedHeight?.let { (it - padV * 2 - footerBlock - lineOffset).coerceAtLeast(lineHeightPx) }
            ?: Constraints.Infinity
        val field = fieldM.first().measure(Constraints(minWidth = fieldW, maxWidth = fieldW, maxHeight = rowRoom))

        // The open card's natural height — its words at their own line count
        // (2–6, read from the layout just made) — for the host's slot. It
        // doesn't depend on the height given here, so the slot can't chase it.
        val fieldNatural = lineHeightPx * lineCount.coerceIn(minLines, maxLines)
        val rowNatural = maxOf(stampH, lineOffset + fieldNatural, pillH)
        val openNatural = padV * 2 + rowNatural + footerBlock
        if (open && openNatural != state.openHeightPx) state.openHeightPx = openNatural

        // The host's slot fixes the height (it animates to [height]); loose
        // constraints (a preview, a test) wrap the bar at its own height.
        val height = if (constraints.hasFixedHeight) {
            constraints.maxHeight
        } else {
            constraints.constrainHeight(if (open) openNatural else idlePx)
        }
        val rowHeight = maxOf(stampH, lineOffset + field.height, pillH)
        // Closing, the row stays at the top while the slot shrinks to it; at the capsule's height that is its middle.
        val rowTop = if (open) padV else minOf(padV, ((height - rowHeight) / 2).coerceAtLeast(0))
        layout(width, height) {
            stamp?.placeRelative(padStart, rowTop)
            val fieldX = padStart + stampW + itemGap
            field.placeRelative(fieldX, rowTop + lineOffset)
            // Never past the card's edge, however short the slot.
            fun inside(y: Int, h: Int) = y.coerceIn(0, (height - h).coerceAtLeast(0))
            // Beside the first line.
            trailing?.let { it.placeRelative(width - padEnd - it.width, inside(rowTop + (stampH - it.height) / 2, it.height)) }
            // At the end of the last line.
            pill?.let {
                val y = inside(rowTop + rowHeight - (stampH + it.height) / 2, it.height)
                it.placeRelativeWithLayer(width - padEnd - it.width, y) { alpha = (keys.value * 2f - 1f).coerceIn(0f, 1f) }
            }
            footer?.let { f ->
                val y = height - padV - f.height
                // Revealed as the card grows: it fades in over the room that
                // opens under the words, never on top of them.
                val room = y - (rowTop + rowHeight + footerGap)
                f.placeRelativeWithLayer(padStart + footerInset, y) {
                    alpha = noteFooterAlpha(keys.value, room.toFloat() / f.height.coerceAtLeast(1))
                }
            }
        }
    }
}

/**
 * How much of the open card's footer shows: [keys] is how far the card is open (0..1), [room] the room under the
 * words in footer heights, negative where the footer lies over them.
 *
 * It has the opening's second half to itself: closing, 保存 is gone before the bar is light under it, before the
 * bar's end comes in over the row and before the pencil comes. On the way it shows only once it is nearly clear of
 * the words; a card that rests in too short a slot keeps what shows there.
 */
internal fun noteFooterAlpha(keys: Float, room: Float): Float {
    val shown = (keys * 2f - 1f).coerceIn(0f, 1f)
    val steepness = 1f + 2f * (1f - keys.coerceIn(0f, 1f).pow(8))
    return shown * shown * (1f + steepness * room).coerceIn(0f, 1f)
}

/** The empty field's hint on the open card: as faint as every note field's (NoteMarkupField's own default). */
private const val NoteHintAlpha = 0.55f

/** The footer on its way out (tests find it by this tag). */
internal const val NoteWriteBarKeysLeavingTag = "noteWriteBarKeysLeaving"

/**
 * The write bar's first column: the live playhead at rest (what writing would
 * anchor to right now), the draft's moment while writing. No words explain it:
 * a draft carried over from another song shows that song's cover beside its
 * moment, and once words are down and the playhead has wandered off their
 * moment a realign glyph slides in — tapping the stamp files the note at "now".
 * Only this chip reads the playhead, once a second.
 */
@Composable
private fun NoteStampChip(
    open: Boolean,
    anchorMs: Long?,
    carriedCoverUrl: String?,
    carried: Boolean,
    hasWords: Boolean,
    positionMs: () -> Long,
    onClick: () -> Unit,
    // On the filled capsule at rest: the chip in the capsule's own content colour.
    onFilled: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val realignLabel = stringResource(R.string.cmp_note_stamp_cd_realign)
    val writeLabel = stringResource(R.string.cmp_note_stamp_cd_write)
    val latest by rememberUpdatedState(positionMs)
    val drifted by remember(anchorMs) {
        derivedStateOf { showNoteRealignHint(anchorMs?.let { it / 1_000L * 1_000L }, latest() / 1_000L * 1_000L) }
    }
    // In step with the capsule's own colour, or the moment is unreadable on it for a few frames.
    val chip by animateColorAsState(
        targetValue = if (onFilled) scheme.onPrimary.copy(alpha = 0.16f) else scheme.primary.copy(alpha = 0.12f),
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteStampChip",
    )
    val ink by animateColorAsState(
        targetValue = if (onFilled) scheme.onPrimary else scheme.primary,
        animationSpec = YoinMotion.effectsSpring(),
        label = "noteStampInk",
    )
    val moment = anchorMs.takeIf { open }
    val showCover = moment != null && carried
    val showRealign = moment != null && !carried && drifted && hasWords
    // The cover on show, or the one leaving.
    val lastCover = remember { arrayOf<String?>(null) }
    if (showCover) lastCover[0] = carriedCoverUrl
    val cover = lastCover[0]
    val reduced = rememberAboutReducedMotion()
    val pieceIn = if (reduced) {
        YoinMotion.fadeIn(YoinMotionRole.Standard)
    } else {
        YoinMotion.expandHorizontally(YoinMotionRole.Standard, expandFrom = Alignment.Start) +
            YoinMotion.fadeIn(YoinMotionRole.Standard)
    }
    val pieceOut = if (reduced) {
        ExitTransition.None
    } else {
        YoinMotion.shrinkHorizontally(YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
            YoinMotion.fadeOut(YoinMotionRole.Standard)
    }
    // The cover sits nearer the chip's edge than the words do: the inset goes on the same spring as the cover.
    val inset = animateDpAsState(
        targetValue = if (showCover) 6.dp else 12.dp,
        animationSpec = if (reduced) snap() else YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard),
        label = "noteStampInset",
    )
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(YoinShapeTokens.Full)
            .background(chip)
            .pointerPressPreview(interaction)
            .noRippleClickable(
                interactionSource = interaction,
                onClickLabel = if (open) realignLabel else writeLabel,
                onClick = onClick,
            )
            .padding(end = 12.dp)
            .layout { measurable, constraints ->
                val start = inset.value.roundToPx()
                val placeable = measurable.measure(constraints.offset(horizontal = -start))
                layout(placeable.width + start, placeable.height) { placeable.placeRelative(start, 0) }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum")
        // Each opens its own room beside the moment and grows with it, so the chip, the piece and the moment move as one.
        val coverRoom = rememberOpeningRoom()
        AnimatedVisibility(
            visible = showCover,
            modifier = Modifier.measuresRoom(coverRoom),
            enter = pieceIn,
            exit = pieceOut,
        ) {
            Row(modifier = Modifier.growsWithRoom(coverRoom)) {
                ExpressiveMediaArtwork(
                    model = cover,
                    contentDescription = null,
                    shape = YoinArtworkShapes.Thumb,
                    fallbackIcon = YoinSymbols.MusicNote,
                    tonalElevation = 0.dp,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
        }
        val realignRoom = rememberOpeningRoom()
        AnimatedVisibility(
            visible = showRealign,
            modifier = Modifier.measuresRoom(realignRoom),
            enter = pieceIn,
            exit = pieceOut,
        ) {
            Row(modifier = Modifier.growsWithRoom(realignRoom)) {
                Icon(
                    imageVector = YoinSymbols.Refresh,
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
        }
        // A moment with more digits (9:59 → 10:00) widens on its own.
        Box(modifier = Modifier.animateContentSize(animationSpec = YoinMotion.defaultSpatialSpec())) {
            if (moment != null) {
                Text(
                    text = formatNotePosition(moment),
                    style = style,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                )
            } else {
                LivePositionText(positionMs = positionMs, style = style, color = ink)
            }
        }
    }
}

@Composable
private fun LivePositionText(positionMs: () -> Long, style: TextStyle, color: Color) {
    val latest by rememberUpdatedState(positionMs)
    // Whole seconds: the 4Hz tick recomposes nothing until the label changes.
    val seconds by remember { derivedStateOf { latest() / 1_000L } }
    Text(text = formatNotePosition(seconds * 1_000L), style = style, fontWeight = FontWeight.SemiBold, color = color)
}

@Composable
private fun NoteSavePill(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // The pill lights as one piece. Dark words on a light pill and the other way round must cross once: the words
    // do it quickly, half-way, or they would keep near the pill's own colour for a few frames.
    val lit by animateFloatAsState(
        targetValue = if (enabled) 1f else 0f,
        animationSpec = YoinMotion.effectsSpring(),
        label = "savePill",
    )
    val container = lerp(scheme.surfaceContainerHighest, scheme.primary, lit.coerceIn(0f, 1f))
    val content = lerp(
        scheme.onSurfaceVariant.copy(alpha = 0.5f),
        scheme.onPrimary,
        ((lit - 0.4f) / 0.2f).coerceIn(0f, 1f),
    )
    JournalSavePill(
        label = stringResource(R.string.cmp_note_save),
        containerColor = container,
        contentColor = content,
        enabled = enabled,
        onClick = onClick,
        icon = YoinSymbols.Send,
    )
}

/**
 * The journal's accent rail — the vertical stroke down a written note's
 * leading edge. The Memories diary's blank page draws it; Now Playing's notes
 * read as lyric lines and no longer do. [width] is the stroke; the caller
 * sizes its height (usually `fillMaxHeight()` beside the text) and its insets.
 */
@Composable
internal fun JournalRail(color: Color, width: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .width(width)
            .clip(CircleShape)
            .background(color),
    )
}

/**
 * The journal's capsule save pill (no outline, no tonal box): [NoteWriteBar]'s
 * 记下 and the Memories diary's Save. [onClick] null leaves the press to a
 * larger hit area around it (the diary's 48dp row).
 */
@Composable
internal fun JournalSavePill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
    textStyle: TextStyle = MaterialTheme.typography.labelMedium,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = if (onClick != null) {
            modifier.pointerPressPreview(interaction, enabled = enabled).noRippleClickable(
                interactionSource = interaction,
                enabled = enabled,
                onClick = onClick,
            )
        } else {
            modifier
        },
        shape = YoinShapeTokens.Full,
        color = containerColor,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = label,
                style = textStyle,
                color = contentColor,
            )
        }
    }
}

/** When a note was written, relative while recent ("3 天前"), then the date. */
internal fun formatNoteDate(
    epochMs: Long,
    nowMs: Long = System.currentTimeMillis(),
    resources: android.content.res.Resources? = null,
): String {
    val delta = (nowMs - epochMs).coerceAtLeast(0L)
    val minutes = TimeUnit.MILLISECONDS.toMinutes(delta)
    val hours = TimeUnit.MILLISECONDS.toHours(delta)
    val days = TimeUnit.MILLISECONDS.toDays(delta)
    if (resources == null) {
        val legacyDate = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochMs))
        return when {
            minutes < 1L ->
                "刚刚" // i18n-allow: NoteLineTest calls formatNoteDate without Resources
            minutes < 60L ->
                "$minutes 分钟前" // i18n-allow: NoteLineTest calls formatNoteDate without Resources
            hours < 24L ->
                "$hours 小时前" // i18n-allow: NoteLineTest calls formatNoteDate without Resources
            days < 7L ->
                "$days 天前" // i18n-allow: NoteLineTest calls formatNoteDate without Resources
            else -> legacyDate // i18n-allow: NoteLineTest calls formatNoteDate without Resources
        }
    }
    return when {
        minutes < 1L -> resources.getString(R.string.cmp_note_just_now)
        minutes < 60L -> resources.getQuantityString(
            R.plurals.cmp_note_minutes_ago,
            minutes.toInt(),
            minutes.toInt(),
        )
        hours < 24L -> resources.getQuantityString(
            R.plurals.cmp_note_hours_ago,
            hours.toInt(),
            hours.toInt(),
        )
        days < 7L -> resources.getQuantityString(
            R.plurals.cmp_note_days_ago,
            days.toInt(),
            days.toInt(),
        )
        else -> {
            val locale = resources.configuration.locales[0]
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMd")
            val calendar = Calendar.getInstance().apply { timeInMillis = epochMs }
            android.text.format.DateFormat.format(pattern, calendar).toString()
        }
    }
}

@Preview(name = "Note lines — page", showBackground = true, widthDp = 380)
@Composable
private fun NoteLinePagePreview() {
    YoinTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            NoteLine(stamp = "0:12", text = "Bass walks up the stairs in the intro", isActive = false, distance = 1)
            NoteLine(stamp = "1:23", text = "Chorus comes in — that last summer bus", isActive = true)
            NoteLine(stamp = "2:05", text = "Clap ×4", isActive = false, distance = 1, meta = "3 天前")
            NoteLine(stamp = null, text = "An old note with no moment", isActive = false, distance = 2)
            NoteLine(
                stamp = "2:40",
                text = "**Strings** swell like [@Andromeda](yoin:track/applemusic:1?a=Weyes%20Blood)\n- [ ] live version",
                isActive = false,
                distance = 3,
                onMentionClick = {},
            )
        }
    }
}

@Preview(name = "Note lines — glance", showBackground = true, widthDp = 380)
@Composable
private fun NoteLineGlancePreview() {
    YoinTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            val glance = NoteLineEmphasis.Glance
            NoteLine(stamp = "0:48", text = "Everyone shouts here", isActive = false, emphasis = glance, distance = 1)
            NoteLine(stamp = "1:23", text = "Chorus comes in", isActive = true, emphasis = glance)
            NoteLine(stamp = "2:05", text = "Clap ×4", isActive = false, emphasis = glance, distance = 2)
        }
    }
}

@Preview(name = "Write bar — rest", showBackground = true, widthDp = 380)
@Composable
private fun NoteWriteBarIdlePreview() {
    YoinTheme {
        NoteWriteBar(
            state = rememberNoteWriteBarState(remember { NoteDraftState() }),
            current = NoteTarget(songId = "subsonic:preview", title = "Streetlight Waltz", artist = "Mira Kade"),
            positionMs = { 87_000L },
            onSave = {},
            modifier = Modifier.padding(16.dp).fillMaxWidth().height(NoteWriteBarDefaults.IdleHeight),
        )
    }
}

@Preview(name = "Write bar — writing", showBackground = true, widthDp = 380)
@Composable
private fun NoteWriteBarOpenPreview() {
    val song = NoteTarget(songId = "subsonic:preview", title = "Streetlight Waltz", artist = "Mira Kade")
    YoinTheme {
        NoteWriteBar(
            state = rememberNoteWriteBarState(
                remember {
                    NoteDraftState(
                        NoteDraft(text = "Second chorus goes up a half step", anchorMs = 91_000L, target = song),
                    )
                },
            ),
            current = song,
            positionMs = { 94_000L },
            onSave = {},
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
        )
    }
}

