package com.gpo.yoin.desktop.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.DetailCache
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.shell.Load
import kotlin.coroutines.cancellation.CancellationException

/**
 * An album / playlist / artist page's data through the app's [DetailCache] (YOI-61 phase 2):
 * - kept → [Load.Ready] in the page's **first** frame (Back, Forward, a second open, a hovered card);
 * - kept but stale → shown at once, read again quietly, swapped in when it arrives (a failure keeps what's shown);
 * - not kept → [Load.Loading] (joining a hover read under way), then [Load.Ready] or [Load.Failed] with a retry.
 */
@Composable
fun <T : Any> rememberDetailLoad(app: YoinApp, kind: ItemKind, id: String): Pair<Load<T>, () -> Unit> {
    val key = DetailCache.Key(kind, id)
    val epoch = app.libraryEpoch
    var attempt by remember(key, epoch) { mutableIntStateOf(0) }
    var state by remember(key, epoch) { mutableStateOf<Load<T>>(app.details.peek<T>(key)?.let { Load.Ready(it) } ?: Load.Loading) }
    LaunchedEffect(key, epoch, attempt) {
        val shown = state is Load.Ready
        if (shown && !app.details.isStale(key)) return@LaunchedEffect
        if (!shown) state = Load.Loading
        state = try {
            Load.Ready(app.loadDetail<T>(kind, id, refresh = shown).await())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (shown) state else Load.Failed(e)
        }
    }
    return state to { attempt++ }
}
