package com.gpo.yoin.desktop.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.kind_album
import com.gpo.yoin.desktop.res.kind_artist
import com.gpo.yoin.desktop.res.kind_playlist
import com.gpo.yoin.desktop.res.menu_copy_title
import com.gpo.yoin.desktop.res.menu_go_album
import com.gpo.yoin.desktop.res.menu_go_artist
import com.gpo.yoin.desktop.res.menu_add_library
import com.gpo.yoin.desktop.res.menu_add_to_queue
import com.gpo.yoin.desktop.res.menu_remove_from_queue
import com.gpo.yoin.desktop.res.menu_like
import com.gpo.yoin.desktop.res.menu_open
import com.gpo.yoin.desktop.res.menu_play
import com.gpo.yoin.desktop.res.menu_play_next
import com.gpo.yoin.desktop.res.menu_shuffle
import com.gpo.yoin.desktop.res.menu_unlike
import com.gpo.yoin.desktop.res.menu_view_scrapbook
import com.gpo.yoin.desktop.res.menu_write_note
import com.gpo.yoin.desktop.res.menu_add_to_playlist
import com.gpo.yoin.desktop.res.menu_clear_score
import com.gpo.yoin.desktop.res.menu_clear_album_scores
import com.gpo.yoin.desktop.app.PlaylistTarget
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.data.WebService
import com.gpo.yoin.desktop.res.menu_copy_link
import com.gpo.yoin.desktop.res.menu_open_spotify
import com.gpo.yoin.desktop.res.menu_open_apple_music
import com.gpo.yoin.desktop.res.menu_rename
import com.gpo.yoin.desktop.res.menu_delete_playlist
import com.gpo.yoin.desktop.res.menu_remove_from_playlist
import com.gpo.yoin.desktop.res.menu_save_to_library
import com.gpo.yoin.desktop.res.menu_in_library
import com.gpo.yoin.desktop.res.menu_remove_from_library
import com.gpo.yoin.desktop.res.menu_saving_to_library
import com.gpo.yoin.desktop.res.menu_add_to_inbox
import com.gpo.yoin.desktop.app.AlbumLibraryRow
import com.gpo.yoin.desktop.app.albumLibraryRow
import com.gpo.yoin.desktop.app.refreshAlbumSaved
import com.gpo.yoin.desktop.app.setAlbumSaved
import com.gpo.yoin.desktop.app.inboxAddItem
import com.gpo.yoin.desktop.app.inboxAddSong
import com.gpo.yoin.desktop.app.canAddToInbox
import com.gpo.yoin.desktop.res.share_menu
import com.gpo.yoin.symbols.YoinSymbols
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.LibraryMembership
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Labels the menus need, read once in composition (menus are built in pointer handlers). */
class MenuLabels(
    val play: String, val playNext: String, val shuffle: String, val open: String,
    val writeNote: String, val like: String, val unlike: String, val viewScrapbook: String,
    val goAlbum: String, val goArtist: String, val copyTitle: String,
    val album: String, val playlist: String, val artist: String,
    val addToLibrary: String,
    val addToQueue: String,
    val removeFromQueue: String,
    val addToPlaylist: String,
    val clearScore: String,
    val clearAlbumScores: String,
    val copyLink: String = "Copy link",
    val openSpotify: String = "Open in Spotify",
    val openAppleMusic: String = "Open in Apple Music",
    val rename: String = "Rename…",
    val deletePlaylist: String = "Delete playlist…",
    val removeFromPlaylist: String = "Remove from playlist",
    val saveToLibrary: String = "Save to library",
    val savingToLibrary: String = "Saving to library…",
    val removeFromLibrary: String = "Remove from library",
    val inLibrary: String = "In library",
    val addToInbox: String = "Add to Inbox",
    val share: String = "Share…",
    /** Download / Remove download (Navidrome / Subsonic; `offline/DownloadUi.kt`). */
    val download: com.gpo.yoin.desktop.offline.DownloadLabels = com.gpo.yoin.desktop.offline.DownloadLabels(),
)

/** Provided once by [YoinShell] so cards, rows and bars never re-resolve 26 Compose string resources per cell. */
val LocalMenuLabels = androidx.compose.runtime.staticCompositionLocalOf<MenuLabels?> { null }

@Composable
fun menuLabels(): MenuLabels = LocalMenuLabels.current ?: readMenuLabels()

@Composable
internal fun readMenuLabels() = MenuLabels(
    stringResource(Res.string.menu_play), stringResource(Res.string.menu_play_next), stringResource(Res.string.menu_shuffle),
    stringResource(Res.string.menu_open), stringResource(Res.string.menu_write_note), stringResource(Res.string.menu_like),
    stringResource(Res.string.menu_unlike), stringResource(Res.string.menu_view_scrapbook), stringResource(Res.string.menu_go_album),
    stringResource(Res.string.menu_go_artist), stringResource(Res.string.menu_copy_title),
    stringResource(Res.string.kind_album), stringResource(Res.string.kind_playlist), stringResource(Res.string.kind_artist),
    stringResource(Res.string.menu_add_library),
    stringResource(Res.string.menu_add_to_queue), stringResource(Res.string.menu_remove_from_queue),
    stringResource(Res.string.menu_add_to_playlist), stringResource(Res.string.menu_clear_score), stringResource(Res.string.menu_clear_album_scores),
    stringResource(Res.string.menu_copy_link), stringResource(Res.string.menu_open_spotify), stringResource(Res.string.menu_open_apple_music),
    stringResource(Res.string.menu_rename), stringResource(Res.string.menu_delete_playlist), stringResource(Res.string.menu_remove_from_playlist),
    saveToLibrary = stringResource(Res.string.menu_save_to_library), removeFromLibrary = stringResource(Res.string.menu_remove_from_library),
    savingToLibrary = stringResource(Res.string.menu_saving_to_library), inLibrary = stringResource(Res.string.menu_in_library),
    addToInbox = stringResource(Res.string.menu_add_to_inbox),
    share = stringResource(Res.string.share_menu),
    download = com.gpo.yoin.desktop.offline.readDownloadLabels(),
)

/** The same labels outside composition (dev hooks). */
suspend fun menuLabelsNow(): MenuLabels {
    suspend fun g(r: org.jetbrains.compose.resources.StringResource) = org.jetbrains.compose.resources.getString(r)
    return MenuLabels(
        g(Res.string.menu_play), g(Res.string.menu_play_next), g(Res.string.menu_shuffle), g(Res.string.menu_open), g(Res.string.menu_write_note),
        g(Res.string.menu_like), g(Res.string.menu_unlike), g(Res.string.menu_view_scrapbook), g(Res.string.menu_go_album), g(Res.string.menu_go_artist),
        g(Res.string.menu_copy_title), g(Res.string.kind_album), g(Res.string.kind_playlist), g(Res.string.kind_artist), g(Res.string.menu_add_library),
        g(Res.string.menu_add_to_queue), g(Res.string.menu_remove_from_queue), g(Res.string.menu_add_to_playlist), g(Res.string.menu_clear_score),
        g(Res.string.menu_clear_album_scores),
        g(Res.string.menu_copy_link), g(Res.string.menu_open_spotify), g(Res.string.menu_open_apple_music),
        g(Res.string.menu_rename), g(Res.string.menu_delete_playlist), g(Res.string.menu_remove_from_playlist),
        saveToLibrary = g(Res.string.menu_save_to_library), removeFromLibrary = g(Res.string.menu_remove_from_library),
        savingToLibrary = g(Res.string.menu_saving_to_library), inLibrary = g(Res.string.menu_in_library),
        addToInbox = g(Res.string.menu_add_to_inbox),
        share = g(Res.string.share_menu),
        download = com.gpo.yoin.desktop.offline.downloadLabelsNow(),
    )
}

/** Open in Spotify / Apple Music for [service] (Android `openInLabel`), the Launch symbol. */
private fun openInAction(l: MenuLabels, service: WebService?, onClick: () -> Unit): MenuAction? = when (service) {
    WebService.SPOTIFY -> MenuAction(YoinSymbols.Launch, l.openSpotify, onClick = onClick)
    WebService.APPLE_MUSIC -> MenuAction(YoinSymbols.Launch, l.openAppleMusic, onClick = onClick)
    null -> null
}

private fun copy(text: String) = com.gpo.yoin.desktop.app.copyToClipboard(text)

/**
 * The track menu (prototype dkMenu track): play / play next / add to queue (Android's track menu); Add to playlist ›
 * (the playlist popover as its submenu, where the service takes playlist writes), note, like; scrapbook / album /
 * artist / copy; Clear score alone in the destructive last group (rated songs; Undo in the toast).
 */
fun trackMenu(
    app: YoinApp,
    l: MenuLabels,
    at: Offset,
    item: TrackItem,
    queue: List<TrackItem>,
    index: Int,
    onViewScrapbook: (() -> Unit)? = null,
    /** The playlist page it was opened on: an editable one adds Remove from playlist (its row [playlistRow]). */
    playlist: LibraryItem? = null,
    playlistRow: Int = index,
): MenuSpec {
    val t = item.track
    // ⌘D and ⌘N act on the playing song (handleShortcut), so only its own menu names them.
    val playing = app.playback.value.current?.let { it.id == t.id && it.source == t.source } == true
    val likeKeys = if (playing) "$CMD D" else null
    val noteKeys = if (playing) "$CMD N" else null
    val heart = app.heartOf(item)
    // The heart's item, as on Android: like / unlike where the service has favorites, add to the library on
    // Apple Music (gone once the song is there), nothing on a service with neither.
    val heartAction = when (heart) {
        is Heart.Favorite -> MenuAction(
            if (heart.liked) YoinSymbols.FavoriteFilled else YoinSymbols.Favorite, if (heart.liked) l.unlike else l.like, likeKeys,
        ) { app.toggleLike(item) }
        is Heart.Library -> if (heart.membership == LibraryMembership.ADDED) null else MenuAction(YoinSymbols.LibraryAdd, l.addToLibrary, likeKeys) { app.toggleLike(item) }
        Heart.None -> null
    }
    return MenuSpec(
        at,
        MenuHeader(t.coverUrl, t.title, listOfNotNull(t.artist.ifBlank { null }, t.album).joinToString(" · ")),
        listOf(
            listOf(
                MenuAction(YoinSymbols.PlayFilled, l.play, RETURN_KEY) { app.play(queue, index) },
                MenuAction(YoinSymbols.SkipNext, l.playNext) { app.playNext(item) },
                MenuAction(YoinSymbols.Queue, l.addToQueue) { app.addToQueue(item) },
            ),
            listOfNotNull(
                if (app.canAddToPlaylist(item)) MenuAction(YoinSymbols.Playlist, l.addToPlaylist, submenu = PlaylistTarget.of(item)) else null,
                MenuAction(YoinSymbols.EditNote, l.writeNote, noteKeys) {
                    if (app.playback.value.current?.id != t.id) app.play(queue, index)
                    app.writeNoteNow()
                },
                heartAction,
                if (app.canAddToInbox()) MenuAction(YoinSymbols.WatchLater, l.addToInbox) { app.inboxAddSong(item) } else null,
                com.gpo.yoin.desktop.offline.downloadAction(app, l.download, item),
            ),
            listOfNotNull(
                onViewScrapbook?.let { MenuAction(YoinSymbols.Note, l.viewScrapbook, onClick = it) },
                item.albumId?.let { MenuAction(YoinSymbols.Album, l.goAlbum) { app.openAlbumOf(item) } },
                item.artistId?.let { id -> MenuAction(YoinSymbols.Artist, l.goArtist) { app.nav.go(Route.Artist(id, t.source)) } },
                MenuAction(YoinSymbols.Copy, l.copyTitle) { copy("${t.title} — ${t.artist}") },
                // Android's Share for a song: its page or a server share, copied; Open in … its page on the service.
                if (app.canCopyLink(ItemKind.SONG, t.id, t.source)) {
                    MenuAction(YoinSymbols.Link, l.copyLink) { app.copyLink(ItemKind.SONG, t.id, t.source, "${t.title} — ${t.artist}") }
                } else {
                    null
                },
                openInAction(l, app.webService(ItemKind.SONG, t.id, t.source)) { app.openIn(ItemKind.SONG, t.id, t.source) },
                MenuAction(YoinSymbols.Share, l.share) { app.requestShare(com.gpo.yoin.desktop.share.ShareSubject.Song(item, t.coverUrl), at) },
            ),
            listOfNotNull(
                playlist?.takeIf { it.editable }?.let { p ->
                    MenuAction(YoinSymbols.Delete, l.removeFromPlaylist, destructive = true) { app.removeFromPlaylist(p, playlistRow, item) }
                },
                if (app.ratingOf(item) != null) MenuAction(YoinSymbols.Delete, l.clearScore, destructive = true) { app.clearScore(item) } else null,
            ),
        ).filter { it.isNotEmpty() },
        target = item.key,
    )
}

/**
 * The bar heart's right-click menu (YOI-61: Add to playlist moved here from the heart's 450 ms hold, so a click on the
 * heart likes at once): the song's head and Add to playlist ›, the playlist popover cascading as in the track menus.
 */
fun heartMenu(app: YoinApp, l: MenuLabels, at: Offset, item: TrackItem): MenuSpec? {
    if (!app.canAddToPlaylist(item)) return null
    val t = item.track
    return MenuSpec(
        at,
        MenuHeader(t.coverUrl, t.title, listOfNotNull(t.artist.ifBlank { null }, t.album).joinToString(" · ")),
        listOf(listOf(MenuAction(YoinSymbols.Playlist, l.addToPlaylist, "⇧$CMD D", submenu = PlaylistTarget.of(item)))),
        target = item.key,
    )
}

/**
 * An album / playlist / artist menu (prototype dkMenu shelf): play, shuffle, open; play next / add to queue / Add to
 * playlist › (all its songs, Android's detail menu); go to artist, copy; an album's Clear album scores… alone in the
 * destructive last group (a confirm dialog: it spans many songs and devices).
 */
fun itemMenu(
    app: YoinApp,
    l: MenuLabels,
    at: Offset,
    item0: LibraryItem,
    scope: CoroutineScope,
    /** A control the menu drops from (the page's ⋯); null = at the pointer. */
    anchor: String? = null,
    /** Opened on the item's own page (Rename's popover then hangs under the page title). */
    onItsPage: Boolean = false,
    /** The page's own actions, a first group (the album page's ⋯: Open / Close scrapbook). */
    pageActions: List<MenuAction> = emptyList(),
    /** Play / Shuffle / Open; the page's ⋯ leaves them out (Play and Shuffle sit beside it). */
    withPlay: Boolean = true,
): MenuSpec {
    val item = app.shownPlaylist(item0)
    val kindLabel = when (item.kind) {
        ItemKind.ALBUM -> l.album
        ItemKind.PLAYLIST -> l.playlist
        ItemKind.ARTIST -> l.artist
        ItemKind.SONG -> null
    }
    fun playAll(shuffle: Boolean) = scope.launch { app.playItem(item, shuffle) }
    // The library may have changed in the service's own app since it was last asked.
    app.refreshAlbumSaved(item)
    fun groups(): List<List<MenuAction>> = listOfNotNull(
        pageActions.takeIf { it.isNotEmpty() },
        if (withPlay) {
            listOf(
                MenuAction(YoinSymbols.PlayFilled, l.play, RETURN_KEY) { playAll(false) },
                MenuAction(YoinSymbols.Shuffle, l.shuffle) { playAll(true) },
                MenuAction(YoinSymbols.OpenInFull, l.open) { app.open(item) },
            )
        } else {
            null
        },
        listOfNotNull(
            MenuAction(YoinSymbols.SkipNext, l.playNext) { scope.launch { app.queueItem(item, next = true) } },
            MenuAction(YoinSymbols.Queue, l.addToQueue) { scope.launch { app.queueItem(item, next = false) } },
            if (item.kind != ItemKind.ARTIST && app.playlistWritesHere && app.library.value?.source == item.source) {
                MenuAction(
                    YoinSymbols.Playlist, l.addToPlaylist,
                    submenu = PlaylistTarget(item.title, listOfNotNull(item.title, item.subtitle).joinToString(" · "), item.coverUrl, null) { app.tracksFor(item) },
                )
            } else {
                null
            },
            // The library row (Android's detail menu): left out until the state is known, and it comes in then.
            app.albumLibraryRow(item)?.let { row -> albumLibraryAction(app, l, item, row) },
            // 加入收件箱 (Android YOI-63): an album or an artist into the Inbox.
            if (item.kind != ItemKind.PLAYLIST && app.canAddToInbox()) MenuAction(YoinSymbols.WatchLater, l.addToInbox) { app.inboxAddItem(item) } else null,
            com.gpo.yoin.desktop.offline.downloadAction(app, l.download, item),
        ),
        listOfNotNull(
            item.artistId?.takeIf { item.kind != ItemKind.ARTIST }?.let { id ->
                MenuAction(YoinSymbols.Artist, l.goArtist) { app.nav.go(Route.Artist(id, item.source)) }
            },
            MenuAction(YoinSymbols.Copy, l.copyTitle) { copy(item.title) },
            if (app.canCopyLink(item.kind, item.id, item.source)) {
                MenuAction(YoinSymbols.Link, l.copyLink) { app.copyLink(item.kind, item.id, item.source, shareTitle(item)) }
            } else {
                null
            },
            openInAction(l, app.webService(item.kind, item.id, item.source)) { app.openIn(item.kind, item.id, item.source) },
            if (item.kind == ItemKind.ALBUM) MenuAction(YoinSymbols.Share, l.share) { app.requestShare(com.gpo.yoin.desktop.share.ShareSubject.Album(item), at) } else null,
        ),
        // A playlist of the user's own (Android's overflow: Rename, Delete).
        listOfNotNull(
            if (item.kind == ItemKind.PLAYLIST && item.editable) {
                MenuAction(YoinSymbols.Edit, l.rename) {
                    val where = if (onItsPage) Anchors.PAGE_TITLE else Anchors.MENU_POINT.also { app.anchors[it] = androidx.compose.ui.geometry.Rect(at, androidx.compose.ui.geometry.Size(1f, 1f)) }
                    app.requestRenamePlaylist(item, where)
                }
            } else {
                null
            },
        ),
        listOfNotNull(
            if (item.kind == ItemKind.ALBUM) MenuAction(YoinSymbols.Delete, l.clearAlbumScores, destructive = true) { app.requestClearAlbumScores(item) } else null,
            if (item.kind == ItemKind.PLAYLIST && item.editable) MenuAction(YoinSymbols.Delete, l.deletePlaylist, destructive = true) { app.requestDeletePlaylist(item) } else null,
        ),
    ).filter { it.isNotEmpty() }
    return MenuSpec(
        at,
        MenuHeader(
            item.coverUrl, item.title, listOfNotNull(kindLabel, item.subtitle).joinToString(" · "), round = item.kind == ItemKind.ARTIST,
            letterName = item.letterName,
        ),
        groups(),
        target = item.key,
        anchor = anchor,
        live = ::groups,
    )
}

/** The library row: Save to library, or Remove from library where the service takes albums out; else only what is so. */
private fun albumLibraryAction(app: YoinApp, l: MenuLabels, item: LibraryItem, row: AlbumLibraryRow): MenuAction = when (row) {
    AlbumLibraryRow.SAVE -> MenuAction(YoinSymbols.LibraryAdd, l.saveToLibrary) { app.setAlbumSaved(item, true) }
    AlbumLibraryRow.SAVING -> MenuAction(YoinSymbols.LibraryAdd, l.savingToLibrary, enabled = false)
    AlbumLibraryRow.REMOVE -> MenuAction(YoinSymbols.LibraryAdded, l.removeFromLibrary) { app.setAlbumSaved(item, false) }
    AlbumLibraryRow.IN_LIBRARY -> MenuAction(YoinSymbols.LibraryAdded, l.inLibrary, enabled = false)
}

/**
 * What Share names it (Android's share titles): an album "album – artist" (detail_share_album_title), a playlist or an
 * artist its name.
 */
fun shareTitle(item: LibraryItem): String =
    if (item.kind == ItemKind.ALBUM && !item.subtitle.isNullOrBlank()) "${item.title} – ${item.subtitle}" else item.title
