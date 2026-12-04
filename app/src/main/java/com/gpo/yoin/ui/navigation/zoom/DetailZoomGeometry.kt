package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.util.lerp

/**
 * Where the card a page zooms out of sits, in window pixels: the whole artwork
 * ([container], the backdrop shape included where Home draws one) and the cover
 * inside it ([cover]), whose corner is [coverCornerPx]. [visibleFraction] is how
 * much of [container] the window shows (a card scrolled half out of its shelf).
 */
internal data class DetailZoomSourceRects(
    val container: Rect,
    val cover: Rect,
    val coverCornerPx: Float,
    val visibleFraction: Float,
)

/**
 * One frame of a page's zoom, everything the draw needs and nothing it computes:
 *
 * - the page layer: [scale] about the page's top-start corner, then [translation]
 *   (page pixels), clipped to [clip] (page-local, before the transform) with a
 *   [clipCornerPx] corner, at [alpha]; no clip at rest ([clips] false);
 * - the card's last picture over it: drawn at [snapshotOffset] (page pixels) scaled
 *   by [snapshotScale], clipped to [snapshotClip] (page pixels, the clip on screen),
 *   at [snapshotAlpha];
 * - the scrim over the page beneath, at [scrimAlpha].
 */
internal data class DetailZoomFrame(
    val scale: Float,
    val translation: Offset,
    val clips: Boolean,
    val clip: Rect,
    val clipCornerPx: Float,
    val alpha: Float,
    val snapshotAlpha: Float,
    val snapshotScale: Float,
    val snapshotOffset: Offset,
    val snapshotClip: Rect,
    val snapshotClipCornerPx: Float,
    val scrimAlpha: Float,
) {
    companion object {
        val Rest = DetailZoomFrame(
            scale = 1f,
            translation = Offset.Zero,
            clips = false,
            clip = Rect.Zero,
            clipCornerPx = 0f,
            alpha = 1f,
            snapshotAlpha = 0f,
            snapshotScale = 1f,
            snapshotOffset = Offset.Zero,
            snapshotClip = Rect.Zero,
            snapshotClipCornerPx = 0f,
            scrimAlpha = 0f,
        )
    }
}

/**
 * The zoom's geometry, pure (DetailZoomGeometryTest). `t` is the page's zoom
 * progress: 0 = folded into the card, 1 = the page at rest. All rects are in the
 * page's own pixels (the page box is laid out at [page]; at rest it is untransformed).
 *
 * The page's hero cover ([anchor]) rides from the card's cover to its own place
 * and the page scales with it, so the cover the eye follows never jumps; the clip
 * opens from the card's whole artwork to the page; the card's picture fades out
 * over the first stretch of the way (back: fades in over the last). Without a
 * usable card it zooms out of the page's own middle and fades instead
 * ([fallbackFrame]); under reduced motion it only crossfades ([reducedFrame]).
 */
internal object DetailZoomGeometry {
    /**
     * The page's hero cover when it is a real, resting hero (wide enough to carry
     * the zoom); otherwise the top full-width square of the page — what an
     * aspect-fill of the page into the card shows (iOS's zoom without a match).
     */
    fun anchorFor(page: Rect, hero: Rect?): Rect {
        val usable = hero != null &&
            hero.width >= page.width * DetailZoomTokens.MinHeroWidthFraction &&
            hero.height > 0f &&
            hero.overlaps(page)
        return if (usable) {
            hero!!
        } else {
            Rect(page.left, page.top, page.right, page.top + page.width)
        }
    }

    /** Whether a card can carry the zoom: on screen enough to fly to and from. */
    fun sourceUsable(source: DetailZoomSourceRects?): Boolean =
        source != null &&
            source.cover.width > 0f &&
            source.container.width > 0f &&
            source.visibleFraction >= DetailZoomTokens.MinVisibleFraction

    fun zoomFrame(
        t: Float,
        page: Rect,
        anchor: Rect,
        source: DetailZoomSourceRects,
        endCornerPx: Float,
    ): DetailZoomFrame {
        val p = t.coerceIn(0f, 1f)
        if (p >= 1f) return DetailZoomFrame.Rest
        // The hero, now: from the card's cover to its own rest.
        val anchorNow = lerpRect(source.cover, anchor, p)
        val scale = anchorNow.width / anchor.width
        val anchorLocal = anchor.topLeft - page.topLeft
        val translation = (anchorNow.topLeft - page.topLeft) - anchorLocal * scale
        // The clip on screen, from the card's whole artwork to the page.
        val clipOnScreen = lerpRect(source.container, page, p)
        val cornerOnScreen = lerp(source.coverCornerPx, endCornerPx, p)
        // Kept inside the page: past its edge there is nothing to round, and a corner
        // drawn out there would leave the page's own edge square.
        val clipLocal = Rect(
            offset = (clipOnScreen.topLeft - page.topLeft - translation) / scale,
            size = clipOnScreen.size / scale,
        ).intersect(Rect(Offset.Zero, page.size))
        // The card's picture rides with the hero: its cover stays on the page's cover.
        val snapshotScale = anchorNow.width / source.cover.width
        val snapshotOffset = (anchorNow.topLeft - page.topLeft) -
            (source.cover.topLeft - source.container.topLeft) * snapshotScale
        return DetailZoomFrame(
            scale = scale,
            translation = translation,
            clips = true,
            clip = clipLocal,
            clipCornerPx = cornerOnScreen / scale,
            // The page comes up under the card's picture (whose shape is not the clip's: the
            // backdrop's lobes, the cover's rounded corners), so nothing of it shows around them.
            alpha = smoothStep(0f, DetailZoomTokens.PageFadeInEnd, p),
            snapshotAlpha = 1f - smoothStep(0f, DetailZoomTokens.SnapshotFadeEnd, p),
            snapshotScale = snapshotScale,
            snapshotOffset = snapshotOffset,
            snapshotClip = clipOnScreen.translate(-page.left, -page.top),
            snapshotClipCornerPx = cornerOnScreen,
            scrimAlpha = DetailZoomTokens.ScrimAlpha * p,
        )
    }

    /** No card to grow from (or land in): the page grows out of its own middle and fades. */
    fun fallbackFrame(t: Float, page: Rect, endCornerPx: Float): DetailZoomFrame {
        val p = t.coerceIn(0f, 1f)
        if (p >= 1f) return DetailZoomFrame.Rest
        val scale = lerp(DetailZoomTokens.FallbackScale, 1f, p)
        val center = Offset(page.width / 2f, page.height / 2f)
        return DetailZoomFrame.Rest.copy(
            scale = scale,
            translation = center * (1f - scale),
            clips = true,
            clip = Rect(Offset.Zero, page.size),
            clipCornerPx = endCornerPx / scale,
            alpha = smoothStep(0f, DetailZoomTokens.FallbackFadeEnd, p),
            scrimAlpha = DetailZoomTokens.ScrimAlpha * p,
        )
    }

    /** Reduced motion: nothing moves, the page crossfades over the one beneath. */
    fun reducedFrame(t: Float): DetailZoomFrame {
        val p = t.coerceIn(0f, 1f)
        if (p >= 1f) return DetailZoomFrame.Rest
        return DetailZoomFrame.Rest.copy(alpha = p)
    }

    /** Share of [full] the window shows ([visible] is [full] clipped by its parents). */
    fun visibleFraction(full: Rect, visible: Rect): Float {
        val area = full.width * full.height
        if (area <= 0f) return 0f
        val shown = visible.intersect(full)
        if (shown.width <= 0f || shown.height <= 0f) return 0f
        return ((shown.width * shown.height) / area).coerceIn(0f, 1f)
    }

    internal fun lerpRect(a: Rect, b: Rect, t: Float): Rect = Rect(
        left = lerp(a.left, b.left, t),
        top = lerp(a.top, b.top, t),
        right = lerp(a.right, b.right, t),
        bottom = lerp(a.bottom, b.bottom, t),
    )

    internal fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
