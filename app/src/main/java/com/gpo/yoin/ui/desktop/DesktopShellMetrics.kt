package com.gpo.yoin.ui.desktop

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

/**
 * The desktop shell's frame (prototype V1, "tinted rooms"): a strip of
 * controls under the caption bar, then three rounded rooms side by side —
 * the library rail, the one page (the stage) and the optional Now Playing
 * panel — over a full-width playback bar. Every room is [Gap] from its
 * neighbours and from the window's edges.
 */
internal object DesktopShellMetrics {
    val Gap: Dp = 8.dp

    /**
     * The title row: one line with the window's caption controls (owner
     * 2026-12-03, Spotify macOS). In a framed window it is drawn into the
     * caption bar and centred on it; where the frame is outside the app
     * (ChromeOS) or there is none (a tablet's full screen), it stands at
     * [StripTop] with [StripHeight].
     */
    val StripTop: Dp = 6.dp
    val StripHeight: Dp = 44.dp

    /** The rooms start this far below the title row. */
    val RoomsGap: Dp = 6.dp

    val RailWidth: Dp = 76.dp

    /** The rail opened into a list (Ctrl+B): covers with their names. */
    val RailExpandedWidth: Dp = 280.dp
    val PanelWidth: Dp = 360.dp
    val PanelMinWidth: Dp = 280.dp

    /** The narrowest the stage gets beside the panel: the panel narrows first, down to [PanelMinWidth]. */
    val StageMinWidth: Dp = 560.dp
    val RoomCorner: Dp = 20.dp

    /**
     * The playback bar, bar v3e (owner 2026-12-04, YOI-18; the Mac app's): a room [BarHeight] tall,
     * a little more than its [BarCoverSize] cover, framed [Gap] in from the window. Left: PLAY /
     * PAUSE ([BarPlaySize] round, [BarPlayPillWidth] long while playing) and NEXT over PREVIOUS,
     * the times and the wave ([BarTransportExtra] around it), then the volume. Right: Focus,
     * Queue, Devices and Note ([ToolSize] each), the score ring over the heart, the title and the
     * cover with the panel's arrow ([BarSongFixed] without the title).
     */
    val BarHeight: Dp = 72.dp
    val BarCoverSize: Dp = 56.dp
    val BarPlaySize: Dp = 36.dp
    val BarPlayPillWidth: Dp = 60.dp
    val BarPlayModeSplitWidth: Dp = 72.dp
    val BarVolumeSliderWidth: Dp = 96.dp
    val BarStartPadding: Dp = 14.dp
    val BarEndPadding: Dp = 6.dp

    /** The transport column around the wave: PREVIOUS, the two times and their gaps. */
    val BarTransportExtra: Dp = 118.dp

    /** The volume: its 22dp lead, the 36dp speaker and, when shown, 2dp and the slider. */
    val BarVolumeKey: Dp = 22.dp + 36.dp
    val BarVolumeWithSlider: Dp = BarVolumeKey + 2.dp + BarVolumeSliderWidth

    /** Ring / heart column (12 + 28), the title's margins (12 + 12), the cover and its arrow (56 + 22). */
    val BarSongFixed: Dp = 12.dp + 28.dp + 24.dp + 56.dp + 22.dp
    val BarTitleMax: Dp = 240.dp

    /** The least the title and artist keep before the volume slider gives way. */
    val BarTitleMin: Dp = 120.dp

    val ToolSize: Dp = 40.dp

    /** The stage's start: the rail and the gaps either side of it. */
    val StageStart: Dp = Gap + RailWidth + Gap
}

/**
 * The Now Playing panel's width in a window of [windowWidth]: 360, narrowing
 * so the stage keeps [DesktopShellMetrics.StageMinWidth], never below
 * [DesktopShellMetrics.PanelMinWidth] (a 960 window: 292).
 */
internal fun desktopPanelWidth(windowWidth: Dp): Dp {
    val room = windowWidth - DesktopShellMetrics.StageStart - DesktopShellMetrics.Gap * 2 -
        DesktopShellMetrics.StageMinWidth
    return room.coerceIn(DesktopShellMetrics.PanelMinWidth, DesktopShellMetrics.PanelWidth)
}

/**
 * The stage's width in a window of [windowWidth], with the panel [panelFraction] of the way open and a
 * rail of [railWidth].
 */
internal fun desktopStageWidth(
    windowWidth: Dp,
    panelFraction: Float,
    railWidth: Dp = DesktopShellMetrics.RailWidth,
): Dp {
    val panel = (desktopPanelWidth(windowWidth) + DesktopShellMetrics.Gap) * panelFraction.coerceIn(0f, 1f)
    val stageStart = DesktopShellMetrics.Gap + railWidth + DesktopShellMetrics.Gap
    return (windowWidth - stageStart - DesktopShellMetrics.Gap - panel).coerceAtLeast(0.dp)
}

/**
 * The rail's width: open into a list when asked and the stage keeps
 * [DesktopShellMetrics.StageMinWidth] beside it (with the panel as it will be), else the column of covers.
 */
internal fun desktopRailWidth(windowWidth: Dp, expanded: Boolean, panelOpen: Boolean): Dp {
    if (!expanded) return DesktopShellMetrics.RailWidth
    val stage = desktopStageWidth(windowWidth, if (panelOpen) 1f else 0f, DesktopShellMetrics.RailExpandedWidth)
    return if (stage >= DesktopShellMetrics.StageMinWidth) DesktopShellMetrics.RailExpandedWidth else DesktopShellMetrics.RailWidth
}

/**
 * Where the title row sits: centred on a caption bar of [captionHeight]
 * (at least [DesktopShellMetrics.StripHeight] - 4 tall, so 40dp keys fit),
 * else at the window's top. Returns (top, height, rooms' top).
 */
internal fun desktopTitleRow(captionHeight: Dp): Triple<Dp, Dp, Dp> {
    if (captionHeight <= 0.dp) {
        val top = DesktopShellMetrics.StripTop
        val height = DesktopShellMetrics.StripHeight
        return Triple(top, height, top + height + DesktopShellMetrics.RoomsGap)
    }
    val height = maxOf(captionHeight, DesktopShellMetrics.StripHeight - 4.dp)
    val top = ((captionHeight - height) / 2).coerceAtLeast(0.dp)
    return Triple(top, height, maxOf(captionHeight, top + height) + DesktopShellMetrics.RoomsGap)
}

/** The search field's width in a title row of [rowWidth]: shrinks with the window, null = only the round icon. */
internal fun desktopSearchWidth(rowWidth: Dp): Dp? {
    val width = (rowWidth * 0.32f).coerceAtMost(460.dp)
    return width.takeIf { it >= 220.dp }
}

/** The playback bar's measures in a window [windowWidth] wide ([desktopBarLayout]). */
internal data class DesktopBarLayout(val waveWidth: Dp, val volumeSlider: Boolean, val titleWidth: Dp)

/**
 * The playback bar in a window of [windowWidth] (prototype dkBar3): the wave is 20 % of the window,
 * 200–340dp; the title and artist take what is left, up to [DesktopShellMetrics.BarTitleMax], and
 * the volume slider gives way when they would keep less than [DesktopShellMetrics.BarTitleMin].
 */
internal fun desktopBarLayout(windowWidth: Dp, showDevices: Boolean, hasVolume: Boolean = true): DesktopBarLayout {
    val wave = (windowWidth * 0.2f).coerceIn(200.dp, 340.dp)
    val tools = if (showDevices) 4 else 3
    fun titleRoom(slider: Boolean): Dp =
        windowWidth - DesktopShellMetrics.Gap * 2 - desktopBarFixedWidth(wave, slider, tools, hasVolume) - 12.dp
    val slider = hasVolume && titleRoom(true) >= DesktopShellMetrics.BarTitleMin
    return DesktopBarLayout(
        waveWidth = wave,
        volumeSlider = slider,
        titleWidth = titleRoom(slider).coerceIn(0.dp, DesktopShellMetrics.BarTitleMax),
    )
}

/** Everything in the bar but the title block and the spacer: [tools] round keys on the right. */
internal fun desktopBarFixedWidth(wave: Dp, slider: Boolean, tools: Int, hasVolume: Boolean = true): Dp {
    val volume = when {
        !hasVolume -> 0.dp
        slider -> DesktopShellMetrics.BarVolumeWithSlider
        else -> DesktopShellMetrics.BarVolumeKey
    }
    return DesktopShellMetrics.BarStartPadding + wave + DesktopShellMetrics.BarTransportExtra + volume +
        DesktopShellMetrics.ToolSize * tools + DesktopShellMetrics.BarSongFixed + DesktopShellMetrics.BarEndPadding
}

/** What the playback bar takes from the window's bottom (with its gaps), for things that must stay clear of it. */
internal val DesktopShellBarReserve: Dp = DesktopShellMetrics.BarHeight + DesktopShellMetrics.Gap * 2
