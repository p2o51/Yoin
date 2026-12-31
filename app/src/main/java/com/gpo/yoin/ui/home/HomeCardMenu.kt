@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.detail.TrackMenuSheet
import com.gpo.yoin.ui.echoes.EchoCard
import com.gpo.yoin.ui.library.EntityRow
import com.gpo.yoin.ui.library.LibraryEntityMenuSheet
import com.gpo.yoin.ui.library.LibraryEntityMenuTarget
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.LyricsSharePick
import com.gpo.yoin.ui.nowplaying.ShareContent
import com.gpo.yoin.ui.nowplaying.ShareSheet
import com.gpo.yoin.ui.nowplaying.ShareSheetUi
import com.gpo.yoin.ui.nowplaying.ShareSong
import com.gpo.yoin.ui.nowplaying.ShareTab

/*
 * A long press on a Home card (YOI-163): the item's own menu, the Library's for an album, playlist or artist and
 * the song sheet for a song, with what only Home offers added: Jump Back In's two "not now" rows last, a memory's
 * Go to album first, a lyric card's Share this line and Another line on top. A card that is not one item of the
 * account in use has no menu, and its long press edits Home, as a title's and an empty space's does.
 */

/** What a Home card's long press opens. */
@Immutable
internal sealed interface HomeCardMenu {
    /** The Jump Back In card the menu can put away for a while; null in every other section. */
    val hides: HomeWidgetCard?

    /** An album, playlist or artist. [goToAlbum]: the card itself opens something else (a memory). */
    data class Entity(
        val target: LibraryEntityMenuTarget,
        val goToAlbum: MediaId? = null,
        override val hides: HomeWidgetCard? = null,
    ) : HomeCardMenu

    /** A song; [lyric] when the card is one of its lyric lines. */
    data class Song(
        val track: Track,
        val lyric: HomeLyricHighlight? = null,
        override val hides: HomeWidgetCard? = null,
    ) : HomeCardMenu
}

/** Opens a card's menu. Null (previews, the Tips demos) leaves every card's long press to edit mode. */
internal val LocalHomeCardMenu = staticCompositionLocalOf<((HomeCardMenu) -> Unit)?> { null }

// ── What each card's menu is about ────────────────────────────────────────

internal fun albumCardMenu(album: Album, coverUrl: String?): HomeCardMenu =
    HomeCardMenu.Entity(LibraryEntityMenuTarget.AlbumTarget(album, coverUrl))

internal fun playlistCardMenu(playlist: Playlist, coverUrl: String?): HomeCardMenu =
    HomeCardMenu.Entity(LibraryEntityMenuTarget.PlaylistTarget(playlist, coverUrl))

internal fun artistCardMenu(id: MediaId, name: String, coverArt: CoverRef?, coverUrl: String?): HomeCardMenu =
    HomeCardMenu.Entity(
        LibraryEntityMenuTarget.ArtistTarget(Artist(id = id, name = name, albumCount = null, coverArt = coverArt), coverUrl),
    )

/** An album as a card knows it: no year, no track count. */
internal fun cardAlbum(id: MediaId, name: String, artist: String?, coverArt: CoverRef?): Album = Album(
    id = id,
    name = name,
    artist = artist?.takeIf { it.isNotBlank() },
    artistId = null,
    coverArt = coverArt,
    songCount = null,
    durationSec = null,
    year = null,
    genre = null,
)

/** A playlist as a card knows it. */
internal fun cardPlaylist(id: MediaId, name: String, owner: String?, coverArt: CoverRef?): Playlist = Playlist(
    id = id,
    name = name,
    owner = owner?.takeIf { it.isNotBlank() },
    coverArt = coverArt,
    songCount = null,
    durationSec = null,
)

/** Jump Back In: what the card opens, with the hide rows; a memory's album has Go to album first. */
internal fun HomeWidgetCard.cardMenu(): HomeCardMenu? {
    val cover = CoverRef.fromStorageKey(coverKey)
    fun album(id: MediaId) = LibraryEntityMenuTarget.AlbumTarget(cardAlbum(id, title, subtitle, cover), coverArtUrl)
    return when (val target = target) {
        is HomeWidgetTarget.AlbumDetail -> MediaId.parseOrNull(target.albumId)?.let { id ->
            HomeCardMenu.Entity(album(id), hides = this)
        }
        is HomeWidgetTarget.PlaylistDetail -> MediaId.parseOrNull(target.playlistId)?.let { id ->
            HomeCardMenu.Entity(
                LibraryEntityMenuTarget.PlaylistTarget(cardPlaylist(id, title, subtitle, cover), coverArtUrl),
                hides = this,
            )
        }
        is HomeWidgetTarget.PlaySong -> HomeCardMenu.Song(target.song, hides = this)
        is HomeWidgetTarget.MemoryFocus -> (target.albumId ?: memoryCardAlbum(stableId))?.let { id ->
            HomeCardMenu.Entity(album(id), goToAlbum = id, hides = this)
        }
    }
}

/** Rediscover's pick: its song, or its album. */
internal fun HomeRediscoverItem.cardMenu(): HomeCardMenu = song?.let { HomeCardMenu.Song(it) }
    ?: albumCardMenu(cardAlbum(albumId, albumName, artistName, CoverRef.fromStorageKey(coverKey)), coverArtUrl)

/** An echo of the account in use: the song a writing is about, else its album. Another account's has no menu. */
internal fun EchoCard.cardMenu(activeProfileId: String?, coverUrl: String?): HomeCardMenu? {
    val albumId = openable(activeProfileId) ?: return null
    val cover = CoverRef.fromStorageKey(coverKey)
    val about = songId?.takeIf { song }
        ?: return albumCardMenu(cardAlbum(albumId, albumName ?: title, artist, cover), coverUrl)
    return HomeCardMenu.Song(
        Track(
            id = about,
            title = title,
            artist = artist,
            artistId = null,
            album = albumName,
            albumId = albumId,
            coverArt = cover,
            durationSec = null,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        ),
    )
}

/** A rated album of the Memories grid. */
internal fun MemoryLedgerAlbum.cardMenu(coverUrl: String?): HomeCardMenu =
    albumCardMenu(cardAlbum(MediaId(provider, albumId), name, artist, CoverRef.fromStorageKey(coverKey)), coverUrl)

internal fun MadeForYouPlaylist.cardMenu(): HomeCardMenu =
    playlistCardMenu(cardPlaylist(mediaId, title, cardSubtitle(), imageUrl?.let(CoverRef::Url)), imageUrl)

internal fun HomeLyricHighlight.cardMenu(): HomeCardMenu = HomeCardMenu.Song(asTrack(), lyric = this)

// ── The menus ─────────────────────────────────────────────────────────────

/** A lyric card's words for the share sheet, on its lyrics tab: the lines as picked, the first one timed. */
internal fun HomeLyricHighlight.shareContent(coverUrl: String?): ShareContent = ShareContent(
    song = ShareSong(
        songId = songId.toString(),
        title = title,
        artist = artist,
        coverArtUrl = coverUrl,
        albumName = album,
        durationMs = durationMs,
    ),
    lyrics = LyricsSharePick(
        lines = text.lines().filter { it.isNotBlank() }
            .mapIndexed { index, line -> LyricLine(startMs = startMs.takeIf { index == 0 }, text = line) },
    ),
)

/**
 * The rows only Home adds to a card's menu. What they do waits until the sheet is down ([afterClose]): the card
 * is then in sight as it leaves or takes its new line, and the share sheet never comes up over a menu.
 */
internal class HomeCardMenuRows(private val afterClose: (() -> Unit) -> Unit) {
    @Composable
    fun hide(card: HomeWidgetCard?, onHide: (HomeWidgetCard, JbiHideSpan) -> Unit): List<EntityRow> =
        if (card == null) {
            emptyList()
        } else {
            JbiHideSpan.entries.map { span ->
                EntityRow(stringResource(span.labelRes), YoinSymbols.VisibilityOff) { afterClose { onHide(card, span) } }
            }
        }

    @Composable
    fun goToAlbum(id: MediaId?, onGoToAlbum: ((String) -> Unit)?): List<EntityRow> =
        if (id == null || onGoToAlbum == null) {
            emptyList()
        } else {
            listOf(
                EntityRow(stringResource(R.string.track_menu_go_to_album), YoinSymbols.Album) { onGoToAlbum(id.toString()) },
            )
        }

    /** [onAnother] is null when no other song has a line to show. */
    @Composable
    fun lyric(card: HomeLyricHighlight?, onShare: (HomeLyricHighlight) -> Unit, onAnother: ((HomeLyricHighlight) -> Unit)?): List<TrackMenuRow> =
        if (card == null) {
            emptyList()
        } else {
            listOfNotNull(
                TrackMenuRow(stringResource(R.string.home_lyric_menu_share), YoinSymbols.Lyrics) { afterClose { onShare(card) } },
                onAnother?.let { another ->
                    TrackMenuRow(stringResource(R.string.home_lyric_menu_another), YoinSymbols.Refresh) {
                        afterClose { another(card) }
                    }
                },
            )
        }
}

/**
 * Gives [content] its cards' menus and shows the open one. [host] is the shell's song sheet host (its own song is
 * not read: the menu brings the card's), null leaves the cards without menus.
 */
@Composable
internal fun HomeCardMenuHost(
    host: TrackMenuHost?,
    onHide: (HomeWidgetCard, JbiHideSpan) -> Unit,
    onAnotherLyric: ((HomeLyricHighlight) -> Unit)?,
    lyricCoverUrl: (HomeLyricHighlight) -> String?,
    content: @Composable () -> Unit,
) {
    var menu by remember { mutableStateOf<HomeCardMenu?>(null) }
    var sharing by remember { mutableStateOf<HomeLyricHighlight?>(null) }
    val open: (HomeCardMenu) -> Unit = remember { { menu = it } }
    CompositionLocalProvider(LocalHomeCardMenu provides open.takeIf { host != null }, content = content)
    if (host == null) return

    menu?.let { shown ->
        val after = remember(shown) { arrayOfNulls<() -> Unit>(1) }
        // Runs once: as the sheet has gone down, or with Home itself if that goes first.
        DisposableEffect(after) {
            onDispose { after[0]?.invoke() }
        }
        val rows = remember(after) { HomeCardMenuRows { action -> after[0] = action } }
        val hideRows = rows.hide(shown.hides, onHide)
        val dismiss = { menu = null }
        when (shown) {
            is HomeCardMenu.Entity -> LibraryEntityMenuSheet(
                target = shown.target,
                container = host.container,
                onDismissRequest = dismiss,
                firstRows = rows.goToAlbum(shown.goToAlbum, host.onGoToAlbum),
                lastRows = hideRows,
            )
            is HomeCardMenu.Song -> TrackMenuSheet(
                songId = shown.track.id.toString(),
                onDismissRequest = dismiss,
                host = remember(host, shown) { host.withTrack(shown.track) },
                firstRows = rows.lyric(shown.lyric, onShare = { sharing = it }, onAnother = onAnotherLyric),
                lastRows = hideRows.map { row -> TrackMenuRow(row.label, row.icon, onClick = row.onClick) },
            )
        }
    }

    SheetPresence(sharing) { card ->
        val coverUrl by rememberUpdatedState(lyricCoverUrl(card))
        ShareSheet(
            content = remember(card) { card.shareContent(coverUrl) },
            initialTab = ShareTab.Lyrics,
            onShared = { sharing = null },
            onDismiss = { sharing = null },
            onMessage = host.onMessage,
            // The line is one of the song's kept lines already.
            onKept = {},
            ui = remember(card) { ShareSheetUi() },
            tideCodes = host.container.shareTideCodes,
        )
    }
}
