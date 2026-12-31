package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.inbox.InboxRepository
import com.gpo.yoin.data.local.InboxCopiedRow
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.shared.openin.YoinCopiedKind
import com.gpo.yoin.shared.openin.YoinCopiedLink
import com.gpo.yoin.shared.openin.YoinCopiedText
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinTextSongRule
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * What the listener copied in another app and brought back to an entry's pictures (YOI-226), as `:shared`'s
 * `YoinCopiedTextReader` took it: the songs of a text go on the list together and stay known as one thing (the text is kept,
 * and can be split again: [split]); a link to a song is a song; every other link is kept beside the songs. One arrival is
 * taken back in one step ([takeBack]).
 */
class CopiedIntoPictures internal constructor(
    private val repository: InboxRepository,
    private val images: InboxImages,
    private val links: MusicLinkLookup?,
    private val clock: () -> Long,
) {
    /**
     * What came: the text [id] it is kept as (null: it was links alone), the [songs] new on the list, the links new beside
     * it ([links]), and what was [there] already (songs, links by their row).
     */
    class Arrival(val entryId: String, val id: String?, val songs: List<String>, val links: List<String>, val there: List<String>) {
        val isNew: Boolean get() = songs.isNotEmpty() || links.isNotEmpty()
    }

    /** The songs read off the pictures that a text's songs took in, by that text, while its Undo is on offer. */
    private val taken = ConcurrentHashMap<String, List<SongCopy>>()

    /** The song a followed short link turned out to be, by the link's row: its Undo takes that. */
    private val became = ConcurrentHashMap<String, String>()

    internal fun took(from: String, copies: List<SongCopy>) {
        taken.merge(from, copies) { a, b -> a + b }
    }

    /** The keys the songs of [copied] will have on the list, before they are there. */
    fun songKeys(copied: YoinCopiedText): List<String> = (
        copied.list.takeIf { copied.kind == YoinCopiedKind.Songs }?.songs.orEmpty().map { ImageSong.copied(it.title, it.artist).key } +
            copied.links.filter { it.isSong }.map { ImageSong.linked(it.key, it.url).key }
        ).distinct()

    /**
     * Puts [copied], read from [text], with [entryId]'s pictures; its songs go with the picture [on] (null: the first). A
     * text that is there already stays as the listener left it, lines left out or put right included: nothing comes.
     */
    suspend fun bring(entryId: String, copied: YoinCopiedText, text: String, on: String? = null): Arrival {
        if (copied.kind == YoinCopiedKind.Songs) {
            textOf(entryId, text)?.let { return Arrival(entryId, null, emptyList(), emptyList(), listOf(it.id)) }
        }
        val at = clock()
        val rows = ArrayList<InboxCopiedRow>()
        val new = ArrayList<String>()
        val there = ArrayList<String>()
        val id = UUID.randomUUID().toString().takeIf { copied.kind == YoinCopiedKind.Songs }
        if (id != null) {
            val kept = CopiedText.of(text, copied.list, YoinTextSongRule.Auto)
            rows += InboxCopiedRow(id, entryId, InboxCopiedRow.TEXT, at, 0, kept.encode())
            images.edit(entryId) { pictures ->
                val arrived = pictures.arrived(id, kept.songs(id), at, on)
                new += arrived.new
                there += arrived.there
                took(id, arrived.took)
                arrived.edits
            }
        }
        copied.links.filter { it.isSong }.forEach { link ->
            val song = ImageSong.linked(link.key, link.url)
            val added = images.add(entryId, song, on?.let { mapOf(it to emptyList()) })
            if (added.isNew) new += added.key else there += added.key
        }
        val (known, fresh) = linksOf(entryId).let { own ->
            copied.links.filterNot { it.isSong }.partition { link -> own.any { it.second.key == link.key } }
                .let { (a, b) -> a.map { l -> own.first { it.second.key == l.key }.first.id } to b }
        }
        val beside = fresh.mapIndexed { i, link -> rowOf(entryId, link, at, i + 1) }
        repository.keepCopied(entryId, rows.takeIf { new.isNotEmpty() || beside.isNotEmpty() }.orEmpty() + beside)
        return Arrival(entryId, id, new, beside.map { it.id }, there + known)
    }

    /** The text of [entryId] that is [text] as it was copied; blanks at the ends of its lines don't tell two apart. */
    private suspend fun textOf(entryId: String, text: String): InboxCopiedRow? {
        fun String.plain() = lines().map(String::trim).filter(String::isNotEmpty)
        val said = text.plain()
        return repository.copiedOf(entryId).firstOrNull { it.kind == InboxCopiedRow.TEXT && CopiedText.decode(it)?.text?.plain() == said }
    }

    private fun rowOf(entryId: String, link: YoinCopiedLink, at: Long, position: Int) =
        InboxCopiedRow(UUID.randomUUID().toString(), entryId, InboxCopiedRow.LINK, at, position, CopiedLink.of(link).encode())

    private suspend fun linksOf(entryId: String): List<Pair<InboxCopiedRow, CopiedLink>> =
        repository.copiedOf(entryId).filter { it.kind == InboxCopiedRow.LINK }.mapNotNull { row -> CopiedLink.decode(row)?.let { row to it } }

    /** All of [arrival] gone again: its songs and links; what was there before is as it was. */
    suspend fun takeBack(arrival: Arrival) {
        images.edit(arrival.entryId) { pictures ->
            val songs = arrival.songs + arrival.links.mapNotNull(became::remove)
            val edits = arrival.id?.let { pictures.withoutText(it, taken.remove(it).orEmpty()) }
                ?: pictures.rows.associate { it.id to ImageSong.decode(it.songsJson) }
            // The ones that came as links belong to no text.
            edits.mapValues { (_, own) -> own.filterNot { it.link != null && it.key in songs } }
        }
        repository.deleteCopied(arrival.links + listOfNotNull(arrival.id))
    }

    /**
     * The text [id] is split as [now] has it: only the songs that are new by it come on the list (they are returned, to be
     * looked for), the ones it no longer has go, the others stay as they are.
     */
    suspend fun split(id: String, now: CopiedText): List<String> {
        val row = repository.copied(id) ?: return emptyList()
        var new = emptyList<String>()
        images.edit(row.entryId) { pictures ->
            val arrived = pictures.arrived(id, now.songs(id), row.at, on = null)
            new = arrived.new
            arrived.edits
        }
        repository.setCopiedContent(id, now.encode())
        return new
    }

    private fun CopiedText.songs(from: String): List<ImageSong> =
        lines.filter { it.isSong }.map { ImageSong.copied(it.title!!, it.artist, it.ambiguous, from) }

    /** The song [key] of the text [id] was taken off the list by itself, or is back [on] it: its line says so. */
    suspend fun tick(id: String, key: String, on: Boolean) {
        val text = repository.copied(id)?.let(CopiedText::decode) ?: return
        repository.setCopiedContent(id, text.copy(lines = text.lines.map { if (it.songKey == key) it.copy(picked = on) else it }).encode())
    }

    /** The text [id] gone, and the songs it gave; what brings it back (its songs are looked for again: they are returned). */
    suspend fun removeText(id: String): (suspend () -> List<String>)? {
        val row = repository.copied(id) ?: return null
        val text = CopiedText.decode(row) ?: return null
        takeBack(Arrival(row.entryId, id, emptyList(), emptyList(), emptyList()))
        return {
            repository.keepCopied(row.entryId, listOf(row))
            split(id, text)
        }
    }

    /** The link [id] taken from beside the songs; what brings it back. */
    suspend fun removeLink(id: String): (suspend () -> Unit)? {
        val row = repository.copied(id) ?: return null
        repository.deleteCopied(listOf(id))
        return { repository.keepCopied(row.entryId, listOf(row)) }
    }

    // ---- What the links name ----

    private val atOnce = Semaphore(READS_AT_ONCE)

    /** One reading of a link at a time each: the page and a look-up may both want it. */
    private val reading = ConcurrentHashMap<String, Mutex>()

    /** Every link of [entryId] not read yet, the songs' too; those that can't be are left for later. */
    suspend fun read(entryId: String): Unit = coroutineScope {
        val songs = repository.pictures(entryId).songs.filter { it.song.link?.read == false }.map { it.key }
        songs.map { key -> async { readSong(entryId, key) } }.awaitAll()
        linksOf(entryId).filterNot { (_, link) -> link.read }.map { (row, _) -> async { readLink(row.id) } }.awaitAll()
    }

    /** The links left unread, of every entry: the network is back. */
    internal suspend fun readAll() = repository.entriesWithCopiedLinks().forEach { read(it) }

    /** Asks its service what the song [key] of [entryId] is; false: it couldn't be. */
    internal suspend fun readSong(entryId: String, key: String): Boolean = reading.getOrPut(entryId + key) { Mutex() }.withLock {
        val link = repository.pictures(entryId).songs.firstOrNull { it.isKnownAs(key) }?.song?.link ?: return true
        if (link.read) return true
        val meta = link.music?.let { metadata(it) } ?: return false
        images.edit(entryId) { pictures ->
            pictures.rows.associate { row ->
                row.id to ImageSong.decode(row.songsJson).map { if (it.key == key && it.link?.read == false) it.known(meta) else it }
            }
        }
        true
    }

    private fun ImageSong.known(meta: MusicLinkMetadata) = copy(
        candidateTitle = meta.title.orEmpty(),
        candidateArtist = meta.artist,
        link = link?.copy(
            read = true,
            title = meta.title,
            artist = meta.artist,
            album = meta.album,
            coverUrl = meta.artworkUrl,
            durationSec = meta.durationSec,
            isrc = meta.isrc,
        ),
    )

    private suspend fun readLink(id: String) = reading.getOrPut(id) { Mutex() }.withLock {
        val row = repository.copied(id) ?: return@withLock
        val link = CopiedLink.decode(row)?.takeUnless { it.read } ?: return@withLock
        val found = link.music ?: return@withLock
        val item = if (found.needsRedirectResolution) links?.let { atOnce.withPermit { it.resolve(found) } } ?: return@withLock else found
        // Taken back while it was followed.
        if (repository.copied(id) == null) return@withLock
        if (item.kind == YoinMusicLinkKind.Track) {
            // A short link that leads to a song: it is one.
            val song = ImageSong.linked(item.key, item.canonicalUrl)
            val isNew = repository.pictures(row.entryId).songs.none { it.isKnownAs(song.key) }
            if (isNew) became[id] = song.key
            images.add(row.entryId, song)
            if (isNew && !became.containsKey(id)) {
                // Taken back at that very moment.
                images.edit(row.entryId) { pictures ->
                    pictures.rows.associate { it.id to ImageSong.decode(it.songsJson).filterNot { own -> own.key == song.key } }
                }
                return@withLock
            }
            repository.deleteCopied(listOf(id))
            readSong(row.entryId, song.key)
            return@withLock
        }
        val meta = metadata(item)
        // Followed, it needn't be again.
        val now = link.copy(
            url = if (item === found) link.url else item.canonicalUrl,
            title = meta?.title,
            artist = meta?.artist,
            coverUrl = meta?.artworkUrl,
            read = meta != null,
        )
        if (now != link) repository.setCopiedContent(id, now.encode())
    }

    private suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? =
        links?.let { lookup -> atOnce.withPermit { lookup.metadata(link) } }?.takeUnless { it.isEmpty }

    private companion object {
        const val READS_AT_ONCE = 3
    }
}
