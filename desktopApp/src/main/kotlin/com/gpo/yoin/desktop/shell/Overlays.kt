package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.HomeBlock
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.action_close
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.edit_home
import com.gpo.yoin.desktop.res.edit_home_body
import com.gpo.yoin.desktop.res.home_activities
import com.gpo.yoin.desktop.res.home_jump_back_in
import com.gpo.yoin.desktop.res.home_memories
import com.gpo.yoin.desktop.res.home_playlists
import com.gpo.yoin.desktop.res.home_recently_added
import com.gpo.yoin.desktop.res.home_rediscover
import com.gpo.yoin.desktop.res.mouse_click
import com.gpo.yoin.desktop.res.mouse_double
import com.gpo.yoin.desktop.res.mouse_hold_heart
import com.gpo.yoin.desktop.res.mouse_hold_ring
import com.gpo.yoin.desktop.res.mouse_hover
import com.gpo.yoin.desktop.res.mouse_move
import com.gpo.yoin.desktop.res.mouse_right
import com.gpo.yoin.desktop.res.sc_add_to_playlist
import com.gpo.yoin.desktop.res.sc_back_forward
import com.gpo.yoin.desktop.res.sc_esc
import com.gpo.yoin.desktop.res.sc_focus
import com.gpo.yoin.desktop.res.sc_home_lib
import com.gpo.yoin.desktop.res.sc_like
import com.gpo.yoin.desktop.res.sc_mouse
import com.gpo.yoin.desktop.res.sc_note
import com.gpo.yoin.desktop.res.sc_panel
import com.gpo.yoin.desktop.res.sc_play_pause
import com.gpo.yoin.desktop.res.sc_playback
import com.gpo.yoin.desktop.res.sc_prev_next
import com.gpo.yoin.desktop.res.sc_rail
import com.gpo.yoin.desktop.res.sc_search
import com.gpo.yoin.desktop.res.sc_seek
import com.gpo.yoin.desktop.res.sc_sheet
import com.gpo.yoin.desktop.res.sc_window
import com.gpo.yoin.desktop.res.sc_volume
import com.gpo.yoin.desktop.res.sc_translate
import com.gpo.yoin.desktop.res.kc_space
import com.gpo.yoin.desktop.res.kc_click
import com.gpo.yoin.desktop.res.kc_double_click
import com.gpo.yoin.desktop.res.kc_right_click
import com.gpo.yoin.desktop.res.kc_hold_ring
import com.gpo.yoin.desktop.res.kc_hold_heart
import com.gpo.yoin.desktop.res.kc_hover
import com.gpo.yoin.desktop.res.kc_move
import com.gpo.yoin.desktop.res.sc_settings
import com.gpo.yoin.desktop.res.sc_close_window
import com.gpo.yoin.desktop.res.shortcuts_choose
import com.gpo.yoin.desktop.res.shortcuts_filter
import com.gpo.yoin.desktop.res.shortcuts_footer
import com.gpo.yoin.desktop.res.shortcuts_lead
import com.gpo.yoin.desktop.res.shortcuts_move
import com.gpo.yoin.desktop.res.shortcuts_submenu
import com.gpo.yoin.desktop.res.shortcuts_title
import com.gpo.yoin.desktop.res.shortcuts_type
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

object OverlayTags {
    const val SCRIM = "overlay.scrim"
    const val SHEET = "overlay.sheet"
    const val FILTER = "shortcuts.filter"
    fun shortcut(label: String) = "shortcuts.row.$label"
}

/**
 * The ? sheet (an overlay sheet: Esc, ? or a click on the scrim closes it) and the large dialogs (Edit Home, Add
 * Spotify, Cloud sync: the close key or Esc; the scrim doesn't), centred on a 32 % scrim over everything. They open
 * 0.9 → 1 on the default spatial spring with the scrim fading in on default effects, and leave with a quick fade.
 */
@Composable
fun Overlays(app: YoinApp) {
    Presence(app.overlay) { o, visible, onGone ->
        val sheet = o == Overlay.Shortcuts
        Scrim(app, visible, onGone, dismissOnScrim = sheet) {
            when (o) {
                Overlay.Shortcuts -> ShortcutsSheet(app)
                Overlay.EditHome -> EditHomeSheet(app)
                is Overlay.AddSpotify -> AddSpotifySheet(app, o.reuseId)
                Overlay.CloudSync -> app.cloudSync?.let { sync -> CloudSyncSheet(app, sync) }
            }
        }
    }
}

@Composable
private fun Scrim(app: YoinApp, visible: Boolean, onGone: () -> Unit, dismissOnScrim: Boolean, content: @Composable () -> Unit) {
    val scale = remember { Animatable(YoinMotion.scaleFrom(0.9f)) }
    val alpha = remember { Animatable(0f) }
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(visible) {
        coroutineScope {
            if (visible) {
                launch { scale.animateTo(1f, YoinMotion.spatialSpring()) }
                launch { alpha.animateTo(1f, YoinMotion.defaultEffectsSpec()) }
            } else {
                launch { scale.animateTo(YoinMotion.scaleFrom(0.97f), YoinMotion.fastEffectsSpec()) }
                launch { alpha.animateTo(0f, YoinMotion.fastEffectsSpec()) }
            }
        }
        if (!visible) gone()
    }
    KeyLayerEffect(app, enabled = visible) { k -> if (k.key == PopKey.ESCAPE && app.dialog == null) { app.overlay = null; true } else false }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize().testTag(OverlayTags.SCRIM)
                .graphicsLayer { this.alpha = alpha.value.coerceIn(0f, 1f) }
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                .pointerInput(dismissOnScrim) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        if (dismissOnScrim && visible) app.overlay = null
                    }
                },
        )
        Box(
            Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value.coerceIn(0f, 1f)
            },
        ) { content() }
    }
}

/** A large dialog / sheet card: surfaceContainerHigh, 28 radius (Extra Large), the popup elevation and hairline. */
@Composable
fun LargeDialogCard(width: Dp, modifier: Modifier = Modifier, padding: PaddingValues = PaddingValues(24.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.width(width).popSurface(YoinShapeTokens.ExtraLarge, MaterialTheme.colorScheme.surfaceContainerHigh).padding(padding),
        content = content,
    )
}

/** One shortcut row: what it does, and its keys as caps ("⌘ ⇧ P" → three caps). */
private data class Shortcut(val label: StringResource, val keys: String)

/**
 * Keyboard & mouse (the ? sheet): an overlay sheet 800 wide, three columns, type-to-filter (non-matches dim instead
 * of reflowing; the match is marked), and how menus and popovers take the keyboard.
 */
@Composable
private fun ShortcutsSheet(app: YoinApp) {
    val groups: List<Pair<StringResource, List<Shortcut>>> = listOf(
        Res.string.sc_playback to listOf(
            Shortcut(Res.string.sc_play_pause, stringResource(Res.string.kc_space)), Shortcut(Res.string.sc_seek, "← →"), Shortcut(Res.string.sc_prev_next, "$CMD← $CMD→"),
            Shortcut(Res.string.sc_like, "$CMD D"), Shortcut(Res.string.sc_add_to_playlist, "⇧ $CMD D"), Shortcut(Res.string.sc_note, "$CMD N"),
            Shortcut(Res.string.sc_translate, "$CMD T"),
            Shortcut(Res.string.sc_volume, "$CMD↑ $CMD↓"),
        ),
        Res.string.sc_window to listOf(
            Shortcut(Res.string.sc_rail, "$CMD B"), Shortcut(Res.string.sc_panel, "$CMD ⇧ P"), Shortcut(Res.string.sc_focus, "$CMD L"),
            Shortcut(Res.string.sc_search, "$CMD F"), Shortcut(Res.string.sc_home_lib, "${CMD}1 ${CMD}2"), Shortcut(Res.string.sc_back_forward, "$CMD[ $CMD]"),
            Shortcut(Res.string.sc_esc, "Esc"), Shortcut(Res.string.sc_sheet, "?"),
            Shortcut(Res.string.sc_settings, "$CMD ,"), Shortcut(Res.string.sc_close_window, "$CMD W"),
        ),
        Res.string.sc_mouse to listOf(
            Shortcut(Res.string.mouse_click, stringResource(Res.string.kc_click)), Shortcut(Res.string.mouse_double, stringResource(Res.string.kc_double_click)), Shortcut(Res.string.mouse_right, stringResource(Res.string.kc_right_click)),
            Shortcut(Res.string.mouse_hold_ring, stringResource(Res.string.kc_hold_ring)), Shortcut(Res.string.mouse_hold_heart, stringResource(Res.string.kc_hold_heart)), Shortcut(Res.string.mouse_hover, stringResource(Res.string.kc_hover)),
            Shortcut(Res.string.mouse_move, stringResource(Res.string.kc_move)),
        ),
    )
    var filter by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    DisposableEffect(Unit) { onDispose { app.typing = false } }
    val c = MaterialTheme.colorScheme
    LargeDialogCard(800.dp, Modifier.testTag(OverlayTags.SHEET), PaddingValues(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.shortcuts_title), color = c.onSurface, style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(Res.string.shortcuts_lead), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            var focused by remember { mutableStateOf(false) }
            Row(
                Modifier.width(240.dp).height(36.dp).clip(YoinShapeTokens.Full).background(c.surfaceContainerHighest)
                    .then(if (focused) Modifier.border(2.dp, c.primary, YoinShapeTokens.Full) else Modifier)
                    .pointerHoverIcon(PointerIcon.Text).clickable(interactionSource = null, indication = null) { runCatching { focus.requestFocus() } }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Search, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (filter.isEmpty()) Text(stringResource(Res.string.shortcuts_filter), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                    BasicTextField(
                        filter, { filter = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                        cursorBrush = SolidColor(c.primary),
                        modifier = Modifier.fillMaxWidth().testTag(OverlayTags.FILTER).focusRequester(focus)
                            .onFocusChanged { focused = it.isFocused; app.typing = it.isFocused },
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            RoundKey(YoinSymbols.Close, stringResource(Res.string.action_close), { app.overlay = null }, keys = "Esc")
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            groups.forEach { (title, rows) ->
                Column(Modifier.weight(1f)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.primary, modifier = Modifier.padding(bottom = 6.dp))
                    rows.forEach { r ->
                        val label = stringResource(r.label)
                        val q = filter.trim()
                        val hit = q.isEmpty() || label.contains(q, ignoreCase = true)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 32.dp).testTag(OverlayTags.shortcut(label)).graphicsLayer { alpha = if (hit) 1f else 0.3f },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(markMatch(label, q), color = c.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { r.keys.split(" ").forEach { Kbd(it) } }
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val small = MaterialTheme.typography.bodySmall
            Text(stringResource(Res.string.shortcuts_footer), style = small, color = c.onSurfaceVariant)
            Kbd("↑"); Kbd("↓")
            Text(stringResource(Res.string.shortcuts_move) + " ·", style = small, color = c.onSurfaceVariant)
            Kbd("→")
            Text(stringResource(Res.string.shortcuts_submenu) + " ·", style = small, color = c.onSurfaceVariant)
            Kbd(RETURN_KEY)
            Text(stringResource(Res.string.shortcuts_choose) + " · " + stringResource(Res.string.shortcuts_type), style = small, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun markMatch(text: String, q: String): androidx.compose.ui.text.AnnotatedString {
    val i = if (q.isEmpty()) -1 else text.indexOf(q, ignoreCase = true)
    if (i < 0) return androidx.compose.ui.text.AnnotatedString(text)
    val primary = MaterialTheme.colorScheme.primary
    return androidx.compose.ui.text.buildAnnotatedString {
        append(text.substring(0, i))
        pushStyle(androidx.compose.ui.text.SpanStyle(color = primary, fontWeight = FontWeight.Bold))
        append(text.substring(i, i + q.length))
        pop()
        append(text.substring(i + q.length))
    }
}

@Composable
private fun EditHomeSheet(app: YoinApp) {
    val store by app.store.data.collectAsState()
    val blocks = store.settings.homeBlocks
    fun label(b: HomeBlock) = when (b) {
        HomeBlock.ACTIVITIES -> Res.string.home_activities
        HomeBlock.JUMP_BACK_IN -> Res.string.home_jump_back_in
        HomeBlock.RECENTLY_ADDED -> Res.string.home_recently_added
        HomeBlock.MEMORIES -> Res.string.home_memories
        HomeBlock.PLAYLISTS -> Res.string.home_playlists
        HomeBlock.REDISCOVER -> Res.string.home_rediscover
    }
    fun move(i: Int, d: Int) = app.store.settings { s ->
        val l = s.homeBlocks.toMutableList()
        val j = (i + d).coerceIn(0, l.lastIndex)
        val x = l.removeAt(i)
        l.add(j, x)
        s.copy(homeBlocks = l)
    }
    LargeDialogCard(480.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.edit_home), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            RoundKey(YoinSymbols.Close, stringResource(Res.string.action_close), { app.overlay = null }, keys = "Esc", size = 32.dp, iconSize = 18.dp)
        }
        Text(stringResource(Res.string.edit_home_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        blocks.forEachIndexed { i, pref ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(YoinSymbols.DragHandle, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(label(pref.block)), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 12.dp))
                RoundKey(YoinSymbols.ChevronUp, "Up", { move(i, -1) }, enabled = i > 0, size = 32.dp, iconSize = 18.dp)
                RoundKey(YoinSymbols.ChevronDown, "Down", { move(i, 1) }, enabled = i < blocks.lastIndex, size = 32.dp, iconSize = 18.dp)
                Switch(pref.visible, { v ->
                    app.store.settings { s -> s.copy(homeBlocks = s.homeBlocks.map { if (it.block == pref.block) it.copy(visible = v) else it }) }
                }, Modifier.padding(start = 8.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { app.overlay = null }) { Text(stringResource(Res.string.done)) }
        }
    }
}
