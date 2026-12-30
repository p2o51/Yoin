package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Open in Yoin card's 加入收件箱 (docs/open-in-yoin.md): the card's link — copied, or shared into Yoin from another
 * app's share sheet — kept in the Inbox instead of opened. The card then reads 已在收件箱 with an Undo, for as long as
 * it stays up.
 *
 * A song or album is added as what the card read ([draftOf]). A playlist or an artist is kept as sharing or pasting
 * its link does ([keepLink], [ShareToInbox.share]): the same entry, kept before its title is read, its songs read after.
 */
class OpenInInbox(
    private val scope: CoroutineScope,
    private val coordinator: InboxCoordinator,
    private val keepLink: (url: String) -> StateFlow<ShareToInboxState>,
) {
    /** The card the last add came from, and what to undo. [title] is empty while a link kept hasn't been read. */
    data class Added(
        val serial: Long,
        val title: String,
        val artist: String,
        internal val result: InboxAddResult,
        /** The keep of a link, still being read perhaps. */
        internal val link: StateFlow<ShareToInboxState>? = null,
    )

    private val _added = MutableStateFlow<Added?>(null)
    val added: StateFlow<Added?> = _added.asStateFlow()

    /** The card last tapped: a second tap before its receipt is up adds nothing. */
    private val adding = AtomicLong(NONE)

    /** Whether [prompt] can be kept: a playlist or an artist at once, a song or album once its title is known. */
    fun canAdd(prompt: OpenInPrompt): Boolean = isKeptAsLink(prompt) || draftOf(prompt, serviceName = "") != null

    fun add(prompt: OpenInPrompt, serviceName: String) {
        if (isKeptAsLink(prompt)) {
            if (adding.getAndSet(prompt.serial) != prompt.serial) scope.launch { addLink(prompt) }
            return
        }
        val draft = draftOf(prompt, serviceName) ?: return
        if (adding.getAndSet(prompt.serial) == prompt.serial) return
        scope.launch {
            val result = coordinator.add(draft)
            _added.value = Added(prompt.serial, draft.title, draft.artist, result)
        }
    }

    private suspend fun addLink(prompt: OpenInPrompt) {
        val keep = keepLink(prompt.link.canonicalUrl)
        var shown = false
        keep.transformWhile { state ->
            emit(state)
            !state.isSettled
        }.collect { state ->
            val kept = state as? ShareToInboxState.Kept ?: return@collect
            val now = Added(
                serial = prompt.serial,
                title = kept.title ?: prompt.metadata?.title?.trim().orEmpty(),
                artist = (if (kept.title != null) kept.artist else prompt.metadata?.artist)?.trim().orEmpty(),
                result = kept.undo ?: return@collect,
                link = keep,
            )
            // The receipt follows the read; one undone, or another card's, is left alone.
            if (shown) _added.update { if (it?.link === keep) now else it } else _added.value = now
            shown = true
        }
        // Not kept (its service turned off since): the button is there for another try.
        if (!shown) adding.compareAndSet(prompt.serial, NONE)
    }

    fun undo(serial: Long) {
        val added = _added.value?.takeIf { it.serial == serial } ?: return
        _added.value = null
        adding.compareAndSet(serial, NONE)
        scope.launch {
            coordinator.undo(added.result)
            // The read had just joined it to another entry: that one goes back as it was too.
            val settled = added.link?.first { it.isSettled } as? ShareToInboxState.Kept
            settled?.undo?.takeIf { it != added.result }?.let { coordinator.undo(it) }
        }
    }

    companion object {
        private const val NONE = -1L

        private val ShareToInboxState.isSettled: Boolean
            get() = this !is ShareToInboxState.Saving && !(this is ShareToInboxState.Kept && resolving)

        /** Whether [prompt]'s link is kept as a link, not as what it names. A short link not followed yet is neither. */
        private fun isKeptAsLink(prompt: OpenInPrompt): Boolean = when (prompt.link.kind) {
            YoinMusicLinkKind.Playlist, YoinMusicLinkKind.Artist -> true
            YoinMusicLinkKind.Track, YoinMusicLinkKind.Album, YoinMusicLinkKind.ShortLink -> false
        }

        /** The song or album as an Inbox entry; null for any other link, or one whose title isn't read yet. */
        fun draftOf(prompt: OpenInPrompt, serviceName: String): InboxDraft? {
            val meta = prompt.metadata ?: return null
            val title = meta.title?.trim()?.takeIf(String::isNotEmpty) ?: return null
            val kind = when (prompt.link.kind) {
                YoinMusicLinkKind.Track -> InboxKind.Song
                YoinMusicLinkKind.Album -> InboxKind.Album
                else -> return null
            }
            return InboxDraft(
                kind = kind,
                title = title,
                artist = meta.artist?.trim().orEmpty(),
                album = meta.album.takeIf { kind == InboxKind.Song },
                artworkUrl = meta.artworkUrl,
                isrc = meta.isrc,
                durationSec = meta.durationSec,
                origin = if (prompt.fromShare) InboxOrigin.Shared else InboxOrigin.Link,
                originService = serviceName.takeIf(String::isNotBlank),
            )
        }
    }
}
