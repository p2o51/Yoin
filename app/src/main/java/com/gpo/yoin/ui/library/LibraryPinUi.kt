@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole

/**
 * The [line] under a name in Library, behind a small filled pin while the item is [pinned] (YOI-162). The pin grows
 * in and out, the line sliding over for it.
 */
@Composable
internal fun LibraryPinnedLine(pinned: Boolean, modifier: Modifier = Modifier, line: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        AnimatedVisibility(
            visible = pinned,
            enter = YoinMotion.expandHorizontally(role = YoinMotionRole.Standard, expandFrom = Alignment.Start) +
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                YoinMotion.scaleIn(role = YoinMotionRole.Standard, initialScale = 0.4f),
            exit = YoinMotion.shrinkHorizontally(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Start) +
                YoinMotion.fadeOut(role = YoinMotionRole.Standard) +
                YoinMotion.scaleOut(role = YoinMotionRole.Standard, targetScale = 0.4f),
        ) {
            Icon(
                imageVector = YoinSymbols.PinFilled,
                contentDescription = stringResource(R.string.library_pinned),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 4.dp).size(14.dp).seamFade(),
            )
        }
        line()
    }
}

/** For an item with nothing under its name: a line of its own, naming the [kind] behind the pin, while [pinned]. */
@Composable
internal fun LibraryPinnedOnlyLine(pinned: Boolean, kind: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = pinned,
        enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard, expandFrom = Alignment.Top) +
            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Top) +
            YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        LibraryPinnedLine(pinned = true, line = kind)
    }
}

/**
 * 置顶 / 取消置顶 for the item listed under [key] ([LibraryItem.key], [LibraryPinKey]), in the account in use. What it
 * says is settled as the menu opens, and it acts once the menu is away ([EntityRow.afterClose]), so the item is seen
 * gliding to its place and the row never changes its words on the way out.
 */
@Composable
internal fun rememberLibraryPinRow(container: AppContainer, key: String): LibraryPinRow {
    val pinLabel = stringResource(R.string.library_menu_pin)
    val unpinLabel = stringResource(R.string.library_menu_unpin)
    return remember(container, key) {
        libraryPinRow(container.libraryPinStore, container.profileManager.activeProfileId.value, key, pinLabel, unpinLabel)
    }
}

internal fun libraryPinRow(
    store: LibraryPinStore,
    profileId: String?,
    key: String,
    pinLabel: String,
    unpinLabel: String,
): LibraryPinRow {
    val pinned = key in store.pins(profileId)
    return LibraryPinRow(
        pinned = pinned,
        row = EntityRow(if (pinned) unpinLabel else pinLabel, YoinSymbols.Pin, afterClose = true) {
            store.setPinned(profileId, key, pinned = !pinned)
        },
    )
}

internal class LibraryPinRow(val pinned: Boolean, val row: EntityRow)

/**
 * The items just pinned or unpinned, drawn over the ones they glide past on the way to their place. They stay lifted
 * until the next pin: at rest nothing overlaps.
 */
@Composable
internal fun rememberMovedPins(pins: LibraryPins): Set<String> {
    var shown by remember { mutableStateOf(pins) }
    var moved by remember { mutableStateOf(emptySet<String>()) }
    if (pins != shown) {
        moved = shown.keys.toSet().let { before -> (before - pins.keys.toSet()) + (pins.keys - before) }
        shown = pins
    }
    return moved
}

private class ShownPins(var pins: LibraryPins)

/**
 * A lazy list holds its place by its first item's key: pin or unpin that very item and the list would travel with it.
 * It keeps where it is instead ([holdPlace]), and the item leaves on its own.
 */
@Composable
internal fun KeepPlaceAsPinsMove(pins: LibraryPins, firstShownKey: () -> Any?, holdPlace: () -> Unit) {
    val shown = remember { ShownPins(pins) }
    SideEffect {
        val previous = shown.pins
        if (previous == pins) return@SideEffect
        shown.pins = pins
        val first = firstShownKey() as? String ?: return@SideEffect
        if ((first in previous) != (first in pins)) holdPlace()
    }
}
