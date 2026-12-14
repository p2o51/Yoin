/*
 * Ported from app/src/main/java/com/gpo/yoin/ui/library/NewestAlbumSongsPager.kt (Android). Changes: the desktop's
 * models (an album is a [LibraryItem], its songs come from [loadAlbum] as [TrackItem]s keyed by their track id).
 */
package com.gpo.yoin.desktop.data

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Library's Songs where the service lists no songs of its own (Subsonic): its albums' songs, the most recently added
 * album first (`getAlbumList2` type=newest), each album's songs in the album's own order.
 *
 * Each [next] reads one page of [albumsPerPage] albums and opens them, at most [parallelism] at once, then hands back
 * their songs in album order. A song comes once however many albums or pages hold it, and an album opens once.
 *
 * The server's list can change between pages. A page starts [reread] albums before where the last one ended, and its
 * new albums are the ones after the last album it holds that was already read: up to [reread] albums deleted
 * meanwhile shift the list up without the next album slipping past unread, and albums added meanwhile (newest, so at
 * the top) are left for a refresh. A page whose albums hold no new song reads on to the next, so a call that returns
 * nothing has reached the end. An album [loadAlbum] answers with null (gone) drops out.
 *
 * A read that fails or is cancelled leaves the pager where it was. An album that fails to open fails the read once; if
 * it fails again on the next read it is left out, so one broken album never holds back every album after it.
 */
class NewestAlbumSongsPager(
    private val loadAlbums: suspend (offset: Int, size: Int) -> List<LibraryItem>,
    private val loadAlbum: suspend (id: String) -> List<TrackItem>?,
    private val albumsPerPage: Int = ALBUMS_PER_PAGE,
    private val parallelism: Int = ALBUMS_OPENED_AT_ONCE,
    private val reread: Int = ALBUMS_REREAD,
) : SongPager {
    private var albumOffset = 0
    private val openedAlbums = HashSet<String>()
    private val listedSongs = HashSet<String>()
    private val failedAlbums = HashSet<String>()

    override var reachedEnd: Boolean = false
        private set

    override suspend fun next(): List<TrackItem> {
        if (reachedEnd) return emptyList()
        val failedNow = ConcurrentHashMap.newKeySet<String>()
        val songs = try {
            read(failedNow)
        } catch (e: Exception) {
            if (e !is CancellationException) failedAlbums += failedNow
            throw e
        }
        failedAlbums.clear()
        return songs
    }

    private suspend fun read(failedNow: MutableSet<String>): List<TrackItem> {
        var offset = albumOffset
        val albums = HashSet<String>()
        val songIds = HashSet<String>()
        val songs = mutableListOf<TrackItem>()
        var end = false
        while (songs.isEmpty() && !end) {
            val from = (offset - reread).coerceAtLeast(0)
            val size = albumsPerPage + (offset - from)
            val page = loadAlbums(from, size)
            offset = from + page.size
            end = page.size < size
            val lastRead = page.indexOfLast { album -> album.id in openedAlbums || album.id in albums }
            val unopened = page.drop(lastRead + 1).filter { album -> album.id !in openedAlbums && albums.add(album.id) }
            open(unopened, failedNow).forEach { tracks ->
                tracks.forEach { song ->
                    if (song.track.id !in listedSongs && songIds.add(song.track.id)) songs += song
                }
            }
        }
        albumOffset = offset
        openedAlbums += albums
        listedSongs += songIds
        reachedEnd = end
        return songs
    }

    private suspend fun open(albums: List<LibraryItem>, failedNow: MutableSet<String>): List<List<TrackItem>> = coroutineScope {
        val permits = Semaphore(parallelism)
        albums.map { album ->
            async {
                permits.withPermit {
                    try {
                        loadAlbum(album.id)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        if (album.id in failedAlbums) return@withPermit null
                        failedNow += album.id
                        throw e
                    }
                }
            }
        }.awaitAll().filterNotNull()
    }

    companion object {
        /** About a screen of songs or more, in one `getAlbumList2` page. */
        const val ALBUMS_PER_PAGE = 10

        /** Albums opened at once: a page doesn't flood the server. */
        const val ALBUMS_OPENED_AT_ONCE = 3

        /** Albums a page reads again before its start, so deletions in between skip none. */
        const val ALBUMS_REREAD = 5
    }
}
