package com.gpo.yoin.player

import com.gpo.yoin.data.source.spotify.SpotifyContentItem
import com.gpo.yoin.data.source.spotify.SpotifyContentPage
import com.spotify.android.appremote.api.ContentApi
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.types.ListItem
import com.spotify.protocol.types.ListItems
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/*
 * Home's Made For You reads the Spotify app's content tree (the Made For You hub, Home's sections and the
 * radios in them, a playlist's songs) while the owner may be listening: a read must never touch playback.
 * So the reads go through [SpotifyContentReads], which has ContentApi's two reads and nothing else — not
 * ContentApi.playContentItem, not the SpotifyAppRemote or its PlayerApi — and [SpotifyContentReader] only
 * ever holds that. SpotifyContentReaderGuardTest keeps it so.
 */

/** App Remote's two ContentApi reads, and nothing that plays, queues, skips or pauses. */
internal interface SpotifyContentReads {
    fun childrenOf(parent: ListItem, limit: Int, offset: Int): CallResult<ListItems>

    fun recommendedItems(type: String): CallResult<ListItems>
}

/** [SpotifyContentReads] over this ContentApi: getChildrenOfItem and getRecommendedContentItems only. */
internal fun ContentApi.readsOnly(): SpotifyContentReads {
    val api = this
    return object : SpotifyContentReads {
        override fun childrenOf(parent: ListItem, limit: Int, offset: Int): CallResult<ListItems> =
            api.getChildrenOfItem(parent, limit, offset)

        override fun recommendedItems(type: String): CallResult<ListItems> = api.getRecommendedContentItems(type)
    }
}

/**
 * The content reads, as [SpotifyContentPage]s: [reads] is the open connection's [SpotifyContentReads] (null when
 * App Remote isn't connected). Call on the main thread, as App Remote wants.
 */
internal class SpotifyContentReader(
    private val reads: () -> SpotifyContentReads?,
    private val readTimeoutMs: Long,
) {
    /** The children of [uri] (looked up as a ListItem whose id is its uri, as Spotify's own items are). */
    suspend fun children(uri: String, limit: Int, offset: Int): Result<SpotifyContentPage> {
        val parent = ListItem(uri, uri, null, "", "", false, true)
        return read(uri) { it.childrenOf(parent, limit, offset) }
    }

    /** getRecommendedContentItems([type]): for "default", Spotify's Home sections (`spotify:section:…`). */
    suspend fun recommended(type: String): Result<SpotifyContentPage> = read("recommended $type") { it.recommendedItems(type) }

    private suspend fun read(what: String, call: (SpotifyContentReads) -> CallResult<ListItems>): Result<SpotifyContentPage> {
        val connected = reads() ?: return Result.failure(IllegalStateException("App Remote is not connected"))
        return try {
            val page = withTimeout(readTimeoutMs) { call(connected).awaitData() }
                ?: return Result.failure(IllegalStateException("No content for $what"))
            Result.success(page.toContentPage())
        } catch (timeout: TimeoutCancellationException) {
            Result.failure(timeout)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}

internal fun ListItems.toContentPage(): SpotifyContentPage = SpotifyContentPage(
    items = items.orEmpty().mapNotNull { item ->
        val itemUri = item?.uri ?: return@mapNotNull null
        SpotifyContentItem(
            uri = itemUri,
            title = item.title.orEmpty(),
            subtitle = item.subtitle.orEmpty(),
            imageUrl = item.imageUri?.raw?.takeIf { it.startsWith("https://") },
            playable = item.playable,
        )
    },
    total = total,
)
