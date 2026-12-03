package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.HomeBlock
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.formatTrackDuration
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.devices_note
import com.gpo.yoin.desktop.res.devices_this_mac
import com.gpo.yoin.desktop.res.devices_title
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.edit_home
import com.gpo.yoin.desktop.res.edit_home_body
import com.gpo.yoin.desktop.res.home_activities
import com.gpo.yoin.desktop.res.home_jump_back_in
import com.gpo.yoin.desktop.res.home_memories
import com.gpo.yoin.desktop.res.home_playlists
import com.gpo.yoin.desktop.res.home_recently_added
import com.gpo.yoin.desktop.res.home_rediscover
import com.gpo.yoin.desktop.res.mouse_double
import com.gpo.yoin.desktop.res.mouse_hold_heart
import com.gpo.yoin.desktop.res.mouse_hover
import com.gpo.yoin.desktop.res.mouse_move
import com.gpo.yoin.desktop.res.mouse_right
import com.gpo.yoin.desktop.res.queue_empty
import com.gpo.yoin.desktop.res.queue_title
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
import com.gpo.yoin.desktop.res.shortcuts
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun Overlays(app: YoinApp) {
    when (app.overlay) {
        Overlay.Shortcuts -> Scrim(app) { ShortcutsSheet(app) }
        Overlay.EditHome -> Scrim(app) { EditHomeSheet(app) }
        Overlay.Queue -> Corner(app) { QueueCard(app) }
        Overlay.Devices -> Corner(app) { DevicesCard() }
        null -> Unit
    }
}

@Composable
private fun Scrim(app: YoinApp, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))
            .clickable(remember { MutableInteractionSource() }, null) { app.overlay = null },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {}) { content() }
    }
}

/** A card over the bottom bar's right end (queue, devices); a click outside closes it. */
@Composable
private fun Corner(app: YoinApp, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { app.overlay = null }) {
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = (ShellLayout.BOTTOM_BAR + 4).dp).clickable(remember { MutableInteractionSource() }, null) {}) {
            content()
        }
    }
}

@Composable
private fun SheetCard(width: Int, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp, modifier = Modifier.width(width.dp)) {
        Column(Modifier.padding(24.dp)) { content() }
    }
}

@Composable
private fun ShortcutsSheet(app: YoinApp) {
    val groups: List<Pair<StringResource, List<Pair<String, StringResource>>>> = listOf(
        Res.string.sc_playback to listOf(
            "Space" to Res.string.sc_play_pause, "← →" to Res.string.sc_seek, "$CMD ← $CMD →" to Res.string.sc_prev_next,
            "$CMD D" to Res.string.sc_like, "$CMD N" to Res.string.sc_note,
        ),
        Res.string.sc_window to listOf(
            "$CMD B" to Res.string.sc_rail, "$CMD ⇧ P" to Res.string.sc_panel, "$CMD L" to Res.string.sc_focus,
            "$CMD F" to Res.string.sc_search, "$CMD 1 $CMD 2" to Res.string.sc_home_lib, "Esc" to Res.string.sc_esc, "?" to Res.string.sc_sheet,
        ),
        Res.string.sc_mouse to listOf(
            "Double-click" to Res.string.mouse_double, "Right-click" to Res.string.mouse_right,
            "Hover" to Res.string.mouse_hover, "Move" to Res.string.mouse_move, "Hold ♥" to Res.string.mouse_hold_heart,
        ),
    )
    SheetCard(860) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.shortcuts), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            RoundKey(YoinSymbols.Close, stringResource(Res.string.done), { app.overlay = null }, keys = "Esc")
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            groups.forEach { (title, rows) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.primary)
                    rows.forEach { (k, l) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(l), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { k.split(" ").forEach { Kbd(it) } }
                        }
                    }
                }
            }
        }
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
    SheetCard(440) {
        Text(stringResource(Res.string.edit_home), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall)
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

@Composable
private fun QueueCard(app: YoinApp) {
    val s by app.playback.collectAsState()
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 10.dp, modifier = Modifier.width(360.dp)) {
        Column(Modifier.padding(vertical = 14.dp)) {
            Text(stringResource(Res.string.queue_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
            if (s.queue.isEmpty()) {
                Text(stringResource(Res.string.queue_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(18.dp))
            }
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                itemsIndexed(s.queue) { i, t ->
                    val now = i == s.index
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (now) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .pointerHoverIcon(PointerIcon.Hand).clickable { app.player.play(s.queue, i) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverImage(t.coverUrl, Modifier.size(40.dp), YoinArtworkShapes.Thumb, requestSize = 80.dp)
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(t.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        t.durationMs?.let { Text(formatTrackDuration(it), style = MaterialTheme.typography.labelMedium.withTabularFigures(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DevicesCard() {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 10.dp, modifier = Modifier.width(320.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(Res.string.devices_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Computer, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(stringResource(Res.string.devices_this_mac), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(start = 12.dp).weight(1f))
                Icon(YoinSymbols.Check, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Text(stringResource(Res.string.devices_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
