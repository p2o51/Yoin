package com.gpo.yoin.data.inbox

import com.gpo.yoin.shared.openin.YoinNavidromeShareInfo
import com.gpo.yoin.shared.openin.YoinNavidromeShareLink
import com.gpo.yoin.shared.openin.YoinNavidromeSharePage
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reads a Navidrome public share's page (no login: navidrome server/public/). An unknown share answers 404 and an
 * expired one 410 ("Share not found", "Share not available anymore"); either reads as [Read.Gone], for any link of a
 * share's shape, so a new link that's already dead says the share has expired rather than that it isn't music.
 */
class NavidromeShareReader(
    /** One GET of a page: its status and (at most a few hundred KB of) its body. Throws when unreachable. */
    private val fetch: suspend (url: String) -> Page,
) {
    data class Page(val code: Int, val body: String)

    sealed interface Read {
        data class Ok(val info: YoinNavidromeShareInfo) : Read

        /** The share is gone: deleted, expired, or holding nothing any more. */
        data object Gone : Read

        /** The page isn't a Navidrome share (another site's /share/ page). */
        data object NotAShare : Read

        /** No answer now (offline, the server down): try again later. */
        data object Unreachable : Read
    }

    suspend fun read(link: YoinNavidromeShareLink): Read {
        val page = try {
            fetch(link.pageUrl)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            return Read.Unreachable
        }
        return when {
            // The link has a share's shape (it parsed as one): "not found" or "gone" is a share that's gone, whatever
            // the page says (Navidrome's "Share not found", a proxy's own 404 page).
            page.code == 404 || page.code == 410 -> Read.Gone
            page.code >= 500 -> Read.Unreachable
            page.code !in 200..299 -> Read.NotAShare
            else -> when (val info = YoinNavidromeSharePage.decode(page.body, link)) {
                null -> Read.NotAShare
                else -> if (info.tracks.isEmpty()) Read.Gone else Read.Ok(info)
            }
        }
    }

    companion object {
        private const val MAX_PAGE_BYTES = 2L * 1024 * 1024
        private const val TIMEOUT_SECONDS = 12L

        /** Over [client] (no cookies, no credentials: a share is public). */
        fun over(client: OkHttpClient): NavidromeShareReader {
            val http = client.newBuilder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
            return NavidromeShareReader { url ->
                withContext(Dispatchers.IO) {
                    http.newCall(Request.Builder().url(url).header("Accept", "text/html").build()).execute().use { response ->
                        Page(response.code, response.peekBody(MAX_PAGE_BYTES).string())
                    }
                }
            }
        }
    }
}

/** What a share becomes in the Inbox: the entry's draft, its own audio, and (several tracks) its songs. */
internal data class NavidromeShareKeep(
    val draft: InboxDraft,
    val original: (entryId: String, now: Long) -> InboxOriginal,
    val songs: List<InboxPlaylistTrack>?,
)

internal object NavidromeShares {
    /** What the Inbox names a share's service on its rows ("Navidrome 分享"). A product name: not translated. */
    const val SERVICE = "Navidrome"

    /**
     * [info] read from [link] as an entry: one track is a song; tracks all on one album are that album; anything
     * else is a playlist named by the share's description (else its page title), [artistLine] its second line.
     */
    fun keepOf(
        link: YoinNavidromeShareLink,
        info: YoinNavidromeShareInfo,
        artistLine: (List<String>) -> String,
    ): NavidromeShareKeep {
        val tracks = info.tracks
        val first = tracks.first()
        val artists = tracks.map { it.artist }.filter(String::isNotBlank)
        val kind = when {
            tracks.size == 1 -> InboxKind.Song
            info.oneAlbum -> InboxKind.Album
            else -> InboxKind.Playlist
        }
        val cover = info.imageUrl ?: link.coverUrl(first.token)
        val draft = when (kind) {
            InboxKind.Song -> InboxDraft(
                kind = InboxKind.Song,
                title = first.title,
                artist = first.artist,
                album = first.album,
                artworkUrl = link.coverUrl(first.token),
                durationSec = first.durationSec,
                origin = InboxOrigin.Shared,
                originService = SERVICE,
                linkUrl = link.pageUrl,
            )
            InboxKind.Album -> InboxDraft(
                kind = InboxKind.Album,
                title = first.album.orEmpty(),
                artist = artists.distinct().singleOrNull() ?: artistLine(artists),
                artworkUrl = cover,
                origin = InboxOrigin.Shared,
                originService = SERVICE,
                linkUrl = link.pageUrl,
            )
            else -> InboxDraft(
                kind = InboxKind.Playlist,
                title = info.description ?: info.title ?: link.shareId,
                artist = artistLine(artists),
                artworkUrl = cover,
                origin = InboxOrigin.Shared,
                originService = SERVICE,
                linkUrl = link.pageUrl,
            )
        }
        return NavidromeShareKeep(
            draft = draft,
            original = { entryId, now -> originalOf(entryId, link, info, now) },
            songs = tracks.takeIf { it.size > 1 }?.map { track ->
                InboxPlaylistTrack(
                    title = track.title,
                    artists = listOfNotNull(track.artist.takeIf(String::isNotBlank)),
                    album = track.album,
                    durationSec = track.durationSec,
                )
            },
        )
    }

    fun originalOf(entryId: String, link: YoinNavidromeShareLink, info: YoinNavidromeShareInfo, now: Long) = InboxOriginal(
        entryId = entryId,
        type = InboxOriginal.Type.NavidromeShare,
        pageUrl = link.pageUrl,
        tracks = info.tracks.map { track ->
            InboxOriginalTrack(
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationSec = track.durationSec,
                source = track.token,
            )
        },
        coverUrl = info.imageUrl,
        downloadable = info.downloadable,
        format = null,
        appName = null,
        filePath = null,
        sizeBytes = null,
        expired = false,
        readAt = now,
    )
}
