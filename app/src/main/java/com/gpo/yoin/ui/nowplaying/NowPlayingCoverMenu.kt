package com.gpo.yoin.ui.nowplaying

import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.SheetPresence
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.detail.TrackMenuGroup
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.detail.TrackMenuSheet
import com.gpo.yoin.ui.detail.TrackMenuToggleRow
import com.gpo.yoin.ui.experience.YoinHaptics
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/**
 * The song sheet Now Playing's window provides (owner, 2026-10-17: long-press
 * the cover for the song's actions plus Keep screen on). Null in previews and
 * harnesses: the cover then has no long-press.
 */
val LocalNowPlayingCoverMenu = staticCompositionLocalOf<TrackMenuHost?> { null }

/** One cover's long-press menu: whether it is open, and what opens it. */
@Stable
internal class CoverMenuState(
    val host: TrackMenuHost?,
    private val haptics: YoinHaptics,
    val longClickLabel: String,
    private val glowSignal: NowPlayingTransportSignal? = null,
) {
    var open by mutableStateOf(false)

    fun show() {
        if (host == null) return
        haptics.performLongPress()
        // Action light (ActionGlow.kt): a ring closes in on the cover as its menu opens.
        glowSignal?.let { it.glow(ActionGlowKind.CoverHold, it.focusCoverRoot) }
        open = true
    }
}

@Composable
internal fun rememberCoverMenuState(): CoverMenuState {
    val host = LocalNowPlayingCoverMenu.current
    val haptics = rememberYoinHaptics()
    val label = stringResource(R.string.np_cd_cover_menu)
    val signal = LocalNowPlayingTransportSignal.current
    return remember(host, haptics, label, signal) { CoverMenuState(host, haptics, label, signal) }
}

/**
 * The cover's gestures: [onClick] where the cover focuses or unfocuses (null:
 * no tap, the cover stays a plain image to taps), and a long-press that opens
 * [menu] whenever the window provides one. No ripple: the artwork's own
 * press dip ([interactionSource]) is the feedback.
 *
 * In Focus (YOI-47) [onDoubleClick] likes the song where the second tap landed (root px): a single tap
 * then waits out the system's double-tap timeout before it exits ([onClick]). [likeLabel] names the same
 * like as a TalkBack action.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.nowPlayingCoverGestures(
    interactionSource: MutableInteractionSource,
    menu: CoverMenuState,
    onClickLabel: String? = null,
    onClick: (() -> Unit)?,
    onDoubleClick: ((Offset) -> Unit)? = null,
    likeLabel: String? = null,
): Modifier {
    val longPress: (() -> Unit)? = if (menu.host != null) menu::show else null
    val taps = remember { CoverTapPoint() }
    val like = onDoubleClick?.let { act -> { act(taps.root()) } }
    val likeAction = if (onDoubleClick != null && likeLabel != null) {
        Modifier.semantics {
            customActions = listOf(CustomAccessibilityAction(likeLabel) { onDoubleClick(taps.center()); true })
        }
    } else {
        Modifier
    }
    return when {
        onClick != null -> this
            .then(
                if (like != null) {
                    // where the second tap lands (the heart blooms there): read on the way in, never consumed
                    Modifier
                        .onGloballyPositioned { taps.coords = it }
                        .pointerInput(taps) {
                            awaitEachGesture {
                                taps.local = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                            }
                        }
                } else {
                    Modifier
                },
            )
            // The cover lifts under the pointer itself (elasticPress): no hover wash, which filled its square
            // bounds over the rounded cover (YOI-97).
            .handPointer()
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = onClickLabel,
                onLongClickLabel = menu.longClickLabel.takeIf { longPress != null },
                onLongClick = longPress,
                onDoubleClick = like,
                onClick = onClick,
            )
            .then(likeAction)
        longPress != null -> this
            .pointerInput(menu) { detectTapGestures(onLongPress = { longPress() }) }
            .semantics { onLongClick(label = menu.longClickLabel) { longPress(); true } }
        else -> this
    }
}

/** The cover's last down (local px) and its place on screen: the double tap's point in root px. */
private class CoverTapPoint {
    var coords: LayoutCoordinates? = null
    var local: Offset = Offset.Unspecified

    fun center(): Offset = coords?.takeIf { it.isAttached }?.let { c ->
        c.localToRoot(Offset(c.size.width / 2f, c.size.height / 2f))
    } ?: Offset.Zero

    fun root(): Offset {
        val c = coords?.takeIf { it.isAttached } ?: return Offset.Zero
        return if (local.isSpecified) c.localToRoot(local) else center()
    }
}

/**
 * The cover's song sheet ([TrackMenuSheet]) with a player group under the
 * song's own: Keep screen on. Composed only while [menu] is open, or sliding away.
 */
@Composable
internal fun NowPlayingCoverMenu(songId: String, menu: CoverMenuState) {
    val host = menu.host ?: return
    SheetPresence(menu.open) { CoverMenuSheet(songId, menu, host) }
}

@Composable
private fun CoverMenuSheet(songId: String, menu: CoverMenuState, host: TrackMenuHost) {
    val context = LocalContext.current
    val keepScreenOn = rememberNowPlayingKeepScreenOn()
    val glowSignal = LocalNowPlayingTransportSignal.current
    val sing = LocalNowPlayingSing.current
    val showSingRow = sing?.isSupported == true
    TrackMenuSheet(
        songId = songId,
        onDismissRequest = { menu.open = false },
        host = host,
        nowPlaying = true,
        playing = LocalPlayingFormat.current,
        playerSection = {
            TrackMenuGroup(count = if (showSingRow) 2 else 1) { index, shape ->
                if (sing != null && showSingRow && index == 0) {
                    TrackMenuToggleRow(
                        label = stringResource(R.string.np_sing),
                        icon = YoinSymbols.Mic,
                        checked = sing.isEnabled,
                        onCheckedChange = { on ->
                            if (on) {
                                sing.onEnter(true)
                                menu.open = false
                            } else {
                                sing.onExit()
                            }
                        },
                        shape = shape,
                    )
                } else {
                    TrackMenuToggleRow(
                        label = stringResource(R.string.np_keep_screen_on),
                        icon = YoinSymbols.LightMode,
                        checked = keepScreenOn,
                        onCheckedChange = {
                            // Action light (ActionGlow.kt): the room brightens as the screen stays on.
                            if (it) glowSignal?.glow(ActionGlowKind.RoomLift, null)
                            NowPlayingKeepScreenOn.set(context, it)
                        },
                        shape = shape,
                    )
                }
            }
        },
    )
}
