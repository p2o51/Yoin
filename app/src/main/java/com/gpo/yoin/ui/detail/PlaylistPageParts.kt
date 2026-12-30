package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import com.gpo.yoin.ui.component.BarExtraAction

/**
 * What a page that reads as a playlist but isn't one (a Blend) puts in [PlaylistDetailScreen]'s
 * places. Everything else — the header and its spectrum bar, the hero, the pull-up, the layouts per
 * window, the bar, opening and back — is the playlist page itself, so the two can't drift apart.
 */
@Stable
class PlaylistPageParts(
    /** What the page is ("Blend"), in the header's second line. */
    val kind: String,
    /** The page's name in the debug log. */
    val perfKind: String,
    /** The cover wherever the page has one, in the shape it asks for, decoded at `requestSizePx`. */
    val cover: @Composable (modifier: Modifier, shape: Shape, requestSizePx: Int) -> Unit,
    /** The hero meta's second column, in Owner's place. */
    val metaAside: (@Composable ColumnScope.() -> Unit)?,
    /** The list, hoisted: rows moved by hand need it. */
    val listState: LazyListState,
    /** The rows under the list's count. */
    val rows: LazyListScope.() -> Unit,
    /** Stands over the list and stays there as it scrolls; draws nothing while there is nothing to say. */
    val listTop: @Composable () -> Unit,
    /** The list is being worked on (reordering): Compact opens it, and closing it tells [onListClosed]. */
    val listAtWork: Boolean,
    val onListClosed: () -> Unit,
    /** Under the blank cassette, in place of the empty playlist's line: centred on the hero, at the list's start edge. */
    val empty: @Composable ColumnScope.(Alignment.Horizontal) -> Unit,
    /** The ▾ menu's rows after Shuffle play. */
    val menuRows: @Composable ColumnScope.(dismissMenu: () -> Unit) -> Unit,
    /** Actions with their own button where the bar has room. */
    val promotable: List<BarExtraAction>,
)
