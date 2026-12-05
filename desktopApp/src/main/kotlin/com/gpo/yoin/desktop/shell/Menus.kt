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
)

@Composable
fun menuLabels() = MenuLabels(
    stringResource(Res.string.menu_play), stringResource(Res.string.menu_play_next), stringResource(Res.string.menu_shuffle),
    stringResource(Res.string.menu_open), stringResource(Res.string.menu_write_note), stringResource(Res.string.menu_like),
    stringResource(Res.string.menu_unlike), stringResource(Res.string.menu_view_scrapbook), stringResource(Res.string.menu_go_album),
    stringResource(Res.string.menu_go_artist), stringResource(Res.string.menu_copy_title),
    stringResource(Res.string.kind_album), stringResource(Res.string.kind_playlist), stringResource(Res.string.kind_artist),
    stringResource(Res.string.menu_add_library),
    stringResource(Res.string.menu_add_to_queue), stringResource(Res.string.menu_remove_from_queue),
    stringResource(Res.string.menu_add_to_playlist), stringResource(Res.string.menu_clear_score), stringResource(Res.string.menu_clear_album_scores),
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
    )
}

private fun copy(text: String) = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}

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
): MenuSpec {
    val heart = app.heartOf(item)
    // The heart's item, as on Android: like / unlike where the service has favorites, add to the library on
    // Apple Music (gone once the song is there), nothing on a service with neither.
    val heartAction = when (heart) {
        is Heart.Favorite -> MenuAction(
            if (heart.liked) YoinSymbols.FavoriteFilled else YoinSymbols.Favorite, if (heart.liked) l.unlike else l.like, "$CMD D",
        ) { app.toggleLike(item) }
        is Heart.Library -> if (heart.membership == LibraryMembership.ADDED) null else MenuAction(YoinSymbols.LibraryAdd, l.addToLibrary, "$CMD D") { app.toggleLike(item) }
        Heart.None -> null
    }
    val t = item.track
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
                MenuAction(YoinSymbols.EditNote, l.writeNote, "$CMD N") {
                    if (app.playback.value.current?.id != t.id) app.play(queue, index)
                    app.writeNoteNow()
                },
                heartAction,
            ),
            listOfNotNull(
                onViewScrapbook?.let { MenuAction(YoinSymbols.Note, l.viewScrapbook, onClick = it) },
                item.albumId?.let { id -> MenuAction(YoinSymbols.Album, l.goAlbum) { app.nav.go(Route.Album(id, t.source, t.id)) } },
                item.artistId?.let { id -> MenuAction(YoinSymbols.Artist, l.goArtist) { app.nav.go(Route.Artist(id, t.source)) } },
                MenuAction(YoinSymbols.Copy, l.copyTitle) { copy("${t.title} — ${t.artist}") },
            ),
            listOfNotNull(
                if (app.ratingOf(item) != null) MenuAction(YoinSymbols.Delete, l.clearScore, destructive = true) { app.clearScore(item) } else null,
            ),
        ).filter { it.isNotEmpty() },
        target = item.key,
    )
}

/**
 * An album / playlist / artist menu (prototype dkMenu shelf): play, shuffle, open; play next / add to queue / Add to
 * playlist › (all its songs, Android's detail menu); go to artist, copy; an album's Clear album scores… alone in the
 * destructive last group (a confirm dialog: it spans many songs and devices).
 */
fun itemMenu(app: YoinApp, l: MenuLabels, at: Offset, item: LibraryItem, scope: CoroutineScope): MenuSpec {
    val kindLabel = when (item.kind) {
        ItemKind.ALBUM -> l.album
        ItemKind.PLAYLIST -> l.playlist
        ItemKind.ARTIST -> l.artist
        ItemKind.SONG -> null
    }
    fun playAll(shuffle: Boolean) = scope.launch { app.playItem(item, shuffle) }
    return MenuSpec(
        at,
        MenuHeader(item.coverUrl, item.title, listOfNotNull(kindLabel, item.subtitle).joinToString(" · "), round = item.kind == ItemKind.ARTIST),
        listOf(
            listOf(
                MenuAction(YoinSymbols.PlayFilled, l.play, RETURN_KEY) { playAll(false) },
                MenuAction(YoinSymbols.Shuffle, l.shuffle) { playAll(true) },
                MenuAction(YoinSymbols.OpenInFull, l.open) { app.open(item) },
            ),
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
            ),
            listOfNotNull(
                item.artistId?.takeIf { item.kind != ItemKind.ARTIST }?.let { id ->
                    MenuAction(YoinSymbols.Artist, l.goArtist) { app.nav.go(Route.Artist(id, item.source)) }
                },
                MenuAction(YoinSymbols.Copy, l.copyTitle) { copy(item.title) },
            ),
            listOfNotNull(
                if (item.kind == ItemKind.ALBUM) MenuAction(YoinSymbols.Delete, l.clearAlbumScores, destructive = true) { app.requestClearAlbumScores(item) } else null,
            ),
        ).filter { it.isNotEmpty() },
        target = item.key,
    )
}
