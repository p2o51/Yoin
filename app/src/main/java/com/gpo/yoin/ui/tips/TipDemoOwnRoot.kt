package com.gpo.yoin.ui.tips

import android.annotation.SuppressLint
import android.content.Context
import android.view.WindowInsets as PlatformWindowInsets
import android.widget.FrameLayout
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.gpo.yoin.ui.component.seamBoundary
import kotlin.math.roundToInt

/**
 * The demo phone's screen as a view of its own, for a scene whose parts meet in root coordinates: Now Playing's
 * lights, its return mark, Focus's ink. Under [DemoPhone]'s scale layer those come out in the page's pixels, not
 * the phone's. Here nothing is scaled: the root is the phone's own frame and the density is what makes [screenWidth]
 * fit it, so the same layout comes out, a shader runs over the small phone alone, and root px are the phone's.
 */
@Composable
internal fun DemoOwnRootScreen(targets: DemoTargets, screenWidth: Dp, content: @Composable BoxScope.() -> Unit) {
    val shown by rememberUpdatedState(content)
    val parent = rememberCompositionContext()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .then(KeepBringIntoViewInside)
            .seamBoundary(),
    ) {
        val page = LocalDensity.current
        val size = IntSize(constraints.maxWidth, constraints.maxHeight)
        val scale = size.width / with(page) { screenWidth.toPx() }
        val density = remember(page, scale) { Density(page.density * scale, page.fontScale) }
        val windowInfo = remember(size) {
            object : WindowInfo {
                override val isWindowFocused = true
                override val containerSize = size
            }
        }
        val screen by rememberUpdatedState<@Composable () -> Unit>({
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalWindowInfo provides windowInfo,
                // The page's activity is not the phone's: Focus would hide its status bar.
                LocalActivity provides null,
            ) {
                DemoWindow(
                    targets = targets,
                    widthDp = screenWidth.value.roundToInt(),
                    heightDp = (size.height / density.density).roundToInt(),
                    content = { shown() },
                )
            }
        })
        AndroidView(
            factory = { context -> DemoScreenView(context, parent) { screen() } },
            update = { it.insetScale = scale },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Holds the phone's screen and hands it the window's insets at the phone's scale (they are the page's, in full px). */
@SuppressLint("ViewConstructor")
private class DemoScreenView(
    context: Context,
    parent: CompositionContext,
    content: @Composable () -> Unit,
) : FrameLayout(context) {
    var insetScale = 1f
        set(value) {
            if (field == value) return
            field = value
            ViewCompat.requestApplyInsets(this)
        }

    init {
        addView(
            ComposeView(context).apply {
                setParentCompositionContext(parent)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
                setContent(content)
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
    }

    override fun dispatchApplyWindowInsets(insets: PlatformWindowInsets): PlatformWindowInsets {
        // The window's own, not what is left of them where the phone sits on the page.
        val window = ViewCompat.getRootWindowInsets(this) ?: WindowInsetsCompat.toWindowInsetsCompat(insets, this)
        val bars = WindowInsetsCompat.Builder()
        listOf(
            WindowInsetsCompat.Type.statusBars(),
            WindowInsetsCompat.Type.navigationBars(),
            WindowInsetsCompat.Type.captionBar(),
        ).forEach { type ->
            bars.setInsets(type, window.getInsets(type).scaled())
            bars.setInsetsIgnoringVisibility(type, window.getInsetsIgnoringVisibility(type).scaled())
            bars.setVisible(type, window.isVisible(type))
        }
        bars.build().toWindowInsets()?.let { super.dispatchApplyWindowInsets(it) }
        return insets
    }

    private fun Insets.scaled() = Insets.of(
        (left * insetScale).roundToInt(),
        (top * insetScale).roundToInt(),
        (right * insetScale).roundToInt(),
        (bottom * insetScale).roundToInt(),
    )
}

/** An own-root phone's screen ([DemoPhone] `ownRoot`) in its own px, for a script that speaks to the app's parts in root px. */
internal class DemoFrame {
    var size: IntSize = IntSize.Zero
    var density: Density = Density(1f)

    /** Part [key]'s bounds in root px. */
    fun rectOf(finger: DemoFinger, key: String): Rect {
        val from = finger.at(key, 0f, 0f)
        val to = finger.at(key, 1f, 1f)
        return Rect(from.x * size.width, from.y * size.height, to.x * size.width, to.y * size.height)
    }
}

/** Keeps [frame] told of the screen it is on. */
@Composable
internal fun BoxScope.DemoFrameReader(frame: DemoFrame) {
    frame.density = LocalDensity.current
    Box(modifier = Modifier.matchParentSize().onSizeChanged { frame.size = it })
}
