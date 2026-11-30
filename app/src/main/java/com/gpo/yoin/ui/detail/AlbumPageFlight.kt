package com.gpo.yoin.ui.detail

import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.component.pointerPressPreview
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.toSize
import com.gpo.yoin.ui.theme.withTabularFigures
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/**
 * The album page's page-0 → page-1 hand-off (owner 2026-10-29): the hero cover
 * travels with the pager drag to its place on the scrapbook page, instead of
 * sliding away with page 0 and arriving again. Last Play stays put on each page
 * (owner review: only the art moves).
 *
 * Both ends report their resting rects here (page offset taken out, so the
 * values hold still while the pager moves); the flight is read in layout/draw
 * only, from [pageFraction]. Rects are in the album content box's coordinates.
 */
@Stable
internal class AlbumPageFlight(
    val pageFraction: () -> Float,
    private val pageWidthPx: Float,
    private val rtl: Boolean,
    // Whether the cover flies at all (not under reduced motion, where page 0
    // slides away and the scrapbook keeps its own cover showing). It flies from
    // the hero at rest and from the stamp alike (owner 2026-11-06).
    val flies: () -> Boolean,
    // Tapping the hero's Last Play: to the scrapbook page, where it reads in full.
    val openScrapbook: () -> Unit,
) {
    var origin by mutableStateOf(Offset.Zero)
    var coverTarget by mutableStateOf<Rect?>(null)
    var coverTargetTilt by mutableFloatStateOf(0f)

    /** The pager's box (under the header), in content-box coordinates; null until placed. */
    var pageViewport by mutableStateOf<Rect?>(null)

    /** Eased 0..1 page progress (0 = page 0 at rest). */
    fun t(): Float = pageFraction().coerceIn(0f, 1f)

    /**
     * Only to a scrapbook cover in view: scrolled down the scrapbook (to its receipt), its
     * cover sits above the page, and flying there sent the hero up through the header and
     * off the top of the screen (owner 2026-11-25). Then the cover slides away with page 0
     * as it does under reduced motion, and the scrapbook keeps its own cover showing.
     */
    fun coverFlying(): Boolean {
        val target = coverTarget ?: return false
        return flies() && albumPageFlightLands(target, pageViewport)
    }

    /**
     * Where the cover leaves from right now, in content-box coordinates: the hero's middle, or the stamp when
     * pulled up. Set by the album page (it holds the bar geometry); null before that is laid out.
     */
    var coverFrom: () -> Rect? = { null }

    /**
     * The flying cover's rect and tilt while it is in the air ([coverFlying], strictly between the pages), else
     * null: the same path [AlbumFlyingCover] draws it on. Page 1's paper keeps its dots off it — the cover flies
     * under the pager (its Surface would take the pull-up's touches), and the dots of the sliding-in page were
     * printed over the art (owner 2026-11-30).
     */
    fun coverInFlight(): Pair<Rect, Float>? {
        if (!coverFlying()) return null
        val target = coverTarget ?: return null
        val t = t()
        if (t <= 0f || t >= 0.999f) return null
        val from = coverFrom() ?: return null
        return lerpRect(from, target, t) to coverTargetTilt * t
    }

    /** Records the pager's box: the cover only flies to a target inside it ([coverFlying]). */
    fun recordViewport(coordinates: LayoutCoordinates) {
        val topLeft = coordinates.positionInRoot() - origin
        pageViewport = Rect(topLeft, coordinates.size.toSize())
    }

    /** [coordinates] of a page-[page] node, as its rect at rest in content-box coordinates. */
    fun restRect(coordinates: LayoutCoordinates, page: Int): Rect {
        // Not boundsInRoot: that clips to the screen, and mid-swipe both pages are part off it.
        val bounds = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
        val dir = if (rtl) -1f else 1f
        // Page 0 sits f pages to the start; page 1 (1 − f) pages to the end.
        val dx = if (page == 0) t() * pageWidthPx * dir else -(1f - t()) * pageWidthPx * dir
        return Rect(
            (bounds.left + dx - origin.x).roundToInt().toFloat(),
            (bounds.top - origin.y).roundToInt().toFloat(),
            (bounds.right + dx - origin.x).roundToInt().toFloat(),
            (bounds.bottom - origin.y).roundToInt().toFloat(),
        )
    }
}

/**
 * Page 0's hero text while its cover flies: gone a third of the way in, so it never
 * slides across the cover on its way to page 1. 1 when nothing flies.
 */
internal fun albumHeroPageFade(flight: AlbumPageFlight?): Float =
    if (flight == null || !flight.coverFlying()) 1f else (1f - flight.t() * 3.5f).coerceIn(0f, 1f)

internal val LocalAlbumPageFlight = staticCompositionLocalOf<AlbumPageFlight?> { null }

/**
 * Whether the cover can land on [target]: wholly inside the page [viewport] (a little rounding
 * aside). A scrapbook scrolled even part way past its cover puts the target under the header or
 * above the screen, where the flight would show the cover over the header. No viewport yet: lands.
 */
internal fun albumPageFlightLands(target: Rect, viewport: Rect?): Boolean {
    if (viewport == null) return true
    val slack = 1f
    return target.top >= viewport.top - slack &&
        target.bottom <= viewport.bottom + slack &&
        target.left >= viewport.left - slack &&
        target.right <= viewport.right + slack
}

internal fun lerpRect(a: Rect, b: Rect, t: Float): Rect =
    Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))

/** Records the content box's root offset, the frame every flight rect is in. */
internal fun Modifier.albumPageFlightOrigin(flight: AlbumPageFlight?): Modifier =
    if (flight == null) this else onGloballyPositioned { flight.origin = it.positionInRoot() }

@Composable
private fun AlbumHeroLastPlayStyle(): TextStyle =
    MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium).withTabularFigures()

/** "Yesterday 12:02" on the phone hero's track-count line: caption-less, day and time both in the line's ink. */
@Composable
internal fun AlbumHeroLastPlay(epochMillis: Long, interactive: Boolean, modifier: Modifier = Modifier) {
    val flight = LocalAlbumPageFlight.current
    val (day, time) = albumLastPlayLabels(epochMillis, LocalContext.current.resources)
    val interaction = remember { MutableInteractionSource() }
    Text(
        text = "$day $time",
        style = AlbumHeroLastPlayStyle(),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        // Tapping it opens the scrapbook page, where it reads in full.
        modifier = if (flight == null) {
            modifier
        } else {
            // Text, not a tile: no square ripple behind it (a pointer's wash keeps rounded corners).
            modifier
                .pointerPressPreview(interaction, shape = YoinShapeTokens.Small, enabled = interactive)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = interactive,
                    role = Role.Button,
                    onClick = flight.openScrapbook,
                )
        },
    )
}
