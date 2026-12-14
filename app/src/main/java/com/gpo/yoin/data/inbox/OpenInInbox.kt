package com.gpo.yoin.data.inbox

import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The Open in Yoin card's 加入收件箱 (docs/open-in-yoin.md): a song or album link — copied, or shared into Yoin
 * from another app's share sheet — kept in the Inbox instead of opened. The card then reads 已在收件箱 with an
 * Undo, for as long as it stays up.
 */
class OpenInInbox(
    private val scope: CoroutineScope,
    private val coordinator: InboxCoordinator,
) {
    /** The card the last add came from, and what to undo. */
    data class Added(val serial: Long, val title: String, val artist: String, internal val result: InboxAddResult)

    private val _added = MutableStateFlow<Added?>(null)
    val added: StateFlow<Added?> = _added.asStateFlow()

    /** Whether [prompt] can be kept: a song or album whose title is known. */
    fun canAdd(prompt: OpenInPrompt): Boolean = draftOf(prompt, serviceName = "") != null

    fun add(prompt: OpenInPrompt, serviceName: String) {
        val draft = draftOf(prompt, serviceName) ?: return
        scope.launch {
            val result = coordinator.add(draft)
            _added.value = Added(prompt.serial, draft.title, draft.artist, result)
        }
    }

    fun undo(serial: Long) {
        val added = _added.value?.takeIf { it.serial == serial } ?: return
        _added.value = null
        scope.launch { coordinator.undo(added.result) }
    }

    companion object {
        /** The link as an Inbox entry, or null for a playlist, an artist or a link whose title isn't read yet. */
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
