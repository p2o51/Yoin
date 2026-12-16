package com.gpo.yoin.ui.shareelsewhere

import com.gpo.yoin.data.shareelsewhere.AggregateState
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.data.shareelsewhere.ServiceSlot
import com.gpo.yoin.data.shareelsewhere.ShareCandidate
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereMatcher
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereServices
import com.gpo.yoin.data.shareelsewhere.ShareElsewhereState
import com.gpo.yoin.data.shareelsewhere.ShareFailure
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.openin.YoinMusicLinkService.AmazonMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.AppleMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.LineMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.NetEaseMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.QQMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Qobuz
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Spotify
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Tidal

/**
 * The five scenarios of Carbon's prototype (artifacts/share-elsewhere/carbon), as panel states. Candidates go
 * through [ShareElsewhereMatcher] like real results, so the badges and order are the matcher's. [cover] maps a
 * cover key to an image path (null: the placeholder icon).
 */
class ShareElsewhereFixtures(private val cover: (String) -> String?) {

    enum class Scenario(val key: String) {
        Track("track"),
        Album("album"),
        Artist("artist"),
        Versions("versions"),
        Loading("loading"),
        Nothing("nothing"),
    }

    fun state(scenario: Scenario): ShareElsewhereState = when (scenario) {
        Scenario.Track -> everyday()
        Scenario.Album -> library()
        Scenario.Artist -> artist()
        Scenario.Versions -> versions()
        Scenario.Loading -> loading()
        Scenario.Nothing -> nothing()
    }

    /**
     * The everyday song's panel part-way through its searches (YOI-99): the [arrived] services have answered as in
     * [Scenario.Track] ([notFound] with nothing instead), the rest are still searching, and song.link's page is
     * read once [linkReady]. [friends]: the listener's friends' apps, first in the slots as the session lays them.
     */
    fun filling(
        arrived: Set<YoinMusicLinkService>,
        linkReady: Boolean,
        notFound: YoinMusicLinkService? = null,
        friends: List<YoinMusicLinkService> = emptyList(),
    ): ShareElsewhereState {
        val done = everyday()
        val order = ShareElsewhereServices.forSubject(done.subject, done.slots.map { it.service }.toSet(), friends)
        return done.copy(
            friends = friends.toSet(),
            slots = order.map { service -> done.slots.first { it.service == service } }.map { slot ->
                when {
                    slot.service in done.unsearchable -> slot // A "去平台里搜" row from the first frame.
                    slot.service !in arrived -> slot.copy(result = ServiceResult.Loading)
                    slot.service == notFound -> slot.copy(result = ServiceResult.Empty)
                    else -> slot
                }
            },
            aggregate = if (linkReady) done.aggregate else AggregateState.Loading,
        )
    }

    /** The everyday song's services, in the panel's order. */
    val fillingServices: List<YoinMusicLinkService> get() = everyday().slots.map { it.service }

    private fun build(
        subject: ShareSubject,
        aggregate: AggregateState,
        results: Map<YoinMusicLinkService, ServiceResult>,
        query: String = subject.defaultQuery,
    ): ShareElsewhereState {
        val services = ShareElsewhereServices.forSubject(subject, YoinMusicLinkService.entries.toSet())
        return ShareElsewhereState(
            subject = subject,
            query = query,
            slots = services.map { service ->
                // The services Yoin can't search are never searched: their own search page, as the session gives them.
                val web = ServiceResult.SearchOnWeb(ShareElsewhereServices.webSearchUrl(service, query, "jp"))
                val result = if (service in NoSearch) web else results[service] ?: web
                ServiceSlot(
                    service,
                    if (result is ServiceResult.Found) ServiceResult.Found(ShareElsewhereMatcher.rank(subject, result.candidates)) else result,
                )
            },
            aggregate = aggregate,
            unsearchable = services.filterTo(mutableSetOf()) { it in NoSearch },
        )
    }

    private fun found(vararg candidates: ShareCandidate) = ServiceResult.Found(candidates.toList())

    private fun c(
        service: YoinMusicLinkService,
        title: String,
        artist: String?,
        album: String? = null,
        duration: Int? = null,
        isrc: String? = null,
        art: String? = null,
        kind: ShareKind = ShareKind.Track,
        year: Int? = null,
        tracks: Int? = null,
        via: Boolean = false,
    ) = ShareCandidate(
        service = service,
        kind = kind,
        title = title,
        artist = artist,
        url = "https://example.invalid/${service.name}/${title.hashCode()}/${album.hashCode()}",
        album = album,
        durationSec = duration,
        isrc = isrc,
        artworkUrl = art?.let(cover),
        year = year,
        trackCount = tracks,
        viaAggregate = via,
    )

    private fun everyday(): ShareElsewhereState {
        val isrc = "JPP301900716"
        val subject = ShareSubject(
            kind = ShareKind.Track,
            title = "夜に駆ける",
            artist = "YOASOBI",
            album = "THE BOOK",
            durationSec = 261,
            isrc = isrc,
            coverUrl = cover("book"),
            sourceName = "Spotify",
            sourceService = Spotify.name,
            sourceUrl = "https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js",
        )
        return build(
            subject,
            AggregateState.Ready("https://song.link/s/3dPtXHP0oXQ4HCWHsOA9js", 14),
            mapOf(
                AppleMusic to found(
                    c(AppleMusic, "夜に駆ける", "YOASOBI", "THE BOOK", 261, isrc, "book"),
                    c(AppleMusic, "Into The Night", "YOASOBI", "E-SIDE", 261, "JPP302100777", "eside"),
                ),
                QQMusic to found(
                    c(QQMusic, "夜に駆ける (向夜晚奔去)", "YOASOBI", "THE BOOK", 261, art = "book"),
                    c(QQMusic, "夜に駆ける - From THE FIRST TAKE", "YOASOBI", "夜に駆ける (THE FIRST TAKE)", 269, art = "firsttake"),
                    c(QQMusic, "夜に駆ける (伴奏)", "YOASOBI", "夜に駆ける", 261, art = "single"),
                ),
                NetEaseMusic to found(
                    c(NetEaseMusic, "夜に駆ける", "YOASOBI", "夜に駆ける", 261, art = "single"),
                    c(NetEaseMusic, "夜に駆ける (Piano Cover)", "Animenz", "Anime Piano 2021", 276, art = "piano"),
                ),
                YoinMusicLinkService.Deezer to found(
                    c(YoinMusicLinkService.Deezer, "夜に駆ける", "YOASOBI", "THE BOOK", 261, isrc, "book"),
                    c(YoinMusicLinkService.Deezer, "夜に駆ける (Live)", "YOASOBI", "THE FIRST TAKE", 269, art = "firsttake"),
                ),
                Tidal to found(c(Tidal, "夜に駆ける", "YOASOBI", "THE BOOK", 261, art = "book", via = true)),
                AmazonMusic to found(c(AmazonMusic, "夜に駆ける", "YOASOBI", "夜に駆ける", 261, art = "single", via = true)),
            ),
        )
    }

    private fun versions(): ShareElsewhereState {
        val isrc = "JPB602201122"
        val subject = ShareSubject(
            kind = ShareKind.Track,
            title = "First Love (2022 Mix)",
            artist = "宇多田ヒカル",
            album = "SCIENCE FICTION",
            durationSec = 258,
            isrc = isrc,
            coverUrl = cover("scifi"),
            sourceName = "Apple Music",
            sourceService = AppleMusic.name,
            sourceUrl = "https://music.apple.com/jp/album/1676001122?i=1676001123",
        )
        return build(
            subject,
            AggregateState.Ready("https://song.link/i/1676001123", 11),
            mapOf(
                Spotify to found(
                    c(Spotify, "First Love - 2022 Mix", "Hikaru Utada", "SCIENCE FICTION", 258, isrc, "scifi", via = true),
                ),
                QQMusic to found(
                    c(QQMusic, "First Love (2022 Mix)", "宇多田光", "SCIENCE FICTION", 258, art = "scifi"),
                    c(QQMusic, "First Love (Live from Laughter in the Dark)", "宇多田光", "Laughter in the Dark Tour 2018", 292, art = "live"),
                    c(QQMusic, "First Love", "宇多田光", "First Love", 257, art = "fl1999"),
                ),
                NetEaseMusic to found(
                    c(NetEaseMusic, "First Love (2014 Remastered)", "宇多田ヒカル", "First Love -15th Anniversary Edition-", 257, art = "fl2014"),
                    c(NetEaseMusic, "First Love", "宇多田ヒカル", "First Love", 257, art = "fl1999"),
                ),
                Tidal to found(c(Tidal, "First Love (2022 Mix)", "Hikaru Utada", "SCIENCE FICTION", 258, art = "scifi", via = true)),
                AmazonMusic to ServiceResult.Empty,
            ),
        )
    }

    private fun library(): ShareElsewhereState {
        val subject = ShareSubject(
            kind = ShareKind.Album,
            title = "結束バンド",
            artist = "結束バンド",
            year = 2022,
            trackCount = 14,
            coverUrl = cover("kessoku"),
            sourceName = "Lyra",
        )
        return build(
            subject,
            AggregateState.Ready("https://album.link/i/1657318495", 9),
            mapOf(
                AppleMusic to found(
                    c(AppleMusic, "結束バンド", "結束バンド", kind = ShareKind.Album, year = 2022, tracks = 14, art = "kessoku"),
                    c(AppleMusic, "Re:結束バンド", "結束バンド", kind = ShareKind.Album, year = 2024, tracks = 6, art = "rekessoku"),
                ),
                Spotify to found(
                    c(Spotify, "Kessoku Band", "Kessoku Band", kind = ShareKind.Album, year = 2022, tracks = 14, art = "kessoku", via = true),
                ),
                QQMusic to found(
                    c(QQMusic, "結束バンド", "結束バンド (结束乐队)", kind = ShareKind.Album, year = 2022, tracks = 14, art = "kessoku"),
                ),
                NetEaseMusic to found(
                    c(NetEaseMusic, "結束バンド", "結束バンド", kind = ShareKind.Album, year = 2022, tracks = 14, art = "kessoku"),
                ),
                Tidal to found(c(Tidal, "結束バンド", "Kessoku Band", kind = ShareKind.Album, art = "kessoku", via = true)),
                AmazonMusic to ServiceResult.Empty,
            ),
        )
    }

    private fun artist(): ShareElsewhereState {
        val subject = ShareSubject(
            kind = ShareKind.Artist,
            title = "YOASOBI",
            coverUrl = cover("yoasobi"),
            sourceName = "Spotify",
            sourceService = Spotify.name,
            sourceUrl = "https://open.spotify.com/artist/64tJ2EAv1R6UaZqc4iOCyj",
        )
        return build(
            subject,
            AggregateState.Unavailable,
            mapOf(
                AppleMusic to found(c(AppleMusic, "YOASOBI", null, kind = ShareKind.Artist, art = "yoasobi")),
                QQMusic to found(
                    c(QQMusic, "YOASOBI", null, kind = ShareKind.Artist, art = "yoasobi"),
                    c(QQMusic, "幾田りら (ikura-YOASOBI成员)", null, kind = ShareKind.Artist, art = "ikura"),
                ),
                NetEaseMusic to found(c(NetEaseMusic, "YOASOBI", null, kind = ShareKind.Artist, art = "yoasobi")),
            ),
        )
    }

    private fun loading(): ShareElsewhereState {
        val subject = ShareSubject(
            kind = ShareKind.Track,
            title = "晴る",
            artist = "ヨルシカ",
            album = "晴る",
            durationSec = 270,
            isrc = "JPU902400123",
            coverUrl = cover("haru"),
            sourceName = "Spotify",
            sourceService = Spotify.name,
            sourceUrl = "https://open.spotify.com/track/4haru",
        )
        return build(
            subject,
            AggregateState.Ready("https://song.link/s/4haru", null),
            mapOf(
                AppleMusic to found(c(AppleMusic, "晴る", "ヨルシカ", "晴る - Single", 270, "JPU902400123", "haru")),
                QQMusic to ServiceResult.Loading,
                NetEaseMusic to ServiceResult.Failed(ShareFailure.Timeout),
                Tidal to ServiceResult.Loading,
                AmazonMusic to ServiceResult.Loading,
            ),
        )
    }

    private fun nothing(): ShareElsewhereState {
        val subject = ShareSubject(
            kind = ShareKind.Track,
            title = "夏影 (2026 Bedroom Demo Mix)",
            artist = "51 Studio",
            album = "Unreleased Sketches",
            durationSec = 192,
            coverUrl = cover("demo"),
            sourceName = "Lyra",
        )
        return build(
            subject,
            AggregateState.Unavailable,
            mapOf(
                AppleMusic to ServiceResult.Empty,
                QQMusic to ServiceResult.Empty,
                NetEaseMusic to ServiceResult.Empty,
            ),
        )
    }

    companion object {
        /** The services [com.gpo.yoin.data.shareelsewhere.NetworkShareElsewhereSearcher] can't search without a Spotify account. */
        val NoSearch: Set<YoinMusicLinkService> = setOf(Spotify, Tidal, AmazonMusic, Qobuz, LineMusic)

        /** Cover key → two gradient colours and a label, drawn by the render harness. */
        val Covers: Map<String, Triple<Long, Long, String>> = mapOf(
            "book" to Triple(0xFFF43F5E, 0xFF7C3AED, "THE BOOK"),
            "eside" to Triple(0xFF38BDF8, 0xFF6366F1, "E-SIDE"),
            "firsttake" to Triple(0xFFE2E8F0, 0xFF475569, "FIRST TAKE"),
            "single" to Triple(0xFFFB7185, 0xFF9F1239, "YORU"),
            "piano" to Triple(0xFF334155, 0xFF0F172A, "PIANO"),
            "scifi" to Triple(0xFF60A5FA, 0xFF1E3A8A, "SCIENCE FICTION"),
            "live" to Triple(0xFF1F2937, 0xFF030712, "LIVE 2018"),
            "fl1999" to Triple(0xFF94A3B8, 0xFF334155, "1999"),
            "fl2014" to Triple(0xFF64748B, 0xFF1E293B, "2014"),
            "kessoku" to Triple(0xFFF472B6, 0xFFEAB308, "KESSOKU"),
            "rekessoku" to Triple(0xFFFDE047, 0xFFF97316, "Re:"),
            "haru" to Triple(0xFF7DD3FC, 0xFF0284C7, "HARU"),
            "demo" to Triple(0xFFCBD5E1, 0xFF64748B, "DEMO"),
            "yoasobi" to Triple(0xFF1E1B4B, 0xFFDB2777, "YOASOBI"),
            "ikura" to Triple(0xFFFBCFE8, 0xFF9D174D, "ikura"),
        )
    }
}
