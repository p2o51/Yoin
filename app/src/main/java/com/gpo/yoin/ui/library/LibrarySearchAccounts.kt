package com.gpo.yoin.ui.library

import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.SearchResultType
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyLibrarySyncCoordinator
import kotlinx.coroutines.withTimeout

/*
 * Library search in another account (YOI-146). The owner: keep the avatar on the search surface and let it pick
 * another account, but the real switch waits until the search is over, so what plays isn't stopped. Until then the
 * other account is searched the way the @ picker does it (MentionPickerSource): through a short-lived source
 * ([com.gpo.yoin.data.profile.ProfileManager.withSourceFor]), the app staying on the account in use.
 */

/** What Library search reads from an account that isn't the one in use. */
interface LibrarySearchAccounts {
    /** [profileId]'s service and what it can do, from a borrowed source; null when it can't be built. */
    suspend fun describe(profileId: String): LibrarySearchAccount?

    /** [account]'s results for [query]: its service's catalog ([catalog]) or its own library. */
    suspend fun search(account: LibrarySearchAccount, query: String, catalog: Boolean): SearchResults

    /** [type]'s next page of [account]'s catalog results past [offset]. */
    suspend fun searchMore(account: LibrarySearchAccount, query: String, type: SearchResultType, offset: Int): SearchResults

    /** A Spotify account's synced library as kept on this device (null: never synced here). */
    suspend fun spotifySnapshot(profileId: String): SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot?
}

/** The app's accounts, each searched through its own borrowed source. */
internal class ContainerLibrarySearchAccounts(private val container: AppContainer) : LibrarySearchAccounts {
    override suspend fun describe(profileId: String): LibrarySearchAccount? =
        container.profileManager.withSourceFor(profileId) { source ->
            LibrarySearchAccount(id = profileId, providerId = source.id, capabilities = source.capabilities)
        }

    override suspend fun search(account: LibrarySearchAccount, query: String, catalog: Boolean): SearchResults =
        borrowed(account) { source ->
            val library = source.library()
            if (catalog) library.search(query) else library.searchLibrary(query)
        }

    override suspend fun searchMore(
        account: LibrarySearchAccount,
        query: String,
        type: SearchResultType,
        offset: Int,
    ): SearchResults = borrowed(account) { source -> source.library().searchMore(query, type, offset) }

    override suspend fun spotifySnapshot(profileId: String): SpotifyLibrarySyncCoordinator.SpotifyLocalSearchSnapshot? =
        container.repository.getSpotifyLocalSearchSnapshot(profileId)

    private suspend fun borrowed(account: LibrarySearchAccount, read: suspend (MusicSource) -> SearchResults): SearchResults {
        val found = container.profileManager.withSourceFor(account.id) { source ->
            withTimeout(SEARCH_TIMEOUT_MS) { read(source) }.withCoverUrls(source)
        }
        return checkNotNull(found) { "No source for the account" }
    }

    private companion object {
        const val SEARCH_TIMEOUT_MS = 10_000L
        const val COVER_PX = 300
    }

    /** These results with every cover a URL [source] resolved: they outlive the borrowed source. */
    private fun SearchResults.withCoverUrls(source: MusicSource): SearchResults {
        fun CoverRef?.url(): CoverRef? = when (this) {
            is CoverRef.SourceRelative -> source.resolveCoverUrl(this, COVER_PX)?.let(CoverRef::Url)
            else -> this
        }
        return copy(
            tracks = tracks.map { it.copy(coverArt = it.coverArt.url()) },
            albums = albums.map { it.copy(coverArt = it.coverArt.url()) },
            artists = artists.map { it.copy(coverArt = it.coverArt.url()) },
            playlists = playlists.map { it.copy(coverArt = it.coverArt.url()) },
        )
    }
}
