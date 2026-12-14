package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.playlist_name_label
import com.gpo.yoin.desktop.res.playlist_rename_confirm
import com.gpo.yoin.desktop.res.playlist_rename_title
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

object RenameTags {
    const val SURFACE = "rename.popover"
    const val FIELD = "rename.field"
    const val CANCEL = "rename.cancel"
    const val CONFIRM = "rename.confirm"
}

/**
 * Rename playlist (Android's RenamePlaylistDialog as an anchored popover): under the page title (or where the menu was),
 * the cover and the Name field with the current name selected; Rename only when the trimmed name is non-empty and
 * changed. ↩ renames, Esc or a click outside cancels.
 */
@Composable
fun RenamePlaylistPopover(app: YoinApp, p: Popover.RenamePlaylist, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val original = p.playlist.title
    var value by remember(p) { mutableStateOf(TextFieldValue(original, TextRange(0, original.length))) }
    val trimmed = value.text.trim()
    val canRename = trimmed.isNotEmpty() && trimmed != original
    val focus = remember { FocusRequester() }
    fun cancel() {
        if (app.popover == p) app.popover = null
    }
    fun rename() {
        if (!canRename) return
        cancel()
        app.renamePlaylist(p.playlist, trimmed)
    }
    KeyLayerEffect(app, enabled = visible) { k ->
        when (k.key) {
            PopKey.ESCAPE -> { cancel(); true }
            PopKey.ENTER, PopKey.CMD_ENTER -> { rename(); true }
            else -> false
        }
    }
    LaunchedEffect(p) {
        // After the menu that opened it has handed focus back.
        delay(60)
        runCatching { focus.requestFocus() }
    }
    AnchoredSurface(
        anchor = anchor, side = PopSide.BELOW, visible = visible, align = PopAlign.START,
        onGone = { app.typing = false; onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 340.dp,
        onOutside = { cancel() },
        modifier = Modifier.testTag(RenameTags.SURFACE),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverImage(p.playlist.coverUrl, Modifier.size(40.dp), YoinArtworkShapes.Thumb, requestSize = 80.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(stringResource(Res.string.playlist_rename_title), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface)
                    Text(original, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(stringResource(Res.string.playlist_name_label), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            var focused by remember { mutableStateOf(false) }
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(YoinShapeTokens.Medium).background(c.surfaceContainerHighest)
                    .then(if (focused) Modifier.border(2.dp, c.primary, YoinShapeTokens.Medium) else Modifier)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value, { value = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                    cursorBrush = SolidColor(c.primary),
                    modifier = Modifier.fillMaxWidth().testTag(RenameTags.FIELD).focusRequester(focus)
                        .onFocusChanged { focused = it.isFocused; app.typing = it.isFocused },
                )
            }
            Row(Modifier.padding(top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                PopFilledButton(stringResource(Res.string.dialog_cancel), Modifier.testTag(RenameTags.CANCEL), container = c.secondaryContainer, content = c.onSecondaryContainer) { cancel() }
                PopFilledButton(
                    stringResource(Res.string.playlist_rename_confirm), Modifier.testTag(RenameTags.CONFIRM),
                    container = if (canRename) c.primary else c.onSurface.copy(alpha = 0.12f),
                    content = if (canRename) c.onPrimary else c.onSurface.copy(alpha = 0.38f),
                ) { rename() }
            }
        }
    }
}
