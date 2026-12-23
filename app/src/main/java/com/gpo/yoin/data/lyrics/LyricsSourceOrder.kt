package com.gpo.yoin.data.lyrics

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The order the user gave the lyrics sources (Settings › Smart assist › Lyrics), by [LyricProvider.name],
 * as it was stored: it may name sources this build no longer has and miss new ones, so it is only read
 * through [reconcileLyricsSources]. Empty = never changed, the built-in order.
 *
 * [changedAt]: when it last changed, on the clock of `lyrics_cache.cachedAt`; null = never. Automatic lyrics
 * cached before it were found under another order ([LyricsProviderRegistry.isFromOlderOrder]).
 */
data class LyricsSourceOrder(val names: List<String> = emptyList(), val changedAt: Long? = null)

/**
 * Where [LyricsSourceOrder] is kept. Device-local like the other playback and library preferences: its own
 * SharedPreferences file, not in the cloud sync and not in Auto Backup (data_extraction_rules.xml).
 */
interface LyricsSourceOrderStore {
    val order: StateFlow<LyricsSourceOrder>

    fun save(order: LyricsSourceOrder)

    /** Process-local, for previews and tests. */
    class InMemory(initial: LyricsSourceOrder = LyricsSourceOrder()) : LyricsSourceOrderStore {
        private val state = MutableStateFlow(initial)
        override val order: StateFlow<LyricsSourceOrder> = state.asStateFlow()

        override fun save(order: LyricsSourceOrder) {
            state.value = order
        }
    }
}

class SharedPrefsLyricsSourceOrderStore(context: Context) : LyricsSourceOrderStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    override val order: StateFlow<LyricsSourceOrder> = state.asStateFlow()

    override fun save(order: LyricsSourceOrder) {
        prefs.edit {
            putString(KEY_ORDER, order.names.joinToString(SEPARATOR))
            if (order.changedAt == null) remove(KEY_CHANGED_AT) else putLong(KEY_CHANGED_AT, order.changedAt)
        }
        state.value = order
    }

    private fun read() = LyricsSourceOrder(
        names = prefs.getString(KEY_ORDER, null).orEmpty().split(SEPARATOR).filter(String::isNotBlank),
        changedAt = prefs.getLong(KEY_CHANGED_AT, -1L).takeIf { it >= 0L },
    )

    private companion object {
        const val PREFS_NAME = "yoin_lyrics_sources"
        const val KEY_ORDER = "order"
        const val KEY_CHANGED_AT = "order_changed_at"
        const val SEPARATOR = ","
    }
}

/**
 * [defaults] (every source, in the built-in order) in the user's [stored] order:
 * - only [movable] sources (the automatic ones) follow [stored]; the others keep their built-in place in the
 *   list while the rest move around them;
 * - names in [stored] that no longer exist, or come twice, are left out;
 * - a movable source [stored] doesn't know yet (new in this build) comes right after the one it follows in the
 *   built-in order, or first when it follows none.
 */
internal fun reconcileLyricsSources(
    defaults: List<String>,
    stored: List<String>,
    movable: (String) -> Boolean = { true },
): List<String> {
    val builtIn = defaults.filter(movable)
    val ordered = stored.filterTo(LinkedHashSet()) { it in builtIn }.toMutableList()
    builtIn.forEachIndexed { index, name ->
        if (name in ordered) return@forEachIndexed
        // The ones before it are all in by now, so its built-in neighbour is always found.
        ordered.add(if (index == 0) 0 else ordered.indexOf(builtIn[index - 1]) + 1, name)
    }
    val next = ordered.iterator()
    return defaults.map { if (movable(it)) next.next() else it }
}
