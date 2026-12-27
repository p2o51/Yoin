package com.gpo.yoin.data.source.plex

import com.gpo.yoin.shared.data.plex.PlexItemId
import com.gpo.yoin.shared.data.plex.PlexSecrets
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * How a Plex picture or song is named inside the app: `https://<server>.<profile>.plex.invalid/…`. Such an address
 * says which account and what to load, never the token nor where the server is just now, so it may go into a queue, a
 * media session, a widget or a cache key. No name under `.invalid` can resolve: whatever hasn't been taught to load
 * one fails without a request. [PlexCoverInterceptor] and the player's PlexSongDataSource swap in the real address,
 * with the token in a header, as they send the request.
 */
internal object PlexUrls {
    private const val SUFFIX = ".plex.invalid"
    private const val RESIZED = "/photo/:/transcode"
    private const val SONG = "song"
    private const val KBPS = "kbps"
    private const val SIZE = "size"
    private const val DURATION_MS = "ms"
    private const val CODEC = "codec"

    /**
     * The picture at [coverArtId], shaped as [com.gpo.yoin.shared.data.plex.PlexClient.artwork] shapes the real one;
     * null when it is no picture's path. An original on another host keeps its own address: it takes no token.
     */
    fun cover(profileId: String, serverId: String, coverArtId: String, sizePx: Int?): String? {
        val elsewhere = coverArtId.toHttpUrlOrNull() != null
        if (!elsewhere && !coverArtId.startsWith('/')) return null
        val root = "https://$serverId.$profileId$SUFFIX"
        if (sizePx == null) return if (elsewhere) coverArtId else root + coverArtId
        return "$root$RESIZED".toHttpUrl().newBuilder()
            .addQueryParameter("url", coverArtId)
            .addQueryParameter("width", sizePx.toString())
            .addQueryParameter("height", sizePx.toString())
            .build().toString()
    }

    fun ownerOf(url: HttpUrl?): Owner? {
        val host = url?.host?.takeIf { it.endsWith(SUFFIX) } ?: return null
        val labels = host.removeSuffix(SUFFIX).split('.')
        return if (labels.size == 2) Owner(serverId = labels[0], profileId = labels[1]) else null
    }

    fun isPlex(url: String): Boolean = ownerOf(url.toHttpUrlOrNull()) != null

    /** The picture [url] names, as [com.gpo.yoin.shared.data.plex.PlexClient.artwork] takes it. */
    fun pictureOf(url: HttpUrl): Picture {
        val resized = url.encodedPath == RESIZED
        val path = url.queryParameter("url")
        val size = url.queryParameter("width")?.toIntOrNull()
        if (resized && path != null && size != null) return Picture(path, size)
        return Picture(url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty(), sizePx = null)
    }

    /** What a picture's bytes are kept under; null when [url] isn't one of these. */
    fun coverCacheKey(url: String): String? {
        val owner = ownerOf(url.toHttpUrlOrNull()) ?: return null
        return PlexSecrets.cacheKey(url, owner.serverId)
    }

    /** [codec] by [com.gpo.yoin.data.model.AudioFormat]'s names. */
    fun song(
        profileId: String,
        id: PlexItemId,
        sourceKbps: Int?,
        sizeBytes: Long?,
        durationMs: Long?,
        codec: String? = null,
    ): String =
        HttpUrl.Builder().scheme("https").host("${id.serverId}.$profileId$SUFFIX")
            .addPathSegment(SONG).addPathSegment(id.ratingKey)
            .apply {
                sourceKbps?.let { addQueryParameter(KBPS, it.toString()) }
                sizeBytes?.let { addQueryParameter(SIZE, it.toString()) }
                durationMs?.let { addQueryParameter(DURATION_MS, it.toString()) }
                codec?.let { addQueryParameter(CODEC, it) }
            }
            .build().toString()

    fun songOf(url: String): Song? {
        val parsed = url.toHttpUrlOrNull()
        val owner = ownerOf(parsed) ?: return null
        val segments = parsed?.pathSegments.orEmpty()
        if (segments.size != 2 || segments[0] != SONG || segments[1].isEmpty()) return null
        return Song(
            owner = owner,
            ratingKey = segments[1],
            sourceKbps = parsed?.queryParameter(KBPS)?.toIntOrNull(),
            sizeBytes = parsed?.queryParameter(SIZE)?.toLongOrNull(),
            durationMs = parsed?.queryParameter(DURATION_MS)?.toLongOrNull(),
            codec = parsed?.queryParameter(CODEC),
        )
    }

    data class Owner(val serverId: String, val profileId: String)

    data class Picture(val path: String, val sizePx: Int?)

    data class Song(
        val owner: Owner,
        val ratingKey: String,
        val sourceKbps: Int?,
        val sizeBytes: Long?,
        val durationMs: Long?,
        val codec: String? = null,
    ) {
        val rawId: String get() = PlexItemId(owner.serverId, ratingKey, guid = null).rawId

        /**
         * What the file's bytes are kept under: found again with no server to ask. The size is in it because a file
         * can be replaced under the same id, and the halves of two files make no song.
         */
        val fileCacheKey: String
            get() = "plex://${owner.serverId}/$SONG/$ratingKey" + sizeBytes?.let { "?$SIZE=$it" }.orEmpty()
    }
}
