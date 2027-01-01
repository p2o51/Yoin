package com.gpo.yoin.desktop.shell

/**
 * The window's layout rules, in dp, as one pure function so they are unit-tested (the prototype's
 * dkGeo for V1 "Tinted rooms", plus the owner's narrow-window rules of 2026-12-03):
 *
 *  - one top row ([TOP_ROW]) on the traffic lights' axis; a bottom bar ([BOTTOM_BAR], a framed room); the Library panel
 *    on the left, the main page, the optional right panel; [GAP] between the tinted rooms;
 *  - the Library panel (YOI-93, Spotify's "Your Library") is always there: collapsed it is the rail of covers
 *    ([RAIL_COLLAPSED]); open it is [LIBRARY_MIN_OPEN]…[maxLibraryWidth] wide, set by dragging the gap beside it
 *    (below [snapToRail] it snaps back to the rail); the main page takes the rest;
 *  - the main page keeps at least [MIN_MAIN]: as the window narrows the open Library narrows, then collapses to the
 *    rail, then the panel narrows, then it closes (the owner's choices are kept; they come back when there's room);
 *  - the search field shrinks with the window, down to an oval with the magnifier (51, YOI-250);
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
    /** The open Library panel's least width (its title row and filter chips fit) and its first width. */
    const val LIBRARY_MIN_OPEN = 264f
    const val LIBRARY_DEFAULT = 320f
    /** The open Library panel's most: this share of the window. */
    const val LIBRARY_MAX_SHARE = 0.45f
    const val PANEL_WIDE = 360f
    const val PANEL_NARROW = 312f
    const val MIN_MAIN = 560f

    /** The album page shows its scrapbook beside the list only from this main width. */
    const val ALBUM_SIDE_BY_SIDE = 820f

    /**
     * Search puts Best match (360) beside Songs only from this main width: there a song's title still has about 190 —
     * some 13 Chinese characters or 25 letters — after its cover, time and the paddings. Narrower, it goes above them.
     */
    const val SEARCH_SIDE_BY_SIDE = 720f

    enum class Search { FIELD, COMPACT, OVAL }

    data class Metrics(
        val windowWidth: Float,
        /** The Library panel's width: [RAIL_COLLAPSED] (covers only) or its open width. */
        val libraryWidth: Float,
        /** The Library panel is open (names, filters, its search), not the rail. */
        val libraryOpen: Boolean,
        /** The most the Library panel may be dragged to in this window (the main page keeps [MIN_MAIN]). */
        val libraryMaxWidth: Float,
        val panelWidth: Float,
        val panelOpen: Boolean,
        /** The main page beside the Library panel. */
        val mainWidth: Float,
        val search: Search,
        val searchWidth: Float,
        /** Bottom bar: the wave's length (prototype dkBar3: 20 % of the window, 200…340). */
        val waveWidth: Float,
        /** Bottom bar: the volume slider beside the speaker key (else the key alone mutes). */
        val barVolumeSlider: Boolean,
        /** Bottom bar: the most the title / artist block takes. */
        val barTitleWidth: Float,
    )

    /** Memories in the top row (YOI-250): a small fan of covers and the down arrow. */
    const val MEMORIES_KEY = 72f

    /** The top row's end group: Memories, shortcuts, settings, avatar, their gaps and the end margin. */
    const val TITLE_END_KEYS = MEMORIES_KEY + 4f + 150f

    /**
     * [titleEndInset]: what the system's caption buttons take at the top row's end (Windows' minimise / maximise /
     * close, 51 YOI-75); the centred search gives way so the end group never runs under them.
     */
    fun compute(
        windowWidth: Float,
        libraryOpenWanted: Boolean,
        panelOpenWanted: Boolean,
        libraryWidthWanted: Float = LIBRARY_DEFAULT,
        titleEndInset: Float = 0f,
    ): Metrics {
        val w = windowWidth.coerceAtLeast(MIN_WINDOW_W)
        fun main(library: Float, panel: Float) = w - GAP - library - GAP - (if (panel > 0) panel + GAP else 0f) - GAP

        var panelW = if (panelOpenWanted) PANEL_WIDE else 0f
        var library = if (libraryOpenWanted) libraryWidthWanted.coerceIn(LIBRARY_MIN_OPEN, maxLibraryWidth(w)) else RAIL_COLLAPSED
        // The open Library gives way first: narrower, down to its least, then the rail.
        if (library > RAIL_COLLAPSED && main(library, panelW) < MIN_MAIN) {
            library = (library - (MIN_MAIN - main(library, panelW))).coerceAtLeast(LIBRARY_MIN_OPEN)
            if (main(library, panelW) < MIN_MAIN) library = RAIL_COLLAPSED
        }
        if (panelW > 0 && main(library, panelW) < MIN_MAIN) panelW = PANEL_NARROW
        if (panelW > 0 && main(library, panelW) < MIN_MAIN) panelW = 0f
        val libraryMax = (w - GAP - GAP - (if (panelW > 0) panelW + GAP else 0f) - GAP - MIN_MAIN).coerceAtMost(maxLibraryWidth(w))

        // Room between the centred Home + search group (half [searchHalf] wide) and the window's end.
        fun endRoom(searchHalf: Float) = w / 2 - searchHalf - titleEndInset
        val search = when {
            w >= 1180f && endRoom(FIELD_HALF) >= TITLE_END_KEYS -> Search.FIELD
            w >= 1040f && endRoom(COMPACT_HALF) >= TITLE_END_KEYS -> Search.COMPACT
            else -> Search.OVAL
        }
        val wave = (w * 0.2f).coerceIn(200f, 340f)
        val titleRoom = { slider: Boolean -> w - 2 * BAR_FRAME - barFixedWidth(wave, slider, tools = 4) - 12f }
        val volumeSlider = titleRoom(true) >= BAR_TITLE_MIN
        return Metrics(
            windowWidth = w,
            libraryWidth = library,
            libraryOpen = library > RAIL_COLLAPSED,
            libraryMaxWidth = libraryMax.coerceAtLeast(RAIL_COLLAPSED),
            panelWidth = panelW,
            panelOpen = panelW > 0,
            mainWidth = main(library, panelW),
            search = search,
            searchWidth = when (search) {
                Search.FIELD -> 420f
                Search.COMPACT -> 240f
                Search.OVAL -> SEARCH_OVAL
            },
            waveWidth = wave,
            barVolumeSlider = volumeSlider,
            barTitleWidth = titleRoom(volumeSlider).coerceIn(0f, BAR_TITLE_MAX),
        )
    }

    /** The open Library panel's most in a window [windowWidth] wide. */
    fun maxLibraryWidth(windowWidth: Float): Float = windowWidth * LIBRARY_MAX_SHARE

    /** A drag of the gap beside the Library to [raw] dp: under [snapToRail] it is the rail, else held within [LIBRARY_MIN_OPEN]…[max]. */
    fun dragWidth(raw: Float, max: Float): Float =
        if (raw < snapToRail) RAIL_COLLAPSED else raw.coerceIn(LIBRARY_MIN_OPEN, max.coerceAtLeast(LIBRARY_MIN_OPEN))

    /** Dragged narrower than this, the Library snaps to its rail (half way between the rail and its least open width). */
    val snapToRail: Float get() = (RAIL_COLLAPSED + LIBRARY_MIN_OPEN) / 2

    /** The search field at its least: an oval, still wider than a round key. */
    const val SEARCH_OVAL = 72f

    // Home (44) + 8 + the search field, halved.
    private const val FIELD_HALF = (44f + 8f + 420f) / 2
    private const val COMPACT_HALF = (44f + 8f + 240f) / 2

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
