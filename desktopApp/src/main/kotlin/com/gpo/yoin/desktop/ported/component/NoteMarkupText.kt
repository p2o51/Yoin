/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/notes/editor/NoteEditorDisplay.kt (the editor's display: a mention
 * link reads as one "@Title" chip, list / to-do markers as glyphs; chipText) and ui/component/NoteMarkupText.kt
 * (a note drawn read-only), Android. Changes: a VisualTransformation instead of an OutputTransformation (the desktop
 * field is a TextFieldValue BasicTextField); read-only notes are an AnnotatedString, mentions not tappable yet.
 */
package com.gpo.yoin.desktop.ported.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import com.gpo.yoin.shared.notes.InlineRange
import com.gpo.yoin.shared.notes.NoteBlock
import com.gpo.yoin.shared.notes.NoteEditorText
import com.gpo.yoin.shared.notes.NoteInline
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention

/** The ink a note's mentions are drawn in: [mark] for the "@Title" words, [chip] behind them. */
data class NoteInk(val mark: Color, val chip: Color = mark.copy(alpha = 0.14f))

/**
 * A stored note as it reads (Android `NoteMarkupText`): mentions as "@Title" chips, `**bold**`, `_italic_`, headings,
 * "•" bullets and "☐" / "☑" to-dos, without the Markdown delimiters. The stored text itself is never changed.
 */
fun noteText(text: String, ink: NoteInk): AnnotatedString {
    if (!NoteMarkup.hasMentions(text) && text.none { it in "*_#-•[" }) return AnnotatedString(text)
    val doc = NoteMarkup.parse(text)
    return buildAnnotatedString {
        doc.blocks.forEachIndexed { i, block ->
            if (i > 0) append('\n')
            when (block) {
                is NoteBlock.Paragraph -> inlines(block.inlines, ink)
                is NoteBlock.Heading -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (1.0 + 0.12 * (4 - block.level)).em)) { inlines(block.inlines, ink) }
                is NoteBlock.Bullet -> {
                    append(NoteEditorDisplay.BULLET)
                    inlines(block.inlines, ink)
                }
                is NoteBlock.Checklist -> {
                    append(if (block.checked) NoteEditorDisplay.DONE else NoteEditorDisplay.TODO)
                    if (block.checked) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { inlines(block.inlines, ink) }
                    } else {
                        inlines(block.inlines, ink)
                    }
                }
            }
        }
    }
}

private fun AnnotatedString.Builder.inlines(nodes: List<NoteInline>, ink: NoteInk) {
    nodes.forEach { node ->
        when (node) {
            is NoteInline.Text -> append(node.text)
            is NoteInline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inlines(node.children, ink) }
            is NoteInline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { inlines(node.children, ink) }
            is NoteInline.Mention -> withStyle(chipStyle(ink)) { append(chipText(node.mention.title)) }
        }
    }
}

private fun chipStyle(ink: NoteInk) = SpanStyle(color = ink.mark, background = ink.chip, fontWeight = FontWeight.Medium)

/**
 * How the editor shows the stored text (Android `NoteEditorDisplay`): each mention link reads as one "@Title" chip, a
 * list marker as "•", a to-do's as "☐" / "☑"; Markdown delimiters stay (quietly) and their words are styled.
 */
data class NoteEditorDisplay(val replacements: List<Replacement>, val styles: List<StyledRange>) {
    /** Stored [start]..[end] shown as [shown]. */
    data class Replacement(val start: Int, val end: Int, val shown: String)

    /** A style over shown text [start]..[end]. */
    data class StyledRange(val kind: Kind, val start: Int, val end: Int, val mention: NoteMention? = null)

    enum class Kind { Chip, Bold, Italic, Heading, Marker, ListGlyph, DoneLine }

    /** A stored offset as a shown one (an offset inside a replacement goes to its end). */
    fun toDisplay(offset: Int): Int {
        var shift = 0
        for (r in replacements) {
            if (offset <= r.start) break
            if (offset < r.end) return r.start + shift + r.shown.length
            shift += r.shown.length - (r.end - r.start)
        }
        return offset + shift
    }

    /** A shown offset as a stored one (an offset inside a chip or glyph goes past what it stands for). */
    fun toStored(offset: Int): Int {
        var shift = 0
        for (r in replacements) {
            val shownStart = r.start + shift
            if (offset <= shownStart) break
            if (offset < shownStart + r.shown.length) return r.end
            shift += r.shown.length - (r.end - r.start)
        }
        return offset - shift
    }

    /** The stored [text] as shown, styled. */
    fun shown(text: String, ink: NoteInk, quiet: Color): AnnotatedString = buildAnnotatedString {
        var at = 0
        for (r in replacements) {
            append(text, at, r.start)
            append(r.shown)
            at = r.end
        }
        append(text, at, text.length)
        styles.forEach { s ->
            val style = when (s.kind) {
                Kind.Chip -> chipStyle(ink)
                Kind.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
                Kind.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
                Kind.Heading -> SpanStyle(fontWeight = FontWeight.Bold)
                Kind.Marker -> SpanStyle(color = quiet)
                Kind.ListGlyph -> SpanStyle(color = ink.mark)
                Kind.DoneLine -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            }
            addStyle(style, s.start, s.end)
        }
    }

    private fun toDisplayStart(offset: Int): Int {
        var shift = 0
        for (r in replacements) {
            if (offset <= r.start) break
            if (offset < r.end) return r.start + shift
            shift += r.shown.length - (r.end - r.start)
        }
        return offset + shift
    }

    companion object {
        const val BULLET = "• "
        const val TODO = "☐ "
        const val DONE = "☑ "

        fun of(text: String): NoteEditorDisplay {
            val replacements = ArrayList<Replacement>()
            val stored = ArrayList<StyledRange>()
            NoteMarkup.layout(text).forEach { line ->
                when (val block = line.block) {
                    is NoteBlock.Bullet -> {
                        replacements += Replacement(line.start, line.contentStart, BULLET)
                        stored += StyledRange(Kind.ListGlyph, line.start, line.contentStart)
                    }
                    is NoteBlock.Checklist -> {
                        replacements += Replacement(line.start, line.contentStart, if (block.checked) DONE else TODO)
                        stored += StyledRange(Kind.ListGlyph, line.start, line.contentStart)
                        if (block.checked) stored += StyledRange(Kind.DoneLine, line.contentStart, line.end)
                    }
                    is NoteBlock.Heading -> {
                        stored += StyledRange(Kind.Marker, line.start, line.contentStart)
                        stored += StyledRange(Kind.Heading, line.contentStart, line.end)
                    }
                    is NoteBlock.Paragraph -> Unit
                }
                line.inlines.forEach { range ->
                    when (range.kind) {
                        InlineRange.Kind.Mention -> {
                            val mention = NoteMarkup.mentions(text.substring(range.start, range.end)).firstOrNull()
                            if (mention != null) {
                                replacements += Replacement(range.start, range.end, chipText(mention.title))
                                stored += StyledRange(Kind.Chip, range.start, range.end, mention)
                            }
                        }
                        InlineRange.Kind.Bold, InlineRange.Kind.Italic -> {
                            val kind = if (range.kind == InlineRange.Kind.Bold) Kind.Bold else Kind.Italic
                            stored += StyledRange(Kind.Marker, range.start, range.innerStart)
                            stored += StyledRange(kind, range.innerStart, range.innerEnd)
                            stored += StyledRange(Kind.Marker, range.innerEnd, range.end)
                        }
                    }
                }
            }
            replacements.sortBy { it.start }
            val shell = NoteEditorDisplay(replacements, emptyList())
            val styles = stored.mapNotNull { range ->
                val start = shell.toDisplayStart(range.start)
                val end = shell.toDisplay(range.end)
                if (end > start) range.copy(start = start, end = end) else null
            }
            return NoteEditorDisplay(replacements, styles)
        }
    }
}

/**
 * The note field's look: the stored text (Markdown, mention links) shown through [NoteEditorDisplay], so a mention
 * is one chip the caret steps over and the link itself never shows (or gets typed into).
 */
class NoteEditorTransformation(private val ink: NoteInk, private val quiet: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val display = NoteEditorDisplay.of(text.text)
        if (display.replacements.isEmpty() && display.styles.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val shown = display.shown(text.text, ink, quiet)
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = display.toDisplay(offset).coerceIn(0, shown.length)
            override fun transformedToOriginal(offset: Int) = display.toStored(offset).coerceIn(0, text.length)
        }
        return TransformedText(shown, mapping)
    }

    override fun equals(other: Any?) = other is NoteEditorTransformation && other.ink == ink && other.quiet == quiet
    override fun hashCode() = ink.hashCode() * 31 + quiet.hashCode()
}

/**
 * Every edit of the note field passes here (Android's editor rules, `:shared` [NoteEditorText.reconcile]): a mention
 * is atomic — an edit that takes part of one takes all of it, typing inside one lands after it — Enter continues a
 * list, and `[] ` / `＃` shortcuts make to-dos and headings. A selection change alone stands as it is.
 */
fun reconcileNoteEdit(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    if (old.text == new.text) return new
    val fixed = NoteEditorText.reconcile(old.text, new.text, new.selection.start, new.selection.end) ?: return new
    return TextFieldValue(fixed.text, TextRange(fixed.selectionStart, fixed.selectionEnd))
}

/**
 * A mention chip's shown words, "@Title", held together: spaces become no-break spaces and a word joiner sits between
 * every two characters, so a line breaks before or after the chip, never inside. Only the shown text.
 */
fun chipText(title: String): String = buildString {
    val shown = "@$title"
    shown.forEachIndexed { index, c ->
        if (index > 0 && joinsBefore(shown[index - 1], c)) append(WORD_JOINER)
        append(if (c == ' ') NO_BREAK_SPACE else c)
    }
}

private fun joinsBefore(prev: Char, c: Char): Boolean = !c.isLowSurrogate() &&
    Character.getType(c).toByte() !in COMBINING_TYPES &&
    c != ZERO_WIDTH_JOINER && prev != ZERO_WIDTH_JOINER && c !in '︀'..'️'

private val COMBINING_TYPES = setOf(Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK)
private const val ZERO_WIDTH_JOINER = '‍'
private const val WORD_JOINER = '⁠'
private const val NO_BREAK_SPACE = ' '
