package com.gpo.yoin.desktop.notes

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.macAlbumId
import com.gpo.yoin.desktop.data.macTrackId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.sourceOfProvider
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.notes.MentionAccountRef
import com.gpo.yoin.shared.notes.MentionAccounts
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.MentionMatcher
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.sync.identity.AccountFingerprints

/*
 * Mentions on the desktop (the phone's notes revamp phase B and YOI-94, Android ui/notes + data/notes): what a
 * `[@Title](yoin:…)` link names for the account in use, read with :shared's rules (MentionAccounts for whose id it is,
 * MentionMatcher for names). Pure: the app hands in the accounts, their keys and the names it knows; out comes where
 * the mention lands. Ids in a mention are Android's (MediaId raw ids); the Mac's own ids are worked out here
 * ([macIdOf] / [mentionIdOf]).
 */

/** The service a desktop account plays. */
fun AccountKind.source(): DesktopSource = when (this) {
    AccountKind.SUBSONIC -> DesktopSource.SUBSONIC
    AccountKind.APPLE_MUSIC -> DesktopSource.APPLE_MUSIC
    AccountKind.SPOTIFY -> DesktopSource.SPOTIFY_CONNECT
}

/**
 * [account]'s key as every device knows it (Android `AccountKeys`): the id of its cloud sync binding when it has an
 * active one ([bindingId]); otherwise, for Navidrome / Subsonic, the id a binding would be minted with
 * (`AccountFingerprints.deterministicId` of the server + user); null when neither is known. What a mention's `acc`
 * names.
 */
fun mentionAccountKey(account: Account, bindingId: String? = null): String? {
    bindingId?.takeIf(String::isNotBlank)?.let { return it }
    if (account.kind != AccountKind.SUBSONIC) return null
    val url = account.serverUrl ?: return null
    val user = account.username ?: return null
    return AccountFingerprints.subsonic(url, user)?.let(AccountFingerprints::deterministicId)
}

/** The Mac's id for a mention's (Android) id of [kind] on [source]. */
fun macIdOf(kind: MentionKind, source: DesktopSource, id: String): String = when (kind) {
    MentionKind.Track -> macTrackId(source, id)
    MentionKind.Album -> macAlbumId(source, id)
    MentionKind.Artist -> id
}

/** Android's id (what a mention keeps) for the Mac's [macId] of [kind] on [source]. */
fun mentionIdOf(kind: MentionKind, source: DesktopSource, macId: String): String = when (kind) {
    MentionKind.Track -> androidSongId(source, macId)
    MentionKind.Album -> androidAlbumId(source, macId)
    MentionKind.Artist -> macId
}

/** The mention a picked row writes: Android's id, the names, and the account it came from ([accountKey], `acc`). */
fun mentionFor(kind: MentionKind, source: DesktopSource, macId: String, title: String, artist: String?, album: String?, accountKey: String?): NoteMention {
    val id = mentionIdOf(kind, source, macId)
    return NoteMention(
        kind = kind,
        provider = source.provider(),
        id = id,
        title = title.ifBlank { id },
        artist = artist?.takeIf { kind != MentionKind.Artist && it.isNotBlank() },
        album = album?.takeIf { kind == MentionKind.Track && it.isNotBlank() },
        account = accountKey?.takeIf(String::isNotBlank),
    )
}

/** One name the account in use knows (a library row, a play, a note's song), with the Mac's ids. */
data class MentionName(
    val macId: String,
    val title: String,
    val artist: String?,
    val album: String? = null,
    /** A song's album, the Mac's id, when known. */
    val albumMacId: String? = null,
    val coverUrl: String? = null,
)

/** What the account in use knows by name: matched against a mention whose id means nothing here. */
data class MentionNames(
    val songs: List<MentionName> = emptyList(),
    val albums: List<MentionName> = emptyList(),
    val artists: List<MentionName> = emptyList(),
) {
    private val songById by lazy { songs.associateBy { it.macId } }
    private val albumById by lazy { albums.associateBy { it.macId } }
    private val artistById by lazy { artists.associateBy { it.macId } }

    /** The row of [kind] with the Mac's id [macId], if known. */
    fun byId(kind: MentionKind, macId: String): MentionName? = when (kind) {
        MentionKind.Track -> songById[macId]
        MentionKind.Album -> albumById[macId]
        MentionKind.Artist -> artistById[macId]
    }

    companion object {
        val Empty = MentionNames()
    }
}

/** Where a mention lands on this Mac. */
sealed interface MentionLanding {
    val mention: NoteMention

    /** An item of the account in use ([source], the Mac's [macId]); [albumMacId]: a song's album when known. */
    data class Here(
        override val mention: NoteMention,
        val source: DesktopSource,
        val macId: String,
        val albumMacId: String? = null,
        val coverUrl: String? = null,
    ) : MentionLanding

    /** Another account on this Mac owns it ([profileId]): opened there, after asking. */
    data class Elsewhere(
        override val mention: NoteMention,
        val profileId: String,
        val source: DesktopSource,
        val macId: String,
    ) : MentionLanding

    /** Nothing here answers to it: drawn as plain words, no click (owner 2026-11-22). */
    data class Unresolved(override val mention: NoteMention) : MentionLanding
}

/**
 * Android's `LocalMentionResolver`, over what the Mac knows (no service is asked):
 *  1. by id: a mention on the account's own service whose id fits it ([MentionAccounts.idFits]);
 *  2. by name: any other is matched by title + artist (+ album for a song) against [names];
 *  3. elsewhere: another account on this Mac owns it ([MentionAccounts.owner]);
 *  4. otherwise unresolved.
 * [current]: the account in use (its profile id, provider and key); [others]: the Mac's other accounts.
 */
object MentionResolver {
    fun resolve(mention: NoteMention, current: MentionAccountRef?, names: MentionNames, others: List<MentionAccountRef>): MentionLanding {
        if (current != null) {
            val source = sourceOfProvider(current.provider)
            if (source != null) {
                if (MentionAccounts.idFits(mention, current)) {
                    val macId = macIdOf(mention.kind, source, mention.id)
                    val known = known(mention.kind, names, macId)
                    return MentionLanding.Here(mention, source, macId, known?.albumMacId, known?.coverUrl)
                }
                byName(mention, names)?.let { n -> return MentionLanding.Here(mention, source, n.macId, n.albumMacId, n.coverUrl) }
            }
        }
        val owner = MentionAccounts.owner(mention, others.filter { it.profileId != current?.profileId })
        val ownerSource = owner?.let { sourceOfProvider(it.provider) }
        return if (owner != null && ownerSource != null) {
            MentionLanding.Elsewhere(mention, owner.profileId, ownerSource, macIdOf(mention.kind, ownerSource, mention.id))
        } else {
            MentionLanding.Unresolved(mention)
        }
    }

    /** Whether [mention] is the account in use's own at once (its service, naming no account or this one): no lookup needed. */
    fun isOwnAtOnce(mention: NoteMention, current: MentionAccountRef?): Boolean =
        current != null && mention.provider == current.provider && (mention.account == null || mention.account == current.key)

    private fun known(kind: MentionKind, names: MentionNames, macId: String): MentionName? = names.byId(kind, macId)

    private fun byName(mention: NoteMention, names: MentionNames): MentionName? = when (mention.kind) {
        // A song that names the same album beats one that doesn't say.
        MentionKind.Track -> names.songs.filter { MentionMatcher.namesMatchTrack(mention, it.title, it.artist, it.album) }
            .sortedByDescending { !mention.album.isNullOrBlank() && !it.album.isNullOrBlank() }
            .firstOrNull()
        MentionKind.Album -> names.albums.firstOrNull { MentionMatcher.namesMatchAlbum(mention, it.title, it.artist) }
        MentionKind.Artist -> names.artists.firstOrNull { MentionMatcher.namesMatchArtist(mention, it.title) }
    }
}
