package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion

data class MenuHeader(val coverUrl: String?, val title: String, val subtitle: String?, val round: Boolean = false)

data class MenuAction(val icon: ImageVector, val label: String, val keys: String? = null, val onClick: () -> Unit)

/** A right-click menu (prototype dkMenu): a head with the cover and title, then groups of actions. */
data class MenuSpec(val windowPosition: Offset, val header: MenuHeader?, val groups: List<List<MenuAction>>)

/**
 * Opens [build]'s menu on a secondary click (right-click, or a two-finger click) at the pointer.
 * [onOpen] receives the spec; the shell draws it with [ContextMenuPopup].
 */
fun Modifier.contextMenu(onOpen: (MenuSpec) -> Unit, build: (Offset) -> MenuSpec?): Modifier {
    val holder = arrayOfNulls<LayoutCoordinates>(1)
    return this.onGloballyPositioned { holder[0] = it }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) {
                    val local = e.changes.first().position
                    val origin = holder[0]?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
                    build(origin + local)?.let(onOpen)
                    e.changes.forEach { it.consume() }
                }
            }
        }
    }
}

@Composable
fun ContextMenuPopup(spec: MenuSpec, onDismiss: () -> Unit) {
    val provider = remember(spec) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val x = spec.windowPosition.x.toInt().coerceAtMost(windowSize.width - popupContentSize.width - 8).coerceAtLeast(8)
                val y = spec.windowPosition.y.toInt().let { if (it + popupContentSize.height > windowSize.height - 8) it - popupContentSize.height else it }
                return IntOffset(x, y.coerceAtLeast(8))
            }
        }
    }
    val enter = remember(spec) { Animatable(0f) }
    LaunchedEffect(spec) { enter.animateTo(1f, YoinMotion.fastSpatialSpring()) }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 8.dp,
            tonalElevation = 2.dp,
            modifier = Modifier.width(264.dp).graphicsLayer {
                alpha = enter.value.coerceIn(0f, 1f)
                val s = 0.92f + 0.08f * enter.value
                scaleX = s
                scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
            },
        ) {
            Column(Modifier.padding(vertical = 6.dp)) {
                spec.header?.let { h ->
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CoverImage(h.coverUrl, Modifier.size(40.dp), if (h.round) CircleShape else YoinArtworkShapes.Thumb, requestSize = 80.dp)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(h.title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            h.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
                spec.groups.forEachIndexed { gi, group ->
                    if (gi > 0 || spec.header != null) HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    group.forEach { a -> MenuRow(a) { onDismiss(); a.onClick() } }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(a: MenuAction, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(10.dp))
            .background(if (hovered) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(a.icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(a.label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        a.keys?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    Spacer(Modifier.height(0.dp))
}
