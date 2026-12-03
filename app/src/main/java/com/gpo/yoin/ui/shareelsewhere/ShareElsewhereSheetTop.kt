package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * How far the sheet's content steps down so nothing sits under the status bar: none while the sheet's top
 * ([sheetTopPx], its offset in the window) is below the bar, the overlap once it slides under it, the whole bar at
 * full height. Follows the finger while the sheet is dragged. Null offset (not laid out yet): none.
 */
internal fun sheetTopClearancePx(statusBarPx: Float, sheetTopPx: Float?): Float =
    if (sheetTopPx == null) 0f else (statusBarPx - sheetTopPx).coerceIn(0f, statusBarPx)

/**
 * The panel's top: the clearance above ([clearancePx], from [sheetTopClearancePx]), then the drag handle (M3's
 * size and colour), then [content]. The handle is the content's own so it moves down with it and stays visible at
 * full height; the sheet keeps its corners there, as every Yoin sheet does.
 */
@Composable
internal fun ShareSheetTop(clearancePx: () -> Float, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    Column(modifier.fillMaxWidth()) {
        Spacer(Modifier.height(with(density) { clearancePx().toDp() }))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .padding(vertical = 14.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
            )
        }
        content()
    }
}
