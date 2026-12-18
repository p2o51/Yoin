package com.gpo.yoin.desktop.data.memories

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.macAlbumId
import com.gpo.yoin.desktop.data.macTrackId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.sourceOfProvider
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind

/**
 * The memory ledger from the Mac's store (Android `buildMemoryLedger` over its Room rows, Mac 0.8 WP16): every account's
 * song notes, scored songs, album notes, album scores, reviews and Memory titles — the phone's synced ones too — as
 * :shared's [MemoryLedgerEntry], newest first, Android's ids and times. Only accounts that still exist count. An album
 * is named from this Mac's latest play of it, else an album note (which carries its name), else the account's library
 * lists; a song note or score whose album the Mac can't tell keeps a null album; an album entry nothing names is left
 * out. Times of 0 (scores from before the Mac kept times) have no day and are left out, as 回响 leaves them.
 */
object MacMemoryLedger {
    private fun sourceOfKey(prefix: String) = DesktopSource.entries.firstOrNull { it.name.lowercase() == prefix }

    /** [albums]: each account's library albums (the one in use first), for names and covers of albums never played here. */
    fun entries(d: StoreData, albums: Map<String, List<LibraryItem>>): List<MemoryLedgerEntry> {
        val counted = d.accounts.mapTo(HashSet()) { it.id }
        fun owner(accountId: String?, source: DesktopSource) = (accountId ?: d.accountFor(source)?.id)?.takeIf { it in counted }
        val songPlays = HashMap<Pair<DesktopSource, String>, TrackSnapshot>()
        val albumPlays = HashMap<Triple<String, DesktopSource, String>, TrackSnapshot>()
        d.plays.forEach { p ->
            songPlays.putIfAbsent(p.track.source to p.track.id, p.track)
            val account = owner(p.accountId, p.track.source) ?: return@forEach
            p.track.albumId?.let { albumPlays.putIfAbsent(Triple(account, p.track.source, it), p.track) }
        }
        val library = HashMap<Triple<String, DesktopSource, String>, LibraryItem>()
        albums.forEach { (account, list) -> list.forEach { if (it.kind == ItemKind.ALBUM) library.putIfAbsent(Triple(account, it.source, it.id), it) } }
        val noteNames = HashMap<Triple<String, DesktopSource, String>, Pair<String, String?>>()
        d.albumNotes.forEach { (key, list) ->
            val source = sourceOfKey(key.substringBefore(':')) ?: return@forEach
            val rest = key.substringAfter(':', "")
            if (!rest.startsWith("album:")) return@forEach
            val id = rest.removePrefix("album:")
            list.forEach { n ->
                val account = owner(n.accountId, source) ?: return@forEach
                n.title?.takeIf(String::isNotBlank)?.let { noteNames.putIfAbsent(Triple(account, source, id), it to n.artist) }
            }
        }

        /** The album [macAlbumId] of [source] in [account], named, or null when nothing names it. */
        fun album(account: String, source: DesktopSource, macAlbumId: String): MemoryLedgerAlbum? {
            val k = Triple(account, source, macAlbumId)
            val play = albumPlays[k]
            val item = library[k]
            val note = noteNames[k]
            val name = play?.album ?: note?.first ?: item?.title ?: return null
            return MemoryLedgerAlbum(
                profileId = account, provider = source.provider(), albumId = com.gpo.yoin.desktop.data.androidAlbumId(source, macAlbumId),
                name = name, artist = play?.artist ?: note?.second ?: item?.subtitle.orEmpty(), coverKey = play?.coverRef ?: item?.coverRef,
            )
        }

        val out = ArrayList<MemoryLedgerEntry>()
        d.notes.forEach { (key, list) ->
            val source = sourceOfKey(key.substringBefore(':')) ?: return@forEach
            val songId = key.substringAfter(':', "").takeIf(String::isNotEmpty) ?: return@forEach
            val play = songPlays[source to songId]
            list.forEach { n ->
                if (n.text.isBlank() || n.createdAt <= 0L) return@forEach
                val account = owner(n.accountId, source) ?: return@forEach
                out += MemoryLedgerEntry(
                    id = "song-note:${n.id}", kind = MemoryLedgerKind.SongNote, at = n.createdAt, profileId = account,
                    album = play?.albumId?.let { album(account, source, it) },
                    text = n.text, trackTitle = n.title ?: play?.title, songId = androidSongId(source, songId),
                    songProvider = source.provider(), positionMs = n.atMs,
                )
            }
        }
        d.localRatings.forEach { r ->
            val score = r.rating ?: return@forEach
            if (r.updatedAt <= 0L || r.accountId !in counted) return@forEach
            val source = sourceOfProvider(r.provider) ?: return@forEach
            val play = songPlays[source to macTrackId(source, r.songId)]
            out += MemoryLedgerEntry(
                id = "track-rating:${r.accountId}|${r.provider}|${r.songId}", kind = MemoryLedgerKind.TrackRating, at = r.updatedAt,
                profileId = r.accountId, album = play?.albumId?.let { album(r.accountId, source, it) },
                trackTitle = play?.title, songId = r.songId, songProvider = r.provider, score = score,
            )
        }
        d.albumNotes.forEach { (key, list) ->
            val source = sourceOfKey(key.substringBefore(':')) ?: return@forEach
            val rest = key.substringAfter(':', "")
            if (!rest.startsWith("album:")) return@forEach // a playlist's scrapbook isn't an album's
            val id = rest.removePrefix("album:")
            list.forEach { n ->
                if (n.text.isBlank() || n.createdAt <= 0L) return@forEach
                val account = owner(n.accountId, source) ?: return@forEach
                val a = album(account, source, id) ?: return@forEach
                out += MemoryLedgerEntry(id = "album-note:${n.id}", kind = MemoryLedgerKind.AlbumNote, at = n.createdAt, profileId = account, album = a, text = n.text)
            }
        }
        d.albumRatings.forEach { r ->
            if (r.accountId !in counted) return@forEach
            val source = sourceOfProvider(r.provider) ?: return@forEach
            val a = album(r.accountId, source, macAlbumId(source, r.albumId)) ?: return@forEach
            val base = "${r.accountId}|${r.provider}|${r.albumId}"
            if (r.rating > 0f && r.updatedAt > 0L) {
                out += MemoryLedgerEntry(id = "album-rating:$base", kind = MemoryLedgerKind.AlbumRating, at = r.updatedAt, profileId = r.accountId, album = a, score = r.rating)
            }
            r.words?.let { words ->
                val at = r.reviewUpdatedAt ?: r.updatedAt
                if (at > 0L) out += MemoryLedgerEntry(id = "review:$base", kind = MemoryLedgerKind.Review, at = at, profileId = r.accountId, album = a, text = words)
            }
        }
        d.albumMemoryTitles.forEach { t ->
            if (t.accountId !in counted || t.updatedAt <= 0L) return@forEach
            val source = sourceOfProvider(t.provider) ?: return@forEach
            val a = album(t.accountId, source, macAlbumId(source, t.albumId)) ?: return@forEach
            out += MemoryLedgerEntry(
                id = "title:${t.accountId}|${t.provider}|${t.albumId}", kind = MemoryLedgerKind.Title, at = t.updatedAt,
                profileId = t.accountId, album = a, text = t.title,
            )
        }
        return out.sortedWith(compareByDescending<MemoryLedgerEntry> { it.at }.thenBy { it.id })
    }

    /**
     * The memory title an album shows in All Memories: **your** title for it as the store holds it now (set here, or on
     * the phone and pulled by cloud sync as `album_title`), else [given] (the newest Title entry among the entries the
     * view was built from), else the phone's AI title (`memory_title`), else none (the album's name stands alone).
     *
     * Read from the store, not only from [given] (YOI-95): the Timeline builds each month's album card from that
     * month's entries, so a title given in October was missing from November's card of the same album, and the card
     * fell back to the AI title — the owner's edited titles never showed on the Mac.
     */
    fun title(d: StoreData, album: MemoryLedgerAlbum, given: String? = null): String? =
        d.albumMemoryTitle(album.profileId, album.provider, album.albumId)?.title?.trim()?.takeIf(String::isNotEmpty)
            ?: given?.takeIf(String::isNotBlank)
            ?: d.memoryCopy(album.profileId, album.provider, com.gpo.yoin.desktop.data.MemoryCopyRecord.ALBUM, album.albumId)
                ?.title?.trim()?.takeIf(String::isNotEmpty)

    /** The Mac's album for a ledger album (the service and the id the Mac opens it by), or null for a service it lacks. */
    fun macAlbum(a: MemoryLedgerAlbum): Pair<DesktopSource, String>? {
        val source = sourceOfProvider(a.provider) ?: return null
        return source to macAlbumId(source, a.albumId)
    }
}
