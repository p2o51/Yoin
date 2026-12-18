package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.HomeLayouts
import com.gpo.yoin.shared.home.HomeSection
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.shortcuts_lead_win
import com.gpo.yoin.desktop.res.text_with_aside
import com.gpo.yoin.desktop.res.action_close
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.edit_home
import com.gpo.yoin.desktop.res.edit_home_body
import com.gpo.yoin.desktop.res.edit_home_beside_previous
import com.gpo.yoin.desktop.res.edit_home_drag
import com.gpo.yoin.desktop.res.edit_home_fewer_rows
import com.gpo.yoin.desktop.res.edit_home_full_width
import com.gpo.yoin.desktop.res.edit_home_more_rows
import com.gpo.yoin.desktop.res.edit_home_rows
import com.gpo.yoin.desktop.res.home_activities
import com.gpo.yoin.desktop.res.home_jump_back_in
import com.gpo.yoin.desktop.res.home_all_memories
import com.gpo.yoin.desktop.res.home_playlists
import com.gpo.yoin.desktop.res.home_recently_added
import com.gpo.yoin.desktop.res.echoes_name
import com.gpo.yoin.desktop.res.edit_home_hidden
import com.gpo.yoin.desktop.res.edit_home_move_down
import com.gpo.yoin.desktop.res.edit_home_move_up
import com.gpo.yoin.desktop.res.edit_home_phone_only
import com.gpo.yoin.desktop.res.edit_home_reset
import com.gpo.yoin.desktop.res.edit_home_shown
import com.gpo.yoin.desktop.res.home_lyric_highlight
import com.gpo.yoin.desktop.res.home_made_for_you
import com.gpo.yoin.desktop.res.home_other_profiles
import com.gpo.yoin.desktop.res.home_recently_played
import com.gpo.yoin.desktop.res.home_section_activities_supporting
import com.gpo.yoin.desktop.res.home_section_echoes_supporting
import com.gpo.yoin.desktop.res.home_section_jump_back_in_supporting
import com.gpo.yoin.desktop.res.home_section_lyric_highlight_supporting
import com.gpo.yoin.desktop.res.home_section_made_for_you_supporting
import com.gpo.yoin.desktop.res.home_section_memory_grid_supporting
import com.gpo.yoin.desktop.res.home_section_other_profiles_supporting
import com.gpo.yoin.desktop.res.home_section_recently_added_supporting
import com.gpo.yoin.desktop.res.home_section_recently_played_supporting
import com.gpo.yoin.desktop.res.home_section_your_playlists_supporting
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
import com.gpo.yoin.desktop.res.sc_copy_lyrics
import com.gpo.yoin.desktop.res.sc_pick_lyrics
import com.gpo.yoin.desktop.res.sc_pick_lyrics_keys
import com.gpo.yoin.desktop.res.kc_space
import com.gpo.yoin.desktop.res.kc_click
import com.gpo.yoin.desktop.res.kc_double_click
import com.gpo.yoin.desktop.res.kc_right_click
import com.gpo.yoin.desktop.res.kc_right_click_win
import com.gpo.yoin.desktop.res.kc_hold_ring
import com.gpo.yoin.desktop.res.kc_hover
import com.gpo.yoin.desktop.res.mouse_cover
import com.gpo.yoin.desktop.res.mouse_rail_double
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
                is Overlay.Backup -> com.gpo.yoin.desktop.portability.BackupSheet(app, o.flow)
                is Overlay.Transfer -> com.gpo.yoin.desktop.portability.TransferSheet(app, o.flow)
            }
        }
    }
}

/**
 * Esc on Backup and migration's sheets (Android: Back refuses busy steps): a write or a copy in progress keeps the sheet;
 * a transfer steps back within its flow, and its done page finishes (removing the original card when asked).
 */
private fun keepsOverlay(o: Overlay?): Boolean = when (o) {
    is Overlay.Backup -> o.flow.busy
    is Overlay.Transfer -> o.flow.state.value.let { s ->
        when {
            s.busy -> true
            s.step == com.gpo.yoin.desktop.portability.TransferStep.Done -> { o.flow.finish(); true }
            else -> o.flow.back()
        }
    }
    else -> false
}

@Composable
private fun Scrim(app: YoinApp, visible: Boolean, onGone: () -> Unit, dismissOnScrim: Boolean, content: @Composable () -> Unit) {
    // Desktop (YOI-61): fully drawn in its first frame, a ≈ 74 ms fade out; no 0.9 → 1 grow.
    val scale = remember { Animatable(YoinMotion.scaleFrom(0.9f)) }
    val alpha = remember { Animatable(if (YoinMotion.surfacesOpenInstantly) 1f else 0f) }
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(visible) {
        coroutineScope {
            if (visible) {
                launch { scale.animateTo(1f, YoinMotion.spatialSpring()) }
                launch { alpha.animateTo(1f, YoinMotion.defaultEffectsSpec()) }
            } else {
                launch { scale.animateTo(YoinMotion.scaleFrom(0.97f), YoinMotion.surfaceExitSpec()) }
                launch { alpha.animateTo(0f, YoinMotion.surfaceExitSpec()) }
            }
        }
        if (!visible) gone()
    }
    KeyLayerEffect(app, enabled = visible) { k -> if (k.key == PopKey.ESCAPE && app.dialog == null) { if (!keepsOverlay(app.overlay)) app.overlay = null; true } else false }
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutsSheet(app: YoinApp) {
    val groups: List<Pair<StringResource, List<Shortcut>>> = listOf(
        Res.string.sc_playback to listOf(
            Shortcut(Res.string.sc_play_pause, stringResource(Res.string.kc_space)), Shortcut(Res.string.sc_seek, "← →"), Shortcut(Res.string.sc_prev_next, "$CMD ← →"),
            Shortcut(Res.string.sc_like, "$CMD D"), Shortcut(Res.string.sc_add_to_playlist, "$CMD ⇧ D"), Shortcut(Res.string.sc_note, "$CMD N"),
            Shortcut(Res.string.sc_translate, "$CMD T"), Shortcut(Res.string.sc_copy_lyrics, "$CMD C"),
            Shortcut(Res.string.sc_volume, "$CMD ↑ ↓"),
        ),
        Res.string.sc_window to listOf(
            Shortcut(Res.string.sc_rail, "$CMD B"), Shortcut(Res.string.sc_panel, "$CMD ⇧ P"), Shortcut(Res.string.sc_focus, "$CMD L"),
            Shortcut(Res.string.sc_search, "$CMD F"), Shortcut(Res.string.sc_home_lib, "$CMD 1–4"), Shortcut(Res.string.sc_back_forward, "$CMD [ ]"),
            Shortcut(Res.string.sc_esc, "Esc"), Shortcut(Res.string.sc_sheet, "?"),
            Shortcut(Res.string.sc_settings, "$CMD ,"), Shortcut(Res.string.sc_close_window, "$CMD W"),
        ),
        Res.string.sc_mouse to listOf(
            Shortcut(Res.string.mouse_click, stringResource(Res.string.kc_click)), Shortcut(Res.string.mouse_cover, stringResource(Res.string.kc_click)), Shortcut(Res.string.mouse_double, stringResource(Res.string.kc_double_click)), Shortcut(Res.string.mouse_rail_double, stringResource(Res.string.kc_double_click)), Shortcut(Res.string.mouse_right, stringResource(osRes(Res.string.kc_right_click, Res.string.kc_right_click_win))),
            Shortcut(Res.string.mouse_hold_ring, stringResource(Res.string.kc_hold_ring)), Shortcut(Res.string.mouse_hold_heart, stringResource(osRes(Res.string.kc_right_click, Res.string.kc_right_click_win)) + " ♥"), Shortcut(Res.string.mouse_hover, stringResource(Res.string.kc_hover)),
            Shortcut(Res.string.mouse_move, stringResource(Res.string.kc_move)), Shortcut(Res.string.sc_pick_lyrics, stringResource(Res.string.sc_pick_lyrics_keys)),
        ),
    )
    var filter by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    DisposableEffect(Unit) { onDispose { app.typing = false } }
    val c = MaterialTheme.colorScheme
    LargeDialogCard(880.dp, Modifier.testTag(OverlayTags.SHEET), PaddingValues(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(Res.string.shortcuts_title), color = c.onSurface, style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.shortcuts_lead, Res.string.shortcuts_lead_win)), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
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
        // The columns scroll inside the sheet when the window is short (Leon: the last row was cut off on Windows).
        Row(
            Modifier.padding(top = 16.dp).weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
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
                            // The keys wrap inside a bounded width, so a long chord (Windows' Ctrl Shift …) never squeezes
                            // the name into a column one character wide (YOI-75).
                            Text(markMatch(label, q), color = c.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
                            FlowRow(
                                Modifier.widthIn(max = 128.dp).padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.End),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) { platformKeys(r.keys).split(" ").forEach { Kbd(it) } }
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val small = MaterialTheme.typography.bodySmall
            Text(stringResource(Res.string.shortcuts_footer), style = small, color = c.onSurfaceVariant)
            Kbd("↑"); Kbd("↓")
            // YOI-141: the hints are set apart by space, not " · ".
            Text(stringResource(Res.string.shortcuts_move), style = small, color = c.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Kbd("→")
            Text(stringResource(Res.string.shortcuts_submenu), style = small, color = c.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Kbd(RETURN_KEY)
            Text(stringResource(Res.string.shortcuts_choose), style = small, color = c.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(Res.string.shortcuts_type), style = small, color = c.onSurfaceVariant)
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

/** Every Edit Home row is this tall, so a drag reads its slot from its offset alone. */
private val EditHomeRowHeight = 68.dp

/** A shown section's row: its size and width keys under the words. */
private val EditHomeShownRowHeight = 92.dp

/**
 * A shown section's size and width (Android's Edit Home: the row's resize handle, Place beside previous and Make full
 * width): ‹ n rows › where the Mac draws the section's size ([HomeLayouts.SIZED]; a pair's row changes together, held
 * in both sections' ranges), and in two columns the pairing. Each is one edit, as on Android.
 */
@Composable
private fun EditHomeShape(app: YoinApp, layout: com.gpo.yoin.shared.home.HomeLayout, section: HomeSection, index: Int, two: Boolean) {
    val partner = layout.partnerOf(section)
    val range = com.gpo.yoin.shared.home.homeRowUnitRange(section, partner)
    val sized = section in HomeLayouts.SIZED && (partner == null || partner in HomeLayouts.SIZED) && range.first < range.last
    val previous = layout.enabledSections.getOrNull(index - 1)
    val canPair = two && partner == null && previous != null && layout.partnerOf(previous) == null &&
        com.gpo.yoin.shared.home.homeCanPair(previous, section)
    val canUnpair = two && partner != null
    if (!sized && !canPair && !canUnpair) return
    Row(Modifier.padding(top = 4.dp).height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        if (sized) {
            val units = layout.unitsOf(section).coerceIn(range)
            RoundKey(
                YoinSymbols.ChevronLeft, stringResource(Res.string.edit_home_fewer_rows), { app.editHome { it.withUnits(section, units - 1) } },
                Modifier.testTag(EditHomeTags.fewer(section.id)), enabled = units > range.first, size = 28.dp, iconSize = 16.dp,
            )
            Text(
                pluralStringResource(Res.plurals.edit_home_rows, units, units),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.widthIn(min = 48.dp).padding(horizontal = 4.dp).testTag(EditHomeTags.units(section.id)),
            )
            RoundKey(
                YoinSymbols.ChevronRight, stringResource(Res.string.edit_home_more_rows), { app.editHome { it.withUnits(section, units + 1) } },
                Modifier.testTag(EditHomeTags.more(section.id)), enabled = units < range.last, size = 28.dp, iconSize = 16.dp,
            )
        }
        if (canPair || canUnpair) {
            if (sized) Spacer(Modifier.width(8.dp))
            val label = stringResource(if (canUnpair) Res.string.edit_home_full_width else Res.string.edit_home_beside_previous)
            Text(
                label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                modifier = Modifier.clip(YoinShapeTokens.Full).testTag(EditHomeTags.pair(section.id))
                    .desktopClickable(onClickLabel = label) { app.editHome { if (canUnpair) it.withFull(section) else it.withBesidePrevious(section) } }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

/** Edit Home's drag: the row held (its index among the shown sections), the slot it hovers, how far it moved. */
private class EditHomeDrag {
    var dragging by mutableIntStateOf(-1)
    var target by mutableIntStateOf(-1)
    var offset by mutableFloatStateOf(0f)

    fun reset() {
        dragging = -1
        target = -1
        offset = 0f
    }
}

object EditHomeTags {
    const val RESET = "edithome.reset"
    const val LIST = "edithome.list"
    fun row(id: String) = "edithome.row.$id"
    fun handle(id: String) = "edithome.handle.$id"
    fun up(id: String) = "edithome.up.$id"
    fun down(id: String) = "edithome.down.$id"
    fun switch(id: String) = "edithome.switch.$id"
    fun fewer(id: String) = "edithome.fewer.$id"
    fun more(id: String) = "edithome.more.$id"
    fun units(id: String) = "edithome.units.$id"
    fun pair(id: String) = "edithome.pair.$id"
}

/** A section's name in Edit Home: the Mac's own title for what it draws, Android's for the rest. */
private fun sectionTitle(s: HomeSection) = when (s) {
    HomeSection.Activities -> Res.string.home_activities
    HomeSection.JumpBackIn -> Res.string.home_jump_back_in
    HomeSection.RecentlyAdded -> Res.string.home_recently_added
    HomeSection.Rediscover -> Res.string.echoes_name
    HomeSection.RecentlyPlayed -> Res.string.home_recently_played
    HomeSection.YourPlaylists -> Res.string.home_playlists
    HomeSection.OtherProfiles -> Res.string.home_other_profiles
    HomeSection.LyricHighlight -> Res.string.home_lyric_highlight
    HomeSection.MemoryGrid -> Res.string.home_all_memories
    HomeSection.MadeForYou -> Res.string.home_made_for_you
}

private fun sectionSupporting(s: HomeSection) = when (s) {
    HomeSection.Activities -> Res.string.home_section_activities_supporting
    HomeSection.JumpBackIn -> Res.string.home_section_jump_back_in_supporting
    HomeSection.RecentlyAdded -> Res.string.home_section_recently_added_supporting
    HomeSection.Rediscover -> Res.string.home_section_echoes_supporting
    HomeSection.RecentlyPlayed -> Res.string.home_section_recently_played_supporting
    HomeSection.YourPlaylists -> Res.string.home_section_your_playlists_supporting
    HomeSection.OtherProfiles -> Res.string.home_section_other_profiles_supporting
    HomeSection.LyricHighlight -> Res.string.home_section_lyric_highlight_supporting
    HomeSection.MemoryGrid -> Res.string.home_section_memory_grid_supporting
    HomeSection.MadeForYou -> Res.string.home_section_made_for_you_supporting
}

/**
 * Edit Home (Mac 0.8 WP13): the account's layout as Home shows it at its width — Android's sections, order and switches,
 * the same edits (:shared HomeLayout.moved / withEnabled / reset), kept per account and synced with the phone. On Home:
 * the shown sections in order (↑ ↓ move, the switch hides); Hidden: the rest (the switch brings one back to its place).
 * Sections the Mac doesn't draw say so and still sync. Restore default deletes the layout on every device.
 */
@Composable
private fun EditHomeSheet(app: YoinApp) {
    val store by app.store.data.collectAsState()
    val two = app.homeTwoColumns
    val layout = remember(store.homeLayouts, store.activeAccount?.id, two) {
        HomeLayouts.of(store, store.activeAccount?.id).forTwoColumn(two)
    }
    val shown = layout.enabledSections
    val hidden = layout.hiddenSections
    // Drag a shown section by its handle (Android's Edit Home: long-press to drag): neighbours make way on the spatial
    // spring, the drop is Android's move (HomeLayout.moved at Home's width), the same edit as ↑ ↓.
    val drag = remember { EditHomeDrag() }
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { EditHomeShownRowHeight.toPx() }
    val latestShown by androidx.compose.runtime.rememberUpdatedState(shown)
    @Composable
    fun row(section: HomeSection, index: Int?) {
        val dragging = index != null && drag.dragging == index
        val anyDrag = drag.dragging >= 0
        val shift = when {
            index == null || !anyDrag || dragging -> 0f
            drag.dragging < index && index <= drag.target -> -rowPx
            drag.target <= index && index < drag.dragging -> rowPx
            else -> 0f
        }
        val shiftShown by androidx.compose.animation.core.animateFloatAsState(
            shift, if (anyDrag) YoinMotion.spatialSpring() else androidx.compose.animation.core.snap(), label = "editHomeShift",
        )
        val lifted by androidx.compose.animation.core.animateFloatAsState(if (dragging) 1f else 0f, YoinMotion.spatialSpring(), label = "editHomeLift")
        Row(
            Modifier.fillMaxWidth().height(if (index != null) EditHomeShownRowHeight else EditHomeRowHeight).testTag(EditHomeTags.row(section.id))
                .zIndex(if (dragging) 1f else 0f)
                .graphicsLayer {
                    translationY = if (dragging) drag.offset else shiftShown
                    shadowElevation = 6.dp.toPx() * lifted
                    shape = RoundedCornerShape(12.dp)
                    clip = lifted > 0f
                }
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = lifted), RoundedCornerShape(12.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val handle = if (index == null) Modifier else Modifier.testTag(EditHomeTags.handle(section.id))
                .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.MOVE_CURSOR)))
                .pointerInput(section) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            drag.dragging = latestShown.indexOf(section)
                            drag.target = drag.dragging
                            drag.offset = 0f
                        },
                        onVerticalDrag = { change, dy ->
                            change.consume()
                            drag.offset += dy
                            drag.target = (drag.dragging + (drag.offset / rowPx).roundToInt()).coerceIn(0, latestShown.lastIndex)
                        },
                        onDragEnd = {
                            val from = drag.dragging
                            val to = drag.target
                            val moving = latestShown.getOrNull(from)
                            drag.reset()
                            if (moving != null && to >= 0 && to != from) app.editHome { it.moved(moving, to) }
                        },
                        onDragCancel = { drag.reset() },
                    )
                }
            Tip(stringResource(Res.string.edit_home_drag), enabled = index != null && !anyDrag) {
                Box(Modifier.size(32.dp).then(handle), contentAlignment = Alignment.Center) {
                    Icon(
                        YoinSymbols.DragHandle, null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (index == null) 0.38f else 1f),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                Text(stringResource(sectionTitle(section)), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
                val supporting = stringResource(sectionSupporting(section))
                val line = if (section in HomeLayouts.DRAWN) supporting else stringResource(Res.string.text_with_aside, supporting, stringResource(Res.string.edit_home_phone_only))
                Text(
                    line, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = if (index != null) 1 else 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (index != null) EditHomeShape(app, layout, section, index, two)
            }
            if (index != null) {
                RoundKey(
                    YoinSymbols.ChevronUp, stringResource(Res.string.edit_home_move_up), { app.editHome { it.moved(section, index - 1) } },
                    Modifier.testTag(EditHomeTags.up(section.id)), enabled = index > 0, size = 32.dp, iconSize = 18.dp,
                )
                RoundKey(
                    YoinSymbols.ChevronDown, stringResource(Res.string.edit_home_move_down), { app.editHome { it.moved(section, index + 1) } },
                    Modifier.testTag(EditHomeTags.down(section.id)), enabled = index < shown.lastIndex, size = 32.dp, iconSize = 18.dp,
                )
            }
            Switch(
                index != null, { v -> app.editHome { it.withEnabled(section, v) } },
                Modifier.padding(start = 8.dp).testTag(EditHomeTags.switch(section.id)).handCursor(),
            )
        }
    }
    LargeDialogCard(520.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.edit_home), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            RoundKey(YoinSymbols.Close, stringResource(Res.string.action_close), { app.overlay = null }, keys = "Esc", size = 32.dp, iconSize = 18.dp)
        }
        Text(stringResource(Res.string.edit_home_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).testTag(EditHomeTags.LIST)) {
            Text(stringResource(Res.string.edit_home_shown), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 6.dp))
            shown.forEachIndexed { i, section -> row(section, i) }
            if (hidden.isNotEmpty()) {
                Text(stringResource(Res.string.edit_home_hidden), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                hidden.forEach { section -> row(section, null) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { app.resetHome() }, enabled = !layout.isDefaultFor(two), modifier = Modifier.handCursor(!layout.isDefaultFor(two)).testTag(EditHomeTags.RESET)) {
                Text(stringResource(Res.string.edit_home_reset))
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { app.overlay = null }, modifier = Modifier.handCursor()) { Text(stringResource(Res.string.done)) }
        }
    }
}
