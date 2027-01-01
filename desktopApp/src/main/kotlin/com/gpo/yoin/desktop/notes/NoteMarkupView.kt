/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/component/NoteMarkupText.kt (Android): a note drawn read-only, each
 * mention that lands somewhere a pill (its cover and name, tinted) kept on one line, an unresolved one plain words;
 * a to-do's box ticks it. Desktop changes: a press (not a tap) opens the mention, the pointer is a hand over a pill or
 * a box, and hovering a pill shows its peek card (cover, name, kind, the account it is in) where the phone long-presses.
 */
package com.gpo.yoin.desktop.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.NoteEditorDisplay
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.filter_songs
import com.gpo.yoin.desktop.res.kind_album
import com.gpo.yoin.desktop.res.kind_artist
import com.gpo.yoin.desktop.res.mention_in_account
import com.gpo.yoin.desktop.shell.TIP_DELAY_MS
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteBlock
import com.gpo.yoin.shared.notes.NoteDocument
import com.gpo.yoin.shared.notes.NoteInline
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** A mention as drawn: its pill's slot ([ordinal]) over [start]..[end] of the built text, at [scale] (a heading's). */
data class DrawnMention(val ordinal: Int, val mention: NoteMention, val start: Int, val end: Int, val scale: Float = 1f)

/** A to-do's box over [start]..[end] of the built text, on stored line [line]. */
data class DrawnTodo(val line: Int, val start: Int, val end: Int)

/** The built text, where each drawn mention and to-do box sits in it. */
data class NoteMarkupBuild(val text: AnnotatedString, val mentions: List<DrawnMention>, val todos: List<DrawnTodo>)

object NoteMarkupTags {
    fun pill(ordinal: Int) = "note.mention.$ordinal"
    const val PEEK = "note.mention.peek"
}

/**
 * [document] as text: headings, bullets "•", to-dos "☐" / "☑" ([glyphStyle]), bold and italic; a mention [isResolved]
 * says lands somewhere is an inline slot (its pill, [pills]) or [mentionStyle]d words, else its title as plain words.
 */
fun buildNoteMarkup(
    document: NoteDocument,
    mentionStyle: SpanStyle,
    isResolved: (NoteMention) -> Boolean,
    glyphStyle: SpanStyle?,
    pills: Boolean = true,
): NoteMarkupBuild {
    val drawn = ArrayList<DrawnMention>()
    val todos = ArrayList<DrawnTodo>()
    val text = buildAnnotatedString {
        fun inlines(nodes: List<NoteInline>, scale: Float = 1f) {
            nodes.forEach { node ->
                when (node) {
                    is NoteInline.Text -> append(node.text)
                    is NoteInline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inlines(node.children, scale) }
                    is NoteInline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { inlines(node.children, scale) }
                    is NoteInline.Mention -> {
                        val m = node.mention
                        if (!isResolved(m)) {
                            append(m.title)
                        } else {
                            val ordinal = drawn.size
                            val start = length
                            withStyle(mentionStyle) { if (pills) appendInlineContent(pillId(ordinal), m.title) else append(m.title) }
                            drawn += DrawnMention(ordinal, m, start, length, scale)
                        }
                    }
                }
            }
        }
        document.blocks.forEachIndexed { index, block ->
            if (index > 0) append('\n')
            when (block) {
                is NoteBlock.Paragraph -> inlines(block.inlines)
                is NoteBlock.Heading -> {
                    val scale = if (block.level == 1) HEADING_SCALE_1 else HEADING_SCALE_2
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = scale.em)) { inlines(block.inlines, scale) }
                }
                is NoteBlock.Bullet -> {
                    append(NoteEditorDisplay.BULLET)
                    inlines(block.inlines)
                }
                is NoteBlock.Checklist -> {
                    val start = length
                    val glyph = if (block.checked) NoteEditorDisplay.DONE else NoteEditorDisplay.TODO
                    if (glyphStyle != null) withStyle(glyphStyle) { append(glyph) } else append(glyph)
                    // The box itself (not the space after it) is what a click ticks.
                    todos += DrawnTodo(index, start, start + glyph.trimEnd().length)
                    if (block.checked) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { inlines(block.inlines) }
                    } else {
                        inlines(block.inlines)
                    }
                }
            }
        }
    }
    return NoteMarkupBuild(text, drawn, todos)
}

private fun pillId(ordinal: Int) = "mention-pill:$ordinal"

private const val HEADING_SCALE_1 = 1.15f
private const val HEADING_SCALE_2 = 1.05f

/**
 * A stored note, album note or review as it reads. A mention that lands somewhere (this Mac's [LocalNoteMentions]
 * says) is a pill tinted [mentionColor]: a press opens it (another account's after asking), hovering shows its peek.
 * With [onToggleChecklist] a press on a to-do's box ticks or unticks that line (the host saves). [interactive] false:
 * presses go to the host (a collapsed clipping that opens as a whole).
 */
@Composable
fun NoteMarkupText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    mentionColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onToggleChecklist: ((lineIndex: Int) -> Unit)? = null,
    interactive: Boolean = true,
    onCut: ((Boolean) -> Unit)? = null,
) {
    val textColor = color.takeOrElse { style.color.takeOrElse { LocalContentColor.current } }
    val document = remember(text) { NoteMarkup.parse(text) }
    val controller = LocalNoteMentions.current
    // Read in composition, so an answer that lands later (another provider's mention, by name) redraws.
    val landings = document.mentions.map { controller?.landing(it) }
    val resolution = landings.map { it == null && controller == null || it != null && it !is MentionLanding.Unresolved }
    val glyphColor = mentionColor
    val build = remember(document, mentionColor, resolution, glyphColor) {
        val answers = document.mentions.zip(resolution).toMap()
        buildNoteMarkup(document, SpanStyle(color = mentionColor, fontWeight = FontWeight.SemiBold), { answers[it] ?: false }, SpanStyle(color = glyphColor))
    }
    val artworks = build.mentions.map { d -> controller?.artworkUrl(controller.landing(d.mention)) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var hover by remember { mutableStateOf<Target?>(null) }
    val latestToggle by rememberUpdatedState(onToggleChecklist)
    val toggles = interactive && onToggleChecklist != null
    val opens = interactive && controller != null && build.mentions.isNotEmpty()
    val press = if (opens || (toggles && build.todos.isNotEmpty())) {
        Modifier
            .then(if (hover != null) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .pointerInput(build, opens, toggles) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Main)
                        val change = e.changes.firstOrNull() ?: continue
                        val l = layout
                        val under = if (l == null) null else targetAt(l, build, change.position, opens, toggles)
                        when (e.type) {
                            PointerEventType.Move, PointerEventType.Enter -> hover = under
                            PointerEventType.Exit -> hover = null
                            PointerEventType.Press -> if (under != null && e.buttons.isPrimaryPressed) {
                                // Taken here: the row / card around the note doesn't also open on this press.
                                change.consume()
                                hover = null
                                when (under) {
                                    is Target.Pill -> controller?.open(under.drawn.mention)
                                    is Target.Todo -> latestToggle?.invoke(under.todo.line)
                                }
                            }
                            else -> Unit
                        }
                    }
                }
            }
    } else {
        Modifier
    }
    val body: @Composable (Map<String, InlineTextContent>) -> Unit = { inline ->
        BasicText(
            text = build.text,
            modifier = press,
            style = style.merge(TextStyle(color = textColor)),
            maxLines = maxLines,
            overflow = overflow,
            inlineContent = inline,
            onTextLayout = {
                layout = it
                onCut?.invoke(it.hasVisualOverflow)
            },
        )
    }
    Box(modifier) {
        if (build.mentions.isEmpty()) {
            body(emptyMap())
        } else {
            BoxWithConstraints {
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val lineWidth = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE
                val base = style.fontSize.takeIf { it.isSp } ?: 14.sp
                val inline = remember(build, artworks, mentionColor, style, lineWidth, density, hover) {
                    build.mentions.associate { d ->
                        val nameStyle = style.merge(
                            TextStyle(color = mentionColor, fontSize = base * d.scale, fontWeight = FontWeight.SemiBold, fontStyle = FontStyle.Normal),
                        ).copy(lineHeight = TextUnit.Unspecified)
                        val fontPx = with(density) { nameStyle.fontSize.toPx() }
                        val nameWidth = measurer.measure(d.mention.title, nameStyle, maxLines = 1, softWrap = false).size.width
                        val widthEm = mentionPillWidthEm(fontPx, nameWidth, lineWidth)
                        val lit = (hover as? Target.Pill)?.drawn?.ordinal == d.ordinal
                        val metrics = slotFontMetrics(measurer, nameStyle)
                        pillId(d.ordinal) to InlineTextContent(
                            Placeholder(widthEm.em, PILL_HEIGHT_EM.em, PlaceholderVerticalAlign.TextCenter),
                        ) {
                            MentionPill(d, artworks.getOrNull(d.ordinal), mentionColor, nameStyle, metrics, lit)
                        }
                    }
                }
                body(inline)
            }
        }
        // The peek: after the tooltip's wait over a pill, its card above it.
        val peeked = (hover as? Target.Pill)?.drawn
        var showPeek by remember { mutableStateOf<DrawnMention?>(null) }
        LaunchedEffect(peeked) {
            if (peeked == null) {
                showPeek = null
            } else {
                delay(TIP_DELAY_MS)
                showPeek = peeked
            }
        }
        val l = layout
        val shown = showPeek
        val rect = if (shown != null && l != null) pillRect(l, shown) else null
        if (shown != null && rect != null && controller != null) {
            val landing = controller.landing(shown.mention)
            Box(Modifier.offset { IntOffset(rect.left.toInt(), rect.top.toInt()) }.size(with(LocalDensity.current) { rect.width.toDp() }, with(LocalDensity.current) { rect.height.toDp() })) {
                val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
                Popup(popupPositionProvider = remember(gap) { AboveOrBelow(gap) }, properties = PopupProperties(focusable = false)) {
                    MentionPeekCard(shown.mention, controller.artworkUrl(landing), controller.ownerOf(landing)?.label)
                }
            }
        }
    }
}

private sealed interface Target {
    data class Pill(val drawn: DrawnMention) : Target
    data class Todo(val todo: DrawnTodo) : Target
}

/** What is under [position]: a pill (its placeholder's box) or a to-do's box (the glyph's characters). */
private fun targetAt(layout: TextLayoutResult, build: NoteMarkupBuild, position: Offset, pills: Boolean, todos: Boolean): Target? {
    if (pills) {
        build.mentions.forEach { d ->
            val r = pillRect(layout, d) ?: return@forEach
            if (r.inflate(2f).contains(position)) return Target.Pill(d)
        }
    }
    if (todos) {
        build.todos.forEach { t ->
            if (t.end > layout.layoutInput.text.length) return@forEach
            val box = layout.getBoundingBox(t.start)
            if (box.inflate(4f).contains(position)) return Target.Todo(t)
        }
    }
    return null
}

/** A drawn mention's pill in the text's coordinates (its slot; plain words when not drawn as a slot). */
private fun pillRect(layout: TextLayoutResult, d: DrawnMention): Rect? =
    layout.placeholderRects.getOrNull(d.ordinal) ?: run {
        if (d.end > layout.layoutInput.text.length || d.start >= d.end) return null
        val a = layout.getBoundingBox(d.start)
        val b = layout.getBoundingBox(d.end - 1)
        Rect(a.left, a.top, maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }

/**
 * A pill's width in ems of its own text: lead, cover, gap, name, tail, never wider than the line ([lineWidthPx]); a name
 * that would make it so is cut inside the pill (Android `mentionPillGeometry`).
 */
fun mentionPillWidthEm(fontPx: Float, nameWidthPx: Int, lineWidthPx: Int): Float {
    val chrome = fontPx * (PAD_START_EM + THUMB_EM + GAP_EM + PAD_END_EM)
    val natural = chrome + nameWidthPx + 1f
    val room = (lineWidthPx - 1).toFloat().coerceAtLeast(chrome + fontPx)
    return minOf(natural, room) / fontPx
}

private const val PAD_START_EM = 0.22f
private const val THUMB_EM = 1f
private const val GAP_EM = 0.3f
private const val PAD_END_EM = 0.45f
private const val PILL_HEIGHT_EM = 1.3f
private const val PILL_ALPHA = 0.14f
private const val PILL_HOVER_ALPHA = 0.24f

/**
 * The ascent (negative) and descent, in px, of the font a pill's slot sits in: what Skia's paragraph reads off the
 * slot's style (its first font, never a fallback) to centre a [PlaceholderVerticalAlign.TextCenter] slot on the line
 * (Android `SlotFontMetrics`). A Latin letter is drawn in that first font, so its line's metrics are the font's.
 */
internal data class SlotFontMetrics(val ascent: Float, val descent: Float) {
    /**
     * Where the line's baseline crosses a TextCenter slot [heightPx] tall, from the slot's top: Skia puts the slot's
     * middle on the font's, (ascent + descent) / 2 off the baseline, so its top at baseline + (ascent + descent − height) / 2.
     */
    fun baselineInSlot(heightPx: Int): Int = ((heightPx - ascent - descent) / 2f).roundToInt()
}

internal fun slotFontMetrics(measurer: TextMeasurer, style: TextStyle): SlotFontMetrics {
    val probe = measurer.measure(SLOT_METRICS_PROBE, style.copy(lineHeight = TextUnit.Unspecified), maxLines = 1, softWrap = false)
    // A font's leading splits evenly above and below its line, so it cancels out of ascent + descent.
    val baseline = probe.firstBaseline
    return SlotFontMetrics(ascent = -baseline, descent = probe.getLineBottom(0) - baseline)
}

private const val SLOT_METRICS_PROBE = "H" // i18n-allow: a font-metrics probe, never drawn

/**
 * Cover and name on the tinted pill (a shade deeper under the pointer); the name ends in an ellipsis when cut. The
 * cover is centred in the pill; the name is not: its baseline is put on the line's ([SlotFontMetrics.baselineInSlot]),
 * so it reads on one line with the words around it whatever font draws it (a Chinese name's fallback font is taller
 * than Google Sans Flex, and centring it dropped it below the line, YOI-150).
 */
@Composable
private fun MentionPill(d: DrawnMention, url: String?, tint: Color, nameStyle: TextStyle, metrics: SlotFontMetrics, lit: Boolean) {
    Layout(
        content = {
            MentionThumb(d.mention.kind, url, tint)
            BasicText(d.mention.title, style = nameStyle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        },
        modifier = Modifier.fillMaxSize().testTag(NoteMarkupTags.pill(d.ordinal)).clearAndSetSemantics {}
            .drawBehind { drawRoundRect(tint.copy(alpha = if (lit) PILL_HOVER_ALPHA else PILL_ALPHA), cornerRadius = CornerRadius(size.height / 2f)) },
    ) { measurables, constraints ->
        val fontPx = nameStyle.fontSize.toPx()
        val start = (fontPx * PAD_START_EM).roundToInt()
        val thumbPx = (fontPx * THUMB_EM).roundToInt()
        val gap = (fontPx * GAP_EM).roundToInt()
        val thumb = measurables[0].measure(Constraints.fixed(thumbPx, thumbPx))
        val nameLeft = start + thumb.width + gap
        // At its own height: a fallback font's line box may reach past the pill's edges (its glyphs stay inside).
        val name = measurables[1].measure(Constraints(maxWidth = (constraints.maxWidth - nameLeft).coerceAtLeast(0)))
        val height = constraints.maxHeight
        layout(constraints.maxWidth, height) {
            thumb.place(start, (height - thumb.height) / 2)
            name.place(nameLeft, metrics.baselineInSlot(height) - name[FirstBaseline])
        }
    }
}

/** A mention's cover (an artist's round), or its kind's symbol on the pill's tint while there is none. */
@Composable
private fun MentionThumb(kind: MentionKind, url: String?, tint: Color, modifier: Modifier = Modifier) {
    val shape = if (kind == MentionKind.Artist) CircleShape else RoundedCornerShape(percent = 24)
    if (url != null) {
        CoverImage(url, modifier, shape, requestSize = 48.dp, fallbackIcon = kind.symbol())
    } else {
        Box(modifier.clip(shape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(kind.symbol(), null, Modifier.fillMaxSize(0.72f), tint = tint)
        }
    }
}

/** The peek over a hovered pill: cover, name, its kind and artist, the account it is in when not this one, and "Open". */
@Composable
fun MentionPeekCard(mention: NoteMention, artworkUrl: String?, account: String?, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.testTag(NoteMarkupTags.PEEK).widthIn(max = 300.dp).clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(
            artworkUrl, Modifier.size(44.dp), if (mention.kind == MentionKind.Artist) CircleShape else RoundedCornerShape(8.dp),
            requestSize = 88.dp, fallbackIcon = mention.kind.symbol(),
        )
        Column(Modifier.padding(start = 10.dp)) {
            Text(mention.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val kind = stringResource(
                when (mention.kind) {
                    MentionKind.Track -> Res.string.filter_songs
                    MentionKind.Album -> Res.string.kind_album
                    MentionKind.Artist -> Res.string.kind_artist
                },
            )
            val second = listOfNotNull(if (mention.kind == MentionKind.Track) null else kind, mention.artist?.takeIf { it.isNotBlank() }).joinToString(" · ")
            if (second.isNotEmpty()) Text(second, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (account != null) {
                Text(
                    stringResource(Res.string.mention_in_account, account),
                    style = MaterialTheme.typography.labelSmall, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private class AboveOrBelow(val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left.coerceIn(4, (windowSize.width - popupContentSize.width - 4).coerceAtLeast(4))
        val up = anchorBounds.top - gap - popupContentSize.height
        return IntOffset(x, if (up >= 4) up else anchorBounds.bottom + gap)
    }
}
