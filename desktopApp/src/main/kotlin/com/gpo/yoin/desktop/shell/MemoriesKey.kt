package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.mb_memories
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.theme.YoinShapeTokens
import org.jetbrains.compose.resources.stringResource

/** What the top row's Memories key shows of the pool. */
object MemoriesStack {
    const val MOST = 3

    /** The first [MOST] covers, each once: two albums with one cover make no fan. */
    fun covers(urls: List<String?>): List<String> = urls.filterNotNull().distinct().take(MOST)

    /** How far cover [i] of [n] leans: the front one (0) stands straight, the ones behind open to the right. */
    fun lean(i: Int): Float = i * 8f
}

/**
 * Memories in the top row, with the settings (51, YOI-250): a small fan of covers and the down arrow, no word. A press
 * opens the front one's Memory; on Memories the arrow points up and goes back. Not there while there are none.
 */
@Composable
fun MemoriesKey(app: YoinApp) {
    val pool = app.memories.pool.orEmpty()
    if (pool.isEmpty()) return
    val covers = remember(pool, app.libraryEpoch) { MemoriesStack.covers(pool.asSequence().take(12).map { app.memories.coverUrl(it, 96) }.toList()) }
    val open = app.nav.current is Route.Memories
    val label = stringResource(Res.string.mb_memories)
    Tip(label, "$CMD 3") {
        Row(
            Modifier.width(ShellLayout.MEMORIES_KEY.dp).height(40.dp).clip(YoinShapeTokens.Full)
                .background(if (open) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                .desktopClickable(fire = ClickFire.Press, focusShape = YoinShapeTokens.Full) {
                    if (open) app.nav.back() else app.nav.go(Route.Memories(pool.first().ref.key))
                }
                .semantics {
                    contentDescription = label
                    if (open) selected = true
                }
                .testTag(TitleTags.MEMORIES),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(50.dp).height(40.dp)) {
                // Nothing with a cover: the first letter's tile stands for it.
                val shown = covers.ifEmpty { listOf(null) }
                shown.forEachIndexed { i, url ->
                    CoverImage(
                        url,
                        Modifier.zIndex((shown.size - i).toFloat()).align(Alignment.CenterStart)
                            .offset(x = 9.dp + 8.dp * i).rotate(MemoriesStack.lean(i)).size(24.dp),
                        RoundedCornerShape(6.dp), requestSize = 48.dp, letterName = pool.first().albumName,
                    )
                }
            }
            Icon(
                if (open) YoinSymbols.ChevronUp else YoinSymbols.ChevronDown, null, Modifier.size(16.dp),
                tint = if (open) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
