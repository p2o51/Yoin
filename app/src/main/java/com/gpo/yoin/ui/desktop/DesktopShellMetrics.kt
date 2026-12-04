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
     * The playback bar (owner 2026-12-04, after Spotify macOS): as tall as
     * its [BarCoverSize] cover and a little more. The centre is two rows:
     * PREVIOUS · PLAY / PAUSE ([BarPlaySize]) · NEXT ([BarKeySize]), then the
     * wave between the times, [BarRowGap] below.
     */
    val BarHeight: Dp = 72.dp
    val BarCoverSize: Dp = 56.dp
    val BarPlaySize: Dp = 40.dp
    val BarKeySize: Dp = 36.dp
    val BarKeyGap: Dp = 12.dp
    val BarRowGap: Dp = 2.dp
    val BarTimeWidth: Dp = 40.dp
    val BarCentreInset: Dp = 16.dp
    val BarPlayModeSplitWidth: Dp = 76.dp
    val BarVolumeSliderWidth: Dp = 96.dp
    val BarStartPadding: Dp = 12.dp
    val BarEndPadding: Dp = 14.dp

    val ToolSize: Dp = 40.dp
    val ToolGap: Dp = 6.dp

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

/** The width of the bar's centre (Now Playing's keys and the wave): a third of the window, kept readable. */
internal fun desktopBarCentreWidth(windowWidth: Dp): Dp = (windowWidth * 0.34f).coerceIn(360.dp, 540.dp)

/**
 * The width of the bar's end group: the play-mode key, the speaker (and its slider when [volumeSlider]),
 * Note, Queue, Devices (when [showDevices]) and Focus.
 */
internal fun desktopBarToolsWidth(showDevices: Boolean, volumeSlider: Boolean): Dp {
    val keys = DesktopShellMetrics.BarKeySize + DesktopShellMetrics.ToolSize * (if (showDevices) 5 else 4)
    val gaps = DesktopShellMetrics.ToolGap * (if (showDevices) 5 else 4)
    return keys + gaps + if (volumeSlider) DesktopShellMetrics.BarVolumeSliderWidth else 0.dp
}

/** What the playback bar takes from the window's bottom (with its gaps), for things that must stay clear of it. */
internal val DesktopShellBarReserve: Dp = DesktopShellMetrics.BarHeight + DesktopShellMetrics.Gap * 2
