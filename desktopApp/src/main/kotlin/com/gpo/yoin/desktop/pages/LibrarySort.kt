package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.player.DesktopSource
import java.text.Collator
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale

/** Library's orders (Android `ui/library/LibrarySort.kt`). */
enum class LibrarySort { Recents, RecentlyAdded, Alphabetical, Creator }

/** Grid or list (Android `LibraryLayout`): one choice for every filter and account, kept on this Mac. */
enum class LibraryLayout { Grid, List }

/**
 * Android's Library sorting (`librarySortOptions`, `LibrarySorter`), over the Mac's lists. Pure, unit-tested.
 *
 * - Options per view: All / Albums / Playlists — Recents, Recently added (when that kind carries library dates), Alphabetical,
 *   Creator; Artists — Recents, Alphabetical; Songs and Favorites — none (the service's order). The first offered is the
 *   default, and a stored choice no longer offered falls back to it.
 * - Alphabetical: the locale's collation, a leading article skipped on Subsonic (Android `sortIgnoresArticles`).
 * - Recently added: the library date, newest first, undated last, then Alphabetical; in All an artist takes its newest album's.
 * - Recents: last opened or played in Yoin (on the Mac: opened here, played here, or the service's recently played), newest
 *   first, never-seen last, then Recently added.
 * - Creator: an album's artist, a playlist's owner, an artist's own name; none last; then Alphabetical.
 */
object LibrarySorting {
    /** Android `LibraryIgnoredArticles`. */
    private val ARTICLES = listOf("The", "El", "La", "Los", "Las", "Le", "Les", "Os", "As", "O", "A")

    /** Which kinds carry a library date on [source] (Android `ServiceFeatures`): Subsonic and Apple Music both, Spotify albums only. */
    fun dated(source: DesktopSource?): Pair<Boolean, Boolean> = when (source) {
        DesktopSource.SPOTIFY_CONNECT -> true to false
        null -> false to false
        else -> true to true
    }

    fun options(filter: LibraryFilter, albumsDated: Boolean, playlistsDated: Boolean): List<LibrarySort> = when (filter) {
        LibraryFilter.ALL -> listOfNotNull(LibrarySort.Recents, LibrarySort.RecentlyAdded.takeIf { albumsDated || playlistsDated }, LibrarySort.Alphabetical, LibrarySort.Creator)
        LibraryFilter.ALBUMS -> listOfNotNull(LibrarySort.Recents, LibrarySort.RecentlyAdded.takeIf { albumsDated }, LibrarySort.Alphabetical, LibrarySort.Creator)
        LibraryFilter.PLAYLISTS -> listOfNotNull(LibrarySort.Recents, LibrarySort.RecentlyAdded.takeIf { playlistsDated }, LibrarySort.Alphabetical, LibrarySort.Creator)
        LibraryFilter.ARTISTS -> listOf(LibrarySort.Recents, LibrarySort.Alphabetical)
        LibraryFilter.SONGS, LibraryFilter.FAVORITES, LibraryFilter.INBOX, LibraryFilter.DOWNLOADED -> emptyList()
    }

    /** The stored choice when still offered, else the first offered (Android `LibrarySortPipeline`). */
    fun resolve(stored: String?, offered: List<LibrarySort>): LibrarySort? =
        offered.firstOrNull { it.name == stored } ?: offered.firstOrNull()

    /** A library date: ISO instant, offset date-time, local date-time or a bare date (Android `parseLibraryDate`); null when unreadable. */
    fun parseDate(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        return runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(s).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    /** [name] as Alphabetical compares it: a leading article dropped when [ignoreArticles]. */
    fun sortName(name: String, ignoreArticles: Boolean): String {
        if (!ignoreArticles) return name
        val t = name.trimStart()
        ARTICLES.forEach { a -> if (t.length > a.length + 1 && t.startsWith("$a ", ignoreCase = true)) return t.substring(a.length + 1).trimStart() }
        return t
    }

    /**
     * [items] in [sort]'s order. [lastSeen] is when each item (by key) was last opened or played; [ignoreArticles] for
     * Subsonic; [collator] the locale's. Ties keep the service's order.
     */
    fun sorted(
        items: List<LibraryItem>,
        sort: LibrarySort,
        lastSeen: Map<String, Long>,
        ignoreArticles: Boolean,
        collator: Collator = Collator.getInstance(Locale.getDefault()),
    ): List<LibraryItem> {
        val position = items.withIndex().associate { (i, it) -> it.key to i }
        // Han as its pinyin (Android's Library index: 周杰伦 sorts as "zhou jie lun", under Z with the fast scroller's letter).
        val names = items.associate { it.key to collator.getCollationKey(HanPinyin.romanize(sortName(it.title, ignoreArticles))) }
        // In All, an artist is as new as its newest album.
        val artistDates = HashMap<String, Long>()
        items.filter { it.kind == ItemKind.ALBUM }.forEach { a ->
            val at = parseDate(a.addedAt) ?: return@forEach
            listOfNotNull(a.artistId?.let { "id:$it" }, a.subtitle?.let { "name:${it.lowercase()}" }).forEach { k -> artistDates.merge(k, at, ::maxOf) }
        }
        fun added(i: LibraryItem): Long? = parseDate(i.addedAt)
            ?: if (i.kind == ItemKind.ARTIST) (artistDates["id:${i.id}"] ?: artistDates["name:${i.title.lowercase()}"]) else null
        val alpha = Comparator<LibraryItem> { a, b -> names.getValue(a.key).compareTo(names.getValue(b.key)) }
            .thenBy { position[it.key] ?: 0 }
        val recentlyAdded = compareBy<LibraryItem> { added(it) == null }.thenByDescending { added(it) ?: 0L }.then(alpha)
        val comparator = when (sort) {
            LibrarySort.Alphabetical -> alpha
            LibrarySort.RecentlyAdded -> recentlyAdded
            LibrarySort.Recents -> compareBy<LibraryItem> { lastSeen[it.key] == null }.thenByDescending { lastSeen[it.key] ?: 0L }.then(recentlyAdded)
            LibrarySort.Creator -> {
                fun creator(i: LibraryItem) = (if (i.kind == ItemKind.ARTIST) i.title else i.subtitle)?.takeIf(String::isNotBlank)
                val creators = items.associate { it.key to creator(it)?.let { c -> collator.getCollationKey(HanPinyin.romanize(sortName(c, ignoreArticles))) } }
                Comparator<LibraryItem> { a, b ->
                    val ca = creators[a.key]
                    val cb = creators[b.key]
                    when {
                        ca == null && cb == null -> 0
                        ca == null -> 1
                        cb == null -> -1
                        else -> ca.compareTo(cb)
                    }
                }.then(alpha)
            }
        }
        return items.sortedWith(comparator)
    }

    /**
     * When each item was last seen (Recents): opened here ([opens], item key → time), played here ([plays]: album item key →
     * the newest play), or the service's recently played list ([recent]: its time when given, else its order, below dated ones).
     */
    fun lastSeen(opens: Map<String, Long>, plays: Map<String, Long>, recent: List<LibraryItem>): Map<String, Long> {
        val out = HashMap<String, Long>()
        fun put(k: String, t: Long) { out.merge(k, t, ::maxOf) }
        opens.forEach { (k, t) -> put(k, t) }
        plays.forEach { (k, t) -> put(k, t) }
        recent.forEachIndexed { i, item -> put(item.key, parseDate(item.playedAt) ?: (recent.size - i).toLong()) }
        return out
    }
}
