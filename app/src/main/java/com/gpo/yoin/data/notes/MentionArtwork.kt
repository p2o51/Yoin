package com.gpo.yoin.data.notes

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.notes.MentionKind
import kotlin.coroutines.cancellation.CancellationException

/*
 * A drawn mention's cover (YOI-100). One the account in use answers to ([MentionResolution.Resolved]) is the
 * account in use's item: its plays or its source know the cover. One another account on this device owns
 * ([MentionResolution.Elsewhere]: picked from that account's library, or a Spotify song read in the Navidrome
 * account) is that account's item, so the account in use can't draw it: its cover comes from the owner's own plays,
 * else from the owner's service, through a source borrowed for it. A cover id (Subsonic) is made into a URL on the
 * owner's server, never the account in use's.
 */

/** One account's covers, as [MentionArtwork] asks them of a borrowed source. */
interface MentionCoverSource {
    /** What the service says [id]'s cover is; null when it doesn't know it. May ask the service. */
    suspend fun cover(kind: MentionKind, id: MediaId): CoverRef?

    /** [cover] as a URL this account can load. */
    fun url(cover: CoverRef, size: Int): String?
}

class MentionArtwork(
    // A resolved mention: the account in use's plays and source (the repository's mentionArtworkUrl).
    private val here: suspend (MentionResolution.Resolved) -> String?,
    // [profileId]'s own plays' cover of a track or album (a CoverRef storage key); null when none was kept.
    private val played: suspend (profileId: String, kind: MentionKind, id: MediaId) -> String?,
    // Runs the block against [profileId]'s source (borrowed when not the one in use); null without one.
    private val onAccount: suspend (profileId: String, block: suspend (MentionCoverSource) -> String?) -> String?,
    private val size: Int,
) {
    /** [resolution]'s cover as a URL; null when none is known (or it resolves to nothing). */
    suspend fun urlOf(resolution: MentionResolution): String? = when (resolution) {
        is MentionResolution.Resolved -> quietly { here(resolution) }
        is MentionResolution.Elsewhere -> elsewhere(resolution)
        is MentionResolution.Unresolved -> null
    }?.takeIf(String::isNotBlank)

    private suspend fun elsewhere(resolution: MentionResolution.Elsewhere): String? {
        val kind = resolution.mention.kind
        val key = if (kind == MentionKind.Artist) null else quietly { played(resolution.profileId, kind, resolution.id) }
        val kept = CoverRef.fromStorageKey(key)
        // A URL is the cover itself (Spotify, Apple Music): nothing to borrow.
        if (kept is CoverRef.Url) return kept.url
        return quietly {
            onAccount(resolution.profileId) { source ->
                (kept ?: source.cover(kind, resolution.id))?.let { source.url(it, size) }
            }
        }
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }
}
