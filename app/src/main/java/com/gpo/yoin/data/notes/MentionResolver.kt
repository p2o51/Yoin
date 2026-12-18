package com.gpo.yoin.data.notes

import com.gpo.yoin.data.local.MentionNameRow
import com.gpo.yoin.data.local.NoteMentionDao
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.notes.MentionAccountRef
import com.gpo.yoin.shared.notes.MentionAccounts
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.MentionMatcher
import com.gpo.yoin.shared.notes.MentionRef
import com.gpo.yoin.shared.notes.NoteMention
import kotlin.coroutines.cancellation.CancellationException

/**
 * The account a mention is read under: its profile, the provider its ids belong to, and its key as every device
 * knows it ([MentionAccountDirectory]; what a mention's `acc` names), null when not known.
 */
data class MentionAccount(val profileId: String, val provider: String, val key: String? = null) {
    val ref: MentionAccountRef get() = MentionAccountRef(profileId, provider, key)
}

/** What a mention points at for the account in use. */
sealed interface MentionResolution {
    val mention: NoteMention

    /** [id] is an item of the account in use; [via] says how it was found. */
    data class Resolved(override val mention: NoteMention, val id: MediaId, val via: Via) : MentionResolution

    /**
     * Another account on this device owns it (YOI-94: picked from that account's library, or a Spotify / Apple
     * Music catalogue item read on another service): [id] is its item there. Drawn and tapped like a resolved
     * one; the tap switches to [profileId] first, as other accounts' memories do.
     */
    data class Elsewhere(override val mention: NoteMention, val profileId: String, val id: MediaId) : MentionResolution

    /** Nothing here answers to it: drawn as plain text in the normal colour (owner 2026-11-22), not tappable. */
    data class Unresolved(override val mention: NoteMention) : MentionResolution

    enum class Via {
        /** The mention's own id (same provider as the account). */
        Id,

        /** Matched by name, title / artist / album, against what the account knows locally. */
        Name,
    }
}

fun interface MentionResolver {
    suspend fun resolve(mention: NoteMention): MentionResolution
}

/** Each distinct mention resolved once. */
suspend fun MentionResolver.resolveAll(mentions: Collection<NoteMention>): Map<MentionRef, MentionResolution> {
    val out = LinkedHashMap<MentionRef, MentionResolution>()
    mentions.forEach { mention -> if (mention.ref !in out) out[mention.ref] = resolve(mention) }
    return out
}

/**
 * The local names a mention can be matched against, on one account: [tracks] / [albums] are the fast path
 * (titles starting with a prefix, ASCII case folded by SQLite); [allTracks] / [allAlbums] every name, for
 * when the prefix found nothing (Traditional/Simplified, accents, full-width).
 */
interface MentionNameLookup {
    suspend fun tracks(profileId: String, provider: String, titlePrefix: String): List<MentionNameRow>

    suspend fun albums(profileId: String, provider: String, titlePrefix: String): List<MentionNameRow>

    suspend fun allTracks(profileId: String, provider: String): List<MentionNameRow>

    suspend fun allAlbums(profileId: String, provider: String): List<MentionNameRow>
}

class RoomMentionNameLookup(private val dao: NoteMentionDao) : MentionNameLookup {
    override suspend fun tracks(profileId: String, provider: String, titlePrefix: String) =
        dao.tracksTitled(profileId, provider, likeEscape(titlePrefix))

    override suspend fun albums(profileId: String, provider: String, titlePrefix: String) =
        dao.albumsTitled(profileId, provider, likeEscape(titlePrefix))

    override suspend fun allTracks(profileId: String, provider: String) = dao.allTrackNames(profileId, provider)

    override suspend fun allAlbums(profileId: String, provider: String) = dao.allAlbumNames(profileId, provider)
}

/**
 * Resolves mentions for the account in use, locally (no service is asked), owner 2026-11-22:
 *  1. by id: a mention on the account's own provider is that item ([MentionAccounts.idFits]). Spotify and Apple
 *     Music catalogue ids mean the same item on every account; a Subsonic id is trusted when the mention names
 *     this account (`acc`) or names none (written before YOI-94: notes are per account and the Memories
 *     transfer rewrites mentions when it moves them).
 *  2. by name: any other mention (a Spotify mention read on Subsonic, another server's song) is matched by
 *     title + artist (+ album for a track) against the tracks and albums this account knows — its plays, notes
 *     and album notes ([MentionMatcher]). An artist has no local record to match.
 *  3. elsewhere (YOI-94): another account on this device owns it ([MentionAccounts.owner]) —
 *     [MentionResolution.Elsewhere], opened there.
 *  4. otherwise [MentionResolution.Unresolved].
 */
class LocalMentionResolver(
    private val account: suspend () -> MentionAccount?,
    private val names: MentionNameLookup,
    // Every account on this device (the one in use included); none: a mention never resolves elsewhere.
    private val accounts: suspend () -> List<MentionAccountRef> = { emptyList() },
) : MentionResolver {

    override suspend fun resolve(mention: NoteMention): MentionResolution {
        val current = account() ?: return MentionResolution.Unresolved(mention)
        if (MentionAccounts.idFits(mention, current.ref)) {
            return MentionResolution.Resolved(mention, MediaId(current.provider, mention.id), MentionResolution.Via.Id)
        }
        val found = quietly { byName(mention, current) }
        if (found != null) {
            return MentionResolution.Resolved(mention, MediaId(current.provider, found), MentionResolution.Via.Name)
        }
        val others = quietly { accounts() }.orEmpty().filter { it.profileId != current.profileId }
        return MentionAccounts.owner(mention, others)
            ?.let { owner -> MentionResolution.Elsewhere(mention, owner.profileId, MediaId(mention.provider, mention.id)) }
            ?: MentionResolution.Unresolved(mention)
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }

    private suspend fun byName(mention: NoteMention, account: MentionAccount): String? {
        val (profileId, provider) = account
        val prefix = MentionMatcher.searchPrefix(mention.title)
        val found = when (mention.kind) {
            MentionKind.Track -> {
                // Fast path by prefix; once more over every name when it finds no match.
                prefix?.let { pickTrack(mention, names.tracks(profileId, provider, it)) }
                    ?: pickTrack(mention, names.allTracks(profileId, provider))
            }
            MentionKind.Album -> {
                prefix?.let { pickAlbum(mention, names.albums(profileId, provider, it)) }
                    ?: pickAlbum(mention, names.allAlbums(profileId, provider))
            }
            MentionKind.Artist -> null
        }
        return found?.let { stored -> MediaId.storedRawId(provider, stored) }?.takeIf(String::isNotEmpty)
    }

    private fun pickTrack(mention: NoteMention, rows: List<MentionNameRow>): String? =
        rows.filter { row -> MentionMatcher.namesMatchTrack(mention, row.title, row.artist, row.album) }
            // A row that names the same album beats one that doesn't say.
            .sortedByDescending { row -> !mention.album.isNullOrBlank() && !row.album.isNullOrBlank() }
            .firstOrNull()?.id

    private fun pickAlbum(mention: NoteMention, rows: List<MentionNameRow>): String? =
        rows.firstOrNull { row -> MentionMatcher.namesMatchAlbum(mention, row.title, row.artist) }?.id
}

/** [value] for `LIKE :value || '%' ESCAPE '\'`. */
internal fun likeEscape(value: String): String = buildString(value.length) {
    value.forEach { c ->
        if (c == '\\' || c == '%' || c == '_') append('\\')
        append(c)
    }
}
