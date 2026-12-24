package com.gpo.yoin.ui.newname

import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.LocalSheetPresence
import com.gpo.yoin.ui.component.SelfLeaving
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.hideFully
import com.gpo.yoin.ui.component.risingWithKeyboard
import com.gpo.yoin.ui.component.sheetImeInsets
import com.gpo.yoin.ui.detail.findActivityOrNull
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import kotlinx.coroutines.launch

/** What is being named: a playlist (Library's 新建, 加入播放列表's 新建) or a Blend (Library's 新建, with Labs' Blend on). */
enum class NewNameKind { Playlist, Blend }

/**
 * A (YOI-146; 51 picked it for playlists and Blends): naming in a sheet that rises like Yoin's other sheets.
 * The name is the sheet's title, typed in large borderless type (its placeholder, 新建播放列表 / 新建拼配, is
 * the only heading); under it the cover the name makes ([NewNameCover]) and 创建. The keyboard opens with the
 * sheet; Done creates as the button does; Esc, a tap on the scrim, back and a drag down close it.
 * [choices]: two kinds or more put the choice between them on top (YOI-162), [onKindChange] hearing the pick; the
 * placeholder and the cover change with it and what is typed stays. One or none: no choice.
 * [initialName]: what the field starts with (加入播放列表 passes what was typed in its search).
 *
 * Focus: a key typed on a hardware keyboard takes every window out of touch mode, and a window that leaves
 * touch mode with nothing focused focuses its first field: under this sheet, that is Library's search (which
 * opens on focus) or 加入播放列表's. So while the sheet is up the window under it takes no focus, and when it
 * closes in keyboard mode focus goes back to [returnFocus], the control that opened it. In touch mode nothing
 * is focused, as before.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewNameSheet(
    kind: NewNameKind,
    onDismiss: () -> Unit,
    onCreate: (name: String) -> Unit,
    initialName: String = "",
    returnFocus: FocusRequester? = null,
    choices: List<NewNameKind> = emptyList(),
    onKindChange: (NewNameKind) -> Unit = {},
) {
    // Read in the window that opened the sheet (the sheet's own content is a window of its own). Under 加入播放列表
    // there are two: the picker's and, under it, the page's (Library's search).
    val hostView = LocalView.current
    val latestReturn by rememberUpdatedState(returnFocus)
    val holds = remember(hostView) {
        val host = hostView.rootView as? ViewGroup
        val page = hostView.context.findActivityOrNull()?.window?.decorView as? ViewGroup
        listOfNotNull(
            HostFocusHold(host, limited = true) { runCatching { latestReturn?.requestFocus() } },
            page?.takeIf { it !== host }?.let { HostFocusHold(it, limited = false) {} },
        )
    }
    DisposableEffect(holds) {
        holds.forEach { it.hold() }
        onDispose { holds.forEach { it.releaseWhenBack() } }
    }
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by rememberSaveable { mutableStateOf(initialName) }
    val trimmed = name.trim()
    val focus = remember { FocusRequester() }
    val wide = LocalYoinWindowInfo.current.isWidthAtLeastMedium
    // Closing, by 创建 or Esc: nothing else closes it again, or makes the playlist twice.
    val way = remember { SelfLeaving() }
    fun create() {
        if (trimmed.isEmpty() || way.leaving) return
        way.leaving = true
        haptics.performConfirm()
        val picked = trimmed
        // The sheet sinks first, then the playlist is made (and Library's toast says so).
        scope.launch { sheetState.hideFully() }.invokeOnCompletion { onCreate(picked) }
    }
    // Esc from a hardware keyboard closes the sheet as back does (the sheet's window doesn't turn Esc into back).
    fun dismiss() {
        if (way.leaving) return
        way.leaving = true
        scope.launch { sheetState.hideFully() }.invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
    }
    CompositionLocalProvider(LocalSheetPresence provides way) {
        YoinModalBottomSheet(
            // The scrim tapped on the way down: what closes it already is told when it is down.
            onDismissRequest = { if (!way.leaving) onDismiss() },
            sheetState = sheetState,
            sheetMaxWidth = if (wide) NewNameSheetWideWidth else BottomSheetDefaults.SheetMaxWidth,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentWindowInsets = {
                BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
            },
        ) {
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Both edges used up, the sheet sinking on the release, so the release can't reach the page under it.
                    .onPreviewKeyEvent { event ->
                        if (event.key != Key.Escape) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyUp) dismiss()
                        true
                    }
                    .windowInsetsPadding(risingWithKeyboard(sheetState, way.leaving, sheetImeInsets()))
                    // A phone on its side has no room for the choice, the cover and a keyboard at once.
                    .then(if (choices.size > 1) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 20.dp + navBottom),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                if (choices.size > 1) NewNameKindChoice(kind = kind, choices = choices, onKindChange = onKindChange)
                NewNameTitleField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = stringResource(kind.titleRes),
                    style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Medium),
                    onDone = ::create,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                // In the sheet's own composition, so the field is attached when it is asked.
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    NewNameCover(name = name, kind = kind, modifier = Modifier.size(NewNameSheetCover))
                    Spacer(Modifier.weight(1f))
                    YoinButton(
                        onClick = ::create,
                        enabled = trimmed.isNotEmpty(),
                        modifier = Modifier.handPointer(enabled = trimmed.isNotEmpty()),
                    ) {
                        Text(stringResource(kind.createRes), style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
    }
}

/**
 * Keeps a window under the sheet from taking focus (see [NewNameSheet]). After the sheet is gone the hold
 * lasts until that window has focus again (it learns it has left touch mode only then), and is let go a
 * message later; if the window is out of touch mode by then, [giveBack] focuses the control that opened the
 * sheet. The window right under the sheet ([limited]) is let go a second later whatever happens; the page
 * under 加入播放列表 only once it has focus again (the picker may stay up for a while).
 */
private class HostFocusHold(
    private val root: ViewGroup?,
    private val limited: Boolean,
    private val giveBack: () -> Unit,
) {
    private var before: Int? = null
    private var waiting: ViewTreeObserver.OnWindowFocusChangeListener? = null

    fun hold() {
        if (root == null || before != null) return
        before = root.descendantFocusability
        root.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    fun releaseWhenBack() {
        val host = root ?: return
        if (before == null) return
        if (host.hasWindowFocus()) {
            host.post(::release)
        } else {
            val listener = ViewTreeObserver.OnWindowFocusChangeListener { focused -> if (focused) host.post(::release) }
            waiting = listener
            host.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        }
        if (limited) host.postDelayed(::release, HostFocusHoldLimitMs)
    }

    private fun release() {
        val host = root ?: return
        waiting?.let { listener ->
            waiting = null
            if (host.viewTreeObserver.isAlive) host.viewTreeObserver.removeOnWindowFocusChangeListener(listener)
        }
        val restore = before ?: return
        before = null
        host.descendantFocusability = restore
        if (!host.isInTouchMode) giveBack()
    }
}

private const val HostFocusHoldLimitMs = 1_000L

private val NewNameSheetCover = 132.dp
private val NewNameSheetWideWidth = 560.dp
