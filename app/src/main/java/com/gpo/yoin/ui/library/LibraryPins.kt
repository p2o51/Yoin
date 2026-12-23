package com.gpo.yoin.ui.library

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import com.gpo.yoin.ui.component.FastScrollSection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What a pin holds on to: the key Library lists the item under ([LibraryItem.key], [LibraryCell.key]). */
object LibraryPinKey {
    /** A Blend's: made in Yoin, of songs from any account, so no account owns it ([LibraryPinStore]). */
    fun blend(blendId: String): String = "$BLEND_PREFIX$blendId"

    internal const val BLEND_PREFIX = "blend:"
}

/**
 * What one account pinned in Library (YOI-162), first pinned first. A key whose item Library doesn't list (deleted,
 * no longer saved, not read yet) moves nothing and stays, so the pin is back in its place if the item is.
 */
@Immutable
data class LibraryPins(val keys: List<String> = emptyList()) {
    private val places: Map<String, Int> = keys.withIndex().associate { (index, key) -> key to index }

    operator fun contains(key: String): Boolean = key in places

    /** [items] with the pinned ones first, in the order they were pinned; the rest keep their own order. */
    fun <T> first(items: List<T>, key: (T) -> String): List<T> {
        if (places.isEmpty()) return items
        val (pinned, rest) = split(items, key)
        return if (pinned.isEmpty()) items else pinned + rest
    }

    fun <T> split(items: List<T>, key: (T) -> String): Pair<List<T>, List<T>> {
        val (pinned, rest) = items.partition { key(it) in places }
        return pinned.sortedBy { places.getValue(key(it)) } to rest
    }

    /** Only the pins of the kinds whose keys start with [prefixes] ("album:"). */
    fun ofKind(vararg prefixes: String): LibraryPins =
        LibraryPins(keys.filter { key -> prefixes.any(key::startsWith) })

    companion object {
        val None = LibraryPins()
    }
}

/**
 * [sorted] with [pins]' items first and the rest indexed by [index] exactly as without pins: their sections start past
 * the pinned ones, which are a section of their own ([RecentsLabel.Pinned]). A view its sort gives no sections stays
 * without (the handle alone).
 */
internal fun <T> LibraryPins.pinnedFirst(
    sorted: List<T>,
    key: (T) -> String,
    index: (List<T>) -> LibraryIndex.Sorted<T>,
): LibraryIndex.Sorted<T> {
    val (pinned, rest) = split(sorted, key)
    val indexed = index(rest)
    if (pinned.isEmpty()) return indexed
    val sections = if (indexed.sections.isEmpty()) {
        emptyList()
    } else {
        listOf(FastScrollSection(RecentsLabel.Pinned.key, startIndex = 0)) +
            indexed.sections.map { it.copy(startIndex = it.startIndex + pinned.size) }
    }
    return LibraryIndex.Sorted(pinned + indexed.items, sections)
}

/**
 * The albums, artists, playlists and Blends pinned in Library, per profile; a Blend's pin is every profile's, as the
 * Blend itself is. Kept in its own SharedPreferences file, as Library's orders are ([LibrarySortStore]): out of Room
 * and the cloud sync. Unlike those it is the listener's own doing, so Auto Backup and a move to a new phone take it
 * along (data_extraction_rules.xml), with the database its profile ids are in.
 */
interface LibraryPinStore {
    /** [profileId]'s pins (null: the Blends' alone), again whenever one changes. */
    fun observe(profileId: String?): Flow<LibraryPins>

    fun pins(profileId: String?): LibraryPins

    /** Pins [key] after the ones already pinned, or takes its pin off. Pinning a pinned one keeps its place. */
    fun setPinned(profileId: String?, key: String, pinned: Boolean)

    /** Forgets [profileId]'s own pins (the profile was deleted); the Blends' stay, as the Blends do. */
    fun clear(profileId: String)

    /** Process-local, for previews and tests. */
    class InMemory(clock: () -> Long = System::currentTimeMillis) :
        LibraryPinStore by StoredLibraryPins(emptyMap(), clock, save = { _, _ -> })
}

class SharedPrefsLibraryPinStore(
    context: Context,
    clock: () -> Long = System::currentTimeMillis,
) : LibraryPinStore {
    private val stored by lazy {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        StoredLibraryPins(
            initial = prefs.all.mapNotNull { (key, value) -> (value as? Long)?.let { key to it } }.toMap(),
            clock = clock,
            save = { before, after ->
                prefs.edit {
                    (before.keys - after.keys).forEach(::remove)
                    after.forEach { (key, at) -> if (before[key] != at) putLong(key, at) }
                }
            },
        )
    }

    override fun observe(profileId: String?): Flow<LibraryPins> = stored.observe(profileId)

    override fun pins(profileId: String?): LibraryPins = stored.pins(profileId)

    override fun setPinned(profileId: String?, key: String, pinned: Boolean) = stored.setPinned(profileId, key, pinned)

    override fun clear(profileId: String) = stored.clear(profileId)

    private companion object {
        const val PREFS_NAME = "yoin_library_pins"
    }
}

/** Entries are `owner/key` → when it was pinned, which orders them; the key last, so a `/` inside it stays in it. */
private class StoredLibraryPins(
    initial: Map<String, Long>,
    private val clock: () -> Long,
    private val save: (before: Map<String, Long>, after: Map<String, Long>) -> Unit,
) : LibraryPinStore {
    private val entries = MutableStateFlow(initial)

    override fun observe(profileId: String?): Flow<LibraryPins> =
        entries.asStateFlow().map { pinsOf(it, profileId) }.distinctUntilChanged()

    override fun pins(profileId: String?): LibraryPins = pinsOf(entries.value, profileId)

    override fun setPinned(profileId: String?, key: String, pinned: Boolean) {
        val owner = if (key.startsWith(LibraryPinKey.BLEND_PREFIX)) EVERY_PROFILE else profileId ?: return
        change { before ->
            val entry = "$owner/$key"
            when {
                !pinned -> before - entry
                entry in before -> before
                // Past every pin there is, even if the phone's clock went back since.
                else -> before + (entry to maxOf(clock(), (before.values.maxOrNull() ?: 0L) + 1L))
            }
        }
    }

    override fun clear(profileId: String) = change { before -> before.filterKeys { !it.startsWith("$profileId/") } }

    @Synchronized
    private fun change(edit: (Map<String, Long>) -> Map<String, Long>) {
        val before = entries.value
        val after = edit(before)
        if (after == before) return
        save(before, after)
        entries.value = after
    }

    private fun pinsOf(all: Map<String, Long>, profileId: String?): LibraryPins {
        val owners = listOfNotNull(EVERY_PROFILE, profileId)
        return LibraryPins(
            all.entries
                .filter { (entry, _) -> entry.substringBefore('/') in owners }
                .sortedWith(compareBy({ it.value }, { it.key }))
                .map { (entry, _) -> entry.substringAfter('/') },
        )
    }

    private companion object {
        /** No profile's id (they are UUIDs). */
        const val EVERY_PROFILE = "*"
    }
}
