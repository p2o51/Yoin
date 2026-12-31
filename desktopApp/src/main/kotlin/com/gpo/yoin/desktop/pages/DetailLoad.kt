package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.DetailCache
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.nav_back
import com.gpo.yoin.desktop.shell.FailedState
import com.gpo.yoin.desktop.shell.Load
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.symbols.YoinSymbols
import kotlin.coroutines.cancellation.CancellationException
import org.jetbrains.compose.resources.stringResource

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
    LaunchedEffect(key, epoch, attempt, app.detailRevision) {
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

/**
 * A detail page that couldn't be read: the failure and its retry, with the page's back key where the header keeps it
 * (the page would otherwise lose its way back and leave two lines floating in an empty room).
 */
@Composable
fun DetailFailedState(app: YoinApp, error: Throwable, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        FailedState(error, onRetry)
        Box(Modifier.padding(start = 20.dp, top = 16.dp)) {
            RoundKey(YoinSymbols.Back, stringResource(Res.string.nav_back), { app.nav.back() }, keys = "Esc", size = 44.dp)
        }
    }
}
