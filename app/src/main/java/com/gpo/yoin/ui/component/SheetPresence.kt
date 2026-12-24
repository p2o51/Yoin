package com.gpo.yoin.ui.component

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalWindowInfo
import com.gpo.yoin.ui.theme.PACED_FRAME_SINGLE_STEP_NANOS
import com.gpo.yoin.ui.theme.withPacedFrames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A sheet that slides away before it is gone, whoever closes it. Write `SheetPresence(open) { FooSheet(…) }`
 * where `if (open) FooSheet(…)` would drop the sheet's window in one frame: a tap on one of its rows, a
 * view model that is done, a page behind it that changes. The [YoinModalBottomSheet] inside hides first and
 * takes no more touches while it does; the call sites only ever flip their own state, and do that before anything
 * heavy the same tap starts.
 *
 * Closing by the scrim, a swipe or system back stays M3's own: the sheet is already down when the state flips.
 *
 * [whenGone]: what a tap in the sheet leaves for when it is down ([SheetAfter]).
 */
@Composable
fun SheetPresence(visible: Boolean, content: @Composable () -> Unit) {
    SheetPresence(target = if (visible) Unit else null) { content() }
}

/** [SheetPresence] for a sheet about something: [content] keeps the last non-null [target] while it leaves. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T : Any> SheetPresence(target: T?, whenGone: SheetAfter? = null, content: @Composable (T) -> Unit) {
    val presence = remember { SheetPresenceState<T>() }
    if (whenGone != null) DisposableEffect(whenGone) { onDispose { whenGone.run() } }
    if (target != null) presence.last = target
    val shown = presence.last ?: run {
        presence.hiding = false
        return
    }
    val leaving = target == null
    presence.leaving = leaving
    val windowBottom = LocalWindowInfo.current.containerSize.height
    CompositionLocalProvider(LocalSheetPresence provides presence) { content(shown) }
    LaunchedEffect(leaving) {
        if (!leaving) {
            // Asked for again while it was going down: back up. A first opening is the sheet's own.
            if (presence.hiding) presence.sheets.toList().forEach { it.show() }
            presence.hiding = false
            whenGone?.run()
            return@LaunchedEffect
        }
        presence.hiding = true
        // Paced: what closes a sheet often starts work behind it (the next song), and M3's way down is over in a
        // few frames. A late frame holds the sheet; it never skips to the end.
        coroutineScope {
            // All but out of sight is enough for what waits: a player takes a moment to start a song, and that moment
            // passes under the sheet's last steps instead of on a page that stands there with the old song.
            val watch = whenGone?.let {
                launch {
                    snapshotFlow { presence.outOfSight(windowBottom) }.first { gone -> gone }
                    it.run()
                }
            }
            withPacedFrames(PACED_FRAME_SINGLE_STEP_NANOS) { presence.sheets.toList().forEach { it.hideFully() } }
            watch?.cancel()
        }
        // Still hiding until it has left composition: asked for again before that, it has to be shown again.
        presence.last = null
        whenGone?.run()
    }
}

/**
 * Heavy work a tap in a sheet starts behind it (the next song: its title, words and colours are all composed anew).
 * In the same tap it took the frames the sheet needs for its short way down. Here it waits for that, and still runs if
 * the page goes first.
 */
@Stable
class SheetAfter {
    private var work: (() -> Unit)? = null

    fun put(work: () -> Unit) {
        this.work = work
    }

    fun run() {
        val now = work ?: return
        work = null
        now()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class SheetPresenceState<T : Any> : SheetLeaving {
    var last by mutableStateOf<T?>(null)
    override var leaving by mutableStateOf(false)
    var hiding = false
    val sheets = mutableListOf<SheetState>()

    /** Of every sheet no more than [OutOfSightShare] of the window's height is left above its [bottom] (px). */
    fun outOfSight(bottom: Int): Boolean = sheets.isNotEmpty() && sheets.all { sheet ->
        // Not laid out yet: it has no offset.
        runCatching { sheet.requireOffset() }.getOrDefault(0f) >= bottom * (1f - OutOfSightShare)
    }

    override fun attach(sheet: SheetState) {
        sheets += sheet
    }

    override fun detach(sheet: SheetState) {
        sheets -= sheet
    }
}

private const val OutOfSightShare = 0.04f

/** What a [YoinModalBottomSheet] hears from the [SheetPresence] around it. */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal interface SheetLeaving {
    val leaving: Boolean

    fun attach(sheet: SheetState)

    fun detach(sheet: SheetState)
}

/** For a sheet that closes itself: said here, [YoinModalBottomSheet] sends the keyboard down with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class SelfLeaving : SheetLeaving {
    override var leaving by mutableStateOf(false)

    override fun attach(sheet: SheetState) = Unit

    override fun detach(sheet: SheetState) = Unit
}

/** The nearest [SheetPresence]; a sheet's own content starts over with null, so a sheet on a sheet is its own. */
internal val LocalSheetPresence = staticCompositionLocalOf<SheetLeaving?> { null }

/** Registers [sheetState] with the [SheetPresence] around the sheet; true while the sheet is on its way out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberSheetLeaving(sheetState: SheetState): Boolean {
    val presence = LocalSheetPresence.current
    DisposableEffect(presence, sheetState) {
        presence?.attach(sheetState)
        onDispose { presence?.detach(sheetState) }
    }
    return presence?.leaving == true
}

/**
 * [SheetState.hide] for a sheet that closes itself, paced as a [SheetPresence]'s is: what the tap started (a page
 * behind the sheet) holds the way down, it does not skip it. A finger on the sheet still stops it.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal suspend fun SheetState.hidePaced() {
    withPacedFrames(PACED_FRAME_SINGLE_STEP_NANOS) { hide() }
}

/** Down all the way: a finger already on the sheet cancels a hide, so it starts again once that lets go. */
@OptIn(ExperimentalMaterial3Api::class)
internal suspend fun SheetState.hideFully() {
    // The target too: closed in the middle of its rise it is not "visible" yet, and would drop.
    while (isVisible || targetValue != SheetValue.Hidden) {
        try {
            hide()
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            withFrameNanos { }
        }
    }
}
