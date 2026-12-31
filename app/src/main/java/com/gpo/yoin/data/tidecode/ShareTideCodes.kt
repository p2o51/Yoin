package com.gpo.yoin.data.tidecode

import com.gpo.yoin.data.model.ContentRating
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiException
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiFailure
import com.gpo.yoin.data.remote.applemusic.AppleMusicSong
import com.gpo.yoin.shared.tidecode.SongTideCodes
import com.gpo.yoin.shared.tidecode.TideCatalog
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.tidecode.TideTrack

/** The tide code of an album's cards: an Apple Music album's own number. Another service's album isn't looked for. */
internal fun albumTideCode(albumId: String?): Long? = MediaId.parseOrNull(albumId)
    ?.takeIf { it.provider == MediaId.PROVIDER_APPLE_MUSIC }
    ?.let { TideCodeContent.of(TideCodeKind.Album, it.rawId)?.id }

/** The tide codes share cards print ([SongTideCodes]), for this app's songs. */
fun shareTideCodes(
    catalog: AppleMusicApiClient,
    /** The device's region, as a storefront. */
    storefront: () -> String,
    /** Settings › Smart assist › Magic links › Apple Music: off, nothing is looked up. */
    enabled: () -> Boolean,
    /** The song as its service has it (ISRC, length, Apple Music's catalogue ID); null when it can't be had. */
    track: suspend (MediaId) -> Track? = { null },
): SongTideCodes = SongTideCodes(
    catalog = tideCatalog(catalog),
    storefront = storefront,
    enabled = enabled,
    ownNumber = { MediaId.parseOrNull(it)?.takeIf { id -> id.provider == MediaId.PROVIDER_APPLE_MUSIC }?.rawId },
    track = { songId ->
        MediaId.parseOrNull(songId)?.let { id ->
            track(id)?.let {
                TideTrack(
                    number = it.extras[AppleMusicSong.EXTRA_CATALOG_ID]?.takeIf { id.provider == MediaId.PROVIDER_APPLE_MUSIC },
                    title = it.title,
                    artist = it.artist,
                    album = it.album,
                    durationSec = it.durationSec,
                    isrc = it.extras[Track.EXTRA_ISRC],
                    explicit = it.contentRating?.let { rating -> rating == ContentRating.Explicit },
                )
            }
        }
    },
)

/** The public catalogue through [client], with the developer token alone. */
internal fun tideCatalog(client: AppleMusicApiClient) = TideCatalog { path, query ->
    try {
        client.resourcePage(listOf("v1", "catalog") + path, personal = false, query = query)
    } catch (error: AppleMusicApiException) {
        val status = (error.failure as? AppleMusicApiFailure.Http)?.status
        if (status != 400 && status != 404) throw error
        null
    }
}
