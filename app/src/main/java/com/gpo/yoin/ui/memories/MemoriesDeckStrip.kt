package com.gpo.yoin.ui.memories

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import com.gpo.yoin.ui.experience.withSteadyFrames

/**
 * The decks lie side by side on one strip, a page width apart, and a deck turn slides the strip: one value
 * moves the leaving deck and the arriving one, so no gap or overlap can open between them, also when a turn
 * is caught by the next one half-way (it goes on from where it is, at the speed it has).
 *
 * A pane keeps the last content of its own deck, so the leaving one goes on showing its memories. Once the
 * strip is at rest only the leading pane is left.
 */
@Stable
internal class MemoriesDeckStrip(first: MemoriesUiState.Content) {
    @Immutable
    data class Pane(val content: MemoriesUiState.Content, val slot: Int)

    private val _panes = mutableStateListOf(Pane(first, slot = 0))
    val panes: List<Pane> get() = _panes

    /** The deck now in the state: the last one that came. */
    val lead: Pane get() = _panes.last()

    /** Where the strip is, in slots × [UnitsPerPage]: a spring ends within .01, here a hair of the widest page. */
    private val position = Animatable(0f)

    /** Puts [content] on the strip: in place for the same deck, else in the slot next to the leading one. */
    fun show(content: MemoriesUiState.Content) {
        val lead = lead
        if (lead.content.deckRevision == content.deckRevision) {
            if (lead.content != content) _panes[_panes.lastIndex] = lead.copy(content = content)
            return
        }
        val slot = lead.slot + when (content.deckDirection) {
            MemoryDeckDirection.Backward -> -1
            MemoryDeckDirection.Forward -> 1
        }
        // Turned back while the deck before was still leaving: the new one takes its slot.
        _panes.removeAll { it.slot == slot }
        _panes += Pane(content, slot)
    }

    /** The pane in [slot]'s offset from the page in page widths: +1 = one page to the right. For layers and draw. */
    fun offset(slot: Int): Float = slot - position.value / UnitsPerPage

    /**
     * Slides the pane in [slot] into place, then lets go of the others. On steady frames: the arriving deck's
     * first ones, composing and laying out a whole page, come late and would swallow half of the slide.
     */
    suspend fun settle(slot: Int, spec: AnimationSpec<Float>) {
        withSteadyFrames { position.animateTo(slot * UnitsPerPage, spec) }
        // A deck dealt in this slide's last frame leads already, its own slide yet to start: that one tidies up.
        if (lead.slot == slot) _panes.removeAll { it.slot != slot }
    }

    private companion object {
        const val UnitsPerPage = 100f
    }
}
