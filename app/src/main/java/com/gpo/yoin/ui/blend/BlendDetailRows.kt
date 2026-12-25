package com.gpo.yoin.ui.blend

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendTrackItem
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * The Blend page's list under its header, as one flat list. A block keeps its [key] between the list and reorder
 * mode, so it moves to its new place instead of being dropped and made again. A song skipped or restored is another
 * row: its two places have other rows between them, which it would be drawn across on its way.
 */
internal sealed interface BlendDetailRow {
    val key: String

    data object ReorderHint : BlendDetailRow {
        override val key = "blend-reorder-hint"
    }

    data object Empty : BlendDetailRow {
        override val key = "blend-empty"
    }

    data class Block(val block: BlendBlockDetail) : BlendDetailRow {
        override val key = blendBlockKey(block.id)
    }

    data class PlaylistTrack(val blockId: String, val item: BlendTrackItem) : BlendDetailRow {
        override val key = "playlist-track:${item.id}"
    }

    data class SkippedTrack(val item: BlendTrackItem) : BlendDetailRow {
        override val key = "playlist-skipped-track:${item.id}"
    }

    data class SkippedToggle(val blockId: String, val count: Int, val expanded: Boolean) : BlendDetailRow {
        override val key = "playlist-hidden-toggle:$blockId"
    }
}

internal fun blendBlockKey(blockId: String): String = "block:$blockId"

/** [blocks] in the order shown; skipped songs follow their toggle while its block is in [expandedSkipped]. */
internal fun blendDetailRows(
    blocks: List<BlendBlockDetail>,
    reordering: Boolean,
    expandedSkipped: Set<String>,
): List<BlendDetailRow> = buildList {
    if (reordering) add(BlendDetailRow.ReorderHint)
    if (blocks.isEmpty()) add(BlendDetailRow.Empty)
    blocks.forEach { block ->
        add(BlendDetailRow.Block(block))
        if (reordering || block.kind != BlendBlockKind.PLAYLIST) return@forEach
        val (skipped, visible) = block.tracks.partition { it.isHidden }
        visible.forEach { add(BlendDetailRow.PlaylistTrack(block.id, it)) }
        if (skipped.isNotEmpty()) {
            val expanded = block.id in expandedSkipped
            add(BlendDetailRow.SkippedToggle(block.id, skipped.size, expanded))
            if (expanded) skipped.forEach { add(BlendDetailRow.SkippedTrack(it)) }
        }
    }
}

/**
 * What the page shows once its Blend is being deleted ([deleting]: the page as it was then): the same page until
 * it has left, not the "not found" line or a list emptied on the way out.
 */
internal fun blendShownWhileDeleting(
    state: BlendDetailUiState,
    deleting: BlendDetailUiState.Content?,
): BlendDetailUiState = when {
    deleting == null -> state
    state is BlendDetailUiState.NotFound -> deleting
    state is BlendDetailUiState.Content && state.detail.blocks.isEmpty() -> deleting
    else -> state
}

/** A card in reorder mode: how far it is from its slot, and whether it is above the others (held, or landing). */
@Stable
internal class BlendHeldCard {
    var offset by mutableFloatStateOf(0f)
    var raised by mutableStateOf(false)
    var landing: Job? = null

    /** The slots it has had since it was grabbed, counted from that one, and how far each is from it. */
    val slotTops = mutableMapOf(0 to 0f)
    var slot = 0
    var grabbedIndex = -1
}

/**
 * Reordering by hand. The held card follows the finger 1:1; as it passes a neighbour the two trade slots here, the
 * neighbour gliding on its placement spring and the held card's offset giving back exactly the slot it moved.
 * Let go, it glides from where the finger left it, and the move is saved once ([onMove]). The dropped order stands
 * until the saved list comes back.
 */
@Stable
internal class BlendReorderState(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
) {
    var onMove: (blockId: String, delta: Int) -> Unit = { _, _ -> }
    var onSlot: () -> Unit = {}

    /** The landing's spring; null (reduced motion) puts the card straight into its slot. */
    var landingSpec: FiniteAnimationSpec<Float>? = null

    private var savedIds: List<String> = emptyList()
    private var order by mutableStateOf<List<String>?>(null)
    private var heldId: String? = null
    private var heldFrom = 0
    private val cards = HashMap<String, BlendHeldCard>()

    /** The card last moved by its arrows: it is the one that moves, so it passes in front of its neighbour. */
    private var inFront by mutableStateOf<String?>(null)

    fun card(blockId: String): BlendHeldCard = cards.getOrPut(blockId) { BlendHeldCard() }

    fun passInFront(blockId: String) {
        inFront = blockId
    }

    /** The card in hand (or landing) over the one moved by an arrow, over the rest. */
    fun zIndex(blockId: String): Float = when {
        card(blockId).raised -> 2f
        blockId == inFront -> 1f
        else -> 0f
    }

    /**
     * How far the card is drawn from where the list has it. The list can lay out a trade a frame after it is made:
     * until then the card is still in its old slot, and keeps to the finger from there.
     */
    fun drawnOffset(blockId: String): Float {
        // A row on its way out is still drawn: it must not get a card again.
        val card = cards[blockId]?.takeIf { it.raised } ?: return 0f
        val index = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == blendBlockKey(blockId) }?.index
        val laidOut = index?.let { card.slotTops[it - card.grabbedIndex] } ?: return card.offset
        return card.offset + card.slotTops.getValue(card.slot) - laidOut
    }

    fun arrange(blocks: List<BlendBlockDetail>): List<BlendBlockDetail> {
        val ids = order ?: return blocks
        val byId = blocks.associateBy { it.id }
        return ids.mapNotNull(byId::get).takeIf { it.size == blocks.size } ?: blocks
    }

    fun setSaved(ids: List<String>) {
        if (ids == savedIds) return
        savedIds = ids
        // Blocks that are gone take their cards with them; one in hand or landing keeps its own.
        cards.entries.removeAll { (id, card) -> id !in ids && !card.raised }
    }

    /** The saved list changed: it wins, unless a card is still in hand. */
    fun onSavedChanged() {
        if (heldId == null) order = null
    }

    fun grab(blockId: String) {
        val card = card(blockId)
        card.landing?.cancel()
        card.raised = true
        card.slotTops.clear()
        card.slotTops[0] = 0f
        card.slot = 0
        card.grabbedIndex = listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key == blendBlockKey(blockId) }?.index ?: -1
        heldId = blockId
        heldFrom = (order ?: savedIds).indexOf(blockId)
        onSlot()
    }

    fun drag(blockId: String, dy: Float) {
        if (heldId != blockId) return
        val card = card(blockId)
        card.offset += dy
        while (true) {
            val ids = order ?: savedIds
            val from = ids.indexOf(blockId)
            val direction = sign(card.offset).toInt()
            val neighbour = ids.getOrNull(from + direction)
            if (from < 0 || direction == 0 || neighbour == null) return
            val info = listState.layoutInfo
            val neighbourSize = info.visibleItemsInfo.firstOrNull { it.key == blendBlockKey(neighbour) }?.size ?: return
            val slot = neighbourSize + info.mainAxisItemSpacing
            if (abs(card.offset) <= slot * SwapAt) return
            // The list holds its place by its first row's key: were that row one of the two, it would scroll with it.
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            order = ids.toMutableList().apply { add(from + direction, removeAt(from)) }
            card.slotTops[card.slot + direction] = card.slotTops.getValue(card.slot) + direction * slot
            card.slot += direction
            card.offset -= direction * slot
            onSlot()
        }
    }

    /** [velocity] is the finger's as it let go, px/s: the landing goes on from it, never so fast that it overshoots. */
    fun drop(blockId: String, velocity: Float = 0f) {
        if (heldId != blockId) return
        heldId = null
        val delta = (order ?: savedIds).indexOf(blockId) - heldFrom
        // Back where it was: nothing to save, and nothing to hold unless an earlier move is still being saved.
        if (delta != 0) onMove(blockId, delta) else if (order == savedIds) order = null
        val card = card(blockId)
        val spec = landingSpec
        if (spec == null) {
            card.offset = 0f
            card.raised = false
            return
        }
        val most = abs(card.offset) * LandingRate
        card.landing = scope.launch {
            animate(card.offset, 0f, velocity.coerceIn(-most, most), spec) { value, _ -> card.offset = value }
            card.raised = false
        }
    }

    private companion object {
        /** Past this much of a neighbour's slot, the two trade places. */
        const val SwapAt = 0.6f

        /** The most speed a landing takes over, in distances left a second: about the spring's own pace. */
        const val LandingRate = 20f
    }
}

@Composable
internal fun rememberBlendReorderState(
    listState: LazyListState,
    blocks: List<BlendBlockDetail>,
    onMove: (blockId: String, delta: Int) -> Unit,
): BlendReorderState {
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val landing = YoinMotion.spatialSpring(visibilityThreshold = 0.5f)
    val reduced = blendMotionReduced()
    val state = remember(listState) { BlendReorderState(listState, scope) }
    val ids = blocks.map { it.id }
    SideEffect {
        state.onMove = onMove
        state.onSlot = haptics::performTick
        state.landingSpec = landing.takeUnless { reduced }
        state.setSaved(ids)
    }
    LaunchedEffect(state, ids) { state.onSavedChanged() }
    return state
}
