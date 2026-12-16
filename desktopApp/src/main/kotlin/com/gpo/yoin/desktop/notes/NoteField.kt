package com.gpo.yoin.desktop.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.ported.component.NoteEditorDisplay
import com.gpo.yoin.desktop.ported.component.NoteEditorTransformation
import com.gpo.yoin.desktop.ported.component.NoteInk
import com.gpo.yoin.desktop.ported.component.reconcileNoteEdit
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.note_tool_bold
import com.gpo.yoin.desktop.res.note_tool_bullet
import com.gpo.yoin.desktop.res.note_tool_checklist
import com.gpo.yoin.desktop.res.note_tool_heading
import com.gpo.yoin.desktop.res.note_tool_italic
import com.gpo.yoin.desktop.res.note_tool_mention
import com.gpo.yoin.desktop.shell.Tip
import com.gpo.yoin.shared.notes.MentionTrigger
import com.gpo.yoin.shared.notes.NoteEdit
import com.gpo.yoin.shared.notes.NoteEditorText
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.notes.NoteTool
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

/*
 * The note field on the desktop (Android's NoteEditor, YOI-94): the stored text with its mentions as "@Title" chips the
 * caret steps over (NoteEditorTransformation), every edit through :shared NoteEditorText's rules (a mention is atomic,
 * Enter continues a list, `[] ` makes a to-do), and an `@` that starts a word opening the @ picker under it. The
 * formatting bar (NoteFormatBar) applies :shared NoteTool to the selection, as the phone's row above the keyboard.
 */

/** What one note field holds: its text and selection, and the `@` the picker was closed on (Esc) so it stays shut. */
@Stable
class NoteFieldState(initial: String) {
    var value by mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
        private set

    /** The `@` (its offset) whose picker Esc closed: typing on after it doesn't reopen it; another `@` does. */
    private var dismissedAt by mutableStateOf<Int?>(null)

    val text: String get() = value.text

    /** The `@` the caret is typing after, unless its picker was closed (Esc) or text is selected. */
    val trigger: MentionTrigger?
        get() {
            if (!value.selection.collapsed) return null
            val t = NoteEditorText.trigger(value.text, value.selection.end, value.composition?.let { it.start until it.end }) ?: return null
            return t.takeIf { it.start != dismissedAt }
        }

    /** The field's edit, through :shared's rules. */
    fun onEdit(new: TextFieldValue) {
        value = reconcileNoteEdit(value, new)
        if (NoteEditorText.trigger(value.text, value.selection.end) == null) dismissedAt = null
    }

    /** [mention] in place of the `@` being typed (or at the selection). */
    fun insert(mention: NoteMention) {
        set(NoteEditorText.insertMention(value.text, value.selection.start, value.selection.end, trigger, mention))
        dismissedAt = null
    }

    /** Esc on the picker: the `@` stays as typed and its picker shut. */
    fun dismissPicker() {
        dismissedAt = trigger?.start
    }

    /** The formatting bar's [tool] on the selection (Mention types an `@`, which opens the picker). */
    fun apply(tool: NoteTool) {
        set(NoteEditorText.apply(tool, value.text, value.selection.start, value.selection.end))
        if (tool == NoteTool.Mention) dismissedAt = null
    }

    /** The tools the caret / selection sits in (the bar's pressed state). */
    val activeTools: Set<NoteTool>
        get() = NoteEditorText.inlineAt(value.text, value.selection.start, value.selection.end) +
            listOfNotNull(NoteEditorText.blockAt(value.text, value.selection.start))

    /** Replaces the whole text (a saved composer empties itself), caret at the end. */
    fun setText(text: String) {
        value = TextFieldValue(text, TextRange(text.length))
        dismissedAt = null
    }

    private fun set(edit: NoteEdit) {
        value = TextFieldValue(edit.text, TextRange(edit.selectionStart, edit.selectionEnd))
    }
}

object NoteFieldTags {
    const val BAR = "note.tools"
    fun tool(t: NoteTool) = "note.tool.${t.name}"
}

/**
 * A note field: [state]'s text drawn through the note display ([ink] for mention chips and list glyphs, [quiet] for
 * Markdown's delimiters) and, while it has focus and an `@` is being typed, the window's @ picker under that `@`
 * (the window's [NoteMentions.picker], through [LocalNoteMentions]). [modifier] goes on the text field itself (focus requester, key handlers, tags).
 */
@Composable
fun NoteField(
    state: NoteFieldState,
    textStyle: TextStyle,
    ink: NoteInk,
    quiet: Color,
    cursor: Color,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    onFocus: (Boolean) -> Unit = {},
) {
    val transformation = remember(ink, quiet) { NoteEditorTransformation(ink, quiet) }
    var focused by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val picker = LocalNoteMentions.current?.picker
    val trigger = if (focused) state.trigger else null
    val anchor = remember(trigger?.start, layout, coords, state.text) { trigger?.let { caretAnchor(state.text, it.start, layout, coords) } }
    val latestState by rememberUpdatedState(state)
    LaunchedEffect(trigger, anchor, picker) {
        if (picker == null) return@LaunchedEffect
        if (trigger == null || anchor == null) {
            picker.hide(latestState)
        } else {
            picker.show(
                PickerSession(
                    owner = latestState,
                    anchor = anchor,
                    query = trigger.query,
                    onPick = { latestState.insert(it) },
                    onDismiss = { latestState.dismissPicker() },
                ),
            )
        }
    }
    DisposableEffect(state, picker) { onDispose { picker?.hide(state) } }
    BasicTextField(
        state.value,
        { state.onEdit(it) },
        textStyle = textStyle,
        cursorBrush = SolidColor(cursor),
        visualTransformation = transformation,
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions.Default,
        onTextLayout = { layout = it },
        modifier = modifier
            .onGloballyPositioned { coords = it }
            .onFocusChanged {
                focused = it.isFocused
                onFocus(it.isFocused)
            },
    )
}

/** The `@` at stored offset [at] as a window rect (the picker drops from under it). */
private fun caretAnchor(text: String, at: Int, layout: TextLayoutResult?, coords: LayoutCoordinates?): Rect? {
    if (layout == null || coords == null || !coords.isAttached) return null
    val shown = NoteEditorDisplay.of(text).toDisplay(at).coerceIn(0, layout.layoutInput.text.length)
    val r = layout.getCursorRect(shown)
    val topLeft = coords.localToRoot(Offset(r.left, r.top))
    return Rect(topLeft.x, topLeft.y, topLeft.x + 1f, topLeft.y + r.height)
}

/**
 * The formatting bar (Android NoteFormatToolbar, in its order): Mention, Bold, Italic, Heading, List, To-do. A press
 * applies the tool to [state]'s selection and leaves the focus in the field ([focus] is asked again in case it left);
 * the tools the caret sits in read pressed. Each names itself on hover.
 */
@Composable
fun NoteFormatBar(state: NoteFieldState, ink: Color, focus: FocusRequester?, modifier: Modifier = Modifier) {
    val active = state.activeTools
    Row(modifier.testTag(NoteFieldTags.BAR), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        NoteTool.entries.sortedBy { TOOL_ORDER.indexOf(it) }.forEach { tool ->
            ToolButton(tool, tool in active, ink) {
                state.apply(tool)
                runCatching { focus?.requestFocus() }
            }
        }
    }
}

private val TOOL_ORDER = listOf(NoteTool.Mention, NoteTool.Bold, NoteTool.Italic, NoteTool.Heading, NoteTool.Bullet, NoteTool.Checklist)

@Composable
private fun ToolButton(tool: NoteTool, on: Boolean, ink: Color, onClick: () -> Unit) {
    val label = stringResource(
        when (tool) {
            NoteTool.Mention -> Res.string.note_tool_mention
            NoteTool.Bold -> Res.string.note_tool_bold
            NoteTool.Italic -> Res.string.note_tool_italic
            NoteTool.Heading -> Res.string.note_tool_heading
            NoteTool.Bullet -> Res.string.note_tool_bullet
            NoteTool.Checklist -> Res.string.note_tool_checklist
        },
    )
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val latest by rememberUpdatedState(onClick)
    // Below the bar: above, it would cover the words being written.
    Tip(label) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))
                .background(ink.copy(alpha = if (on) 0.16f else if (hovered) 0.08f else 0f))
                .hoverable(source).pointerHoverIcon(PointerIcon.Hand)
                .testTag(NoteFieldTags.tool(tool))
                // On press, without taking the focus from the field (its selection is what the tool works on).
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent()
                            val down = e.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                            down.consume()
                            latest()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when (tool) {
                NoteTool.Mention -> Icon(YoinSymbols.At, label, Modifier.size(16.dp), tint = ink)
                NoteTool.Checklist -> Icon(YoinSymbols.CheckBox, label, Modifier.size(16.dp), tint = ink)
                else -> Text(
                    when (tool) {
                        NoteTool.Bold -> "B"
                        NoteTool.Italic -> "I"
                        NoteTool.Heading -> "H"
                        else -> "•"
                    },
                    color = ink,
                    fontSize = 14.sp,
                    fontWeight = if (tool == NoteTool.Bold || tool == NoteTool.Heading) FontWeight.Bold else FontWeight.Medium,
                    fontStyle = if (tool == NoteTool.Italic) FontStyle.Italic else FontStyle.Normal,
                )
            }
        }
    }
}
