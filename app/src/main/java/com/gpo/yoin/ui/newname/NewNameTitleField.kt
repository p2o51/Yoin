package com.gpo.yoin.ui.newname

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign

/**
 * The name, typed straight onto the page: no box, no label, only the cursor (YOI-146 A / B / C). [placeholder]
 * stands where the name will be while it is empty, in the page's faint ink, and is the surface's only title.
 * A long name wraps (up to [maxLines]); Enter, the keyboard's Done, is [onDone].
 */
@Composable
internal fun NewNameTitleField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,
    maxLines: Int = 3,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val shown = style.copy(color = scheme.onSurface, textAlign = textAlign)
    BasicTextField(
        value = value,
        // A line break never goes into a name (a paste); Enter is caught below.
        onValueChange = { typed -> onValueChange(typed.replace('\n', ' ')) },
        enabled = enabled,
        textStyle = shown,
        cursorBrush = SolidColor(scheme.primary),
        singleLine = maxLines == 1,
        maxLines = maxLines,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        // A hardware Enter is Done too. Both its edges are used up here and Done runs on the release, so the
        // release can't land on the page under a sheet that has just closed (Library opens search on Enter).
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyUp) onDone()
            true
        },
        decorationBox = { inner ->
            // The typed line sits where the placeholder does (centred on C's page).
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = if (textAlign == TextAlign.Center) Alignment.TopCenter else Alignment.TopStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = shown,
                        color = scheme.onSurfaceVariant.copy(alpha = PlaceholderAlpha),
                        maxLines = maxLines,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                inner()
            }
        },
    )
}

private const val PlaceholderAlpha = 0.55f

/** The placeholder / title of a new [kind]: 新建播放列表 / 新建 Blend. */
internal val NewNameKind.titleRes: Int
    get() = when (this) {
        NewNameKind.Playlist -> com.gpo.yoin.R.string.library_playlist_dialog_title
        NewNameKind.Blend -> com.gpo.yoin.R.string.blend_create_title
    }

/** Its create button's word (创建 both). */
internal val NewNameKind.createRes: Int
    get() = when (this) {
        NewNameKind.Playlist -> com.gpo.yoin.R.string.library_playlist_create
        NewNameKind.Blend -> com.gpo.yoin.R.string.blend_create_confirm
    }
