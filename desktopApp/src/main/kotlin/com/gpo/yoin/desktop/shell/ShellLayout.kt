package com.gpo.yoin.desktop.shell

/**
 * The window's layout rules, in dp, as one pure function so they are unit-tested (the prototype's
 * dkGeo for V1 "Tinted rooms", plus the owner's narrow-window rules of 2026-12-03):
 *
 *  - one top row ([TOP_ROW]) on the traffic lights' axis; a bottom bar ([BOTTOM_BAR], a framed room); the rail on the
 *    left, the main page, the optional right panel; [GAP] between the tinted rooms;
 *  - the main page keeps at least [MIN_MAIN]: as the window narrows the expanded rail collapses first,
 *    then the panel narrows, then it closes (the owner's choice is kept; it comes back when there's room);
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
    const val RAIL_EXPANDED = 280f
    const val PANEL_WIDE = 360f
    const val PANEL_NARROW = 312f
    const val MIN_MAIN = 560f

    /** The album page shows its scrapbook beside the list only from this main width. */
    const val ALBUM_SIDE_BY_SIDE = 820f

    enum class Search { FIELD, COMPACT, ICON }

    data class Metrics(
        val windowWidth: Float,
        val railWidth: Float,
        val railExpanded: Boolean,
        val panelWidth: Float,
        val panelOpen: Boolean,
        val mainWidth: Float,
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

    /** The top row's end group without the greeting: shortcuts, settings, avatar, their gaps and the end margin. */
    const val TITLE_END_KEYS = 150f
    /** The greeting and its margin, at its longest ("Good afternoon"). */
    const val TITLE_GREETING = 116f

    /**
     * [titleEndInset]: what the system's caption buttons take at the top row's end (Windows' minimise / maximise /
     * close, 51 YOI-75); the centred search and the greeting give way so the end group never runs under them.
     */
    fun compute(windowWidth: Float, railExpandedWanted: Boolean, panelOpenWanted: Boolean, titleEndInset: Float = 0f): Metrics {
        val w = windowWidth.coerceAtLeast(MIN_WINDOW_W)
        fun main(rail: Float, panel: Float) = w - GAP - rail - GAP - (if (panel > 0) panel + GAP else 0f) - GAP

        var railExpanded = railExpandedWanted
        var panelW = if (panelOpenWanted) PANEL_WIDE else 0f
        if (railExpanded && main(RAIL_EXPANDED, panelW) < MIN_MAIN) railExpanded = false
        val rail = if (railExpanded) RAIL_EXPANDED else RAIL_COLLAPSED
        if (panelW > 0 && main(rail, panelW) < MIN_MAIN) panelW = PANEL_NARROW
        if (panelW > 0 && main(rail, panelW) < MIN_MAIN) panelW = 0f

        // Room between the centred Home + search group (half [searchHalf] wide) and the window's end.
        fun endRoom(searchHalf: Float) = w / 2 - searchHalf - titleEndInset
        val search = when {
            w >= 1180f && endRoom(FIELD_HALF) >= TITLE_END_KEYS -> Search.FIELD
            w >= 1040f && endRoom(COMPACT_HALF) >= TITLE_END_KEYS -> Search.COMPACT
            else -> Search.ICON
        }
        val searchHalf = when (search) {
            Search.FIELD -> FIELD_HALF
            Search.COMPACT -> COMPACT_HALF
            Search.ICON -> ICON_HALF
        }
        val wave = (w * 0.2f).coerceIn(200f, 340f)
        val titleRoom = { slider: Boolean -> w - 2 * BAR_FRAME - barFixedWidth(wave, slider, tools = 4) - 12f }
        val volumeSlider = titleRoom(true) >= BAR_TITLE_MIN
        return Metrics(
            windowWidth = w,
            railWidth = rail,
            railExpanded = railExpanded,
            panelWidth = panelW,
            panelOpen = panelW > 0,
            mainWidth = main(rail, panelW),
            search = search,
            searchWidth = when (search) {
                Search.FIELD -> 420f
                Search.COMPACT -> 240f
                Search.ICON -> 44f
            },
            showGreeting = w >= 1120f && endRoom(searchHalf) >= TITLE_END_KEYS + TITLE_GREETING,
            waveWidth = wave,
            barVolumeSlider = volumeSlider,
            barTitleWidth = titleRoom(volumeSlider).coerceIn(0f, BAR_TITLE_MAX),
        )
    }

    // Home (44) + 8 + the search field, halved.
    private const val FIELD_HALF = (44f + 8f + 420f) / 2
    private const val COMPACT_HALF = (44f + 8f + 240f) / 2
    private const val ICON_HALF = (44f + 8f + 44f) / 2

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
