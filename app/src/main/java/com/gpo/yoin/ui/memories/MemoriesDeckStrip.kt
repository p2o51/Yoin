package com.gpo.yoin.ui.memories

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.gpo.yoin.ui.experience.withSteadyFrames
import com.gpo.yoin.ui.memories.showcase.MemoriesDeckWash
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The decks lie side by side on one strip, a page width apart, and a deck turn slides the strip: one value
 * moves the leaving deck and the arriving one, also when a turn is caught by the next one half-way (it goes
 * on from where it is, at the speed it has).
 *
 * The decks' own page swipes count too, so that no gap or overlap opens between the pages that meet: a swipe
 * on the arriving deck pushes the leaving one on by as much ([offset]), and a deck dealt while the old one is
 * between two pages joins at the edge of the outer one ([show]). For that the leaving deck's pager has to
 * hold still; the host sees to it.
 *
 * A pane keeps the last content of its own deck, so the leaving one goes on showing its memories. Once the
 * strip is at rest only the leading pane is left.
 */
@Stable
internal class MemoriesDeckStrip(first: MemoriesUiState.Content) {
    /** A deck at [slot], its first place on the strip, in page widths; [pages] is where its own pager is. */
    @Stable
    data class Pane(val content: MemoriesUiState.Content, val slot: Float, val pages: Pages = Pages())

    /** A deck's own pager, once it is composed. */
    class Pages {
        private var pager by mutableStateOf<PagerState?>(null)

        /** The deck's wash, drawn under every pane's cards. */
        val wash = MemoriesDeckWash()
        private var start = 0f

        fun attach(pager: PagerState) {
            if (this.pager === pager) return
            this.pager = pager
            start = position
        }

        val position: Float get() = pager?.let { it.currentPage + it.currentPageOffsetFraction } ?: 0f

        /** Pages swiped since the deck came. */
        val scrolled: Float get() = position - start
    }

    private val _panes = mutableStateListOf(Pane(first, slot = 0f))
    val panes: List<Pane> get() = _panes

    /** The deck now in the state: the last one that came. */
    val lead: Pane get() = _panes.last()

    /** Where the strip is, in slots × [UnitsPerPage]: a spring ends within .01, here a hair of the widest page. */
    private val position = Animatable(0f)

    /** How far the last turn goes, in page widths: 1, and up to 2 from between two pages. */
    private var span = 1f

    /** Puts [content] on the strip: in place for the same deck, else next to the leading one's outer page. */
    fun show(content: MemoriesUiState.Content) {
        val lead = lead
        if (lead.content.deckRevision == content.deckRevision) {
            if (lead.content != content) _panes[_panes.lastIndex] = lead.copy(content = content)
            return
        }
        // read once: the composition must not follow the pager
        val at = Snapshot.withoutReadObservation { lead.pages.position }
        val slot = when (content.deckDirection) {
            MemoryDeckDirection.Backward -> lead.slot - 1f - (at - floor(at))
            MemoryDeckDirection.Forward -> lead.slot + 1f + (ceil(at) - at)
        }
        span = abs(slot - lead.slot)
        // Turned back while the deck before was still leaving: the new one takes its place.
        _panes.removeAll { it.slot != lead.slot && (it.slot < lead.slot) == (slot < lead.slot) }
        _panes += Pane(content, slot)
    }

    /**
     * The pane in [slot]'s offset from the page in page widths: +1 = one page to the right. A leaving deck also
     * gives way to the swipes on the decks that came after it. For layers and draw.
     */
    fun offset(slot: Float): Float {
        var offset = place(slot)
        for (i in _panes.lastIndex downTo 0) {
            val pane = _panes[i]
            if (pane.slot == slot) break
            offset -= pane.pages.scrolled
        }
        return offset
    }

    /** How far the pane in [slot] is through the turn: ±1 = out, 0 = in place. For layers and draw. */
    fun turn(slot: Float): Float = place(slot) / span

    /** Exactly 0 at rest, whatever the slot. */
    private fun place(slot: Float): Float = (slot * UnitsPerPage - position.value) / UnitsPerPage

    /**
     * Slides the pane in [slot] into place, then lets go of the others. On steady frames: the arriving deck's
     * first ones, composing and laying out a whole page, come late and would swallow half of the slide. A frame's
     * worth at most, or the card, held since the pull, leaps off.
     */
    suspend fun settle(slot: Float, spec: AnimationSpec<Float>) {
        withSteadyFrames(MaxStepNanos) { position.animateTo(slot * UnitsPerPage, spec) }
        // A deck dealt in this slide's last frame leads already, its own slide yet to start: that one tidies up.
        if (lead.slot == slot) _panes.removeAll { it.slot != slot }
    }

    companion object {
        private const val UnitsPerPage = 100f

        /** One frame at 60 Hz: the most a late frame of a turn moves things on. */
        const val MaxStepNanos = 1_000_000_000L / 60
    }
}
