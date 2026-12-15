package com.gpo.yoin.ui.notes.editor

import androidx.compose.runtime.staticCompositionLocalOf
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.settings.profileCardsFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeout

/*
 * The @ picker's data (YOI-94, owner: "why not just reuse the Library search?"): the Library search's results for
 * any account on this device, not only the one in use, so a note can name another account's song. Searching
 * another account borrows a short-lived source for it ([com.gpo.yoin.data.profile.ProfileManager.withSourceFor]);
 * the app stays on the account in use.
 */

/** What the @ picker searches. */
interface MentionPickerSource {
    /** The accounts the picker offers (usable ones), the one in use flagged ([ProfileCard.isActive]). */
    val accounts: Flow<List<ProfileCard>>

    /**
     * [profileId]'s results for [query], as Library search lists them (no playlists: a note can't name one), every
     * cover already a URL. A blank [query]: what the account played lately, the song playing first for the account
     * in use. Throws when the account can't be searched (offline, signed out).
     */
    suspend fun search(profileId: String, query: String): SearchResults

    /** [profileId]'s key as every device knows it (what a mention's `acc` names); null when not known. */
    suspend fun accountKey(profileId: String): String?

    companion object {
        val None: MentionPickerSource = object : MentionPickerSource {
            override val accounts: Flow<List<ProfileCard>> = flowOf(emptyList())

            override suspend fun search(profileId: String, query: String) = SearchResults()

            override suspend fun accountKey(profileId: String): String? = null
        }
    }
}

/** Where editors' @ pickers search (the app's accounts); none in previews. */
val LocalMentionPicker = staticCompositionLocalOf { MentionPickerSource.None }

/** The mention a picked [track] / [album] / [artist] writes; [account]: the key of the account it came from. */
internal fun mentionOf(track: Track, account: String?) = mention(MentionKind.Track, track.id, track.title.orEmpty(), track.artist, track.album, account)

internal fun mentionOf(album: Album, account: String?) = mention(MentionKind.Album, album.id, album.name, album.artist, null, account)

internal fun mentionOf(artist: Artist, account: String?) = mention(MentionKind.Artist, artist.id, artist.name, null, null, account)

private fun mention(kind: MentionKind, id: MediaId, title: String, artist: String?, album: String?, account: String?) = NoteMention(
    kind = kind,
    provider = id.provider,
    id = id.rawId,
    title = title.ifBlank { id.rawId },
    artist = artist?.takeIf { kind != MentionKind.Artist && it.isNotBlank() },
    album = album?.takeIf { kind == MentionKind.Track && it.isNotBlank() },
    account = account?.takeIf(String::isNotBlank),
)

/** The app's accounts: each searched through its own source; the account in use's recent rows from [recent]. */
class ContainerMentionPickerSource(
    private val container: AppContainer,
    private val nowPlaying: () -> Track?,
) : MentionPickerSource {

    override val accounts: Flow<List<ProfileCard>> =
        profileCardsFlow(container).map { cards -> cards.filter { it.unavailableReason == null && !it.requiresReconnect } }

    override suspend fun search(profileId: String, query: String): SearchResults {
        val q = query.trim()
        if (q.isEmpty()) return recent(profileId)
        val found = container.profileManager.withSourceFor(profileId) { source ->
            withTimeout(SEARCH_TIMEOUT_MS) { source.library().search(q) }.withCoverUrls(source)
        }
        return checkNotNull(found) { "No source for the account" }.copy(playlists = emptyList())
    }

    override suspend fun accountKey(profileId: String): String? = container.mentionAccounts.keyOf(profileId)

    /** What [profileId] played lately (its play log), the song playing first for the account in use. */
    private suspend fun recent(profileId: String): SearchResults {
        val profile = container.profileManager.profiles.first().firstOrNull { it.id == profileId } ?: return SearchResults()
        val history = container.database.playHistoryDao()
            .getRecentHistory(profileId, profile.provider, RECENT_LIMIT).first()
            .distinctBy { it.songId }
            .mapNotNull(::historyTrack)
        val current = nowPlaying()?.takeIf { container.profileManager.activeProfileId.value == profileId }
        val tracks = (listOfNotNull(current) + history).distinctBy { it.id }
        val albums = tracks.mapNotNull { track ->
            val id = track.albumId ?: return@mapNotNull null
            val name = track.album?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            Album(id, name, track.artist, track.artistId, track.coverArt, null, null, null, null)
        }.distinctBy { it.id }
        val artists = listOfNotNull(
            current?.let { track ->
                val id = track.artistId ?: return@let null
                track.artist?.takeIf(String::isNotBlank)?.let { Artist(id, it, null, null) }
            },
        )
        val results = SearchResults(tracks = tracks, albums = albums, artists = artists)
        return container.profileManager.withSourceFor(profileId) { source -> results.withCoverUrls(source) } ?: results
    }

    private fun historyTrack(row: PlayHistory): Track? {
        if (row.songId.isBlank() || row.title.isBlank() || row.provider.isBlank()) return null
        return Track(
            id = MediaId(row.provider, MediaId.storedRawId(row.provider, row.songId)),
            title = row.title,
            artist = row.artist.takeIf(String::isNotBlank),
            artistId = null,
            album = row.album.takeIf(String::isNotBlank),
            albumId = row.albumId.takeIf(String::isNotBlank)?.let { MediaId(row.provider, MediaId.storedRawId(row.provider, it)) },
            coverArt = CoverRef.fromStorageKey(row.coverArtId),
            durationSec = (row.durationMs / 1_000).toInt().takeIf { it > 0 },
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
    }

    private companion object {
        const val RECENT_LIMIT = 40
        const val SEARCH_TIMEOUT_MS = 10_000L
        const val COVER_PX = 300
    }

    /** These results with every cover a URL [source] resolved: they outlive a borrowed source. */
    private fun SearchResults.withCoverUrls(source: MusicSource): SearchResults {
        fun CoverRef?.url(): CoverRef? = when (this) {
            is CoverRef.SourceRelative -> source.resolveCoverUrl(this, COVER_PX)?.let(CoverRef::Url)
            else -> this
        }
        return copy(
            tracks = tracks.map { it.copy(coverArt = it.coverArt.url()) },
            albums = albums.map { it.copy(coverArt = it.coverArt.url()) },
            artists = artists.map { it.copy(coverArt = it.coverArt.url()) },
            playlists = emptyList(),
        )
    }
}
