package com.gpo.yoin.shared.openin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The Inbox's parser golden vectors (shared/src/commonTest/resources/golden/inbox-parsers.json): every text
 * [YoinTextSongListParserTest] and every link and page [YoinNavidromeShareTest] read, plus a few more shapes, each with
 * what this Kotlin answers, for ports that can't call :shared (HarmonyOS's Dart, lib/data/inbox/text_song_list.dart
 * and navidrome_share.dart) to replay.
 */
internal object InboxParsersGolden {

    const val FILE = "shared/src/commonTest/resources/golden/inbox-parsers.json"

    private const val ABOUT =
        "Golden vectors for the Inbox's text song lists (YoinTextSongListParser) and Navidrome public shares " +
            "(YoinNavidromeShareParser, YoinNavidromeSharePage). Generated from :shared Kotlin by InboxParsersGoldenTest " +
            "(androidHostTest); do not edit by hand. textLists: parse over a text (title, songs with title / artist / " +
            "line / ambiguous, markedLines, isList, and each song swapped). shareLinks: parse (shareId, base, pageUrl, " +
            "host, streamUrl(\"TOKEN\"), coverUrl(\"TOKEN\"), downloadUrl) or null; shareFind: findFirst and " +
            "findLoginLink over a text; hosts: hostOf; sharePages: decode over a page (null when it is no share)."

    val textLists = listOf(
        "晴天 - 周杰伦\n后来 - 刘若英\n夜曲 - 周杰伦",
        "1. 晴天 - 周杰伦 🎵\n2、后来 - 刘若英\n(3) 03:45 富士山下 / 陈奕迅\n• 红豆 - 王菲 https://y.qq.com/n/ryqq/songDetail/123",
        "《晴天》周杰伦\n周杰伦《七里香》\n「Yellow」 - Coldplay",
        "Creep by Radiohead\nYellow by Coldplay",
        "周杰伦：晴天\n王菲：红豆",
        "Spider-Man\nRe:Zero",
        "晴天／周杰伦\n后来｜刘若英",
        "Re:Zero\nhey listen",
        "晴天-周杰伦\n后来-刘若英",
        "Radiohead - Creep\nRadiohead - Karma Police\nRadiohead - No Surprises\nPortishead - Glory Box",
        "今晚的歌单：\n晴天 - 周杰伦\n后来 - 刘若英",
        "周末循环\n晴天 - 周杰伦\n后来 - 刘若英\n红豆 - 王菲",
        "1. 晴天\n2. 后来\n3. 红豆",
        "a note, not a link",
        "hey listen to these\nthey are so good",
        "Setlist:\n#周末歌单#\nCreep - Radiohead\nEncore\nYellow - Coldplay",
        "晴天 - 周杰伦、红豆 - 王菲",
        "晴天 - 周杰伦",
        "   \n  ",
        "周杰伦 - 晴天\n刘若英 - 后来",
        // More shapes: CRLF, times at the end, a bracketed index, a long line, ★ bullets, an em dash, a pipe.
        "01 Intro - Band (0:42)\r\n02 Song Two - Band [3:15]\r\n03 Outro - Band 4:01",
        "[1] Hello — Adele\n[2] Someone Like You — Adele",
        "★ 稻香 | 周杰伦\n☆ 青花瓷 | 周杰伦\n♪ 演员 | 薛之谦",
        "Today's picks:\n- \"Blinding Lights\" by The Weeknd\n- \"Levitating\" by Dua Lipa",
        "歌单\n晴天 - 周杰伦\n后来 - 刘若英",
        "推荐：\n#1 Bad Guy - Billie Eilish\n#2 Lovely - Billie Eilish, Khalid",
        "A".repeat(130) + " - B\nC - D",
        "晴天 – 周杰伦；红豆 – 王菲；后来 – 刘若英",
        "first line, with a comma\nsecond line",
    )

    val shareLinks = listOf(
        "https://Music.Example.com/share/AbC123xyz0",
        "http://10.0.0.2:4533/navidrome/share/q1W2e3R4t5/?x=1#top",
        "https://n.example.org/share/abcdEFGH12/m3u",
        "https://n.example.org/share/s/eyJhbGciOi",
        "https://n.example.org/share/img/eyJhbGciOi",
        "https://n.example.org/share/abcdEFGH12/extra/path",
        "https://n.example.org/app/#/album/123/show",
        "ftp://n.example.org/share/abcdEFGH12",
        "https://n.example.org/share",
        "https://n.example.org/share/abc",
        "https://user@n.example.org/share/abcdEFGH12",
        "https://n.example.org//share/abcdEFGH12",
        "https://n.example.org/share/abcdEFGH12).",
        "https://n.example.org/a/share/b/share/abcdEFGH12",
        "https://[::1]:4533/share/abcdEFGH12",
    )

    val shareFind = listOf(
        "听这个：https://music.example.com/share/AbC123xyz0，超好听",
        "no links here",
        "看 https://music.example.com/app/#/album/7f3a/show 这张",
        "https://music.example.com/share/AbC123xyz0",
        "two: https://x.example.com/share/s/tok then https://y.example.com/share/RealShare1",
        "https://music.example.com/app/#/radio/1 and https://music.example.com/app/#/song/9",
    )

    val hosts = listOf(
        "https://Music.Example.com:4533/share/x",
        "http://user:pw@host.example/x",
        "https://[::1]:4533/",
        "no scheme",
        "https://host.example?x=1",
    )

    val sharePages = listOf(
        "album" to NavidromeShareFixtures.ALBUM_PAGE,
        "song" to NavidromeShareFixtures.SONG_PAGE,
        "playlist" to NavidromeShareFixtures.PLAYLIST_PAGE,
        "legacy" to NavidromeShareFixtures.LEGACY_PAGE,
        "appIndex" to NavidromeShareFixtures.APP_INDEX_PAGE,
        "notNavidrome" to "<html><head><title>Hi</title></head><body>/share/</body></html>",
        "objectLiteral" to """
            <html><head><meta property='og:title' content='Obj &amp; Co'></head><body><script>
            window.__SHARE_INFO__ = {"id":"ObJ0000001","downloadable":true,"tracks":[{"id":"t","title":"T","artist":"A","duration":59.5}]};
            </script></body></html>
        """.trimIndent(),
        "emptyTracks" to """
            <html><body><script>window.__SHARE_INFO__ = "{\"id\":\"EmPty00001\",\"tracks\":[]}"</script></body></html>
        """.trimIndent(),
        "unicodeEscapes" to """
            <html><head><meta property="og:image" content="https://h/x?a=1&amp;b=2"></head><body><script>
            window.__SHARE_INFO__ = '{"id":"UnI0000001","description":"é\u{1F600}","tracks":[{"id":"u","title":"\x41b","artist":"","album":""}]}'
            </script></body></html>
        """.trimIndent(),
    )

    fun render(): String = buildString {
        append("{\n")
        append("  \"about\": ").append(encode(JsonPrimitive(ABOUT))).append(",\n")
        section("textLists", textLists) { text ->
            val list = YoinTextSongListParser.parse(text)
            JsonObject(
                mapOf(
                    "input" to JsonPrimitive(text),
                    "title" to str(list.title),
                    "markedLines" to JsonPrimitive(list.markedLines),
                    "isList" to JsonPrimitive(list.isList),
                    "songs" to JsonArray(
                        list.songs.map { song ->
                            val swapped = song.swapped()
                            JsonObject(
                                mapOf(
                                    "title" to JsonPrimitive(song.title),
                                    "artist" to str(song.artist),
                                    "line" to JsonPrimitive(song.line),
                                    "ambiguous" to JsonPrimitive(song.ambiguous),
                                    "swappedTitle" to JsonPrimitive(swapped.title),
                                    "swappedArtist" to str(swapped.artist),
                                ),
                            )
                        },
                    ),
                ),
            )
        }
        append(",\n")
        section("shareLinks", shareLinks) { url ->
            JsonObject(mapOf("input" to JsonPrimitive(url), "link" to linkJson(YoinNavidromeShareParser.parse(url))))
        }
        append(",\n")
        section("shareFind", shareFind) { text ->
            JsonObject(
                mapOf(
                    "input" to JsonPrimitive(text),
                    "findFirst" to linkJson(YoinNavidromeShareParser.findFirst(text)),
                    "findLoginLink" to str(YoinNavidromeShareParser.findLoginLink(text)),
                ),
            )
        }
        append(",\n")
        section("hosts", hosts) { url ->
            JsonObject(mapOf("input" to JsonPrimitive(url), "host" to str(YoinNavidromeShareParser.hostOf(url))))
        }
        append(",\n")
        section("sharePages", sharePages) { (name, html) ->
            JsonObject(
                mapOf(
                    "name" to JsonPrimitive(name),
                    "html" to JsonPrimitive(html),
                    "info" to infoJson(YoinNavidromeSharePage.decode(html)),
                ),
            )
        }
        append("\n}\n")
    }

    private fun <T> StringBuilder.section(name: String, items: List<T>, vector: (T) -> JsonElement) {
        append("  \"").append(name).append("\": [\n")
        items.forEachIndexed { i, item ->
            append("    ").append(encode(vector(item))).append(if (i == items.lastIndex) "\n" else ",\n")
        }
        append("  ]")
    }

    private fun str(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull

    private fun linkJson(link: YoinNavidromeShareLink?): JsonElement = link?.let {
        JsonObject(
            mapOf(
                "shareId" to JsonPrimitive(it.shareId),
                "base" to JsonPrimitive(it.base),
                "pageUrl" to JsonPrimitive(it.pageUrl),
                "host" to JsonPrimitive(it.host),
                "streamUrl" to JsonPrimitive(it.streamUrl("TOKEN")),
                "coverUrl" to JsonPrimitive(it.coverUrl("TOKEN")),
                "downloadUrl" to JsonPrimitive(it.downloadUrl),
            ),
        )
    } ?: JsonNull

    private fun infoJson(info: YoinNavidromeShareInfo?): JsonElement = info?.let {
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(it.id),
                "description" to str(it.description),
                "title" to str(it.title),
                "imageUrl" to str(it.imageUrl),
                "downloadable" to JsonPrimitive(it.downloadable),
                "oneAlbum" to JsonPrimitive(it.oneAlbum),
                "tracks" to JsonArray(
                    it.tracks.map { t ->
                        JsonObject(
                            mapOf(
                                "token" to JsonPrimitive(t.token),
                                "title" to JsonPrimitive(t.title),
                                "artist" to JsonPrimitive(t.artist),
                                "album" to str(t.album),
                                "durationSec" to (t.durationSec?.let(::JsonPrimitive) ?: JsonNull),
                            ),
                        )
                    },
                ),
            ),
        )
    } ?: JsonNull

    private fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
