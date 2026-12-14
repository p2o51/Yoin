package com.gpo.yoin.ui.inbox

import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxCoordinator
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxKnownMatch
import com.gpo.yoin.data.inbox.InboxMatch
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.inboxAlbumDraft
import com.gpo.yoin.data.inbox.inboxSongDraft
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.ArtistDetail
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.WebLinkKind
import com.gpo.yoin.ui.common.AppNotice
import com.gpo.yoin.ui.common.AppNotices
import com.gpo.yoin.ui.common.UiText
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 加入收件箱 from a menu (YOI-63): a song's long-press sheet, an album's or artist's long-press in Library, and the
 * album and artist pages' ▾. Searching for something to keep happens in Library now, so its results (and every
 * page) can put things in the Inbox directly. The item is already resolved where the menu is, so nothing is
 * fetched: the draft is built from it as the "+" sheet built its hits ([inboxSongDraft], [inboxAlbumDraft]) and
 * added through [InboxCoordinator.add], which dedupes as every way in does (the same item moves to the top). A
 * notice says which happened, with Undo.
 *
 * Runs in the app's scope ([scope]): the menu and its page may be gone before the write ends.
 */
class InboxQuickAdd(
    private val scope: CoroutineScope,
    private val coordinator: InboxCoordinator,
    private val notices: AppNotices,
    private val activeProfileId: () -> String?,
    /** The artist's public page ([com.gpo.yoin.data.repository.YoinRepository.webUrl]): its Inbox row opens it. */
    private val webUrl: suspend (WebLinkKind, MediaId) -> String? = { _, _ -> null },
    /** A page's album or artist by id: the detail cache's copy when the page has loaded it (no new read). */
    private val loadAlbum: suspend (MediaId) -> Album? = { null },
    private val loadArtist: suspend (MediaId) -> ArtistDetail? = { null },
) {
    fun song(track: Track) {
        if (track.title.isNullOrBlank()) return
        add { inboxSongDraft(track, activeProfileId(), InboxOrigin.Added) }
    }

    fun album(album: Album) {
        if (album.name.isBlank()) return
        add { inboxAlbumDraft(album, activeProfileId(), InboxOrigin.Added) }
    }

    /** The album page's ▾: the album as the page has it. */
    fun album(id: MediaId) = add {
        loadOrNull { loadAlbum(id) }?.takeIf { it.name.isNotBlank() }?.let { inboxAlbumDraft(it, activeProfileId(), InboxOrigin.Added) }
    }

    /** The artist page's ▾: the artist as the page has it. */
    fun artist(id: MediaId) = add { loadOrNull { loadArtist(id) }?.let { artistDraft(it.id, it.name, it.coverArt) } }

    /**
     * An artist, kept like a shared artist link: not matched per account. Its row opens the artist's page: through
     * Open in Yoin when the service has a public link for it (Spotify, Apple Music), else Yoin's own page in the
     * account it was added from (a Navidrome artist; [InboxRowUi.artistId]).
     */
    fun artist(id: MediaId, name: String, coverArt: CoverRef?) {
        if (name.isBlank()) return
        add { artistDraft(id, name, coverArt) }
    }

    private suspend fun artistDraft(id: MediaId, name: String, coverArt: CoverRef?): InboxDraft? {
        if (name.isBlank()) return null
        val link = loadOrNull { webUrl(WebLinkKind.Artist, id) }
        return InboxDraft(
            kind = InboxKind.Artist,
            title = name,
            artist = "",
            artworkUrl = (coverArt as? CoverRef.Url)?.url,
            coverKey = (coverArt as? CoverRef.SourceRelative)?.let(CoverRef::toStorageKey),
            coverProfileId = activeProfileId(),
            origin = InboxOrigin.Added,
            originProvider = id.provider,
            originId = id.rawId,
            linkUrl = link,
            // Where it is: the account it was added from, so its row can open it there (no link to open it by).
            known = activeProfileId()?.let { profile ->
                InboxKnownMatch(profile, InboxMatch(provider = id.provider, state = InboxMatch.State.Found(mediaId = id.rawId, title = name, detail = null)))
            },
        )
    }

    private suspend fun <T> loadOrNull(load: suspend () -> T?): T? = try {
        load()
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

    private fun add(draft: suspend () -> InboxDraft?) {
        scope.launch {
            val result = coordinator.add(draft() ?: return@launch)
            notices.post(
                AppNotice(
                    message = UiText.Res(
                        if (result.wasListed) R.string.inbox_quick_add_moved else R.string.inbox_quick_add_added,
                    ),
                    action = AppNotice.Action(UiText.Res(R.string.inbox_card_undo)) {
                        scope.launch { coordinator.undo(result) }
                    },
                ),
            )
        }
    }
}
