package com.gpo.yoin.desktop.shell

/**
 * The window's layout rules, in dp, as one pure function so they are unit-tested (the prototype's
 * dkGeo for V1 "Tinted rooms", plus the owner's narrow-window rules of 2026-12-03):
 *
 *  - one top row ([TOP_ROW]) on the traffic lights' axis; a bottom bar ([BOTTOM_BAR], a framed room); the two rooms
 *    — Library on the left, the page on the right — then the optional right panel; [GAP] between the tinted rooms;
 *  - collapsed (the default) the Library is its rail ([RAIL_COLLAPSED]) and the page (Home or the one open) the large
 *    room; the Library expanded (YOI-93) is the large room and Home the compact one on the right ([compactHomeWidth]);
 *  - the large room keeps at least [MIN_MAIN]: as the window narrows the panel narrows first, then (Library
 *    expanded) compact Home steps aside, then the panel closes (the owner's choice is kept; it comes back with room);
 *  - the search field shrinks with the window, down to a round icon;
 *  - the window never gets smaller than [MIN_WINDOW_W] × [MIN_WINDOW_H].
 */
object ShellLayout {
    const val MIN_WINDOW_W = 960f
    const val MIN_WINDOW_H = 620f
    const val TOP_ROW = 52f
    /** A little taller than the bar's 56 dp cover, as Spotify's (owner 2026-12-04). */
    const val BOTTOM_BAR = 72f
    const val BAR_COVER = 56f
    /** The bar is a room of its own, framed [BAR_FRAME] in from the window's sides and bottom (bar v3). */
    const val BAR_FRAME = 8f
    /** The bar's whole band: the room and its frame above and below. */
    const val BAR_BAND = BOTTOM_BAR + 2 * BAR_FRAME

    /**
     * Bar v3 (owner 2026-12-04, YOI-18), left to right: the transport ([BAR_START] in; play, Next … play
     * mode over Previous, the times and the wave), the volume, then on the right Focus · Queue · Devices ·
     * Note, the score ring over the heart, title / artist, the cover and the panel arrow ([BAR_END] in).
     */
    const val BAR_START = 14f
    const val BAR_END = 6f
    /** The transport column around the wave: Previous, the times and their gaps. */
    const val BAR_TRANSPORT_EXTRA = 118f
    const val BAR_VOLUME = 22f + 36f + 2f + 96f
    const val BAR_TOOL_KEY = 40f
    /** Ring / heart column (12 + 28), the title's margins (12 + 12), cover + arrow (56 + 22). */
    const val BAR_SONG_FIXED = 12f + 28f + 24f + 56f + 22f
    const val BAR_TITLE_MAX = 240f
    /** The least the title / artist keeps before the volume slider gives way. */
    const val BAR_TITLE_MIN = 120f
    const val GAP = 8f
    const val RAIL_COLLAPSED = 76f
    /** Compact Home beside the expanded Library (YOI-93): 24 % of the window, 280…320. */
    const val COMPACT_HOME_MIN = 280f
    const val COMPACT_HOME_MAX = 320f
    const val PANEL_WIDE = 360f
    const val PANEL_NARROW = 312f
    const val MIN_MAIN = 560f

    /** The album page shows its scrapbook beside the list only from this main width. */
    const val ALBUM_SIDE_BY_SIDE = 820f

    enum class Search { FIELD, COMPACT, ICON }

    data class Metrics(
        val windowWidth: Float,
        /** The Library's rail (collapsed). */
        val railWidth: Float,
        /** YOI-93: the Library is the large room, Home the compact one beside it. */
        val libraryExpanded: Boolean,
        /** Compact Home's room beside the expanded Library; 0 = no room for it (it steps aside). */
        val compactHomeWidth: Float,
        val panelWidth: Float,
        val panelOpen: Boolean,
        /** The large room: the page (collapsed) or the Library (expanded). */
        val mainWidth: Float,
        /** The page's room beside the rail, and the Library's beside compact Home, whichever state is shown (the swap draws both). */
        val pageWidth: Float,
        val libraryWidth: Float,
        val search: Search,
        val searchWidth: Float,
        val showGreeting: Boolean,
        /** Bottom bar: the wave's length (prototype dkBar3: 20 % of the window, 200…340). */
        val waveWidth: Float,
        /** Bottom bar: the volume slider beside the speaker key (else the key alone mutes). */
        val barVolumeSlider: Boolean,
        /** Bottom bar: the most the title / artist block takes. */
        val barTitleWidth: Float,
    )

    fun compute(windowWidth: Float, libraryExpandedWanted: Boolean, panelOpenWanted: Boolean): Metrics {
        val w = windowWidth.coerceAtLeast(MIN_WINDOW_W)
        // The two rooms' row (Library | page or compact Home) beside the panel.
        fun rooms(panel: Float) = w - GAP - (if (panel > 0) panel + GAP else 0f) - GAP
        fun page(panel: Float) = rooms(panel) - RAIL_COLLAPSED - GAP
        fun library(panel: Float, home: Float) = rooms(panel) - (if (home > 0) home + GAP else 0f)

        var panelW = if (panelOpenWanted) PANEL_WIDE else 0f
        var home = compactHomeWidth(w)
        if (libraryExpandedWanted) {
            if (panelW > 0 && library(panelW, home) < MIN_MAIN) panelW = PANEL_NARROW
            if (library(panelW, home) < MIN_MAIN) home = 0f
            if (panelW > 0 && library(panelW, home) < MIN_MAIN) panelW = 0f
        } else {
            if (panelW > 0 && page(panelW) < MIN_MAIN) panelW = PANEL_NARROW
            if (panelW > 0 && page(panelW) < MIN_MAIN) panelW = 0f
        }

        val search = when {
            w >= 1180f -> Search.FIELD
            w >= 1040f -> Search.COMPACT
            else -> Search.ICON
        }
        val wave = (w * 0.2f).coerceIn(200f, 340f)
        val titleRoom = { slider: Boolean -> w - 2 * BAR_FRAME - barFixedWidth(wave, slider, tools = 4) - 12f }
        val volumeSlider = titleRoom(true) >= BAR_TITLE_MIN
        return Metrics(
            windowWidth = w,
            railWidth = RAIL_COLLAPSED,
            libraryExpanded = libraryExpandedWanted,
            compactHomeWidth = home,
            panelWidth = panelW,
            panelOpen = panelW > 0,
            mainWidth = if (libraryExpandedWanted) library(panelW, home) else page(panelW),
            pageWidth = page(panelW),
            libraryWidth = library(panelW, home),
            search = search,
            searchWidth = when (search) {
                Search.FIELD -> 420f
                Search.COMPACT -> 240f
                Search.ICON -> 44f
            },
            // Compact Home carries the greeting while it is shown (YOI-93): one greeting on screen.
            showGreeting = w >= 1120f && !(libraryExpandedWanted && home > 0),
            waveWidth = wave,
            barVolumeSlider = volumeSlider,
            barTitleWidth = titleRoom(volumeSlider).coerceIn(0f, BAR_TITLE_MAX),
        )
    }

    /** Compact Home's width in a window [windowWidth] wide (YOI-93): readable covers and rows at 280…320. */
    fun compactHomeWidth(windowWidth: Float): Float = (windowWidth * 0.24f).coerceIn(COMPACT_HOME_MIN, COMPACT_HOME_MAX)

    /** Everything in the bar but the title block and the spacer: [tools] round keys on the right. */
    fun barFixedWidth(wave: Float, slider: Boolean, tools: Int): Float =
        BAR_START + wave + BAR_TRANSPORT_EXTRA + (if (slider) BAR_VOLUME else 22f + 36f) +
            tools * BAR_TOOL_KEY + BAR_SONG_FIXED + BAR_END

    /** Home's columns: two side by side once the main page is wide enough (prototype: 1080 inner). */
    fun homeTwoColumns(mainWidth: Float): Boolean = mainWidth - 64f >= 1000f

    /** Grid columns for a cell [cell] wide (with [gap]) in [width]. */
    fun gridColumns(width: Float, cell: Float, gap: Float = 12f, min: Int = 2): Int =
        ((width + gap) / (cell + gap)).toInt().coerceAtLeast(min)
}
