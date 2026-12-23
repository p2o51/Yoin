@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.positionInWindow
import com.gpo.yoin.ui.library.floatingBottomGroupContentPadding
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.navigation.back.MemoryDeckPredictiveBack
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Everything the Inbox draws over the page: the wash behind an opened piece, that piece, and the pieces in the air. */
@Composable
internal fun InboxOverlay(stage: InboxStage, springs: InboxSprings) {
    val density = LocalDensity.current
    val top = WindowInsets.topBars.getTop(density).toFloat()
    val bar = floatingBottomGroupContentPadding()
    val window = LocalWindowInfo.current.containerSize
    // Everything here is laid by its place on the screen, whichever way the layout reads.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        // A tablet's lies in the middle of the window, wherever in it this page is.
        val at = stage.overlay?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
        val middle = Offset(window.width / 2f - at.x, window.height / 2f - at.y).takeIf { maxWidth >= InboxCardInTheMiddle }
        val room = with(density) { InboxCardRoom(size, top, size.height - (bar - 8.dp).toPx(), middle) }
        InboxOverlayLayers(stage, room, springs)
    }
}

/** From this wide on, an opened piece lies in the middle of the window; narrower, at the bottom. */
private val InboxCardInTheMiddle = 600.dp

@Composable
private fun InboxOverlayLayers(stage: InboxStage, room: InboxCardRoom, springs: InboxSprings) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val open = stage.open
    if (stage.cards.isNotEmpty()) {
        val close = stringResource(R.string.inbox_cd_close_sheet)
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(scheme.surfaceContainerLow, alpha = 0.7f * (stage.cards.maxOfOrNull { it.shade } ?: 0f)) }
                .noRippleClickable(remember { MutableInteractionSource() }, enabled = open != null) {
                    haptics.performTick()
                    open?.let { stage.close(it, springs) }
                }
                .semantics { contentDescription = close },
        )
    }
    stage.cards.toList().forEach { card ->
        key(card) {
            Box(
                contentAlignment = AbsoluteAlignment.TopLeft,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val pivot = room.middle ?: Offset(size.width / 2, room.bottom)
                    if (size.minDimension > 0f) transformOrigin = TransformOrigin(pivot.x / size.width, pivot.y / size.height)
                    scaleX = card.held
                    scaleY = card.held
                    alpha = (1f - card.gone.value).coerceIn(0f, 1f)
                },
            ) { InboxCardView(card, stage, room, springs) }
        }
    }
    stage.flying.toList().forEach { node -> key(node) { InboxInTheAir(node, stage) } }
    val back = remember { Animatable(0f) }
    MemoryDeckPredictiveBack(
        enabled = open != null,
        shrink = open?.back ?: back,
        canPreview = true,
        onFold = { open?.let { stage.close(it, springs) } },
    )
}

/** A picture on its way: drawn round its middle, wherever that is now. */
@Composable
private fun InboxInTheAir(node: InboxWallNode, stage: InboxStage) {
    val row = node.row
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val middle = inboxPictureMiddle(row, rtl)
    val share = inboxPictureShare(row)
    val own = with(LocalDensity.current) { InboxCoverCorner.toPx() }
    val flight = node.flight
    val departure = node.departure
    val side = when {
        flight != null -> node.k.value
        departure != null -> departure.from.width / share
        else -> return
    }

    fun center(): Offset = when {
        flight != null -> stage.place(node).center + Offset(flight.dx.value, flight.dy.value)
        departure != null -> {
            val from = departure.from.center
            val to = departure.target(stage) ?: from
            Offset(from.x + (to.x - from.x) * departure.across.value, from.y + (to.y - from.y) * departure.down.value)
        }
        else -> Offset.Zero
    }

    fun scale(): Float = when {
        flight != null -> flight.scale
        departure != null ->
            exp(departure.zoom.value * ln((departure.small / departure.from.width).coerceAtLeast(0.01f))) *
                (1f - departure.swallowed.value).coerceAtLeast(0f)
        else -> 1f
    }
    val lean = inboxPrintLean(row)
    val peeks = rememberPeeks(row.image?.stickers?.size ?: 0, ready = flight != null && node.near)
    Box(
        Modifier
            .layout { measurable, _ ->
                val px = side.roundToInt().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(px, px))
                layout(0, 0) {
                    placeable.placeWithLayer(0, 0) {
                        val at = center()
                        val s = scale()
                        transformOrigin = TransformOrigin(middle.x, middle.y)
                        translationX = at.x - middle.x * px
                        translationY = at.y - middle.y * px
                        scaleX = s
                        scaleY = s
                        rotationZ = when {
                            flight != null -> flight.lean.value
                            departure != null -> departure.turn + (departure.end - departure.turn) * departure.straight.value
                            else -> 0f
                        }
                    }
                }
            }
            .clearAndSetSemantics { },
    ) {
        InboxPicture(
            row = row,
            shape = { if (departure != null) departure.shape.value else node.shape.value },
            corner = {
                when {
                    flight != null -> flight.cornerPx(own) / flight.scale.coerceAtLeast(0.01f)
                    departure != null -> departure.from.corner.takeIf { it > 0f } ?: own
                    else -> own
                }
            },
            peek = if (flight != null) peeks else { _ -> 0f },
            lean = { if (departure != null) lean * (1f - departure.straight.value) else lean },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

// ── Undo ────────────────────────────────────────────────────────────────────────────────────────────

/** What can be taken back for a few seconds: the entry that left, added to the Library or archived. */
data class InboxUndoUi(val id: String, val row: InboxRowUi, val added: Boolean, val serial: Long = 0)

/**
 * The last piece that left, beside the add button, to call back: it slides out from behind the button with the cover
 * on it, and a tap sends that cover back to its place. Laid under the button, at its start.
 */
@Composable
internal fun InboxUndoPill(
    undo: InboxUndoUi?,
    stage: InboxStage,
    springs: InboxSprings,
    onUndo: (InboxUndoUi) -> Unit,
    modifier: Modifier = Modifier,
    /** Behind the button for now (it is its panel); out again if there is still time after it. */
    tucked: Boolean = false,
) {
    var shown by remember { mutableStateOf(undo) }
    val out = remember { Animatable(if (undo != null && !tucked) 1f else 0f) }
    LaunchedEffect(undo?.serial, undo?.id, tucked) {
        if (undo == null) {
            out.to(0f, springs.place)
            shown = null
            return@LaunchedEffect
        }
        if (shown != null && shown?.id != undo.id) out.animateTo(0f, springs.close)
        shown = undo
        if (tucked) return@LaunchedEffect out.to(0f, springs.close)
        delay(UndoAfterMs)
        out.animateTo(1f, springs.place)
    }
    val now = shown ?: return
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val squeeze = remember { Animatable(0f) }
    LaunchedEffect(pressed) { squeeze.to(if (pressed) 1f else 0f, springs.quick) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val gone = stringResource(if (now.added) R.string.inbox_added_to_library else R.string.inbox_archived)
    val label = stringResource(R.string.inbox_card_undo)
    val corner = with(LocalDensity.current) { InboxCoverCorner.toPx() }
    val cover = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var taken by remember(now) { mutableStateOf(false) }
    Box(
        modifier
            .size(UndoWidth, UndoHeight)
            .graphicsLayer {
                // Out from behind the button: from under it to beside it.
                val behind = (1f - out.value) * (UndoWidth + 8.dp).toPx()
                translationX = if (rtl) -behind else behind
                // Never past the button's outer edge.
                shape = PillUpTo((UndoWidth + 8.dp + AddButtonSize).toPx() - behind, rtl)
                clip = true
                val s = 1f - 0.04f * squeeze.value
                scaleX = s
                scaleY = s
                alpha = if (out.value < 0.01f) 0f else 1f
            }
            .background(scheme.surfaceContainerHighest)
            .noRippleClickable(press, enabled = undo != null && !tucked) {
                haptics.performClick()
                cover[0]?.takeIf { it.isAttached }?.let { at ->
                    stage.convert(at, Offset(at.size.width / 2f, at.size.height / 2f))
                        ?.let { stage.wall.comesFrom(now.id, InboxSeen(it, at.size.width.toFloat(), corner)) }
                }
                taken = true
                onUndo(now)
            }
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                role = Role.Button
                contentDescription = "$label, $gone"
            },
    ) {
        Box(
            Modifier
                .offset(16.dp, 12.dp)
                .size(40.dp)
                .onGloballyPositioned { cover[0] = it }
                .graphicsLayer { alpha = if (taken) 0f else ((out.value - 0.45f) / 0.45f).coerceIn(0f, 1f) },
        ) {
            val image = now.row.image
            if (image != null) {
                PrintPicture(image, InboxCoverPx, Modifier.fillMaxSize().clip(RoundedCornerShape(InboxCoverCorner)))
            } else {
                ExpressiveMediaArtwork(
                    model = now.row.coverUrl,
                    contentDescription = null,
                    shape = RoundedCornerShape(InboxCoverCorner),
                    fallbackIcon = now.row.kind.fallbackIcon(),
                    tonalElevation = 0.dp,
                    requestSizePx = InboxCoverPx,
                    fallbackName = now.row.title.takeIf { now.row.kind == InboxKind.Playlist },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Icon(
            YoinSymbols.Undo,
            contentDescription = null,
            tint = scheme.onSurface,
            modifier = Modifier
                .offset(72.dp, 20.dp)
                .size(24.dp)
                .graphicsLayer { alpha = ((out.value - 0.45f) / 0.45f).coerceIn(0f, 1f) },
        )
    }
}

/** A pill from its box's outer side, [width] px at most. */
private class PillUpTo(private val width: Float, private val rtl: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = width.coerceIn(0f, size.width)
        val left = if (rtl) size.width - w else 0f
        val r = min(w, size.height) / 2
        return Outline.Rounded(RoundRect(left, 0f, left + w, size.height, CornerRadius(r, r)))
    }
}

internal val UndoWidth = 116.dp
internal val UndoHeight = 64.dp
private const val UndoAfterMs = 160L

/** [base], or longer where the listener asked for more time to act (Accessibility settings). */
internal fun inboxUndoMillis(context: Context, base: Long): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return base
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return base
    return manager.getRecommendedTimeoutMillis(
        base.toInt(),
        AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_ICONS,
    ).toLong()
}
