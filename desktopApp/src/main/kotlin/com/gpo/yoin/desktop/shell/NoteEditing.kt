package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.NotePlace
import com.gpo.yoin.desktop.app.NoteRef
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.ported.component.NoteEditorTransformation
import com.gpo.yoin.desktop.ported.component.NoteInk
import com.gpo.yoin.desktop.ported.component.formatTrackDuration
import com.gpo.yoin.desktop.ported.component.reconcileNoteEdit
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.note_align
import com.gpo.yoin.desktop.res.note_align_to
import com.gpo.yoin.desktop.res.note_cancel
import com.gpo.yoin.desktop.res.note_delete
import com.gpo.yoin.desktop.res.note_done
import com.gpo.yoin.desktop.res.note_edit
import com.gpo.yoin.desktop.res.note_hint
import com.gpo.yoin.desktop.res.note_hint_at
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** The note card's colours (Android `NoteEditCardColors`): the paper, its words, the mark (moment, mentions), Done's ink. */
data class NoteEditColors(val paper: Color, val onPaper: Color, val mark: Color, val ink: Color, val onInk: Color)

/** The listener's paper from the theme: primaryContainer, its ink primary (Android `noteEditCardColors`). */
@Composable
fun noteEditColors(): NoteEditColors {
    val s = MaterialTheme.colorScheme
    // Done in the paper's own ink (onPrimaryContainer), so it reads on the paper in light and dark alike.
    return NoteEditColors(s.primaryContainer, s.onPrimaryContainer, s.onPrimaryContainer, s.onPrimaryContainer, s.primaryContainer)
}

object NoteEditTags {
    const val CARD = "note.edit"
    const val FIELD = "note.edit.field"
    const val DONE = "note.edit.done"
    const val DELETE = "note.edit.delete"
    const val ALIGN = "note.edit.align"
    const val CANCEL = "note.edit.cancel"
    fun row(id: String) = "note.row.$id"
    fun more(id: String) = "note.more.$id"
}

/**
 * One note open for editing — Android's `NoteEditCard`, the app's one note menu: the moment, the words in the note
 * field (mentions as "@Title" chips kept whole, list / to-do / heading shortcuts), a rule, then Delete (Cancel for a
 * new note), Align to now with the second it would move to (only where a playhead exists, [nowMs]) and Done.
 * ⌘↩ is Done; Esc puts it away unchanged (Android's card has no Cancel either: a back / swipe dismisses it). An emptied note saved with Done is the host's delete (with Undo).
 */
@Composable
fun NoteEditCard(
    initial: String,
    positionMs: Long?,
    colors: NoteEditColors,
    canDelete: Boolean,
    onDelete: () -> Unit,
    onDone: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    nowMs: (() -> Long)? = null,
    onAlignToNow: ((text: String, atMs: Long) -> Unit)? = null,
    onTyping: (Boolean) -> Unit = {},
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val at = positionMs?.let { formatTrackDuration(it) }
    val transformation = remember(colors) { NoteEditorTransformation(NoteInk(colors.mark), colors.onPaper.copy(alpha = 0.45f)) }
    Column(
        modifier.fillMaxWidth().testTag(NoteEditTags.CARD).clip(RoundedCornerShape(16.dp)).background(colors.paper)
            .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
    ) {
        if (at != null) {
            Text(at, style = MaterialTheme.typography.labelMedium.withTabularFigures().copy(fontWeight = FontWeight.SemiBold), color = colors.mark)
        }
        Box(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            if (value.text.isEmpty()) {
                Text(
                    hint ?: (at?.let { stringResource(Res.string.note_hint_at, it) } ?: stringResource(Res.string.note_hint)),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onPaper.copy(alpha = 0.55f),
                )
            }
            BasicTextField(
                value,
                { value = reconcileNoteEdit(value, it) },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onPaper),
                cursorBrush = SolidColor(colors.mark),
                visualTransformation = transformation,
                modifier = Modifier.fillMaxWidth().heightIn(min = 22.dp).testTag(NoteEditTags.FIELD).focusRequester(focus)
                    .onFocusChanged { onTyping(it.isFocused) }
                    .onPreviewKeyEvent { e ->
                        when {
                            e.type == KeyEventType.KeyDown && e.key == Key.Enter && (if (com.gpo.yoin.desktop.DesktopOs.isMac) e.isMetaPressed else e.isCtrlPressed) -> { onDone(value.text); true }
                            e.type == KeyEventType.KeyDown && e.key == Key.Escape -> { onCancel(); true }
                            else -> false
                        }
                    },
            )
        }
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(2.dp).background(colors.mark.copy(alpha = 0.6f)))
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canDelete) {
                NoteEditButton(stringResource(Res.string.note_delete), YoinSymbols.Delete, colors.onPaper.copy(alpha = 0.08f), lerpTo(MaterialTheme.colorScheme.error, colors.onPaper, 0.35f), NoteEditTags.DELETE, onDelete)
            } else {
                NoteEditButton(stringResource(Res.string.note_cancel), null, Color.Transparent, colors.onPaper, NoteEditTags.CANCEL, onCancel)
            }
            if (nowMs != null && onAlignToNow != null) {
                AlignToNow(nowMs, colors) { atMs -> onAlignToNow(value.text, atMs) }
            }
            Spacer(Modifier.weight(1f))
            Tip(stringResource(Res.string.note_done), "$CMD $RETURN_KEY", above = true) {
                NoteEditButton(stringResource(Res.string.note_done), null, colors.ink, colors.onInk, NoteEditTags.DONE) { onDone(value.text) }
            }
        }
    }
}

/** "Align to now" and the second it would file the note at, read twice a second (tabular digits). */
@Composable
private fun AlignToNow(nowMs: () -> Long, colors: NoteEditColors, onClick: (Long) -> Unit) {
    val latest by rememberUpdatedState(nowMs)
    var seconds by remember { mutableLongStateOf(latest() / 1_000L) }
    LaunchedEffect(Unit) {
        while (true) {
            seconds = latest() / 1_000L
            delay(500)
        }
    }
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val container = colors.onPaper.copy(alpha = if (hovered) 0.14f else 0.08f)
    // The panel is narrow: the second it would move to says it, "Align to now" is the tooltip (Android shows both).
    Tip(stringResource(Res.string.note_align), above = true) {
        Row(
            Modifier.height(34.dp).clip(YoinShapeTokens.Full).background(container).hoverable(source)
                .pointerHoverIcon(PointerIcon.Hand).clickable(source, null) { onClick(seconds * 1_000L) }
                .testTag(NoteEditTags.ALIGN).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(YoinSymbols.History, stringResource(Res.string.note_align), Modifier.size(16.dp), tint = colors.onPaper)
            Spacer(Modifier.width(6.dp))
            Text(formatTrackDuration(seconds * 1_000L), style = MaterialTheme.typography.labelLarge.withTabularFigures(), color = colors.onPaper, maxLines = 1)
        }
    }
}

@Composable
private fun NoteEditButton(label: String, icon: ImageVector?, container: Color, content: Color, tag: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        Modifier.height(34.dp).clip(YoinShapeTokens.Full).background(if (hovered) lerpTo(container, content, 0.1f) else container)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick).testTag(tag)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = content)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

/** The note menu's words, read once in composition (menus are built in pointer handlers). */
class NoteMenuLabels(val edit: String, val delete: String, val alignTo: (String) -> String)

@Composable
fun noteMenuLabels(): NoteMenuLabels {
    val edit = stringResource(Res.string.note_edit)
    val delete = stringResource(Res.string.note_delete)
    val alignPattern = stringResource(Res.string.note_align_to, "\u0000")
    return NoteMenuLabels(edit, delete) { at -> alignPattern.replace("\u0000", at) }
}

/**
 * A note's menu (right-click, or its ⋯ key): Edit (the note card in place), Align to now (a song note whose song is
 * playing: re-filed at the playhead's second, words kept), and Delete alone in the destructive group (Undo in the
 * toast, as Android).
 */
fun noteMenu(app: YoinApp, l: NoteMenuLabels, at: Offset, ref: NoteRef, note: Note, playingHere: Boolean, place: NotePlace = NotePlace.PANEL): MenuSpec {
    val align = if (!ref.album && playingHere) {
        MenuAction(YoinSymbols.History, l.alignTo(formatTrackDuration(app.positionNow() / 1_000L * 1_000L))) { app.alignNoteToNow(ref) }
    } else {
        null
    }
    return MenuSpec(
        at,
        header = null,
        groups = listOf(
            listOfNotNull(MenuAction(YoinSymbols.Edit, l.edit, RETURN_KEY) { app.startEditing(ref, place) }, align),
            listOf(MenuAction(YoinSymbols.Delete, l.delete, destructive = true) { app.deleteNote(ref) }),
        ),
        target = "note:" + ref.id,
    )
}
