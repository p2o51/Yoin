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
 * A route carrying a zoom key (opened from a card, [DetailZoomController.claim])
 * zooms: the ContentTransform itself does nothing visible — both pages stay
 * composed, untransformed, for as long as the page's own zoom progress runs
 * ([DetailZoomPage] animates on the entry's transition, which keeps the transition
 * alive), the page drawn above. Every other push / pop takes [orElse] (the slide).
 */
internal object DetailZoomTransitions {
    /** NavEntry metadata key carrying a route's zoom key. */
    const val MetadataKey = "yoin.detailZoomKey"

    fun metadata(zoomKey: String?): Map<String, Any> =
        if (zoomKey == null) emptyMap() else mapOf(MetadataKey to zoomKey)

    fun zoomKeyOf(entry: NavEntry<*>?): String? = entry?.metadata?.get(MetadataKey) as? String

    /** Both pages held still for the page's zoom; the page above (stack depth = z). */
    fun zoomTransform(targetStackSize: Int): ContentTransform = ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = ExitTransition.None,
        targetContentZIndex = targetStackSize.coerceAtLeast(1).toFloat(),
        sizeTransform = null,
    )

    /** Push: the page pushed (the target's top entry) decides. */
    fun <T : Any> AnimatedContentTransitionScope<Scene<T>>.push(
        controller: DetailZoomController,
        zoomEnabled: Boolean,
        orElse: () -> ContentTransform,
    ): ContentTransform {
        val key = zoomKeyOf(targetState.entries.lastOrNull()).takeIf { zoomEnabled }
        controller.onTransition(key, predictive = false)
        return if (key != null) zoomTransform(targetState.entries.size) else orElse()
    }

    /** Pop (button / arrow / 3-button back, or the predictive gesture): the page leaving decides. */
    fun <T : Any> AnimatedContentTransitionScope<Scene<T>>.pop(
        controller: DetailZoomController,
        zoomEnabled: Boolean,
        predictive: Boolean,
        orElse: () -> ContentTransform,
    ): ContentTransform {
        val key = zoomKeyOf(initialState.entries.lastOrNull()).takeIf { zoomEnabled }
        controller.onTransition(key, predictive = predictive)
        return if (key != null) zoomTransform(targetState.entries.size) else orElse()
    }
}
