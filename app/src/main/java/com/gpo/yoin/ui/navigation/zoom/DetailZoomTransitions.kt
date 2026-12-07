package com.gpo.yoin.ui.navigation.zoom

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene

/**
 * The shell NavDisplay's transition choice for detail routes, in one place.
 *
 * Pages animate THEMSELVES ([DetailZoomPage]): the scene-level ContentTransform does nothing
 * visible ([stillTransform]) — every page of the stack stays composed and untransformed
 * ([PageStackScene]), and the page the transition moves ([DetailZoomController.movingPage]) zooms
 * (a route carrying a zoom key, opened from a card) or slides, on the entry's own transition
 * (which keeps the transition alive). A scene-level transform would carry the pages beneath along.
 */
internal object DetailZoomTransitions {
    /** NavEntry metadata key carrying a route's zoom key. */
    const val MetadataKey = "yoin.detailZoomKey"

    /** NavEntry metadata key carrying a page's identity (its route, unique per push). */
    const val PageKey = "yoin.detailPage"

    fun metadata(zoomKey: String?, page: String? = null): Map<String, Any> = buildMap {
        if (zoomKey != null) put(MetadataKey, zoomKey)
        if (page != null) put(PageKey, page)
    }

    fun zoomKeyOf(entry: NavEntry<*>?): String? = entry?.metadata?.get(MetadataKey) as? String

    fun pageKeyOf(entry: NavEntry<*>?): String? = entry?.metadata?.get(PageKey) as? String

    /** Every page held still at scene level; the page above (stack depth = z). */
    fun stillTransform(targetStackSize: Int): ContentTransform = ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = ExitTransition.None,
        targetContentZIndex = targetStackSize.coerceAtLeast(1).toFloat(),
        sizeTransform = null,
    )

    /** Kept for callers that name the zoom's own transform. */
    fun zoomTransform(targetStackSize: Int): ContentTransform = stillTransform(targetStackSize)

    /** Push: the page pushed (the target's top entry) moves; it zooms if it carries a zoom key. */
    fun <T : Any> AnimatedContentTransitionScope<Scene<T>>.push(
        controller: DetailZoomController,
        zoomEnabled: Boolean,
        orElse: () -> ContentTransform,
    ): ContentTransform {
        val top = targetState.entries.lastOrNull()
        val key = zoomKeyOf(top).takeIf { zoomEnabled }
        val page = pageKeyOf(top)
        controller.onTransition(key, predictive = false, page = page, aboveShell = targetState.entries.size == 2)
        return if (key != null || page != null) stillTransform(targetState.entries.size) else orElse()
    }

    /** Pop (button / arrow / 3-button back, or the predictive gesture): the page leaving moves. */
    fun <T : Any> AnimatedContentTransitionScope<Scene<T>>.pop(
        controller: DetailZoomController,
        zoomEnabled: Boolean,
        predictive: Boolean,
        orElse: () -> ContentTransform,
    ): ContentTransform {
        val top = initialState.entries.lastOrNull()
        val key = zoomKeyOf(top).takeIf { zoomEnabled }
        val page = pageKeyOf(top)
        controller.onTransition(key, predictive = predictive, page = page, aboveShell = initialState.entries.size == 2)
        return if (key != null || page != null) stillTransform(targetState.entries.size) else orElse()
    }
}
