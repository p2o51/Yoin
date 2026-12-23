package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.roundToIntRect
import com.gpo.yoin.ui.component.LocalYoinMenuHost
import com.gpo.yoin.ui.component.YoinMenuHost
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotionSpeed

/**
 * [content] with its dropdown menus opening on the demo phone's own screen: a menu's popup is a window over the
 * whole tip page, at full size. The menu itself is the app's, placed by Material's own popup rule.
 */
@Composable
internal fun DemoMenuHost(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val host = remember { DemoMenus() }
    Box(modifier = modifier.fillMaxSize().onGloballyPositioned { host.screen = it }) {
        CompositionLocalProvider(LocalYoinMenuHost provides host) { content() }
        host.Shown()
    }
}

private class DemoMenus : YoinMenuHost {
    var screen: LayoutCoordinates? = null
    private val menus = mutableStateListOf<DemoMenu>()

    @Composable
    override fun Menu(expanded: Boolean, onDismissRequest: () -> Unit, offset: DpOffset, menu: @Composable () -> Unit) {
        val entry = remember { DemoMenu() }
        val locals = currentCompositionLocalContext
        SideEffect {
            entry.locals = locals
            entry.offset = offset
            entry.dismiss = onDismissRequest
            entry.menu = menu
            entry.open.targetState = expanded
        }
        DisposableEffect(entry) {
            menus += entry
            onDispose { menus -= entry }
        }
        // The popup's anchor is what it is written in, as a popup's is.
        Layout(modifier = Modifier.onGloballyPositioned { entry.report(it.parentLayoutCoordinates, screen) }) { _, _ ->
            layout(0, 0) {}
        }
    }

    @Composable
    fun Shown() {
        menus.forEach { entry ->
            key(entry) {
                val locals = entry.locals
                if (locals != null && (entry.open.currentState || entry.open.targetState)) {
                    CompositionLocalProvider(locals) { ShownMenu(entry) }
                }
            }
        }
    }
}

private class DemoMenu {
    val open = MutableTransitionState(false)
    var anchor by mutableStateOf(IntRect.Zero)
    var locals by mutableStateOf<CompositionLocalContext?>(null)
    var offset by mutableStateOf(DpOffset.Zero)
    var dismiss by mutableStateOf({})
    var menu by mutableStateOf<@Composable () -> Unit>({})

    fun report(part: LayoutCoordinates?, screen: LayoutCoordinates?) {
        if (part?.isAttached != true || screen?.isAttached != true) return
        anchor = screen.localBoundingBoxOf(part, clipBounds = false).roundToIntRect()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShownMenu(entry: DemoMenu) {
    val place = MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below, entry.offset)
    val outside = if (entry.open.targetState) {
        Modifier.pointerInput(entry) { detectTapGestures { entry.dismiss() } }
    } else {
        Modifier
    }
    Box(modifier = Modifier.fillMaxSize().then(outside))
    Layout(
        content = {
            AnimatedVisibility(
                visibleState = entry.open,
                enter = YoinMotion.scaleIn(
                    role = YoinMotionRole.Expressive,
                    speed = YoinMotionSpeed.Fast,
                    initialScale = MenuClosedScale,
                    transformOrigin = MenuOrigin,
                ) + YoinMotion.fadeIn(YoinMotionRole.Expressive, YoinMotionSpeed.Fast),
                exit = YoinMotion.scaleOut(
                    role = YoinMotionRole.Expressive,
                    speed = YoinMotionSpeed.Fast,
                    targetScale = MenuClosedScale,
                    transformOrigin = MenuOrigin,
                ) + YoinMotion.fadeOut(YoinMotionRole.Expressive, YoinMotionSpeed.Fast),
            ) {
                Box(modifier = Modifier.width(IntrinsicSize.Max)) { entry.menu() }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val menu = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val screen = IntSize(constraints.maxWidth, constraints.maxHeight)
        layout(screen.width, screen.height) {
            menu.place(place.calculatePosition(entry.anchor, screen, layoutDirection, IntSize(menu.width, menu.height)))
        }
    }
}

/** Material's menu opens from 80%, out of its corner by the button. */
private const val MenuClosedScale = 0.8f
private val MenuOrigin = TransformOrigin(1f, 0f)
