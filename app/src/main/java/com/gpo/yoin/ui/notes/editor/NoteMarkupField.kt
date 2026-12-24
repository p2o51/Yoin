package com.gpo.yoin.ui.notes.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import com.gpo.yoin.ui.component.SheetPresence

/** The editor's span colours (the chip's tint follows the host's palette). */
data class NoteEditorColors(
    val text: Color,
    val chip: Color,
    val chipText: Color,
    val marker: Color,
)

@Composable
fun noteEditorColors(
    text: Color = MaterialTheme.colorScheme.onSurface,
    chip: Color = MaterialTheme.colorScheme.secondaryContainer,
    chipText: Color = MaterialTheme.colorScheme.onSecondaryContainer,
): NoteEditorColors = NoteEditorColors(text = text, chip = chip, chipText = chipText, marker = text.copy(alpha = 0.38f))

/**
 * The note editor's field: the stored text through [NoteEditorInputTransformation] (atomic mentions, list
 * continuation, shortcuts) and shown through [NoteEditorDisplay] (mention chips, list glyphs, styled
 * Markdown). Typing `@` (or the @ tool) opens [MentionPickerSheet], the Library search as a picker (YOI-94): any
 * words already typed after the `@` start its search, a pick replaces the `@` with the mention, and the field
 * takes the keyboard back with the caret after it. The host draws the frame; [decorator] wraps the inner field.
 */
@Composable
fun NoteMarkupField(
    state: NoteEditorState,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    colors: NoteEditorColors = noteEditorColors(),
    placeholder: String? = null,
    // The placeholder's colour; null: the text colour, quieter.
    placeholderColor: Color? = null,
    lineLimits: TextFieldLineLimits = TextFieldLineLimits.MultiLine(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    picker: MentionPickerSource = LocalMentionPicker.current,
    // False: no @ picker of its own (a Tips demo draws its rows in the phone).
    mentionPopup: Boolean = true,
    enabled: Boolean = true,
    // False: focused but not being written in (the write bar on its way back to a capsule).
    caret: Boolean = true,
) {
    // One transformation for the field's whole life: a new one (each frame of a colour spring — the Note
    // page's filled capsule opening) restarts the field's input session, hiding and re-showing the keyboard
    // as it rises. The colours are read through state, so a change restyles the words in place.
    val latestColors = rememberUpdatedState(colors)
    val output = remember { NoteEditorOutputTransformation { latestColors.value } }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val triggerAt = state.trigger?.start
    LaunchedEffect(state) {
        snapshotFlow { state.fieldState.text.toString() to state.fieldState.selection }.collect { state.syncDismissal() }
    }
    // An `@` typed in the focused field opens the picker (a note opened with an `@` at its end doesn't).
    LaunchedEffect(mentionPopup, triggerAt, focused) {
        if (mentionPopup && triggerAt != null && focused) state.openPicker()
    }
    // The picker is gone (not still sliding down: until then the keyboard is its window's): the field takes the
    // keyboard back, the caret where the pick (or the `@`) left it.
    var pickersGone by remember { mutableIntStateOf(0) }
    LaunchedEffect(pickersGone) { if (pickersGone > 0) runCatching { focus.requestFocus() } }

    BasicTextField(
        state = state.fieldState,
        enabled = enabled,
        modifier = modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused },
        textStyle = textStyle.copy(color = colors.text),
        cursorBrush = SolidColor(if (caret) MaterialTheme.colorScheme.primary else Color.Transparent),
        lineLimits = lineLimits,
        inputTransformation = state.inputTransformation,
        outputTransformation = output,
        onTextLayout = { result -> result()?.let(onTextLayout) },
        decorator = TextFieldDecorator { inner ->
            Box {
                if (placeholder != null && state.fieldState.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = textStyle,
                        color = placeholderColor ?: colors.text.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            }
        },
    )
    SheetPresence(mentionPopup && state.pickerOpen) {
        DisposableEffect(Unit) { onDispose { pickersGone++ } }
        MentionPickerSheet(
            // Read once, as the sheet opens: the words typed after the `@` so far.
            initialQuery = remember { state.query.orEmpty() },
            source = picker,
            onPick = state::insertMention,
            onDismiss = state::dismissPopup,
        )
    }
}

/** The stored text as the editor shows it: [NoteEditorDisplay]'s replacements and spans. */
internal class NoteEditorOutputTransformation(
    // Read on each pass (snapshot state), so the instance can stay the same while the colours change.
    private val colorsNow: () -> NoteEditorColors,
) : OutputTransformation {
    override fun TextFieldBuffer.transformOutput() {
        val colors = colorsNow()
        val display = NoteEditorDisplay.of(asCharSequence().toString())
        display.replacements.asReversed().forEach { replace(it.start, it.end, it.shown) }
        display.styles.forEach { range ->
            val style = when (range.kind) {
                NoteEditorDisplay.Kind.Chip -> SpanStyle(
                    color = colors.chipText,
                    background = colors.chip,
                    fontWeight = FontWeight.Medium,
                )
                NoteEditorDisplay.Kind.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
                NoteEditorDisplay.Kind.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
                NoteEditorDisplay.Kind.Heading -> SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.1.em)
                NoteEditorDisplay.Kind.Marker -> SpanStyle(color = colors.marker)
                NoteEditorDisplay.Kind.ListGlyph -> SpanStyle(color = colors.chipText, fontWeight = FontWeight.Bold)
                NoteEditorDisplay.Kind.DoneLine -> SpanStyle(color = colors.marker, textDecoration = TextDecoration.LineThrough)
            }
            try {
                addStyle(style, range.start.coerceIn(0, length), range.end.coerceIn(0, length))
            } catch (_: IllegalStateException) {
                // Styling unavailable here: the words still show, unstyled.
            } catch (_: IllegalArgumentException) {
                // A range the buffer no longer holds (a race with the IME): skip it.
            }
        }
    }
}
