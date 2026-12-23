@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.desktop

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.SelectionFillIcon
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/** What the title row shows and does. */
@Immutable
internal data class DesktopTitleRowState(
    val canGoBack: Boolean,
    val canGoForward: Boolean,
    val homeSelected: Boolean,
    val librarySelected: Boolean,
    val greeting: String?,
)

/**
 * The window's one title row (owner 2026-12-03, Spotify macOS): back and
 * forward at the start beside the window's own caption controls, Home,
 * Library and search centred on the window, and the greeting, Shortcuts,
 * Settings and the account at the end, before the window buttons — every
 * key on the caption bar's centre line. The search field narrows with the
 * window, down to a round key.
 *
 * [captionControls] is how much of each end the window's caption elements
 * take ([rememberCaptionControlInsets]).
 */
@Composable
internal fun DesktopTitleRow(
    state: DesktopTitleRowState,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onLibrary: () -> Unit,
    onSearch: () -> Unit,
    onShortcuts: () -> Unit,
    onSettings: () -> Unit,
    account: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    captionControls: PaddingValues = rememberCaptionControlInsets(),
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(captionControls)
            .padding(horizontal = DesktopShellMetrics.Gap),
    ) {
        val rowWidth = maxWidth
        val searchWidth = desktopSearchWidth(rowWidth)
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TitleKey(
                icon = YoinSymbols.ChevronLeft,
                label = stringResource(R.string.shortcut_back),
                enabled = state.canGoBack,
                onClick = onBack,
            )
            TitleKey(
                icon = YoinSymbols.ChevronRight,
                label = stringResource(R.string.desktop_forward),
                enabled = state.canGoForward,
                onClick = onForward,
            )
        }
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TitleKey(
                icon = YoinSymbols.Home,
                selectedIcon = YoinSymbols.HomeFilled,
                label = stringResource(R.string.cmp_bar_cd_home),
                selected = state.homeSelected,
                onClick = onHome,
            )
            TitleKey(
                icon = YoinSymbols.Library,
                selectedIcon = YoinSymbols.LibraryFilled,
                label = stringResource(R.string.cmp_bar_cd_library),
                selected = state.librarySelected,
                onClick = onLibrary,
            )
            if (searchWidth != null) {
                SearchField(width = searchWidth, onClick = onSearch)
            } else {
                TitleKey(icon = YoinSymbols.Search, label = stringResource(R.string.shortcut_search), onClick = onSearch)
            }
        }
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // The greeting steps aside first when the row runs out of room.
            if (state.greeting != null && rowWidth >= GreetingMinRowWidth) {
                Text(
                    text = state.greeting,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 200.dp)
                        .padding(end = 6.dp),
                )
            }
            TitleKey(
                icon = YoinSymbols.Keyboard,
                label = stringResource(R.string.home_tip_keyboard_shortcuts_title),
                onClick = onShortcuts,
            )
            TitleKey(
                icon = YoinSymbols.Settings,
                label = stringResource(R.string.shortcut_settings),
                onClick = onSettings,
            )
            Box(
                modifier = Modifier
                    .padding(start = 2.dp)
                    .captionInteractive(),
                contentAlignment = Alignment.Center,
            ) { account() }
        }
    }
}

/** One key. A destination's ([selectedIcon]) icon, container and ink turn together as it is [selected]. */
@Composable
private fun TitleKey(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
    selectedIcon: ImageVector? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val selection = if (selectedIcon == null) {
        0f
    } else {
        val shown by animateFloatAsState(
            targetValue = if (selected) 1f else 0f,
            animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
            label = "titleKeySelection",
        )
        shown.coerceIn(0f, 1f)
    }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(DesktopShellMetrics.ToolSize)
            .captionInteractive()
            .handPointer(enabled),
        colors = IconButtonDefaults.iconButtonColors(
            // Its own colour from the first frame, only thinner: Transparent is a black one.
            containerColor = scheme.secondaryContainer.copy(alpha = selection),
            contentColor = when (selection) {
                0f -> scheme.onSurface
                1f -> scheme.onSecondaryContainer
                else -> lerp(scheme.onSurface, scheme.onSecondaryContainer, selection)
            },
            disabledContentColor = scheme.onSurface.copy(alpha = 0.32f),
        ),
    ) {
        if (selectedIcon == null) {
            Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(22.dp))
        } else {
            SelectionFillIcon(
                outline = icon,
                filled = selectedIcon,
                progress = { selection },
                contentDescription = label,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** The search key as a field: opens Library search (Ctrl+K), where typing happens. */
@Composable
private fun SearchField(width: Dp, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val label = stringResource(R.string.desktop_search_placeholder)
    Row(
        modifier = Modifier
            .width(width)
            .height(DesktopShellMetrics.ToolSize)
            .captionInteractive()
            .clip(RoundedCornerShape(50))
            .background(lerp(scheme.surfaceContainerHigh, scheme.primary, 0.08f))
            .handPointer()
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = YoinSymbols.Search,
            contentDescription = null,
            tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        KeyCap("Ctrl")
        Spacer(Modifier.width(4.dp))
        KeyCap("K")
    }
}

@Composable
private fun KeyCap(text: String) {
    Box(
        modifier = Modifier
            .height(22.dp)
            .widthIn(min = 22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A key of the title row, which sits in the window's caption bar: on Android 15+ desktop windowing
 * the system takes every press in the caption (its buttons, or a drag of the window) unless the app
 * asks for that spot with a system gesture exclusion rect (developer.android.com, "Support desktop
 * windowing", Customizable header insets). Only the keys ask, so the empty stretches of the row still
 * drag the window. A no-op before Android 10 and where there is no caption.
 */
internal fun Modifier.captionInteractive(): Modifier = systemGestureExclusion()

/** Below this the title row drops the greeting. */
private val GreetingMinRowWidth = 1100.dp

/**
 * How much of the caption bar's two ends the window's own caption elements
 * take (the app chip at the start, the window buttons at the end), from
 * Android 15's caption bounding rects. Zero where there is no caption bar.
 * A framed window that reports no rects keeps room for three window buttons.
 */
@Composable
internal fun rememberCaptionControlInsets(): PaddingValues {
    val density = LocalDensity.current
    val captionTop = WindowInsets.captionBar.getTop(density)
    if (captionTop <= 0) return PaddingValues(0.dp)
    val view = LocalView.current
    val width = view.width
    return remember(captionTop, width, view) {
        val rects = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            view.rootWindowInsets?.getBoundingRects(android.view.WindowInsets.Type.captionBar()).orEmpty()
        } else {
            emptyList()
        }
        with(density) {
            if (rects.isEmpty()) {
                PaddingValues(end = CaptionButtonsFallback)
            } else {
                val start = rects.filter { it.centerX() < width / 2 }.maxOfOrNull { it.right } ?: 0
                val end = rects.filter { it.centerX() >= width / 2 }.minOfOrNull { it.left }?.let { width - it } ?: 0
                PaddingValues(start = start.toDp(), end = end.toDp())
            }
        }
    }
}

private val CaptionButtonsFallback = 140.dp
