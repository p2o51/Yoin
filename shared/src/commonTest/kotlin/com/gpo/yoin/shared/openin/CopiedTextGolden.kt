package com.gpo.yoin.shared.openin

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The golden vectors of texts copied in another app (YOI-244, shared/src/commonTest/resources/golden/copied-text.json):
 * what this Kotlin answers for each, for ports that can't call :shared (HarmonyOS's Dart, lib/data/inbox/
 * copied_text.dart, answer_text.dart and text_song_list.dart) to replay. Every song and name is invented.
 */
internal object CopiedTextGolden {

    const val FILE = "shared/src/commonTest/resources/golden/copied-text.json"

    private const val ABOUT =
        "Golden vectors for texts copied in another app (YoinCopiedTextReader, YoinTextSongListParser with its rules, " +
            "YoinAnswerText). Generated from :shared Kotlin by CopiedTextGoldenTest (androidHostTest); do not edit by hand. " +
            "texts: read (kind, name, links, songs that stand beside them) and split by every rule (title, markedLines, " +
            "isList, lines as [text, song]). joined: join over two lines by every rule. " +
            "lines: line by every rule. A song is [title, artist, line, ambiguous] or null."

    private const val ALBUM = "https://open.spotify.com/album/1a2B3c4D5e6F7g8H9i0JkL?si=abc"
    private const val TRACK = "https://open.spotify.com/intl-ja/track/7k8L9m0N1o2P3q4R5s6T7u"

    val texts = listOf(
        "手書きのリストから読み取ったテキストは以下の通りです。\n\n1. HARBOUR / 白瀬ナギ\n2. 夜の庭/遠野リツ\n３．水玉のワルツ／The Paper Lamps\n" +
            "4. Re - Birth / mono tide\n5. 1/2の月 / 白瀬ナギ\n\n必要であれば、Spotifyのプレイリスト用に整えることもできます。",
        "Here is the text from the image:\n\n## Late Night Drive\n\n*   **Paper Moonrise** – Nagi Shirase\n*   **Glass Harbour** by *The Paper Lamps* (2019)\n" +
            "*   **99 Umbrellas** (Mono Tide)\n*   [Slow Tram](https://example.com/x) - Otto Vale: a dreamy tune about the last tram home\n" +
            "*   `Citron` - Otto Vale [3]\n\nLet me know if you'd like me to turn this into a playlist!",
        "图片里的手写歌单识别结果如下：\n1、海边的旧电台 - 林小舟\n2、《雨停之前》 - 陈默然\n3、纸飞机航线（Live） - 林小舟\n共识别到 3 首歌，如果你需要，我可以帮你整理成表格。",
        "以下のリストです。\n| No. | アーティスト | 曲名 | 年 |\n|:---|:---|:---|---:|\n| 1 | 白瀬ナギ | **夜の庭** | 2019 |\n| 2 | The Paper Lamps | Glass Harbour | 2021 |",
        "Song | Artist\n--- | ---\nGlass Harbour | The Paper Lamps\nCitron | Otto Vale",
        "#\tSong\tArtist\n1\tGlass Harbour\tThe Paper Lamps\n2\tCitron\tOtto Vale",
        "1\tGlass Harbour\tThe Paper Lamps\t3:12\n2\tCitron\tOtto Vale\t4:01",
        "曲名：夜の庭　アーティスト：白瀬ナギ\n曲名：水玉のワルツ　アーティスト：遠野リツ",
        "1. **Glass Harbour**\n   - Artist: The Paper Lamps\n   - Album: Tidewater\n   - Released: 2021\n2. **Citron**\n   - Artist: Otto Vale\n   - Album: Peel",
        "歌单：雨夜\n歌名：海边的旧电台\n歌手：林小舟\n\n歌名：雨停之前\n歌手：陈默然",
        "アーティスト / 曲名\n白瀬ナギ / 夜の庭\n遠野リツ / 水玉のワルツ",
        "（曲名 / アーティスト名）\n1. 夜の庭 / 白瀬ナギ\n2. 夜の庭 / 遠野リツ\n3. 夜の庭 / 林小舟",
        "1. Glass Harbour\nThe Paper Lamps\n2. Citron\nOtto Vale\n3. 夜の庭\n白瀬ナギ",
        "**1. Glass Harbour**\nThe Paper Lamps\nA tender song about ships.\n\n**2. Citron**\nOtto Vale\nBright and sour.\n\n**3. Slow Tram**\nMono Tide\nThe last tram home.",
        "* **Glass Harbour**\n    * The Paper Lamps\n* **Citron**\n    * Otto Vale",
        "手書きのメモから読み取ったテキストは以下の通りで\nす。\n1. 夜の庭 / 白瀬ナギ\n2 .水玉のワルツ/99匹の羊\n3. Hey!? / k-27",
        "Title, Artist\nGlass Harbour, The Paper Lamps\nCitron, Otto Vale",
        "1. Glass Harbour /\nThe Paper Lamps\n2. 夜の庭\n/ 白瀬ナギ",
        "以下の通りです。 1. Glass Harbour / The Paper Lamps 2. 夜の庭/白瀬ナギ 3. Citron / Otto Vale",
        "① 夜の庭 / 白瀬ナギ\n② Citron / Otto Vale",
        "第1位：夜の庭 / 白瀬ナギ\n第2位「水玉のワルツ」遠野リツ",
        "1曲目 夜の庭\n2曲目 水玉のワルツ\n3曲目 Citron",
        "1. 99 Umbrellas - Mono Tide\n2. 7 Bridges - Otto Vale",
        "AI による概要\n**Side A**\n1. 夜の庭\n2. Citron\n**Side B**\n3. 水玉のワルツ\n4. Let Me Know\nもっと見る",
        "1. 夜の庭　白瀬ナギ\n2. Glass Harbour　The Paper Lamps",
        "Rain - AB/CD\nN/A",
        "1. 白瀬ナギ / 夜の庭\n2. The Paper Lamps / Glass Harbour",
        "夜の庭\nCitron\nGlass Harbour",
        ALBUM,
        "Listen to Tidewater by The Paper Lamps on Spotify! $ALBUM",
        "Tidewater\nThe Paper Lamps\n$ALBUM",
        "夜の庭 - 白瀬ナギ\n$TRACK",
        "$ALBUM\n$TRACK\n$ALBUM&x=1",
        "1. 夜の庭 - 白瀬ナギ $TRACK\n2. Citron - Otto Vale\n3. Glass Harbour - The Paper Lamps\n$ALBUM",
        "https://www.example.com/watch?v=1",
        "Example.com/watch",
        "example.com",
        "The page www.example.com/watch says a great many things about this and that band, and none of them is a song title at all",
        " 夜の庭 \n",
        "夜の庭 - 白瀬ナギ",
        "Glass Harbour\nThe Paper Lamps",
        "Here is the text from the image:\n\"Glass Harbour\"",
        "  \n ",
        "🎵🎵",
        "この画像には手書きの文字は見当たりませんでした。別の画像をお試しください。",
        "I couldn't find any handwritten text in this image. Would you like to try another one?",
        "- \"Glass Harbour\" by The Paper Lamps\n- \"Citron\" by Otto Vale",
        "> 1. __Glass Harbour__ — _The Paper Lamps_\n> 2. ~~Citron~~ \\*Live\\* — Otto Vale",
        "Track 1: Glass Harbour - The Paper Lamps\nTrack 2: Citron - Otto Vale\nNo. 3: Slow Tram - Mono Tide",
        "Here are the songs I found:\r\n\r\n1) Glass Harbour – The Paper Lamps – a slow song from 2019 about ships\r\n2) Citron – Otto Vale (2020)",
        "Mono Tide - Slow Tram\nMono Tide - Low Water\nMono Tide - Pier 9",
        "雨夜歌单\n海边的旧电台/林小舟\n雨停之前/陈默然\n纸飞机航线/林小舟",
        "🎧 Night list 🎧\n🎵 夜の庭 ♪ 白瀬ナギ\n🎵 Citron ♪ Otto Vale",
    )

    val pairs = listOf(
        "1. 夜の庭" to "白瀬ナギ",
        "Glass" to "Harbour / The Paper Lamps",
        "🎵" to "Citron",
        "Slow Tram" to "2.",
    )

    val lines = listOf(
        "3) 夜の庭/白瀬ナギ",
        "Title: Citron, Artist: Otto Vale",
        "**Glass Harbour** The Paper Lamps",
        "The Paper Lamps - Glass Harbour",
        "Glass Harbour\"",
        "Let me know if you'd like more songs.",
        "🎵",
    )

    fun render(): String = buildString {
        append("{\n")
        append("  \"about\": ").append(encode(JsonPrimitive(ABOUT))).append(",\n")
        section("texts", texts, ::textJson)
        append(",\n")
        section("joined", pairs) { (first, second) ->
            obj("first" to JsonPrimitive(first), "second" to JsonPrimitive(second), "rules" to rules { songJson(YoinCopiedTextReader.join(first, second, it)) })
        }
        append(",\n")
        section("lines", lines) { line ->
            obj("input" to JsonPrimitive(line), "rules" to rules { songJson(YoinCopiedTextReader.line(line, it)) })
        }
        append("\n}\n")
    }

    private fun textJson(text: String): JsonElement {
        val read = YoinCopiedTextReader.read(text)
        return obj(
            "input" to JsonPrimitive(text),
            "kind" to JsonPrimitive(read.kind.name),
            "name" to JsonArray(read.name.map(::JsonPrimitive)),
            "songs" to JsonPrimitive(read.list.songs.size),
            "links" to JsonArray(
                read.links.map {
                    obj("url" to JsonPrimitive(it.url), "host" to JsonPrimitive(it.host), "key" to JsonPrimitive(it.key), "isSong" to JsonPrimitive(it.isSong))
                },
            ),
            "rules" to rules { rule ->
                val list = YoinCopiedTextReader.split(text, rule)
                check(list.lines.mapNotNull { it.song } == list.songs)
                obj(
                    "title" to str(list.title),
                    "markedLines" to JsonPrimitive(list.markedLines),
                    "isList" to JsonPrimitive(list.isList),
                    "lines" to JsonArray(list.lines.map { l -> JsonArray(listOf(JsonPrimitive(l.text), songJson(l.song))) }),
                )
            },
        )
    }

    private fun rules(answer: (YoinTextSongRule) -> JsonElement): JsonElement =
        JsonObject(YoinTextSongRule.entries.associate { it.name to answer(it) })

    private fun songJson(song: YoinTextSong?): JsonElement = song?.let {
        JsonArray(listOf(JsonPrimitive(it.title), str(it.artist), JsonPrimitive(it.line), JsonPrimitive(it.ambiguous)))
    } ?: JsonNull

    private fun obj(vararg fields: Pair<String, JsonElement>) = JsonObject(mapOf(*fields))

    private fun str(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull

    private fun <T> StringBuilder.section(name: String, items: List<T>, vector: (T) -> JsonElement) {
        append("  \"").append(name).append("\": [\n")
        items.forEachIndexed { i, item -> append("    ").append(encode(vector(item))).append(if (i == items.lastIndex) "\n" else ",\n") }
        append("  ]")
    }

    private fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
