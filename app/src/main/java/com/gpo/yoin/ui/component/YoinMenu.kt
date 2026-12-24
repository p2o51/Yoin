package com.gpo.yoin.ui.component

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties

/**
 * App-wide menus built on the Material Design 3 Expressive dropdown
 * architecture:
 *
 * - [DropdownMenuPopup] supplies the popup shell (positioning + dismiss).
 * - [DropdownMenuGroup] supplies the visible rounded container, container
 *   color, and tonal/shadow elevation, pulled from [MenuDefaults.groupShapes]
 *   and [MenuDefaults.groupStandardContainerColor] so we inherit whatever
 *   shape/color tokens the Expressive library defines for the current theme
 *   (see https://m3.material.io/components/menus/specs).
 * - [DropdownMenuItem] provides the row itself; typography, padding, and
 *   hover/pressed state layers come from the library.
 *
 * **Use [YoinDropdownMenu] + [YoinDropdownMenuItem] for every new menu.**
 * Never drop raw `DropdownMenu` into new code — the legacy flat-surface API
 * predates the group pattern and won't pick up the Expressive container
 * tokens.
 *
 * For menus with semantically distinct sections (e.g. destructive actions
 * split from primary actions), compose multiple [YoinDropdownMenuSection]s
 * inside a single [YoinDropdownMenu] so [MenuDefaults.groupShape] can shape
 * the leading / middle / trailing groups correctly.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    // Drop shadow under the menu container. Defaults to the Expressive token so
    // existing menus are unchanged; pass 0.dp for a flat (shadow-less) menu.
    shadowElevation: Dp = MenuDefaults.ShadowElevation,
    // Pass PopupProperties(focusable = false) for a menu opened beside a text field: a focusable popup
    // takes the window's focus and the keyboard goes down with it.
    properties: PopupProperties = PopupProperties(focusable = true),
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalYoinMenuHost.current
    if (host != null) {
        host.Menu(expanded, onDismissRequest, offset) {
            DropdownMenuGroup(
                shapes = MenuDefaults.groupShapes(),
                modifier = modifier,
                shadowElevation = shadowElevation,
            ) {
                content()
            }
        }
        return
    }
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(
            MenuAnchorPosition.Below,
            offset,
        ),
        properties = properties,
    ) {
        DropdownMenuGroup(
            shapes = MenuDefaults.groupShapes(),
            shadowElevation = shadowElevation,
        ) {
            content()
        }
    }
}

/**
 * Shows [YoinDropdownMenu]s inside the screen they belong to, where a window of their own would leave it: the
 * tips' demo phone, drawn scaled. Null everywhere in the app itself, whose menus are popups.
 */
internal interface YoinMenuHost {
    @Composable
    fun Menu(expanded: Boolean, onDismissRequest: () -> Unit, offset: DpOffset, menu: @Composable () -> Unit)
}

internal val LocalYoinMenuHost = staticCompositionLocalOf<YoinMenuHost?> { null }

/**
 * A visually distinct section inside a [YoinDropdownMenu] — useful when a
 * menu has separate buckets (e.g. editing vs destructive). The caller passes
 * its `index` and the total `count` of sections so the library picks the
 * correct leading / middle / trailing / standalone shape automatically.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinDropdownMenuSection(
    index: Int,
    count: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = index, count = count)) {
        content()
    }
}

@Composable
fun YoinDropdownMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    // Bigger / roomier items: pass a larger [textStyle] (font size) and/or a
    // larger [contentPadding] (row height + left/right room). Defaults match the
    // Expressive library, so existing menus are unchanged.
    textStyle: TextStyle? = null,
    contentPadding: PaddingValues = MenuDefaults.DropdownMenuItemContentPadding,
) {
    DropdownMenuItem(
        text = {
            if (textStyle != null) {
                Text(text = text, style = textStyle)
            } else {
                Text(text = text)
            }
        },
        onClick = onClick,
        modifier = modifier.handPointer(enabled = enabled),
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
        contentPadding = contentPadding,
    )
}
