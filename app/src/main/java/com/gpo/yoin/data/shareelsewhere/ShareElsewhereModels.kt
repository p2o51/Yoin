package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.TrackMatcher
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.net.URLEncoder
import kotlinx.serialization.Serializable

/*
 * Share elsewhere (long-press Share, docs/share-elsewhere.md): the song, album or artist on screen is looked up
 * on the other music services the listener keeps on in Settings › Smart assist › Music links, so a link a friend
 * can open in their own app is two taps away. Nothing is picked for the listener: each service's candidates are
 * shown with their own cover, title, album and length, and the listener chooses.
 */

/** What is shared: a song, an album or an artist. */
@Serializable
enum class ShareKind { Track, Album, Artist }

/**
 * The item the listener long-pressed Share on, as the panel's reference (pinned at the top) and what every
 * service is searched for. [sourceName] names where it plays now ("Spotify", a server's name); [sourceService]
 * is its [YoinMusicLinkService] when it is one of them (that service is not searched again), and [sourceUrl]
 * its public web link when it has one (Spotify, Apple Music), which song.link reads.
 */
@Serializable
data class ShareSubject(
    val kind: ShareKind,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val durationSec: Int? = null,
    val trackCount: Int? = null,
    val year: Int? = null,
    val isrc: String? = null,
    val coverUrl: String? = null,
    val sourceName: String? = null,
    val sourceService: String? = null,
    val sourceUrl: String? = null,
) {
    /** The search every service starts with: a song's bare title and lead artist, an album's title and artist. */
    val defaultQuery: String
        get() = when (kind) {
            ShareKind.Track -> TrackMatcher.searchQuery(asTrack()) ?: title
            ShareKind.Album -> listOfNotNull(
                title.trim(),
                artist?.let { TrackMatcher.splitArtists(it).firstOrNull() },
            ).joinToString(" ")
            ShareKind.Artist -> title.trim()
        }

    val service: YoinMusicLinkService?
        get() = sourceService?.let { name -> YoinMusicLinkService.entries.firstOrNull { it.name == name } }

    internal fun asTrack(): Track = Track(
        id = MediaId("share", "subject"),
        title = title,
        artist = artist,
        artistId = null,
        album = album,
        albumId = null,
        coverArt = null,
        durationSec = durationSec,
        trackNumber = null,
        year = year,
        genre = null,
        userRating = null,
        extras = isrc?.let { mapOf(Track.EXTRA_ISRC to it) }.orEmpty(),
    )
}

/** How a candidate compares to the subject. Never a pick: it orders the list and earns one badge. */
enum class ShareMatch {
    /** The same ISRC: the same recording. The one badge the panel draws ("同版 / Same recording"). */
    SameRecording,

    /** Title, artist and length agree, and no version word differs (or song.link paired it). */
    Likely,

    /** Close, but another take ([ShareCandidate.otherVersion]) or a length off by more than a few seconds. */
    Variant,

    /** Something the search returned that doesn't look like it. */
    Other,
}

/**
 * One link on one service. [url] is the clean web link copied or shared. [viaAggregate]: song.link paired it
 * with the subject (no search of ours found it). [match] and [score] are filled by [ShareElsewhereMatcher].
 */
data class ShareCandidate(
    val service: YoinMusicLinkService,
    val kind: ShareKind,
    val title: String,
    val artist: String?,
    val url: String,
    val album: String? = null,
    val durationSec: Int? = null,
    val isrc: String? = null,
    val artworkUrl: String? = null,
    val year: Int? = null,
    val trackCount: Int? = null,
    val explicit: Boolean = false,
    val viaAggregate: Boolean = false,
    val match: ShareMatch = ShareMatch.Other,
    val score: Double = 0.0,
    /**
     * Its title names another version than the subject's (Remastered 2014 vs 2022 Mix, Live, Acoustic, 伴奏, TV
     * size, THE FIRST TAKE…) and no ISRC says otherwise: labelled "Other version", never a service's lead while a
     * same-version candidate exists.
     */
    val otherVersion: Boolean = false,
)

/** Why a service's search came back empty-handed. */
enum class ShareFailure { Network, Timeout, RateLimited }

/** One service's part of the panel. */
sealed interface ServiceResult {
    data object Loading : ServiceResult

    /** Ranked, best first; never empty. */
    data class Found(val candidates: List<ShareCandidate>) : ServiceResult

    data object Empty : ServiceResult

    data class Failed(val reason: ShareFailure) : ServiceResult

    /** Yoin can't search this service: a row that opens its own search for [url]'s query. */
    data class SearchOnWeb(val url: String) : ServiceResult
}

data class ServiceSlot(val service: YoinMusicLinkService, val result: ServiceResult)

/** song.link's one page for every app: [serviceCount] apps it lists, null until read. */
sealed interface AggregateState {
    data object Loading : AggregateState

    data class Ready(val url: String, val serviceCount: Int?) : AggregateState

    data object Unavailable : AggregateState
}

/** Loading: nothing back yet. Partial: some services are in. Done: every service answered (or failed). */
enum class SharePhase { Loading, Partial, Done }

data class ShareElsewhereState(
    val subject: ShareSubject,
    val query: String,
    val slots: List<ServiceSlot>,
    val aggregate: AggregateState,
    /** A card's own search words (its 搜索 / re-pick), where the listener changed them for that service alone. */
    val serviceQueries: Map<YoinMusicLinkService, String> = emptyMap(),
    /** What the listener chose for a card; otherwise it shows its best match. */
    val picks: Map<YoinMusicLinkService, ShareCandidate> = emptyMap(),
    /** The listener's friends' apps: their tiles come first among the services Yoin can search. */
    val friends: Set<YoinMusicLinkService> = emptySet(),
    /**
     * Services Yoin can't search ([ShareElsewhereSearcher.canSearch] false when the panel opened): never searched,
     * they are one "去平台里搜" row of logos under every tile from the first frame, each opening the service's own
     * search ([rows]).
     */
    val unsearchable: Set<YoinMusicLinkService> = emptySet(),
) {
    fun queryFor(service: YoinMusicLinkService): String = serviceQueries[service] ?: query

    /** What [service]'s card shows and shares: the listener's pick, else the best match. */
    fun shown(service: YoinMusicLinkService): ShareCandidate? =
        picks[service] ?: (slots.firstOrNull { it.service == service }?.result as? ServiceResult.Found)?.candidates?.firstOrNull()

    /**
     * Every service in the panel's fixed order: the services Yoin can search first, the listener's friends' apps
     * leading (in their order), then the rest as [slots] hold them; after them every [unsearchable] service, in
     * the same relative order ("用不了就放到最底下", owner 2026-12-16). Only that order decides where a service
     * sits, never what it answered or when (YOI-99): a tile fills in where it stands, and one that found nothing
     * stays put as a quiet tile of its own. [tiles] and [rows] split it.
     */
    val cards: List<ServiceSlot>
        get() = slots.sortedWith(compareBy({ it.service in unsearchable }, { it.service !in friends }))

    /** The grid's tiles: the services Yoin searches, in [cards] order. */
    val tiles: List<ServiceSlot> get() = cards.filter { it.service !in unsearchable }

    /** The "去平台里搜" rows under the grid: the [unsearchable] services, in [cards] order. */
    val rows: List<ServiceSlot> get() = cards.filter { it.service in unsearchable }

    /** The listener changed the search: song.link's page names the subject, not the new words, so it steps aside. */
    val queryEdited: Boolean get() = query != subject.defaultQuery

    val phase: SharePhase
        get() {
            // The rows are never searched: Loading is every searched service still out.
            val searched = slots.filter { it.service !in unsearchable }
            val pending = slots.count { it.result == ServiceResult.Loading }
            return when {
                searched.isNotEmpty() && searched.all { it.result == ServiceResult.Loading } -> SharePhase.Loading
                pending > 0 || aggregate == AggregateState.Loading -> SharePhase.Partial
                else -> SharePhase.Done
            }
        }

    /** The aggregate card, when it shows: ready and still about the subject. */
    val aggregateCard: AggregateState.Ready?
        get() = (aggregate as? AggregateState.Ready)?.takeUnless { queryEdited }

    /** Sections in the list: services with results, still loading or failed, in the panel's fixed order. */
    val sections: List<ServiceSlot>
        get() = slots.filter {
            it.result is ServiceResult.Found || it.result == ServiceResult.Loading || it.result is ServiceResult.Failed
        }

    /** Services Yoin can't search (their tiles open the service's own search). */
    val webOnly: List<ServiceSlot> get() = slots.filter { it.result is ServiceResult.SearchOnWeb }

    /** Services that answered with nothing. */
    val empty: List<YoinMusicLinkService> get() = slots.filter { it.result == ServiceResult.Empty }.map { it.service }

    /** Every searched service is done and none found anything (and there is no aggregate card). */
    val nothingFound: Boolean
        get() = phase == SharePhase.Done && aggregateCard == null &&
            slots.none { it.result is ServiceResult.Found || it.result is ServiceResult.Failed }
}

/** The panel's service order (searchable services first) and the services' own search pages. */
object ShareElsewhereServices {
    val order: List<YoinMusicLinkService> = listOf(
        YoinMusicLinkService.AppleMusic,
        YoinMusicLinkService.Spotify,
        YoinMusicLinkService.QQMusic,
        YoinMusicLinkService.NetEaseMusic,
        YoinMusicLinkService.Deezer,
        YoinMusicLinkService.Tidal,
        YoinMusicLinkService.AmazonMusic,
        YoinMusicLinkService.Qobuz,
        YoinMusicLinkService.LineMusic,
    )

    /**
     * [enabled] in panel order, less the subject's own service (its link is what plain Share sends); the
     * listener's [friends] apps first, in their order.
     */
    fun forSubject(
        subject: ShareSubject,
        enabled: Set<YoinMusicLinkService>,
        friends: List<YoinMusicLinkService> = emptyList(),
    ): List<YoinMusicLinkService> = orderByFriends(order.filter { it in enabled && it != subject.service }, friends)

    /** The service's own search page for [query] ([storefront]: Apple Music's two-letter region). */
    fun webSearchUrl(service: YoinMusicLinkService, query: String, storefront: String): String {
        val q = URLEncoder.encode(query.trim(), Charsets.UTF_8.name()).replace("+", "%20")
        return when (service) {
            YoinMusicLinkService.Spotify -> "https://open.spotify.com/search/$q"
            YoinMusicLinkService.AppleMusic -> "https://music.apple.com/$storefront/search?term=$q"
            YoinMusicLinkService.Tidal -> "https://tidal.com/search?q=$q"
            YoinMusicLinkService.Qobuz -> "https://play.qobuz.com/search?q=$q"
            YoinMusicLinkService.QQMusic -> "https://y.qq.com/n/ryqq/search?w=$q"
            YoinMusicLinkService.NetEaseMusic -> "https://music.163.com/#/search/m/?s=$q"
            YoinMusicLinkService.AmazonMusic -> "https://music.amazon.com/search/$q"
            YoinMusicLinkService.LineMusic -> "https://music.line.me/webapp/search?query=$q"
            YoinMusicLinkService.Deezer -> "https://www.deezer.com/search/$q"
        }
    }

    /** What a share sends: "title — artist" (the plain Share's own line), then the link. */
    fun shareText(title: String, artist: String?, url: String?): String {
        val line = listOfNotNull(title.takeIf(String::isNotBlank), artist?.takeIf(String::isNotBlank)).joinToString(" — ")
        return if (url == null) line else "$line\n$url"
    }
}

/** The listener's region as two letters ("JP", "CN"; "US" when the device names none): song.link's `userCountry`. */
fun shareRegion(): String = java.util.Locale.getDefault().country.takeIf { it.length == 2 }?.uppercase() ?: "US"

/** [shareRegion] as an Apple Music storefront ("jp"). */
fun shareRegionStorefront(): String = shareRegion().lowercase()
