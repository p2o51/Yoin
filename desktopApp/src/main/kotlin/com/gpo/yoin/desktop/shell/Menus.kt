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
)

private fun copy(text: String) = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}

/**
 * The track menu (prototype dkMenu track): play / play next / add to queue (Android's track menu), note / like,
 * scrapbook / album / artist / copy.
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
                MenuAction(YoinSymbols.PlayFilled, l.play, "↩") { app.play(queue, index) },
                MenuAction(YoinSymbols.SkipNext, l.playNext) { app.playNext(item) },
                MenuAction(YoinSymbols.Queue, l.addToQueue) { app.addToQueue(item) },
            ),
            listOfNotNull(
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
        ),
    )
}

/**
 * An album / playlist / artist menu (prototype dkMenu shelf): open, play, shuffle; play next / add to queue (all
 * its songs, Android's detail menu); go to artist.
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
                MenuAction(YoinSymbols.PlayFilled, l.play, "double-click") { playAll(false) },
                MenuAction(YoinSymbols.Shuffle, l.shuffle) { playAll(true) },
                MenuAction(YoinSymbols.OpenInFull, l.open) { app.open(item) },
            ),
            listOf(
                MenuAction(YoinSymbols.SkipNext, l.playNext) { scope.launch { app.queueItem(item, next = true) } },
                MenuAction(YoinSymbols.Queue, l.addToQueue) { scope.launch { app.queueItem(item, next = false) } },
            ),
            listOfNotNull(
                item.artistId?.takeIf { item.kind != ItemKind.ARTIST }?.let { id ->
                    MenuAction(YoinSymbols.Artist, l.goArtist) { app.nav.go(Route.Artist(id, item.source)) }
                },
                MenuAction(YoinSymbols.Copy, l.copyTitle) { copy(item.title) },
            ),
        ),
    )
}
