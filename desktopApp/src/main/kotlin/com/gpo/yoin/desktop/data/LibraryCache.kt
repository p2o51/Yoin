package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything Library shows for one account (the Songs view's first pages too). */
data class LibraryContents(
    val recent: List<LibraryItem>,
    val albums: List<LibraryItem>,
    val artists: List<LibraryItem>,
    val playlists: List<LibraryItem>,
    val songs: List<TrackItem>,
    val favorites: SearchHits,
)

/**
 * Library's lists per account, kept so opening Library never reloads the whole library (Mac 0.8 WP4): in memory for
 * the run, and as a JSON snapshot in the cache folder (`~/Library/Caches/Yoin Desktop/library-<account>.json`) so a
 * new launch — or a Mac offline — shows the last list at once while it is read again. The snapshot holds what a
 * page shows and no URL (Subsonic's cover and stream URLs carry the account's token): covers and streams are built
 * again by the account's library ([MusicLibrary.coverUrl], [MusicLibrary.restoreTrack]).
 */
class LibraryCache(private val dir: Path?, private val clock: () -> Long = System::currentTimeMillis) {
    /** A list as kept: what it holds, when it was read, and from where (this run, or a snapshot on disk). */
    data class Entry(val contents: LibraryContents, val readAt: Long, val fromDisk: Boolean)

    private val memory = ConcurrentHashMap<String, Entry>()
    private val albumsCache = ConcurrentHashMap<String, List<LibraryItem>>()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }

    /** In-memory entry for [accountId], if already loaded this run (zero disk I/O). */
    fun peekMemory(accountId: String): Entry? = memory[accountId]

    /** The kept list for [accountId]: this run's, else the snapshot on disk (covers rebuilt by [library]). */
    fun read(accountId: String, library: MusicLibrary): Entry? {
        memory[accountId]?.let { return it }
        val file = file(accountId) ?: return null
        if (!Files.exists(file)) return null
        val snap = runCatching { json.decodeFromString(LibrarySnapshot.serializer(), Files.readString(file)) }.getOrNull()
            ?.takeIf { it.version == LibrarySnapshot.VERSION && it.source == library.source.name } ?: return null
        return Entry(snap.toContents(library), snap.savedAt, fromDisk = true).also {
            memory[accountId] = it
            albumsCache[accountId] = it.contents.albums
        }
    }

    /** Keeps [contents] for [accountId], read now; the snapshot is written to disk (atomically) when [persist]. */
    fun write(accountId: String, source: DesktopSource, contents: LibraryContents, persist: Boolean = true): Entry {
        val entry = Entry(contents, clock(), fromDisk = false)
        memory[accountId] = entry
        albumsCache[accountId] = contents.albums
        if (persist) {
            val file = file(accountId) ?: return entry
            runCatching {
                Files.createDirectories(file.parent)
                val bytes = json.encodeToString(LibrarySnapshot.serializer(), LibrarySnapshot.of(contents, source, entry.readAt)).toByteArray(Charsets.UTF_8)
                AtomicFiles.write(file, bytes, file.resolveSibling(file.fileName.toString() + ".tmp"))
            }.onFailure { com.gpo.yoin.desktop.app.CrashLog.warn("library", "library cache not written: ${it::class.java.simpleName}") }
        }
        return entry
    }

    /**
     * [accountId]'s kept albums without its library (no cover URLs: a Subsonic one carries the account's token), from
     * this run or the snapshot on disk: 回响's anniversaries for the accounts not in use.
     */
    fun keptAlbums(accountId: String): List<LibraryItem> {
        memory[accountId]?.let { return it.contents.albums }
        albumsCache[accountId]?.let { return it }
        val file = file(accountId)?.takeIf { Files.exists(it) } ?: return emptyList()
        val snap = runCatching { json.decodeFromString(LibrarySnapshot.serializer(), Files.readString(file)) }.getOrNull()
            ?.takeIf { it.version == LibrarySnapshot.VERSION } ?: return emptyList()
        val source = DesktopSource.entries.firstOrNull { it.name == snap.source } ?: return emptyList()
        return snap.albums.map { c ->
            LibraryItem(
                c.id, c.kind, source, c.title, c.subtitle, null, c.coverRef, c.year, c.songCount, c.durationSec, c.artistId,
                c.addedAt, c.playedAt, c.playCount, c.releaseType, c.starred, c.updatedAt, c.editable, c.releaseDate, c.explicit,
            )
        }.also { albumsCache[accountId] = it }
    }

    /** Drops [accountId]'s list from memory (signed in again: its URLs are the last sign-in's); the snapshot has none. */
    fun dropMemory(accountId: String) {
        memory.remove(accountId)
        albumsCache.remove(accountId)
    }

    /** Forgets [accountId]'s list (sign-out). */
    fun forget(accountId: String) {
        memory.remove(accountId)
        albumsCache.remove(accountId)
        file(accountId)?.let { runCatching { Files.deleteIfExists(it) } }
    }

    private fun file(accountId: String): Path? = dir?.resolve("library-" + accountId.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")

    companion object {
        /** Songs the snapshot keeps (the first pages of the Songs view). */
        const val SNAPSHOT_SONGS = 300

        /**
         * `-Dyoin.desktop.cacheDir`, else `<data dir>/cache` when a data dir is given (development, tests), else
         * `~/Library/Caches/Yoin Desktop`.
         */
        fun defaultDir(): Path {
            System.getProperty("yoin.desktop.cacheDir")?.let { return Paths.get(it) }
            (System.getProperty("yoin.desktop.dataDir") ?: System.getenv("YOIN_DESKTOP_DATADIR"))?.let { return Paths.get(it, "cache") }
            return com.gpo.yoin.desktop.DesktopOs.cacheDir()
        }
    }
}

@Serializable
internal data class CachedItem(
    val id: String,
    val kind: ItemKind,
    val title: String,
    val subtitle: String? = null,
    val coverRef: String? = null,
    val year: Int? = null,
    val songCount: Int? = null,
    val durationSec: Int? = null,
    val artistId: String? = null,
    val addedAt: String? = null,
    val playedAt: String? = null,
    val playCount: Int? = null,
    val releaseType: String? = null,
    val starred: Boolean = false,
    val updatedAt: String? = null,
    val editable: Boolean = false,
    val releaseDate: String? = null,
    val explicit: Boolean = false,
) {
    fun item(source: DesktopSource, lib: MusicLibrary) = LibraryItem(
        id, kind, source, title, subtitle, lib.coverUrl(coverRef, COVER_PX), coverRef, year, songCount, durationSec, artistId,
        addedAt, playedAt, playCount, releaseType, starred, updatedAt, editable, releaseDate, explicit,
    )

    companion object {
        fun of(i: LibraryItem) = CachedItem(
            i.id, i.kind, i.title, i.subtitle, i.coverRef, i.year, i.songCount, i.durationSec, i.artistId, i.addedAt, i.playedAt,
            i.playCount, i.releaseType, i.starred, i.updatedAt, i.editable, i.releaseDate, i.explicit,
        )
    }
}

@Serializable
internal data class CachedSong(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long? = null,
    val coverRef: String? = null,
    val number: Int? = null,
    val disc: Int? = null,
    val albumId: String? = null,
    val artistId: String? = null,
    val year: Int? = null,
    val starred: Boolean = false,
    /** Subsonic: the file's suffix, type and bit rate (whether it's transcoded, [com.gpo.yoin.desktop.player.MacStreams]). */
    val suffix: String? = null,
    val contentType: String? = null,
    val bitRate: Int? = null,
    val explicit: Boolean = false,
) {
    fun item(source: DesktopSource, lib: MusicLibrary) = TrackItem(
        track = lib.restoreTrack(
            DesktopTrack(id, source, title, artist, album, lib.coverUrl(coverRef, COVER_PX), durationMs, suffix = suffix, contentType = contentType, bitRateKbps = bitRate),
        ),
        number = number, disc = disc, albumId = albumId, artistId = artistId, coverRef = coverRef, year = year, starred = starred,
        explicit = explicit,
    )

    companion object {
        fun of(t: TrackItem) = CachedSong(
            t.track.id, t.track.title, t.track.artist, t.track.album, t.track.durationMs, t.coverRef, t.number, t.disc,
            t.albumId, t.artistId, t.year, t.starred, t.track.suffix, t.track.contentType, t.track.bitRateKbps, t.explicit,
        )
    }
}

private const val COVER_PX = 600

@Serializable
internal data class LibrarySnapshot(
    val version: Int = VERSION,
    val source: String,
    val savedAt: Long,
    val recent: List<CachedItem> = emptyList(),
    val albums: List<CachedItem> = emptyList(),
    val artists: List<CachedItem> = emptyList(),
    val playlists: List<CachedItem> = emptyList(),
    val songs: List<CachedSong> = emptyList(),
    val favoriteSongs: List<CachedSong> = emptyList(),
    val favoriteAlbums: List<CachedItem> = emptyList(),
    val favoriteArtists: List<CachedItem> = emptyList(),
) {
    fun toContents(lib: MusicLibrary): LibraryContents {
        val src = lib.source
        fun List<CachedItem>.items() = map { it.item(src, lib) }
        fun List<CachedSong>.tracks() = map { it.item(src, lib) }
        return LibraryContents(
            recent.items(), albums.items(), artists.items(), playlists.items(), songs.tracks(),
            SearchHits(favoriteSongs.tracks(), favoriteAlbums.items(), favoriteArtists.items()),
        )
    }

    companion object {
        const val VERSION = 1

        fun of(c: LibraryContents, source: DesktopSource, savedAt: Long): LibrarySnapshot {
            return LibrarySnapshot(
                VERSION, source.name, savedAt,
                c.recent.map(CachedItem::of), c.albums.map(CachedItem::of), c.artists.map(CachedItem::of), c.playlists.map(CachedItem::of),
                c.songs.take(LibraryCache.SNAPSHOT_SONGS).map(CachedSong::of),
                c.favorites.songs.map(CachedSong::of), c.favorites.albums.map(CachedItem::of), c.favorites.artists.map(CachedItem::of),
            )
        }
    }
}
