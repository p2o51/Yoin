package com.gpo.yoin.ui.detail

import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.PlayMenuItem
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch

/**
 * What a detail page's ▾ menu offers after Shuffle play (owner F1,
 * 2026-10-05: the split button's functions, implemented) — the same rows on
 * the window pages and in the shell's detail column; each host builds one
 * with [rememberDetailMenu]. A null action leaves its row out.
 */
@Immutable
class DetailMenu internal constructor(
    val onPlayNext: (() -> Unit)? = null,
    val onAddToQueue: (() -> Unit)? = null,
    val onAddToPlaylist: (() -> Unit)? = null,
    /** "Open in Spotify" / "Open in Apple Music" ([openInLabel]). */
    val openInLabel: String? = null,
    val onOpenIn: (() -> Unit)? = null,
    /**
     * The album page's library row; a tap on one that [AlbumLibraryRow.acts]
     * is [onToggleLibrary]. Null leaves it out: where the service can't save
     * albums, and until it is known whether this one is saved.
     */
    val library: AlbumLibraryRow? = null,
    val onToggleLibrary: (() -> Unit)? = null,
    /** Download / Remove download ([rememberOfflineToggle]); null leaves the row out. */
    val offline: OfflineToggle? = null,
    /** An album page's 链接到… / 取消链接 (album links, owner 2026-11-29); null leaves the rows out. */
    val albumLink: DetailAlbumLink? = null,
    /** 加入收件箱 (YOI-63): the page's album or artist into the Inbox; null leaves the row out. */
    val onAddToInbox: (() -> Unit)? = null,
)

/**
 * An album page's link rows: 链接到… always (it opens the picker, [onLinkTo]), 取消链接 while [linked] ([onUnlink]).
 */
@Immutable
data class DetailAlbumLink(
    val linked: Boolean,
    val onLinkTo: () -> Unit,
    val onUnlink: () -> Unit,
)

/** [menu]'s rows, in the Play menu's own look. */
@Composable
internal fun ColumnScope.DetailMenuRows(menu: DetailMenu, dismissMenu: () -> Unit) {
    menu.onPlayNext?.let {
        PlayMenuItem(stringResource(R.string.detail_menu_play_next), YoinSymbols.SkipNext, dismissMenu, it)
    }
    menu.onAddToQueue?.let {
        PlayMenuItem(stringResource(R.string.detail_menu_add_to_queue), YoinSymbols.Queue, dismissMenu, it)
    }
    menu.onAddToPlaylist?.let {
        PlayMenuItem(stringResource(R.string.detail_menu_add_to_playlist), YoinSymbols.Playlist, dismissMenu, it)
    }
    menu.onAddToInbox?.let {
        PlayMenuItem(stringResource(R.string.inbox_menu_add), YoinSymbols.WatchLater, dismissMenu, it)
    }
    val library = menu.library
    // The row waits for the album's saved state, which may land while the menu
    // is open: it grows in then. It keeps the state it last showed while it leaves.
    val shownLibrary = remember { mutableStateOf(AlbumLibraryRow.Save) }.apply { if (library != null) value = library }
    AnimatedVisibility(
        visible = library != null && menu.onToggleLibrary != null,
        enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard, expandFrom = Alignment.Top) +
            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard, shrinkTowards = Alignment.Top) +
            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
    ) {
        val row = shownLibrary.value
        val label = when (row) {
            AlbumLibraryRow.Save -> R.string.detail_menu_save_to_library
            AlbumLibraryRow.Saving -> R.string.detail_menu_saving_to_library
            AlbumLibraryRow.Remove -> R.string.detail_menu_remove_from_library
            AlbumLibraryRow.InLibrary -> R.string.player_action_in_library
        }
        val icon = when (row) {
            AlbumLibraryRow.Save, AlbumLibraryRow.Saving -> YoinSymbols.LibraryAdd
            AlbumLibraryRow.Remove, AlbumLibraryRow.InLibrary -> YoinSymbols.LibraryAdded
        }
        PlayMenuItem(stringResource(label), icon, dismissMenu, enabled = row.acts) { menu.onToggleLibrary?.invoke() }
    }
    menu.offline?.let { offline ->
        PlayMenuItem(offline.label, offline.icon, dismissMenu, offline.onClick)
    }
    menu.albumLink?.let { link ->
        PlayMenuItem(stringResource(R.string.detail_menu_link_album), YoinSymbols.Link, dismissMenu, link.onLinkTo)
        if (link.linked) {
            PlayMenuItem(stringResource(R.string.detail_menu_unlink_album), YoinSymbols.Close, dismissMenu, link.onUnlink)
        }
    }
    val openIn = menu.onOpenIn
    if (menu.openInLabel != null && openIn != null) {
        PlayMenuItem(menu.openInLabel, YoinSymbols.Launch, dismissMenu, openIn)
    }
}

/** The page's public link ([com.gpo.yoin.data.source.MusicMetadata.webUrl]); null until resolved, or without one. */
@Composable
internal fun rememberDetailWebLink(container: AppContainer, kind: WebLinkKind, id: String?): String? {
    val link by produceState<String?>(initialValue = null, container, kind, id) {
        val mediaId = id?.let(MediaId::parseOrNull) ?: return@produceState
        value = container.repository.webUrl(kind, mediaId)
    }
    return link
}

/**
 * The id an album page's link is made for: the album it turned out to be. One opened from the listener's own library
 * (`library:l.…`) has no public page; the catalog album it stands for has.
 */
internal fun albumLinkId(openedId: String, page: AlbumDetailUiState): String =
    (page as? AlbumDetailUiState.Content)?.albumId ?: openedId

/** "Open in Spotify" / "Open in Apple Music" for [link]'s host; null for any other link. */
internal fun openInLabel(link: String?, resources: Resources? = null): String? = when {
    link == null -> null
    link.startsWith("https://open.spotify.com/") ->
        resources?.getString(R.string.detail_menu_open_spotify)
            ?: "Open in Spotify" // i18n-allow: DetailMenuTest asserts this English
    link.startsWith("https://music.apple.com/") ->
        resources?.getString(R.string.detail_menu_open_apple_music)
            ?: "Open in Apple Music" // i18n-allow: DetailMenuTest asserts this English
    else -> null
}

/** [openInLabel] in the language in use. */
@Composable
internal fun openInLinkLabel(link: String?): String? = openInLabel(link, LocalResources.current)

/** What Share sends: the page's [title], with its [link] on the next line when it has one. */
internal fun detailShareText(title: String, link: String?): String = if (link == null) title else "$title\n$link"

/**
 * Share for a page or a song: `share(title)` sends [title] with [webLink]
 * when the service has one (Spotify, Apple Music). Without one it first asks
 * the service to make a share link for [id] (a Subsonic server's
 * `createShare`, owner 2026-11-08: share links only), then sends that. When
 * the server refuses, the name goes alone with a short notice. A second tap
 * while a link is being made is ignored.
 */
@Composable
internal fun rememberDetailShare(
    container: AppContainer,
    kind: WebLinkKind,
    id: String?,
    webLink: String?,
): (title: String) -> Unit {
    val context = LocalContext.current
    // The page's scope, not the menu's: the menu closes before the link is back.
    val scope = LocalLifecycleOwner.current.lifecycleScope
    val currentLink by rememberUpdatedState(webLink)
    val making = remember { AtomicBoolean(false) }
    return remember(container, kind, id, context, scope) {
        share@{ title ->
            val send = { link: String? ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, detailShareText(title, link))
                }
                runCatching { context.startActivity(Intent.createChooser(intent, null)) }
            }
            val mediaId = id?.let(MediaId::parseOrNull)
            if (currentLink != null || mediaId == null) {
                send(currentLink)
                return@share
            }
            if (!making.compareAndSet(false, true)) return@share
            scope.launch {
                try {
                    container.repository.createShareLink(kind, mediaId, description = title)
                        .onSuccess { link -> send(link) }
                        .onFailure {
                            Toast.makeText(context, R.string.detail_share_link_failed, Toast.LENGTH_SHORT).show()
                            send(null)
                        }
                } finally {
                    making.set(false)
                }
            }
        }
    }
}

/** The snackbar line after a page's songs were queued. */
internal fun queuedMessage(count: Int, next: Boolean, resources: Resources? = null): String {
    if (resources == null) {
        val songs = if (count == 1) {
            "1 song" // i18n-allow: DetailMenuTest asserts this English
        } else {
            "$count songs" // i18n-allow: DetailMenuTest asserts this English
        }
        return if (next) {
            "$songs will play next" // i18n-allow: DetailMenuTest asserts this English
        } else {
            "Added $songs to the queue" // i18n-allow: DetailMenuTest asserts this English
        }
    }
    val id = if (next) R.plurals.detail_menu_play_next_count else R.plurals.detail_menu_queued
    return resources.getQuantityString(id, count, count)
}

/**
 * The ▾ actions on a page whose songs are [tracks] (read when a row is
 * tapped, so they are the page's current list): queue them through the
 * player, which reads them ([com.gpo.yoin.player.PlaybackManager.queueWhenLoaded]),
 * so a page rebuilt mid-read still queues — Play next is left out on
 * Spotify, whose one queue already plays before the context resumes — hand their ids to [onAddToPlaylist] (the window's add-to-playlist
 * sheet; only where the provider writes playlists), and open [link] in the
 * provider's app. [onMessage] confirms on the window's snackbar. An album
 * page whose service saves albums passes [library] (null: no row) and
 * [onToggleLibrary].
 */
@Composable
internal fun rememberDetailMenu(
    container: AppContainer,
    link: String?,
    provider: String?,
    tracks: suspend () -> List<Track>,
    onMessage: (String) -> Unit,
    onAddToPlaylist: ((List<MediaId>) -> Unit)?,
    library: AlbumLibraryRow? = null,
    onToggleLibrary: () -> Unit = {},
    queueAvailable: Boolean = true,
    offline: OfflineToggle? = null,
    albumLink: DetailAlbumLink? = null,
    onAddToInbox: (() -> Unit)? = null,
): DetailMenu {
    val context = LocalContext.current
    val resources = context.resources
    val scope = rememberCoroutineScope()
    val latestTracks by rememberUpdatedState(tracks)
    val latestOnMessage by rememberUpdatedState(onMessage)
    val latestOnAddToPlaylist by rememberUpdatedState(onAddToPlaylist)
    val latestOnToggleLibrary by rememberUpdatedState(onToggleLibrary)
    val canAddToPlaylist = onAddToPlaylist != null &&
        Capability.PLAYLISTS_WRITE in container.repository.currentCapabilities()
    val latestOnAddToInbox by rememberUpdatedState(onAddToInbox)
    val canAddToInbox = onAddToInbox != null
    return remember(container, link, provider, canAddToPlaylist, library, queueAvailable, offline, albumLink, canAddToInbox) {
        fun queue(next: Boolean) {
            val source = container.profileManager.activeSource.value ?: return
            // The player reads and queues, not this composition: a rotation, or the
            // Wide column closing, while an artist's releases load still queues them.
            // The count leaves Apple Music imports out, as the queue does.
            container.playbackManager.queueWhenLoaded(source, next, load = { latestTracks() }) { count ->
                latestOnMessage(queuedMessage(count, next, resources))
            }
        }
        DetailMenu(
            onPlayNext = if (queueAvailable && provider != MediaId.PROVIDER_SPOTIFY) ({ queue(next = true) }) else null,
            onAddToQueue = if (queueAvailable) ({ queue(next = false) }) else null,
            onAddToPlaylist = if (canAddToPlaylist) {
                {
                    scope.launch {
                        val ids = latestTracks().map(Track::id)
                        if (ids.isNotEmpty()) latestOnAddToPlaylist?.invoke(ids)
                    }
                }
            } else {
                null
            },
            openInLabel = openInLabel(link, resources),
            onOpenIn = link?.let { url ->
                { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
            },
            library = library,
            onToggleLibrary = library?.let { { latestOnToggleLibrary() } },
            offline = offline,
            albumLink = albumLink,
            onAddToInbox = if (canAddToInbox) ({ latestOnAddToInbox?.invoke() }) else null,
        )
    }
}

/** The album page's ▾ 加入收件箱 ([com.gpo.yoin.ui.inbox.InboxQuickAdd]); null for an id that isn't one. */
internal fun albumInboxAdd(container: AppContainer, albumId: String?): (() -> Unit)? =
    albumId?.let(MediaId::parseOrNull)?.let { id -> { container.inboxQuickAdd.album(id) } }

/** The artist page's ▾ 加入收件箱. */
internal fun artistInboxAdd(container: AppContainer, artistId: String?): (() -> Unit)? =
    artistId?.let(MediaId::parseOrNull)?.let { id -> { container.inboxQuickAdd.artist(id) } }
