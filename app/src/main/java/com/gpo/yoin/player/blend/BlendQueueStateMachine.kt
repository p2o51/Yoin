package com.gpo.yoin.player.blend

import androidx.media3.common.Player
import com.gpo.yoin.data.blend.BlendQueueEntry
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.player.PlayMode
import kotlin.random.Random

/**
 * Pure logical queue state machine for Blend playback matching standard Playlist semantics:
 * sequential playback, full-flattened shuffle (never alternating), list repeat, single-track
 * repeat, repeat off, and graceful skipping of unavailable entries.
 */
internal class BlendQueueStateMachine(
    private val random: Random = Random.Default,
) {
    var entries: List<BlendQueueEntry> = emptyList()
        private set

    var currentIndex: Int = -1
        private set

    var playMode: PlayMode = PlayMode.RepeatAll
        private set

    private var shuffleOrder: List<Int> = emptyList()
    private val unavailableEntryIds = linkedSetOf<String>()

    sealed interface PreviousAction {
        data object RestartCurrent : PreviousAction
        data class SkipTo(val index: Int) : PreviousAction
    }

    fun start(
        entries: List<BlendQueueEntry>,
        startIndex: Int = 0,
        shuffled: Boolean = false,
        preferredPlayMode: PlayMode = PlayMode.RepeatAll,
        explicitStart: Boolean = true,
    ): Int {
        this.entries = entries
        unavailableEntryIds.clear()
        playMode = preferredPlayMode.withShuffle(shuffled)
        if (entries.isEmpty()) {
            currentIndex = -1
            shuffleOrder = emptyList()
            return -1
        }
        val clampedStart = startIndex.coerceIn(entries.indices)
        if (shuffled) {
            shuffleOrder = if (explicitStart) {
                buildShuffleOrderAnchoredAt(clampedStart, entries.size)
            } else {
                entries.indices.toMutableList().apply { shuffle(random) }
            }
            currentIndex = shuffleOrder.first()
        } else {
            shuffleOrder = emptyList()
            currentIndex = clampedStart
        }
        return currentIndex
    }

    fun clear() {
        entries = emptyList()
        currentIndex = -1
        shuffleOrder = emptyList()
        unavailableEntryIds.clear()
    }

    fun currentEntry(): BlendQueueEntry? = entries.getOrNull(currentIndex)

    fun markUnavailable(entryId: String) {
        unavailableEntryIds += entryId
    }

    fun isAvailable(index: Int): Boolean {
        val entry = entries.getOrNull(index) ?: return false
        return entry.entryId !in unavailableEntryIds
    }

    fun setPlayMode(mode: PlayMode) {
        val wasShuffling = playMode.shuffle
        playMode = mode
        if (!wasShuffling && mode.shuffle && entries.isNotEmpty()) {
            val anchor = currentIndex.takeIf { it in entries.indices } ?: 0
            shuffleOrder = buildShuffleOrderAnchoredAt(anchor, entries.size)
        } else if (wasShuffling && !mode.shuffle) {
            shuffleOrder = emptyList()
        }
    }

    fun setRepeatMode(repeatMode: Int) {
        setPlayMode(PlayMode.of(repeatMode, playMode.shuffle))
    }

    fun setShuffleEnabled(enabled: Boolean) {
        setPlayMode(playMode.withShuffle(enabled))
    }

    fun skipTo(index: Int): Int? {
        if (index !in entries.indices) return null
        currentIndex = index
        return currentIndex
    }

    /**
     * Resolves the next entry index to play (and advances [currentIndex] only if [commit] is true).
     * Under natural end ([manual] == false) and `REPEAT_MODE_ONE`, returns [currentIndex].
     */
    fun nextIndex(manual: Boolean, commit: Boolean = false): Int? {
        if (entries.isEmpty() || currentIndex !in entries.indices) return null
        if (!manual && playMode.repeatOne && isAvailable(currentIndex)) {
            return currentIndex
        }
        val order = activePlayOrder()
        val pos = order.indexOf(currentIndex).takeIf { it >= 0 } ?: 0
        for (slot in (pos + 1) until order.size) {
            val candidate = order[slot]
            if (isAvailable(candidate)) {
                if (commit) currentIndex = candidate
                return candidate
            }
        }
        if (playMode.repeatMode == Player.REPEAT_MODE_ALL) {
            for (slot in 0..pos) {
                val candidate = order[slot]
                if (isAvailable(candidate)) {
                    if (commit) currentIndex = candidate
                    return candidate
                }
            }
        }
        return null
    }

    /** Finds the next available entry starting from [fromIndex] (skipping failed/unavailable accounts). */
    fun findNextAvailableAfterFailure(fromIndex: Int): Int? {
        if (entries.isEmpty()) return null
        val order = activePlayOrder()
        val pos = order.indexOf(fromIndex).takeIf { it >= 0 } ?: 0
        for (slot in (pos + 1) until order.size) {
            val candidate = order[slot]
            if (isAvailable(candidate)) {
                currentIndex = candidate
                return candidate
            }
        }
        if (playMode.repeatMode == Player.REPEAT_MODE_ALL) {
            for (slot in 0 until pos) {
                val candidate = order[slot]
                if (isAvailable(candidate)) {
                    currentIndex = candidate
                    return candidate
                }
            }
        }
        return null
    }

    fun previousAction(positionMs: Long, commit: Boolean = false): PreviousAction {
        if (entries.isEmpty() || currentIndex !in entries.indices) return PreviousAction.RestartCurrent
        if (positionMs > MAX_SEEK_TO_PREVIOUS_MS) return PreviousAction.RestartCurrent
        val order = activePlayOrder()
        val pos = order.indexOf(currentIndex).takeIf { it >= 0 } ?: 0
        for (slot in (pos - 1) downTo 0) {
            val candidate = order[slot]
            if (isAvailable(candidate)) {
                if (commit) currentIndex = candidate
                return PreviousAction.SkipTo(candidate)
            }
        }
        if (playMode.repeatMode == Player.REPEAT_MODE_ALL) {
            for (slot in order.lastIndex downTo pos) {
                val candidate = order[slot]
                if (isAvailable(candidate) && candidate != currentIndex) {
                    if (commit) currentIndex = candidate
                    return PreviousAction.SkipTo(candidate)
                }
            }
        }
        return PreviousAction.RestartCurrent
    }

    /** Remaining indices in play order after [currentIndex] without wrapping (for QueueSheet). */
    fun upcomingIndices(): List<Int> {
        if (entries.isEmpty() || currentIndex !in entries.indices) return emptyList()
        val order = activePlayOrder()
        val pos = order.indexOf(currentIndex)
        if (pos < 0 || pos >= order.lastIndex) return emptyList()
        return order.subList(pos + 1, order.size).filter(::isAvailable)
    }

    /** Next track that will naturally follow [currentIndex]; null on repeat-one or end of repeat-off. */
    fun nextTrack(): Track? {
        val next = nextIndex(manual = false, commit = false) ?: return null
        if (next == currentIndex) return null
        return entries.getOrNull(next)?.track
    }

    internal fun activePlayOrder(): List<Int> =
        if (playMode.shuffle && shuffleOrder.size == entries.size) shuffleOrder else entries.indices.toList()

    private fun buildShuffleOrderAnchoredAt(anchor: Int, size: Int): List<Int> {
        val rest = (0 until size).filterTo(ArrayList(size - 1)) { it != anchor }
        rest.shuffle(random)
        return buildList(size) {
            add(anchor)
            addAll(rest)
        }
    }

    companion object {
        /** Matches Media3's default maxSeekToPreviousPositionMs (3 seconds). */
        const val MAX_SEEK_TO_PREVIOUS_MS: Long = 3_000L
    }
}
