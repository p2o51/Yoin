package com.gpo.yoin.ui.newname

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * The name, typed straight onto the sheet: no box, no label, only the cursor (YOI-146 A). [placeholder] stands
 * where the name will be while it is empty, in the sheet's faint ink, and is the sheet's only title. A long name
 * wraps (up to [maxLines]); Enter, the keyboard's Done, is [onDone].
 */
@Composable
internal fun NewNameTitleField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
) {
    val scheme = MaterialTheme.colorScheme
    val shown = style.copy(color = scheme.onSurface)
    // A name handed in (加入播放列表's search) is typed on from its end, not before its first letter.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    val current = if (field.text == value) field else TextFieldValue(value, TextRange(value.length))
    BasicTextField(
        value = current,
        // A line break never goes into a name (a paste); Enter is caught below.
        onValueChange = { typed ->
            val clean = typed.copy(text = typed.text.replace('\n', ' '))
            field = clean
            if (clean.text != value) onValueChange(clean.text)
        },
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
            // The typed line sits where the placeholder does.
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopStart) {
                if (value.isEmpty()) {
                    // The kind chosen above the field changes it (YOI-162): the two cross-fade in place.
                    AnimatedContent(
                        targetState = placeholder,
                        transitionSpec = {
                            YoinMotion.fadeIn(YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(YoinMotionRole.Standard) using null
                        },
                        label = "newNamePlaceholder",
                    ) { words ->
                        Text(
                            text = words,
                            style = shown,
                            color = scheme.onSurfaceVariant.copy(alpha = PlaceholderAlpha),
                            maxLines = maxLines,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                inner()
            }
        },
    )
}

private const val PlaceholderAlpha = 0.55f

/** The placeholder / title of a new [kind]: 新建播放列表 / 新建拼配. */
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
