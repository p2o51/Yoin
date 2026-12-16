package com.gpo.yoin.ui.notes

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.notes.BacklinkSource
import com.gpo.yoin.data.notes.MentionAccount
import com.gpo.yoin.data.notes.MentionResolution
import com.gpo.yoin.data.notes.MentionResolver
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.MentionRef
import com.gpo.yoin.shared.notes.NoteMention
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Where a mention (or a 被提及 clipping) takes the reader. */
sealed interface NoteDestination {
    /** An album's scrapbook (page 2); [focusTrack] highlights one of its songs there. */
    data class AlbumScrapbook(val albumId: MediaId, val focusTrack: MediaId? = null) : NoteDestination

    data class Artist(val artistId: MediaId) : NoteDestination
}

/**
 * The mentions in drawn notes for the account in use (notes revamp phase B): whether each resolves
 * ([isResolved], read in composition: a resolution that lands later redraws the text) and where a tap goes
 * ([open]). A mention on the account's own provider that names no other account resolves at once; any other is
 * resolved in the background ([MentionResolver]). Unresolved ones draw as plain text and take no tap (owner
 * 2026-11-22). One another account on this device owns (YOI-94) draws as a mention and its tap goes through
 * [openElsewhere] (which switches to that account first). The cache is the account's: a profile switch starts over.
 * A 被提及 clipping written in another account (YOI-100) shows that account's cover ([sourceCoverUrl]) and opens
 * through [openSourceElsewhere], which switches there first too.
 */
@Stable
class NoteMentionController(
    private val resolver: MentionResolver,
    private val account: () -> MentionAccount?,
    private val scope: CoroutineScope,
    private val trackAlbum: suspend (MediaId) -> MediaId?,
    private val navigate: (Context, NoteDestination) -> Unit,
    private val resolveCover: (coverKey: String?) -> String? = { null },
    // A mention's artwork: a song's or album's cover, an artist's picture (null: none known). Asked for one the
    // account in use resolves and for one another account owns (YOI-100: that account's cover), never for one
    // nothing answers to.
    private val artwork: suspend (MentionResolution) -> String? = { null },
    // The account in use as it changes: answers for other accounts are dropped then (not in composition).
    accountChanges: Flow<String?>? = null,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    // A tap on a mention another account owns: switch there, then open it (YoinActivityRoot asks first).
    private val openElsewhere: (Context, MentionResolution.Elsewhere) -> Unit = { _, _ -> },
    // A tap on a clipping written in another account (YOI-100): switch there (after asking), then open it.
    private val openSourceElsewhere: (Context, BacklinkSource) -> Unit = { _, _ -> },
    // Another account's cover key (a Subsonic cover id needs that account's server) as a URL; null: none.
    private val otherAccountCover: suspend (profileId: String, coverKey: String) -> String? = { _, _ -> null },
) {
    /** Which mention under which account: the account it names (`acc`) is part of what it is. */
    private data class Key(val profileId: String, val ref: MentionRef, val account: String?)

    private fun keyOf(profileId: String, mention: NoteMention) = Key(profileId, mention.ref, mention.account)

    /** Answers by (account, mention): an answer always lands under the account it was asked for. */
    private val resolved = mutableStateMapOf<Key, MentionResolution>()
    private val asked = HashSet<Key>()

    /** Artwork by (account, mention); a missing key is not asked yet, [NoArtwork] is asked with no answer. */
    private val artworks = mutableStateMapOf<Key, String>()
    private val artworkAsked = HashSet<Key>()

    /** Other accounts' clipping covers by (account, cover key); [NoArtwork]: asked with no answer. */
    private val otherCovers = mutableStateMapOf<Pair<String, String>, String>()
    private val otherCoversAsked = HashSet<Pair<String, String>>()
    private var openJob: Job? = null
    private var openedAt: Long? = null

    init {
        accountChanges?.let { changes ->
            scope.launch {
                changes.distinctUntilChanged().collect { profileId ->
                    resolved.keys.filter { it.profileId != profileId }.forEach(resolved::remove)
                    asked.removeAll { it.profileId != profileId }
                    artworks.keys.filter { it.profileId != profileId }.forEach(artworks::remove)
                    artworkAsked.removeAll { it.profileId != profileId }
                }
            }
        }
    }

    /** Read in composition: never writes snapshot state; a missing answer is asked for in the background. */
    fun isResolved(mention: NoteMention): Boolean {
        val current = account() ?: return false
        // Its own id on this account (it names no account, or this one): at once.
        if (mention.provider == current.provider && (mention.account == null || mention.account == current.key)) return true
        val key = keyOf(current.profileId, mention)
        resolved[key]?.let { return it !is MentionResolution.Unresolved }
        if (asked.add(key)) {
            scope.launch { resolved[key] = resolver.resolve(mention) }
        }
        return false
    }

    /**
     * The cover (or artist picture) a drawn mention shows before its name. Read in composition like
     * [isResolved]: null until it is known (asked for once in the background), and for one with none.
     */
    fun artworkUrl(mention: NoteMention): String? {
        val current = account() ?: return null
        val key = keyOf(current.profileId, mention)
        artworks[key]?.let { return it.takeIf { url -> url != NoArtwork } }
        if (artworkAsked.add(key)) {
            scope.launch {
                val resolution = resolver.resolve(mention).takeUnless { it is MentionResolution.Unresolved }
                val url = try {
                    resolution?.let { artwork(it) }
                } catch (cancellation: kotlin.coroutines.cancellation.CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    null
                }
                artworks[key] = url?.takeIf(String::isNotBlank) ?: NoArtwork
            }
        }
        return null
    }

    /**
     * Opens what [mention] names: an album's scrapbook, a song's album scrapbook on that song, an artist. One
     * another account owns goes to [openElsewhere].
     */
    fun open(context: Context, mention: NoteMention) = launchOpen(context) {
        when (val resolution = resolver.resolve(mention)) {
            is MentionResolution.Resolved -> destinationOf(resolution, trackAlbum)
            is MentionResolution.Elsewhere -> {
                openElsewhere(context, resolution)
                null
            }
            is MentionResolution.Unresolved -> null
        }
    }

    fun open(context: Context, destination: NoteDestination) = launchOpen(context) { destination }

    /**
     * Opens where a 被提及 clipping was written: that album's scrapbook (a song note: on its song). One written in
     * another account goes to [openSourceElsewhere].
     */
    fun openSource(context: Context, source: BacklinkSource) {
        val owner = source.profileId
        if (owner != null && owner != account()?.profileId) {
            openSourceElsewhere(context, source)
            return
        }
        launchOpen(context) { destinationOf(source, trackAlbum) }
    }

    /**
     * One open at a time: a second tap while one is being looked up, or right after one opened (the new
     * window is still coming up), does nothing — two taps never stack two detail pages.
     */
    private fun launchOpen(context: Context, destination: suspend () -> NoteDestination?) {
        if (openJob?.isActive == true) return
        if (openedAt?.let { now() - it < OPEN_COOLDOWN_MS } == true) return
        openJob = scope.launch {
            val target = destination() ?: return@launch
            openedAt = now()
            navigate(context, target)
        }
    }

    /** A clipping's cover, from the storage key Yoin's plays kept. */
    fun coverUrl(coverKey: String?): String? = coverKey?.let(resolveCover)

    /**
     * [source]'s cover: the account in use's through [coverUrl]; another account's (YOI-100) on that account —
     * a URL as it is, a cover id asked for in the background (read in composition like [artworkUrl]).
     */
    fun sourceCoverUrl(source: BacklinkSource): String? {
        val key = source.coverKey?.takeIf(String::isNotBlank) ?: return null
        val owner = source.profileId?.takeIf { it != account()?.profileId } ?: return coverUrl(key)
        if (key.startsWith("http://", ignoreCase = true) || key.startsWith("https://", ignoreCase = true)) return key
        val asked = owner to key
        otherCovers[asked]?.let { return it.takeIf { url -> url != NoArtwork } }
        if (otherCoversAsked.add(asked)) {
            scope.launch {
                val url = try {
                    otherAccountCover(owner, key)
                } catch (cancellation: kotlin.coroutines.cancellation.CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    null
                }
                otherCovers[asked] = url?.takeIf(String::isNotBlank) ?: NoArtwork
            }
        }
        return null
    }

    companion object {
        /** How long after opening a page another tap is taken as the same one. */
        const val OPEN_COOLDOWN_MS = 1_000L

        private const val NoArtwork = ""

        suspend fun destinationOf(source: BacklinkSource, trackAlbum: suspend (MediaId) -> MediaId?): NoteDestination? =
            when (source) {
                is BacklinkSource.SongNote -> (source.albumId ?: trackAlbum(source.trackId))
                    ?.let { NoteDestination.AlbumScrapbook(it, focusTrack = source.trackId) }
                is BacklinkSource.AlbumNote -> NoteDestination.AlbumScrapbook(source.albumId)
                is BacklinkSource.Review -> NoteDestination.AlbumScrapbook(source.albumId)
            }

        suspend fun destinationOf(
            resolution: MentionResolution.Resolved,
            trackAlbum: suspend (MediaId) -> MediaId?,
        ): NoteDestination? = when (resolution.mention.kind) {
            MentionKind.Album -> NoteDestination.AlbumScrapbook(resolution.id)
            MentionKind.Track -> trackAlbum(resolution.id)?.let { NoteDestination.AlbumScrapbook(it, focusTrack = resolution.id) }
            MentionKind.Artist -> NoteDestination.Artist(resolution.id)
        }
    }
}

/** The mentions of the window's notes; null in previews (every mention then draws as one, not tappable). */
val LocalNoteMentions = staticCompositionLocalOf<NoteMentionController?> { null }
