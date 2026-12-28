package com.gpo.yoin.data.profile

import com.gpo.yoin.data.remote.ServerCredentials
import com.gpo.yoin.data.remote.SubsonicApiFactory
import com.gpo.yoin.data.source.plex.PlexUrls
import kotlinx.coroutines.flow.first

/**
 * An account's own cover ids as urls, from its stored credentials: for an account that isn't the one in use, whose
 * source is not there to ask. Services whose covers are urls already have none.
 */
internal fun interface AccountCovers {
    fun urlOf(coverArtId: String, size: Int?): String?
}

internal fun ProfileCredentials?.covers(profileId: String): AccountCovers? = when (this) {
    is ProfileCredentials.Subsonic -> {
        val server = ServerCredentials(serverUrl, username, password)
        AccountCovers { id, size -> SubsonicApiFactory.buildCoverArtUrl(server, id, size) }
    }
    is ProfileCredentials.Plex -> AccountCovers { id, size -> PlexUrls.cover(profileId, server.id, id, size) }
    is ProfileCredentials.Spotify, is ProfileCredentials.AppleMusic, null -> null
}

/** [covers] of a stored account. Reads a file: not for the main thread. */
internal suspend fun ProfileManager.accountCovers(profileId: String): AccountCovers? =
    profiles.first().firstOrNull { it.id == profileId }?.let(::decodeCredentials).covers(profileId)
