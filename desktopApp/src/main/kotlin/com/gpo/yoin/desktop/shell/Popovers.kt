package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.ported.theme.withTabularFigures
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.devices_open_spotify_sub_win
import com.gpo.yoin.desktop.res.devices_this_mac_win
import com.gpo.yoin.desktop.res.devices_airplay_section
import com.gpo.yoin.desktop.res.devices_choose_macos
import com.gpo.yoin.desktop.res.devices_choose_win
import com.gpo.yoin.desktop.res.devices_note_win
import com.gpo.yoin.desktop.res.devices_sound_section_win
import com.gpo.yoin.desktop.res.devices_current
import com.gpo.yoin.desktop.res.devices_follows_macos
import com.gpo.yoin.desktop.res.devices_open_spotify_sub
import com.gpo.yoin.desktop.res.devices_play_here
import com.gpo.yoin.desktop.res.devices_play_here_sub
import com.gpo.yoin.desktop.res.devices_playing_on
import com.gpo.yoin.desktop.res.devices_refresh
import com.gpo.yoin.desktop.res.devices_spotify_empty
import com.gpo.yoin.desktop.res.devices_spotify_subtitle
import com.gpo.yoin.desktop.res.devices_this_mac
import com.gpo.yoin.desktop.res.devices_this_mac_sub
import com.gpo.yoin.desktop.res.devices_title
import com.gpo.yoin.desktop.res.devices_volume
import com.gpo.yoin.desktop.res.devices_dlna_casting
import com.gpo.yoin.desktop.res.devices_dlna_empty
import com.gpo.yoin.desktop.res.devices_dlna_section
import com.gpo.yoin.desktop.res.devices_play_here_win
import com.gpo.yoin.desktop.res.devices_switch_back
import com.gpo.yoin.desktop.res.devices_switch_back_win
import com.gpo.yoin.desktop.res.devices_this_mac_sub_win
import com.gpo.yoin.desktop.res.dlna_error_discovery
import com.gpo.yoin.desktop.res.dlna_error_group
import com.gpo.yoin.desktop.res.dlna_error_playback
import com.gpo.yoin.desktop.res.dlna_error_stop
import com.gpo.yoin.desktop.res.dlna_play_first
import com.gpo.yoin.desktop.dlna.DlnaCast
import com.gpo.yoin.desktop.dlna.DlnaError
import com.gpo.yoin.desktop.res.spotify_busy
import com.gpo.yoin.desktop.res.spotify_devices_permission
import com.gpo.yoin.desktop.res.spotify_open
import com.gpo.yoin.desktop.res.spotify_premium_required
import com.gpo.yoin.desktop.res.spotify_reconnect
import com.gpo.yoin.desktop.res.spotify_unavailable
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import com.gpo.yoin.desktop.spotify.SpotifyDevice
import com.gpo.yoin.desktop.spotify.SpotifyEvent
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

object DevicesTags {
    const val SURFACE = "devices.popover"
    const val THIS_MAC = "devices.thisMac"
    const val VOLUME = "devices.volume"
    const val HANDOFF = "devices.handoff"
    const val DLNA_SECTION = "devices.dlna"
    const val DLNA_REFRESH = "devices.dlna.refresh"
    const val DLNA_ERROR = "devices.dlna.error"
    const val DLNA_EMPTY = "devices.dlna.empty"

    fun renderer(id: String) = "devices.dlna.$id"
}

/** Draws [YoinApp.popover] at its anchor (the bar key it came from). */
@Composable
fun PopoverHost(app: YoinApp) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current.density
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        Presence(app.popover) { p, visible, onGone ->
            // A key that isn't on screen (Focus hides the bar's copy): where the bar's right end would be.
            val anchor = app.anchors[p.anchor] ?: Rect(Offset(w - 200f * density, h - 48f * density), androidx.compose.ui.geometry.Size(28f * density, 28f * density))
            when (p) {
                is Popover.AddToPlaylist -> PlaylistPopover(app, p, anchor, visible, onGone)
                is Popover.Queue -> QueuePopover(app, p, anchor, visible, onGone)
                is Popover.Devices -> DevicesPopover(app, p, anchor, visible, onGone)
                is Popover.RenamePlaylist -> RenamePlaylistPopover(app, p, anchor, visible, onGone)
                is Popover.RateAlbum -> AlbumRatePopover(app, p, anchor, visible, onGone)
                is Popover.FindLyrics -> FindLyricsPopover(app, p, anchor, visible, onGone)
                is Popover.EditLyrics -> EditLyricsPopover(app, p, anchor, visible, onGone)
                is Popover.LyricsCard -> LyricsCardPopover(app, p, anchor, visible, onGone)
                is Popover.Share -> SharePopover(app, p, anchor, visible, onGone)
            }
        }
    }
}

/** The queue as a tall popover on the bar's Queue key (380 wide, up to the window − top row − bar band − 16). */
@Composable
private fun QueuePopover(app: YoinApp, p: Popover.Queue, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    KeyLayerEffect(app, enabled = visible) { k -> if (k.key == PopKey.ESCAPE) { app.popover = null; true } else false }
    AnchoredSurface(
        anchor = anchor, side = PopSide.ABOVE_BAR, visible = visible,
        onGone = { app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 380.dp,
        onOutside = { app.popover = null },
    ) {
        QueueCard(app)
    }
}

/**
 * Play on: single choice, applied on click (no Done). The current device carries the volume inline; Spotify Connect
 * devices below (on a Spotify account); AirPlay & Bluetooth hand off to macOS's Sound settings.
 */
@Composable
private fun DevicesPopover(app: YoinApp, p: Popover.Devices, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    KeyLayerEffect(app, enabled = visible) { k -> if (k.key == PopKey.ESCAPE) { app.popover = null; true } else false }
    val store by app.store.data.collectAsState()
    val spotify = app.spotifyPlayer
    val onSpotify = spotify != null && (store.activeAccount?.kind == AccountKind.SPOTIFY || (app.player as? RoutingDesktopPlayer)?.onSpotify == true)
    AnchoredSurface(
        anchor = anchor, side = PopSide.ABOVE_BAR, visible = visible,
        onGone = { app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 360.dp,
        onOutside = { app.popover = null },
        modifier = Modifier.testTag(DevicesTags.SURFACE),
    ) {
        if (onSpotify && spotify != null) SpotifyDevicesCard(app, spotify) else MacDevicesCard(app)
    }
}

/**
 * This Mac / this PC (the player plays here; AirPlay or Windows follow the system output) and, on a Navidrome /
 * Subsonic account, the DLNA speakers on the network (Android's Devices sheet: found when the popover opens and on
 * Refresh; a click moves the queue there, this computer's row brings it back).
 */
@Composable
fun MacDevicesCard(app: YoinApp) {
    val s by app.playback.collectAsState()
    val store by app.store.data.collectAsState()
    val cast = app.dlna?.takeIf { store.activeAccount?.kind == AccountKind.SUBSONIC }
    val renderer = cast?.connected?.collectAsState()?.value
    val busy = cast?.busy?.collectAsState()?.value
    val discovering = cast?.discovering?.collectAsState()?.value == true
    val thisMac = stringResource(osRes(Res.string.devices_this_mac, Res.string.devices_this_mac_win))
    Column(Modifier.fillMaxWidth()) {
        PopoverHeader(
            stringResource(Res.string.devices_title),
            stringResource(Res.string.devices_playing_on, s.playingOn ?: thisMac),
            trailing = cast?.let { c ->
                {
                    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                        if (discovering) {
                            androidx.compose.material3.CircularProgressIndicator(
                                Modifier.size(18.dp).testTag(DevicesTags.DLNA_REFRESH), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            RoundKey(YoinSymbols.Refresh, stringResource(Res.string.devices_refresh), { c.refresh() }, modifier = Modifier.testTag(DevicesTags.DLNA_REFRESH), size = 32.dp, iconSize = 18.dp)
                        }
                    }
                }
            },
        )
        Column(Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp).verticalScroll(rememberScrollState())) {
            DeviceRow(
                YoinSymbols.Computer, thisMac,
                stringResource(
                    if (renderer != null) osRes(Res.string.devices_switch_back, Res.string.devices_switch_back_win)
                    else osRes(Res.string.devices_this_mac_sub, Res.string.devices_this_mac_sub_win),
                ),
                current = renderer == null, playing = renderer == null && s.isPlaying, busy = busy == DlnaCast.LOCAL_ID,
                modifier = Modifier.testTag(DevicesTags.THIS_MAC),
            ) { app.playOnThisComputer() }
            if (renderer == null) InlineVolume(s.volume, onChange = { app.setVolume(it, persist = false) }, onDone = { app.setVolume(s.volume) })
            cast?.let { DlnaSection(app, it, s.isPlaying, s.volume) }
            HandOff(app)
        }
    }
}

/** The DLNA speakers (Android's Subsonic rows): each "DLNA UPnP", or Casting with its volume while it plays. */
@Composable
private fun DlnaSection(app: YoinApp, cast: DlnaCast, playing: Boolean, volume: Float) {
    val devices by cast.devices.collectAsState()
    val renderer by cast.connected.collectAsState()
    val busy by cast.busy.collectAsState()
    val error by cast.error.collectAsState()
    val searched by cast.searched.collectAsState()
    val discovering by cast.discovering.collectAsState()
    // Found when the popover opens (Android: when the sheet opens); what the picker said goes when it closes.
    LaunchedEffect(cast) { cast.refresh() }
    androidx.compose.runtime.DisposableEffect(cast) { onDispose { cast.clearError() } }
    Column(Modifier.fillMaxWidth().testTag(DevicesTags.DLNA_SECTION)) {
        SectionLabel(stringResource(Res.string.devices_dlna_section))
        error?.let { e ->
            Text(
                stringResource(
                    when (e) {
                        DlnaError.Discovery -> Res.string.dlna_error_discovery
                        DlnaError.Group -> Res.string.dlna_error_group
                        DlnaError.StopUnconfirmed -> Res.string.dlna_error_stop
                        DlnaError.Playback -> Res.string.dlna_error_playback
                        DlnaError.PlayFirst -> Res.string.dlna_play_first
                    },
                ),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag(DevicesTags.DLNA_ERROR),
            )
        }
        devices.forEach { d ->
            val current = d.id == renderer?.id
            DeviceRow(
                YoinSymbols.Speaker, d.name,
                if (current) stringResource(Res.string.devices_dlna_casting) else DLNA_PROTOCOLS,
                current = current, playing = current && playing, busy = busy == d.id,
                modifier = Modifier.testTag(DevicesTags.renderer(d.id)),
            ) { app.castTo(d) }
            if (current && d.renderingControl != null) {
                InlineVolume(volume, onChange = { app.setVolume(it, persist = false) }, onDone = { app.setVolume(volume, persist = false) })
            }
        }
        if (searched && !discovering && devices.isEmpty() && error == null) {
            Text(
                stringResource(Res.string.devices_dlna_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag(DevicesTags.DLNA_EMPTY),
            )
        }
    }
}

/** The two protocols a renderer speaks, the same in every language, set apart by a space (Android's DlnaProtocolNames). */
private const val DLNA_PROTOCOLS = "DLNA UPnP"

/**
 * Spotify Connect (Android's devices sheet): `/me/player/devices`, the active one current (with its volume), the rest
 * below; a click moves playback there (`PUT /me/player`). With no Spotify app on this Mac, Open Spotify (only on that
 * click).
 */
@Composable
fun SpotifyDevicesCard(app: YoinApp, player: SpotifyConnectPlayer) {
    val ui by player.devices.collectAsState()
    val playback by player.state.collectAsState()
    LaunchedEffect(Unit) { player.refreshDevices() }
    val active = player.activeDeviceId
    val current = ui.devices.firstOrNull { it.isActive || (it.id != null && it.id == active) }
    val thisMac = stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.devices_this_mac, Res.string.devices_this_mac_win))
    Column(Modifier.fillMaxWidth().testTag(SpotifyTags.DEVICES)) {
        PopoverHeader(
            stringResource(Res.string.devices_title),
            current?.let { stringResource(Res.string.devices_playing_on, if (it.id == ui.thisMacId) thisMac else it.name) } ?: stringResource(Res.string.devices_spotify_subtitle),
        ) {
            RoundKey(YoinSymbols.Refresh, stringResource(Res.string.devices_refresh), { player.refreshDevices() }, modifier = Modifier.testTag(SpotifyTags.REFRESH), size = 32.dp, iconSize = 18.dp)
        }
        Column(Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp).verticalScroll(rememberScrollState())) {
            ui.error?.let { e ->
                Text(
                    stringResource(
                        when (e) {
                            SpotifyEvent.DEVICES_NEED_SCOPE -> Res.string.spotify_devices_permission
                            SpotifyEvent.BUSY -> Res.string.spotify_busy
                            SpotifyEvent.RECONNECT -> Res.string.spotify_reconnect
                            SpotifyEvent.PREMIUM_REQUIRED -> Res.string.spotify_premium_required
                            else -> Res.string.spotify_unavailable
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag(SpotifyTags.DEVICES_ERROR),
                )
            }
            current?.let { d ->
                SpotifyDeviceRow(d, isThisMac = d.id == ui.thisMacId, current = true, playing = playback.isPlaying) {}
                if (d.supportsVolume) InlineVolume(playback.volume, onChange = { app.setVolume(it, persist = false) }, onDone = { app.setVolume(playback.volume, persist = false) })
            }
            val others = ui.devices.filter { it != current }
            if (others.isNotEmpty() || (ui.loaded && ui.devices.none { it.id == ui.thisMacId && ui.thisMacId != null })) {
                SectionLabel(stringResource(Res.string.devices_spotify_subtitle))
            }
            others.forEach { d ->
                SpotifyDeviceRow(d, isThisMac = d.id == ui.thisMacId, current = false, playing = false) { d.id?.let(player::chooseDevice) }
            }
            if (ui.loaded && ui.devices.isEmpty() && ui.error == null) {
                Text(
                    stringResource(Res.string.devices_spotify_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag(SpotifyTags.DEVICES_EMPTY),
                )
            }
            if (ui.loaded && ui.devices.none { it.id == ui.thisMacId && ui.thisMacId != null }) {
                // Settings' background playback on: This Mac starts Spotify hidden and plays here, instead of opening it.
                val store by app.store.data.collectAsState()
                val background = app.spotifyBackground
                val hidden = remember(store.settings.spotifyBackground, background) { background?.ready() == true }
                if (hidden) {
                    DeviceRow(
                        YoinSymbols.Computer, stringResource(osRes(Res.string.devices_play_here, Res.string.devices_play_here_win)), stringResource(Res.string.devices_play_here_sub), current = false, playing = false,
                        modifier = Modifier.testTag(SpotifyTags.PLAY_HERE),
                    ) { app.playOnThisMac() }
                } else {
                    DeviceRow(
                        YoinSymbols.Launch, stringResource(Res.string.spotify_open), stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.devices_open_spotify_sub, Res.string.devices_open_spotify_sub_win)), current = false, playing = false,
                        modifier = Modifier.testTag(SpotifyTags.OPEN_SPOTIFY),
                    ) { app.openSpotify() }
                }
            }
            HandOff(app)
        }
    }
}

@Composable
private fun HandOff(app: YoinApp) {
    // Windows: its own sound settings, no AirPlay (YOI-80: the Mac's wording showed on Windows).
    SectionLabel(stringResource(osRes(Res.string.devices_airplay_section, Res.string.devices_sound_section_win)))
    val c = MaterialTheme.colorScheme
    PlainRow(Modifier.testTag(DevicesTags.HANDOFF), onClick = { app.soundSettings() }) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(YoinSymbols.Headphones, null, Modifier.size(20.dp), tint = c.onSurfaceVariant) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(stringResource(osRes(Res.string.devices_choose_macos, Res.string.devices_choose_win)), style = MaterialTheme.typography.titleSmall, color = c.onSurface)
            Text(stringResource(osRes(Res.string.devices_follows_macos, Res.string.devices_note_win)), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Icon(YoinSymbols.Launch, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
    }
}

/** A popover's head: title, a quieter line, an optional key at the end (20 / 14 in, 12 at the end). */
@Composable
fun PopoverHeader(title: String, subtitle: String?, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        trailing?.invoke()
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun PlainRow(modifier: Modifier = Modifier, height: Int = 56, bg: Color = Color.Transparent, onClick: (() -> Unit)?, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().height(height.dp).clip(YoinShapeTokens.Medium)
            .background(if (bg == Color.Transparent && hovered && onClick != null) c.onSurface.copy(alpha = 0.08f) else bg)
            .hoverable(source)
            .then(if (onClick != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick) else Modifier)
            .padding(start = 6.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * A device: a 40 round glyph (primary on the current one), name and detail; the current row in secondaryContainer.
 * [busy]: playback is on its way there (a small ring at the end, no second click).
 */
@Composable
private fun DeviceRow(
    icon: ImageVector,
    title: String,
    detail: String?,
    current: Boolean,
    playing: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val fg = if (current) c.onSecondaryContainer else c.onSurface
    PlainRow(modifier, bg = if (current) c.secondaryContainer else Color.Transparent, onClick = if (current || !enabled || busy) null else onClick) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(if (current) c.primary else c.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(20.dp), tint = if (current) c.onPrimary else c.onSurfaceVariant) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (busy) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.onSurfaceVariant)
        } else if (current) {
            Icon(if (playing) YoinSymbols.Equalizer else YoinSymbols.Check, null, Modifier.size(20.dp), tint = fg)
        }
    }
}

@Composable
private fun SpotifyDeviceRow(d: SpotifyDevice, isThisMac: Boolean, current: Boolean, playing: Boolean, onClick: () -> Unit) {
    val detail = listOfNotNull(
        if (isThisMac) stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.devices_this_mac, Res.string.devices_this_mac_win)) else null,
        if (current) stringResource(Res.string.devices_current) else null,
    ).joinToString(" · ").ifEmpty { d.type.lowercase().replaceFirstChar { it.uppercase() } }
    DeviceRow(
        deviceIcon(d.type), d.name, detail, current = current, playing = playing, enabled = !d.isRestricted,
        modifier = Modifier.testTag(SpotifyTags.device(d.id.orEmpty())), onClick = onClick,
    )
}

/** The current device's volume, inline: a speaker, a 16-tall pill (primary fill) and the number. */
@Composable
private fun InlineVolume(value: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 6.dp, bottom = 8.dp).testTag(DevicesTags.VOLUME), verticalAlignment = Alignment.CenterVertically) {
        Icon(YoinSymbols.VolumeUp, stringResource(Res.string.devices_volume), Modifier.size(18.dp), tint = c.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        BoxWithConstraints(
            Modifier.weight(1f).height(16.dp).clip(YoinShapeTokens.Full).background(c.surfaceContainerHighest).pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(Unit) {
                    detectTapGestures { o -> onChange((o.x / size.width).coerceIn(0f, 1f)); onDone() }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragEnd = onDone) { ch, _ -> onChange((ch.position.x / size.width).coerceIn(0f, 1f)) }
                },
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).clip(YoinShapeTokens.Full).background(c.primary))
        }
        Text(
            "${(value * 100).toInt()}", style = MaterialTheme.typography.labelMedium.withTabularFigures(), color = c.onSurfaceVariant,
            modifier = Modifier.width(32.dp).padding(start = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}
