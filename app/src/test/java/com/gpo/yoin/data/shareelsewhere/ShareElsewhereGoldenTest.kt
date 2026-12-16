package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.shared.openin.YoinMusicLinkService
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Writes and checks the Share elsewhere golden vectors (shared/src/commonTest/resources/golden/share-elsewhere.json)
 * that iOS (ShareElsewhereTests) and a HarmonyOS port replay: the matcher's rating, ranking and version words, the
 * subject's search words, Deezer's field search, the tiles' order and the offline song.link page. Every expected
 * value is what this app's own code answers. Regenerate after an intentional change:
 * `YOIN_WRITE_SHARE_ELSEWHERE_GOLDEN=1 ./gradlew :app:testDebugUnitTest --tests '*ShareElsewhereGoldenTest*'`.
 */
class ShareElsewhereGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_androidAnswersEveryVector() {
        val text = pretty.encodeToString(JsonElement.serializer(), render()) + "\n"
        val file = File(root(), FILE)
        if (System.getenv("YOIN_WRITE_SHARE_ELSEWHERE_GOLDEN") == "1" || !file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(text)
        }
        assertEquals(file.readText(), text)
    }

    private fun render(): JsonObject = buildJsonObject {
        put("versionTags", buildJsonArray { TITLES.forEach { t -> add(buildJsonObject { put("title", t); put("tags", ShareElsewhereMatcher.versionTags(t).sorted().strings()) }) } })
        put("coreTitle", buildJsonArray { TITLES.forEach { t -> add(buildJsonObject { put("title", t); put("core", ShareElsewhereMatcher.coreTitle(t)) }) } })
        put("rate", buildJsonArray {
            RATE.forEach { (subject, candidates) ->
                candidates.forEach { c ->
                    val rated = ShareElsewhereMatcher.rate(subject, c)
                    add(
                        buildJsonObject {
                            put("subject", subject.json())
                            put("candidate", c.json())
                            put("match", rated.match.name)
                            put("score", rated.score)
                            put("otherVersion", rated.otherVersion)
                            put("durationOff", ShareElsewhereMatcher.durationOff(subject, rated))
                        },
                    )
                }
            }
        })
        put("rank", buildJsonArray {
            RATE.forEach { (subject, candidates) ->
                add(
                    buildJsonObject {
                        put("subject", subject.json())
                        put("candidates", JsonArray(candidates.map { it.json() }))
                        put("order", ShareElsewhereMatcher.rank(subject, candidates).map { it.url }.strings())
                    },
                )
            }
        })
        put("defaultQuery", buildJsonArray {
            SUBJECTS.forEach { s -> add(buildJsonObject { put("subject", s.json()); put("query", s.defaultQuery) }) }
        })
        put("deezerFieldQuery", buildJsonArray {
            SUBJECTS.filter { it.kind == ShareKind.Track }.forEach { s ->
                add(buildJsonObject { put("subject", s.json()); put("query", NetworkShareElsewhereSearcher.deezerFieldQuery(s)?.let(::JsonPrimitive) ?: JsonNull) })
            }
        })
        put("forSubject", buildJsonArray {
            FOR_SUBJECT.forEach { (service, enabled, friends) ->
                val subject = SUBJECTS.first().copy(sourceService = service?.name)
                add(
                    buildJsonObject {
                        put("subjectService", service?.name?.let(::JsonPrimitive) ?: JsonNull)
                        put("enabled", enabled.map { it.name }.strings())
                        put("friends", friends.map { it.name }.strings())
                        put("order", ShareElsewhereServices.forSubject(subject, enabled.toSet(), friends).map { it.name }.strings())
                    },
                )
            }
        })
        put("cards", buildJsonArray {
            CARDS.forEach { (slots, friends, unsearchable) ->
                val state = ShareElsewhereState(
                    subject = SUBJECTS.first(),
                    query = SUBJECTS.first().defaultQuery,
                    slots = slots,
                    aggregate = AggregateState.Unavailable,
                    friends = friends,
                    unsearchable = unsearchable,
                )
                add(
                    buildJsonObject {
                        put("slots", JsonArray(slots.map { buildJsonObject { put("service", it.service.name); put("state", stateName(it.result)) } }))
                        put("friends", friends.map { it.name }.sorted().strings())
                        put("unsearchable", unsearchable.map { it.name }.sorted().strings())
                        put("cards", state.cards.map { it.service.name }.strings())
                        put("rows", state.rows.map { it.service.name }.strings())
                        put("webOnly", state.webOnly.map { it.service.name }.strings())
                        put("empty", state.empty.map { it.name }.strings())
                        put("phase", state.phase.name)
                        put("nothingFound", state.nothingFound)
                    },
                )
            }
        })
        put("webSearchUrl", buildJsonArray {
            YoinMusicLinkService.entries.forEach { service ->
                listOf("夜に駆ける YOASOBI" to "jp", "Bohemian Rhapsody & Queen" to "us").forEach { (q, sf) ->
                    add(
                        buildJsonObject {
                            put("service", service.name)
                            put("query", q)
                            put("storefront", sf)
                            put("url", ShareElsewhereServices.webSearchUrl(service, q, sf))
                        },
                    )
                }
            }
        })
        put("shareText", buildJsonArray {
            listOf(
                Triple("夜に駆ける", "YOASOBI", "https://y.qq.com/n/ryqq/songDetail/x"),
                Triple("THE BOOK", null, "https://music.163.com/album?id=1"),
                Triple("YOASOBI", " ", null),
            ).forEach { (title, artist, url) ->
                add(
                    buildJsonObject {
                        put("title", title)
                        put("artist", artist?.let(::JsonPrimitive) ?: JsonNull)
                        put("url", url?.let(::JsonPrimitive) ?: JsonNull)
                        put("text", ShareElsewhereServices.shareText(title, artist, url))
                    },
                )
            }
        })
        put("pageUrlFor", buildJsonArray {
            PAGES.forEach { (url, kind) ->
                add(
                    buildJsonObject {
                        put("url", url)
                        put("kind", kind.name)
                        put("page", AggregateLinkClient.pageUrlFor(url, kind)?.let(::JsonPrimitive) ?: JsonNull)
                    },
                )
            }
        })
    }

    private fun stateName(result: ServiceResult): String = when (result) {
        ServiceResult.Loading -> "Loading"
        is ServiceResult.Found -> "Found"
        ServiceResult.Empty -> "Empty"
        is ServiceResult.Failed -> "Failed"
        is ServiceResult.SearchOnWeb -> "SearchOnWeb"
    }

    private fun List<String>.strings(): JsonArray = JsonArray(map(::JsonPrimitive))

    private fun ShareSubject.json(): JsonObject = buildJsonObject {
        put("kind", kind.name)
        put("title", title)
        artist?.let { put("artist", it) }
        album?.let { put("album", it) }
        durationSec?.let { put("durationSec", it) }
        year?.let { put("year", it) }
        isrc?.let { put("isrc", it) }
    }

    private fun ShareCandidate.json(): JsonObject = buildJsonObject {
        put("service", service.name)
        put("kind", kind.name)
        put("title", title)
        artist?.let { put("artist", it) }
        put("url", url)
        album?.let { put("album", it) }
        durationSec?.let { put("durationSec", it) }
        isrc?.let { put("isrc", it) }
        if (viaAggregate) put("viaAggregate", true)
    }

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile && File(it, "shared").isDirectory }

    private companion object {
        const val FILE = "shared/src/commonTest/resources/golden/share-elsewhere.json"
        val pretty = Json { prettyPrint = true }

        val TITLES = listOf(
            "夜に駆ける",
            "夜に駆ける (向夜晚奔去)",
            "夜に駆ける (伴奏)",
            "夜に駆ける - From THE FIRST TAKE",
            "夜に駆ける (TV size)",
            "夜に駆ける (Live)",
            "夜に駆ける (ライブ)",
            "First Love (2022 Mix)",
            "First Love - 2022 Mix",
            "First Love (2014 Remastered)",
            "Song - Remastered 2014",
            "Song (2014 Remaster)",
            "Original Mix",
            "Song (Extended Mix)",
            "Song (Off Vocal)",
            "Song (Inst.)",
            "Song (English Ver.)",
            "Song (Acoustic)",
            "Song 「Remix」",
            "晴天 (现场)",
            "晴天 (纯音乐)",
            "Song (feat. Someone)",
            "Song [Cover]",
            "Song (Sped Up)",
            "",
        )

        private fun track(
            title: String,
            artist: String? = "YOASOBI",
            duration: Int? = 261,
            isrc: String? = null,
            via: Boolean = false,
            service: YoinMusicLinkService = YoinMusicLinkService.QQMusic,
        ) = ShareCandidate(
            service = service,
            kind = ShareKind.Track,
            title = title,
            artist = artist,
            url = "https://${service.name.lowercase()}.example/${title.replace(' ', '_')}/${artist.orEmpty().replace(' ', '_')}/${duration ?: 0}${if (isrc != null) "/i" else ""}${if (via) "/v" else ""}",
            durationSec = duration,
            isrc = isrc,
            viaAggregate = via,
        )

        private fun album(title: String, artist: String?, service: YoinMusicLinkService = YoinMusicLinkService.NetEaseMusic, via: Boolean = false) =
            ShareCandidate(service, ShareKind.Album, title, artist, "https://album.example/${title.replace(' ', '_')}/${artist.orEmpty().replace(' ', '_')}${if (via) "/v" else ""}", viaAggregate = via)

        private fun artist(name: String) =
            ShareCandidate(YoinMusicLinkService.QQMusic, ShareKind.Artist, name, null, "https://artist.example/${name.replace(' ', '_')}")

        val yoru = ShareSubject(ShareKind.Track, "夜に駆ける", artist = "YOASOBI", album = "THE BOOK", durationSec = 261, isrc = "JPP301900716")
        val yoruNoIsrc = yoru.copy(isrc = null)
        val firstLove = ShareSubject(ShareKind.Track, "First Love (2022 Mix)", artist = "宇多田ヒカル", durationSec = 258)
        val firstLoveIsrc = firstLove.copy(isrc = "JPB602201122")
        val utada = ShareSubject(ShareKind.Track, "First Love", artist = "Hikaru Utada", durationSec = 257)
        val utadaNoLength = utada.copy(durationSec = null)
        val bohemian = ShareSubject(ShareKind.Track, "Bohemian Rhapsody - Remastered 2011", artist = "Queen", album = "A Night at the Opera", durationSec = 354)
        val sunny = ShareSubject(ShareKind.Track, "晴天", artist = "周杰伦", durationSec = 269)
        val theBook = ShareSubject(ShareKind.Album, "THE BOOK", artist = "YOASOBI", year = 2021)
        val noArtistAlbum = ShareSubject(ShareKind.Album, "Abbey Road (Remastered)")
        val yoasobi = ShareSubject(ShareKind.Artist, "YOASOBI")
        val beatles = ShareSubject(ShareKind.Artist, "The Beatles")

        val SUBJECTS = listOf(
            yoru,
            firstLove,
            utada,
            bohemian,
            sunny,
            ShareSubject(ShareKind.Track, "Song (feat. Someone) - Remastered 2014", artist = "A & B, C", durationSec = 200),
            ShareSubject(ShareKind.Track, "Say \"Hello\"", artist = "Someone \"Quoted\"", durationSec = 180),
            ShareSubject(ShareKind.Track, "Lonely title"),
            theBook,
            noArtistAlbum,
            ShareSubject(ShareKind.Album, "  Abbey Road  ", artist = "The Beatles feat. Billy Preston"),
            yoasobi,
            ShareSubject(ShareKind.Artist, "  YOASOBI  "),
        )

        val RATE: List<Pair<ShareSubject, List<ShareCandidate>>> = listOf(
            yoru to listOf(
                track("夜に駆ける (Piano Cover)", artist = "Animenz", duration = 276),
                track("夜に駆ける (伴奏)"),
                track("夜に駆ける (向夜晚奔去)"),
                track("夜に駆ける", isrc = "jpp301900716"),
                track("夜に駆ける - From THE FIRST TAKE", duration = 269),
                track("夜に駆ける (Live)"),
                track("夜に駆ける (Live)", isrc = "JPP301900716"),
                track("夜に駆ける", duration = 270),
                track("夜に駆ける (TV size)", duration = 90),
                track("夜に駆ける (Acoustic)"),
                track("夜に駆ける", isrc = "JPXX00000001"),
                track("夜に駆ける", artist = null, duration = null),
                track("群青", duration = 249),
            ),
            yoruNoIsrc to listOf(
                track("Yoru ni Kakeru", via = true),
                track("夜に駆ける", via = true),
                track("夜に駆ける", artist = "ヨアソビ"),
                track("夜に駆ける", artist = "Ayase", duration = 263),
            ),
            firstLove to listOf(
                track("First Love (2014 Remastered)", "宇多田ヒカル", 258),
                track("First Love", "宇多田ヒカル", 258),
                track("First Love (2022 Mix)", "宇多田ヒカル", 266),
                track("First Love (2022 Mix)", "宇多田ヒカル", 258),
                track("First Love - 2022 Mix", "宇多田ヒカル", 258),
                track("First Love - 2022 Mix", "Hikaru Utada", 258),
            ),
            firstLoveIsrc to listOf(
                track("First Love (2014 Remastered)", "宇多田ヒカル", 257),
                track("First Love", "宇多田ヒカル", 257),
                track("First Love - 2022 Mix", "Hikaru Utada", 258),
                track("First Love (2014 Remastered)", "宇多田ヒカル", 257, isrc = "JPB602201122"),
            ),
            utada to listOf(
                track("First Love", "宇多田ヒカル", 257),
                track("First Love", "宇多田ヒカル", 280),
                track("First Love", "宇多田ヒカル", null),
                track("First Love (Live)", "宇多田ヒカル", 257),
                track("First Lov", "Hikaru Utada", 259),
                track("Automatic", "宇多田ヒカル", 257),
            ),
            utadaNoLength to listOf(
                track("First Love", "宇多田ヒカル", 257),
                track("First Love", "Hikaru Utada", 257),
            ),
            bohemian to listOf(
                track("Bohemian Rhapsody", "Queen", 354, service = YoinMusicLinkService.Deezer),
                track("Bohemian Rhapsody - Live at Wembley '86", "Queen", 360, service = YoinMusicLinkService.Deezer),
                track("Bohemian Rhapsody (Remastered 2011)", "Queen", 355, service = YoinMusicLinkService.Deezer),
                track("Bohemian Rhapsody", "Panic! At The Disco", 361, service = YoinMusicLinkService.Deezer),
                track("Bohemian Rhapsody - Remastered 2011", "Queen", 354, service = YoinMusicLinkService.Deezer),
            ),
            sunny to listOf(
                track("晴天", "周杰伦", 269, service = YoinMusicLinkService.NetEaseMusic),
                track("晴天 (现场)", "周杰伦", 290, service = YoinMusicLinkService.NetEaseMusic),
                track("晴天 (纯音乐)", "周杰伦", 269, service = YoinMusicLinkService.NetEaseMusic),
                track("晴天", "Jay Chou", 269, service = YoinMusicLinkService.NetEaseMusic),
                track("晴天", "某翻唱", 250, service = YoinMusicLinkService.NetEaseMusic),
            ),
            theBook to listOf(
                album("THE BOOK", "YOASOBI"),
                album("THE BOOK 2", "YOASOBI"),
                album("THE BOOK 3", "Someone Else"),
                album("THE BOOK (Deluxe)", "YOASOBI"),
                album("THE BOOK (Live)", "YOASOBI"),
                album("THE BOOK", "ヨアソビ"),
                album("Anything", "YOASOBI", via = true),
            ),
            noArtistAlbum to listOf(
                album("Abbey Road (Remastered)", "The Beatles"),
                album("Abbey Road", "The Beatles"),
                album("Abbey Road (Super Deluxe Edition)", null),
            ),
            yoasobi to listOf(artist("YOASOBI"), artist("幾田りら"), artist("Yoasobi"), artist("YOASOBI x Ayase")),
            beatles to listOf(artist("Beatles"), artist("The Beatles"), artist("The Beach Boys")),
        )

        private val S = YoinMusicLinkService.entries
        val FOR_SUBJECT: List<Triple<YoinMusicLinkService?, List<YoinMusicLinkService>, List<YoinMusicLinkService>>> = listOf(
            Triple(null, S, emptyList()),
            Triple(YoinMusicLinkService.Spotify, S, emptyList()),
            Triple(YoinMusicLinkService.AppleMusic, S, listOf(YoinMusicLinkService.Tidal, YoinMusicLinkService.QQMusic)),
            Triple(YoinMusicLinkService.Spotify, S - YoinMusicLinkService.Deezer, listOf(YoinMusicLinkService.Deezer, YoinMusicLinkService.Spotify, YoinMusicLinkService.NetEaseMusic)),
            Triple(null, listOf(YoinMusicLinkService.LineMusic, YoinMusicLinkService.AppleMusic), listOf(YoinMusicLinkService.LineMusic)),
        )

        private fun slot(service: YoinMusicLinkService, result: ServiceResult) = ServiceSlot(service, result)
        private val found = ServiceResult.Found(listOf(track("夜に駆ける")))
        private val web = ServiceResult.SearchOnWeb("https://example/search")
        private val failed = ServiceResult.Failed(ShareFailure.Network)

        /** Each vector: the slots, the listener's friends' apps, and the services Yoin can't search. */
        val CARDS: List<Triple<List<ServiceSlot>, Set<YoinMusicLinkService>, Set<YoinMusicLinkService>>> = listOf(
            Triple(
                listOf(
                    slot(YoinMusicLinkService.AppleMusic, ServiceResult.Loading),
                    slot(YoinMusicLinkService.QQMusic, found),
                    slot(YoinMusicLinkService.NetEaseMusic, ServiceResult.Empty),
                    slot(YoinMusicLinkService.Deezer, failed),
                    slot(YoinMusicLinkService.Tidal, web),
                    slot(YoinMusicLinkService.Qobuz, web),
                ),
                emptySet(),
                setOf(YoinMusicLinkService.Tidal, YoinMusicLinkService.Qobuz),
            ),
            // A friend's app Yoin can't search still goes last (YOI-99, "用不了就放到最底下").
            Triple(
                listOf(
                    slot(YoinMusicLinkService.Tidal, web),
                    slot(YoinMusicLinkService.QQMusic, ServiceResult.Loading),
                    slot(YoinMusicLinkService.AppleMusic, found),
                    slot(YoinMusicLinkService.NetEaseMusic, found),
                    slot(YoinMusicLinkService.Deezer, failed),
                ),
                setOf(YoinMusicLinkService.Tidal, YoinMusicLinkService.QQMusic),
                setOf(YoinMusicLinkService.Tidal),
            ),
            Triple(
                listOf(
                    slot(YoinMusicLinkService.AppleMusic, ServiceResult.Loading),
                    slot(YoinMusicLinkService.QQMusic, ServiceResult.Loading),
                ),
                emptySet(),
                emptySet(),
            ),
            Triple(
                listOf(
                    slot(YoinMusicLinkService.AppleMusic, ServiceResult.Empty),
                    slot(YoinMusicLinkService.QQMusic, ServiceResult.Empty),
                    slot(YoinMusicLinkService.Tidal, web),
                ),
                emptySet(),
                setOf(YoinMusicLinkService.Tidal),
            ),
            Triple(
                listOf(
                    slot(YoinMusicLinkService.AppleMusic, ServiceResult.Empty),
                    slot(YoinMusicLinkService.QQMusic, failed),
                ),
                emptySet(),
                emptySet(),
            ),
            // The first vector's services, answered the other way round: the same tiles in the same order (YOI-99).
            Triple(
                listOf(
                    slot(YoinMusicLinkService.AppleMusic, web),
                    slot(YoinMusicLinkService.QQMusic, failed),
                    slot(YoinMusicLinkService.NetEaseMusic, found),
                    slot(YoinMusicLinkService.Deezer, ServiceResult.Empty),
                    slot(YoinMusicLinkService.Tidal, ServiceResult.Loading),
                    slot(YoinMusicLinkService.Qobuz, found),
                ),
                emptySet(),
                setOf(YoinMusicLinkService.Tidal, YoinMusicLinkService.Qobuz),
            ),
            // The first frame as the session opens it: nothing answered (Loading), the services Yoin can't search already
            // "去平台里搜" rows at the bottom, in their order.
            Triple(
                listOf(
                    slot(YoinMusicLinkService.Qobuz, web),
                    slot(YoinMusicLinkService.AppleMusic, ServiceResult.Loading),
                    slot(YoinMusicLinkService.LineMusic, web),
                    slot(YoinMusicLinkService.QQMusic, ServiceResult.Loading),
                    slot(YoinMusicLinkService.AmazonMusic, web),
                ),
                setOf(YoinMusicLinkService.Qobuz),
                setOf(YoinMusicLinkService.Qobuz, YoinMusicLinkService.LineMusic, YoinMusicLinkService.AmazonMusic),
            ),
        )

        val PAGES: List<Pair<String, ShareKind>> = listOf(
            "https://open.spotify.com/track/3dPtXHP0oXQ4HCWHsOA9js" to ShareKind.Track,
            "https://open.spotify.com/album/2hXZ7f1JdBz5sGPsD0B1EQ" to ShareKind.Album,
            "https://open.spotify.com/album/2hXZ7f1JdBz5sGPsD0B1EQ" to ShareKind.Track,
            "https://open.spotify.com/artist/64tJ2EAv1R6UaZqc4iOCyj" to ShareKind.Artist,
            "https://music.apple.com/jp/song/1508562516" to ShareKind.Track,
            "https://music.apple.com/jp/album/the-book/1544390454" to ShareKind.Album,
            "https://music.apple.com/jp/album/the-book/1544390454?i=1544390460" to ShareKind.Track,
            "https://tidal.com/browse/track/138223489" to ShareKind.Track,
            "https://example.com/nothing" to ShareKind.Track,
        )
    }
}
