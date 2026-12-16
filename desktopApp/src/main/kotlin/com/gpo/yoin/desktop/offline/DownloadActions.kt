package com.gpo.yoin.desktop.offline

import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.MacStreams
import com.gpo.yoin.desktop.player.PlayContext
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.offline_nothing
import com.gpo.yoin.desktop.res.offline_queued
import com.gpo.yoin.desktop.res.offline_queued_song
import com.gpo.yoin.desktop.res.offline_removed
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.getString

/*
 * The app's side of downloads (Android `OfflineToggle` and the detail pages' Download row): which account downloads
 * go under, what a Download in a menu or on a page does, and playing what was downloaded.
 */

/** A song plays this long from the network before the audio cache keeps a copy (a skipped song isn't fetched twice). */
internal const val CACHE_AFTER_MS = 10_000L

/** The Subsonic account downloads go under now: the active one, once its library is up. Null: no downloads here. */
fun YoinApp.downloadAccount(): String? {
    if (!downloads.available) return null
    val account = store.data.value.activeAccount ?: return null
    if (account.kind != AccountKind.SUBSONIC || library.value?.source != DesktopSource.SUBSONIC) return null
    return account.id
}

/** Whether [source]'s songs can be downloaded now (Navidrome / Subsonic, the active account's). */
fun YoinApp.canDownload(source: DesktopSource): Boolean = source == DesktopSource.SUBSONIC && downloadAccount() != null

/**
 * Ties [YoinApp.downloads] to the app (from its init): the active account signs the downloads and gets its waiting
 * ones started on every switch, the player opens kept songs from disk, and a song that plays [CACHE_AFTER_MS] from
 * the network is copied into the audio cache.
 */
internal fun YoinApp.wireDownloads() {
    downloads.attach(
        activeAccount = { downloadAccount() },
        signer = { accountId, songId ->
            if (downloadAccount() != accountId) null else library.value?.restoreTrack(DesktopTrack(songId, DesktopSource.SUBSONIC, "", ""))?.streamUrl
        },
    )
    player.setLocalAudio(downloads)
    launch { library.collectLatest { downloads.kick() } }
    launch {
        player.state.map { it.current }.distinctUntilChanged().collectLatest { t ->
            if (t == null || t.source != DesktopSource.SUBSONIC || downloads.cacheDir == null) return@collectLatest
            delay(CACHE_AFTER_MS)
            val url = MacStreams.streamUrl(t, streamQuality, downloads.playable) ?: return@collectLatest
            if (downloads.localUri(t, url, downloads.playable) == null) downloads.cacheFill(t, url)
        }
    }
}

/** What an album or playlist is downloaded as. */
fun offlineCollectionOf(item: LibraryItem): OfflineCollection? = when (item.kind) {
    ItemKind.ALBUM -> OfflineCollection(OfflineCollection.Kind.ALBUM, item.id, item.title, item.subtitle, item.coverRef)
    ItemKind.PLAYLIST -> OfflineCollection(OfflineCollection.Kind.PLAYLIST, item.id, item.title, item.subtitle, item.coverRef)
    ItemKind.ARTIST, ItemKind.SONG -> null
}

/** A song downloaded on its own. */
fun offlineCollectionOf(item: TrackItem): OfflineCollection =
    OfflineCollection(OfflineCollection.Kind.SONG, item.track.id, item.track.title, item.track.artist.ifBlank { null }, item.coverRef)

/** [collection]'s state for the active account. */
fun YoinApp.offlineStatus(collection: OfflineCollection?): OfflineStatus {
    val account = downloadAccount() ?: return OfflineStatus.None
    return collection?.let { downloads.libraryOf(account).statusOf(it.key) } ?: OfflineStatus.None
}

/**
 * Download / Remove download / Cancel / Retry for [collection] (Android's toggle): downloads the songs [tracks] reads
 * (on a page they're already there) when there's nothing yet or some failed, else removes what was kept. Says what it
 * did in a toast.
 */
fun YoinApp.toggleDownload(collection: OfflineCollection, tracks: suspend () -> List<TrackItem>) {
    val account = downloadAccount() ?: return
    when (offlineStatus(collection)) {
        OfflineStatus.None, is OfflineStatus.Failed -> launch {
            val list = tracks()
            val n = downloads.download(account, list, collection)
            showSnack(
                when {
                    n == 0 -> getString(Res.string.offline_nothing)
                    collection.kind == OfflineCollection.Kind.SONG -> getString(Res.string.offline_queued_song, collection.title)
                    else -> getString(Res.string.offline_queued, n)
                },
            )
        }
        is OfflineStatus.Downloading, OfflineStatus.Downloaded -> removeDownload(collection)
    }
}

/** Removes what was downloaded as [collection] (or what has come so far), with a toast. */
fun YoinApp.removeDownload(collection: OfflineCollection) {
    val account = downloadAccount() ?: return
    downloads.remove(account, collection.key)
    launch { showSnack(getString(Res.string.offline_removed)) }
}

/** [toggleDownload] for an album or playlist from anywhere (its songs read through the page cache). */
fun YoinApp.toggleDownload(item: LibraryItem) {
    val collection = offlineCollectionOf(item) ?: return
    toggleDownload(collection) { tracksFor(item) }
}

/** A downloaded song as a row to play: its metadata from the download, its stream URL from the account. */
fun YoinApp.trackOf(song: DownloadedSong): TrackItem {
    val lib = library.value
    val bare = DesktopTrack(
        id = song.songId, source = DesktopSource.SUBSONIC, title = song.title, artist = song.artist, album = song.album,
        coverUrl = lib?.coverUrl(song.coverRef), durationMs = song.durationMs,
        suffix = song.sourceSuffix, contentType = song.sourceContentType, bitRateKbps = song.sourceKbps,
        replayGain = song.replayGain?.toGain(),
    )
    return TrackItem(
        track = lib?.restoreTrack(bare) ?: bare,
        number = song.number, disc = song.disc, albumId = song.albumId, artistId = song.artistId, coverRef = song.coverRef,
    )
}

/** Plays what was downloaded as [entry], in its order: straight from disk, with or without a network. */
fun YoinApp.playDownloaded(entry: OfflineEntry, shuffle: Boolean = false) {
    val account = downloadAccount() ?: return
    val songs = downloads.libraryOf(account).songsOf(entry.collection.key).map { trackOf(it) }
    if (songs.isEmpty()) return
    val from = when (entry.collection.kind) {
        OfflineCollection.Kind.ALBUM -> PlayContext.Album(entry.collection.id)
        OfflineCollection.Kind.PLAYLIST -> PlayContext.Playlist(entry.collection.id)
        OfflineCollection.Kind.SONG -> null
    }
    if (shuffle) play(songs.shuffled()) else play(songs, 0, from)
}

/** The album or playlist [entry] was downloaded from, as an item to open. */
fun YoinApp.itemOf(entry: OfflineEntry): LibraryItem? {
    val c = entry.collection
    val kind = when (c.kind) {
        OfflineCollection.Kind.ALBUM -> ItemKind.ALBUM
        OfflineCollection.Kind.PLAYLIST -> ItemKind.PLAYLIST
        OfflineCollection.Kind.SONG -> return null
    }
    return LibraryItem(c.id, kind, DesktopSource.SUBSONIC, c.title, c.subtitle, library.value?.coverUrl(c.coverRef), c.coverRef, songCount = entry.total)
}
