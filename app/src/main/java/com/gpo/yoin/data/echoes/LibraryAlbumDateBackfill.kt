package com.gpo.yoin.data.echoes

import com.gpo.yoin.data.local.LibraryAlbumDate
import com.gpo.yoin.data.local.LibraryAlbumDateDao
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.MusicSource
import kotlinx.coroutines.delay

/**
 * Keeps [LibraryAlbumDateDao] (library_album_dates) holding every library album's release date, so 回响 / Echoes
 * finds today's anniversaries without asking any service (docs/design.md › 回响). Runs in the background
 * ([EchoesWork]: once a day, on an unmetered network, battery not low), one account at a time — the account in
 * use, the only one with a live source:
 *
 * - Subsonic: `getAlbumList2` by name, 500 a request (the API's ceiling): 2,000 albums are 4 requests.
 * - Apple Music: the library albums, 100 a page, each with its `catalog` relationship (whose date is the full
 *   one when the library's is only a year); what still lacks a day and has a catalog album is asked for in
 *   catalog batches of 100 ([com.gpo.yoin.data.source.MusicLibrary.albumReleaseDates]).
 * - Spotify: nothing here. Its library sync already reads every saved album with `release_date`; it hands
 *   them over through [recordLibrary] (SpotifyLibrarySyncCoordinator), so the Web API is never paged twice.
 *
 * Requests are spaced ([pauseMs]) and a failure stops the pass where it is (the next day's run starts over);
 * only a pass that read the whole library replaces it, so an album gone from the library leaves then.
 */
class LibraryAlbumDateBackfill(
    private val dao: LibraryAlbumDateDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {

    /** What a [fill] did. */
    sealed interface Outcome {
        data class Filled(val albums: Int, val dayPrecise: Int) : Outcome

        /** The provider's dates come another way (Spotify: its library sync). */
        data object NotHere : Outcome
    }

    suspend fun fill(profileId: String, source: MusicSource): Outcome {
        val provider = source.id
        val (type, batch, pauseMs) = when (provider) {
            MediaId.PROVIDER_SUBSONIC, MediaId.PROVIDER_PLEX -> Triple(BY_NAME, SUBSONIC_BATCH, SUBSONIC_PAUSE_MS)
            MediaId.PROVIDER_APPLE_MUSIC -> Triple(BY_NAME, APPLE_BATCH, APPLE_PAUSE_MS)
            else -> return Outcome.NotHere
        }
        val library = source.library()
        val albums = ArrayList<Album>()
        var offset = 0
        var pages = 0
        while (pages < MAX_PAGES) {
            if (pages > 0) pause(pauseMs)
            val page = library.getAlbumList(type, size = batch, offset = offset)
            albums += page
            pages += 1
            if (page.size < batch) break
            offset += page.size
        }
        val listed = albums.distinctBy { it.id }
        val dated = if (provider == MediaId.PROVIDER_APPLE_MUSIC) listed.withCatalogDays(source, pauseMs) else listed
        val written = recordLibrary(profileId, provider, dated)
        return Outcome.Filled(albums = written.size, dayPrecise = written.count { it.day != null })
    }

    /** Apple Music: the albums still without a day asked for in catalog batches; others unchanged. */
    private suspend fun List<Album>.withCatalogDays(source: MusicSource, pauseMs: Long): List<Album> {
        val missing = filter { it.releaseDate?.day == null && !it.id.rawId.startsWith("library:") }.map { it.id }
        if (missing.isEmpty()) return this
        val found = HashMap<MediaId, com.gpo.yoin.data.model.ReleaseDate>()
        missing.chunked(CATALOG_BATCH).forEach { ids ->
            pause(pauseMs)
            found += source.library().albumReleaseDates(ids)
        }
        if (found.isEmpty()) return this
        return map { album ->
            val catalog = found[album.id] ?: return@map album
            val own = album.releaseDate
            // A different year is a different release (a reissue listed under its catalog original): keep ours.
            if (own != null && own.year != catalog.year) album else album.copy(releaseDate = catalog)
        }
    }

    /**
     * [albums] as [profileId]'s whole [provider] library, read just now: their rows written, every row of the
     * account's library the read didn't list dropped. Albums without a year aren't kept.
     */
    suspend fun recordLibrary(profileId: String, provider: String, albums: List<Album>): List<LibraryAlbumDate> {
        val now = clock()
        val rows = albums.mapNotNull { it.toLibraryAlbumDate(profileId, now) }
            .filter { it.provider == provider }
            .distinctBy { it.albumId }
        dao.replaceLibrary(profileId, provider, rows, now)
        return rows
    }

    private companion object {
        const val BY_NAME = "alphabeticalByName"

        /** Subsonic's `getAlbumList2` ceiling for one request. */
        const val SUBSONIC_BATCH = 500

        /** Apple Music's library page. */
        const val APPLE_BATCH = 100

        const val CATALOG_BATCH = 100

        /** Between two requests: a home server is someone's NAS. */
        const val SUBSONIC_PAUSE_MS = 300L

        /** Apple Music limits a developer token's rate across every user: a second between pages. */
        const val APPLE_PAUSE_MS = 1_000L

        /** 200 pages: 100,000 Subsonic albums, 20,000 Apple Music ones. */
        const val MAX_PAGES = 200
    }
}
