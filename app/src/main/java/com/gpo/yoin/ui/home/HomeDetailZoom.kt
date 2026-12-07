package com.gpo.yoin.ui.home

import com.gpo.yoin.ui.detail.DetailPageKind
import com.gpo.yoin.ui.navigation.zoom.DetailZoomKey

/**
 * The zoom identity of the page a Home card opens (ui/navigation/zoom): the card's
 * section ([surface]) and the page's own id — the same id the tap navigates with, so
 * the push claims it. Null for a card that opens no page (a song plays).
 */
internal fun HomeEntryTarget.zoomKey(surface: String): DetailZoomKey? = when (this) {
    is HomeEntryTarget.Album -> DetailZoomKey(surface, DetailPageKind.Album, albumId)
    is HomeEntryTarget.Artist -> DetailZoomKey(surface, DetailPageKind.Artist, artistId)
    is HomeEntryTarget.Playlist -> DetailZoomKey(surface, DetailPageKind.Playlist, playlistId)
    is HomeEntryTarget.SongTarget -> null
}

/** As [HomeEntryTarget.zoomKey], for a Jump Back In card (a memory opens its album). */
internal fun HomeWidgetTarget.zoomKey(surface: String): DetailZoomKey? = when (this) {
    is HomeWidgetTarget.AlbumDetail -> DetailZoomKey(surface, DetailPageKind.Album, albumId)
    is HomeWidgetTarget.PlaylistDetail -> DetailZoomKey(surface, DetailPageKind.Playlist, playlistId)
    is HomeWidgetTarget.MemoryFocus -> albumId?.let { DetailZoomKey(surface, DetailPageKind.Album, it.toString()) }
    is HomeWidgetTarget.PlaySong -> null
}
