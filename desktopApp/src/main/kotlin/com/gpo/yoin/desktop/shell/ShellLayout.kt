package com.gpo.yoin.desktop.shell

/**
 * The window's layout rules, in dp, as one pure function so they are unit-tested (the prototype's
 * dkGeo for V1 "Tinted rooms", plus the owner's narrow-window rules of 2026-12-03):
 *
 *  - one top row ([TOP_ROW]) on the traffic lights' axis; a bottom bar ([BOTTOM_BAR]); the rail on the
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
    /** The bar's icon keys (play mode, speaker, Note, panel, queue, devices, Focus) and their gaps. */
    const val BAR_KEY = 32f
    const val BAR_KEYS = 7
    const val BAR_KEY_GAP = 4f
    const val BAR_VOLUME_SLIDER = 92f
    const val BAR_PADDING = 16f
    /** The two time labels and their gaps either side of the wave. */
    const val BAR_TIMES = 96f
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
        /** Bottom bar: the wave's length, and whether the left block keeps its score cookie. */
        val waveWidth: Float,
        val barShowsScore: Boolean,
        /** Bottom bar: the volume slider beside the speaker key (else the key alone mutes). */
        val barVolumeSlider: Boolean,
        /** Bottom bar: the room each side of the centre column (the song block's max width). */
        val barSideWidth: Float,
    )

    fun compute(windowWidth: Float, railExpandedWanted: Boolean, panelOpenWanted: Boolean): Metrics {
        val w = windowWidth.coerceAtLeast(MIN_WINDOW_W)
        fun main(rail: Float, panel: Float) = w - GAP - rail - GAP - (if (panel > 0) panel + GAP else 0f) - GAP

        var railExpanded = railExpandedWanted
        var panelW = if (panelOpenWanted) PANEL_WIDE else 0f
        if (railExpanded && main(RAIL_EXPANDED, panelW) < MIN_MAIN) railExpanded = false
        val rail = if (railExpanded) RAIL_EXPANDED else RAIL_COLLAPSED
        if (panelW > 0 && main(rail, panelW) < MIN_MAIN) panelW = PANEL_NARROW
        if (panelW > 0 && main(rail, panelW) < MIN_MAIN) panelW = 0f

        val search = when {
            w >= 1180f -> Search.FIELD
            w >= 1040f -> Search.COMPACT
            else -> Search.ICON
        }
        val volumeSlider = w >= 1180f
        val rightGroup = BAR_KEYS * BAR_KEY + (BAR_KEYS - 1) * BAR_KEY_GAP + if (volumeSlider) BAR_VOLUME_SLIDER + 8f else 0f
        // The centre column is centred on the window: the wave gives way to the right group.
        val wave = (w * 0.3f).coerceIn(240f, 520f)
            .coerceAtMost(w - 2 * (rightGroup + BAR_PADDING + 24f) - BAR_TIMES)
            .coerceAtLeast(160f)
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
            showGreeting = w >= 1120f,
            waveWidth = wave,
            barShowsScore = w >= 1040f,
            barVolumeSlider = volumeSlider,
            barSideWidth = (w - wave - BAR_TIMES) / 2 - BAR_PADDING - 16f,
        )
    }

    /** Home's columns: two side by side once the main page is wide enough (prototype: 1080 inner). */
    fun homeTwoColumns(mainWidth: Float): Boolean = mainWidth - 64f >= 1000f

    /** Grid columns for a cell [cell] wide (with [gap]) in [width]. */
    fun gridColumns(width: Float, cell: Float, gap: Float = 12f, min: Int = 2): Int =
        ((width + gap) / (cell + gap)).toInt().coerceAtLeast(min)
}
