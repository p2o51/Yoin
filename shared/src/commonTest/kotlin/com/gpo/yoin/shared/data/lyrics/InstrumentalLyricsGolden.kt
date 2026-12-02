package com.gpo.yoin.shared.data.lyrics

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json

/**
 * The instrumental-placeholder golden vectors (shared/src/commonTest/resources/golden/instrumental-lyrics.json):
 * real shapes from NetEase, QQ and LRCLIB in Chinese, Japanese, Korean and English, each with the answer it must
 * get. [InstrumentalLyricsTest] holds Kotlin to [Case.placeholder] / [Phrase.phrase]; the file carries what
 * Kotlin computes, for iOS (Swift through YoinShared) and HarmonyOS (the Dart port) to replay.
 */
internal object InstrumentalLyricsGolden {

    const val FILE = "shared/src/commonTest/resources/golden/instrumental-lyrics.json"

    private const val ABOUT =
        "Golden vectors for the instrumental placeholder (com.gpo.yoin.shared.data.lyrics.InstrumentalLyrics, " +
            "owner 2026-12-01): lyrics that only say the song has no words are no lyrics. Generated from :shared " +
            "Kotlin by InstrumentalLyricsGoldenTest (androidHostTest); do not edit by hand. " +
            "lines: a song's lyric lines (timestamps and metadata tags already gone, credits still in) and " +
            "whether they are only a placeholder (InstrumentalLyrics.isPlaceholder). phrases: one line and " +
            "whether it is a placeholder phrase as a whole (InstrumentalLyrics.isPlaceholderPhrase). lrc: raw " +
            "LRC through the lyric parser and the credits extractor: the lines left (none for a placeholder) and " +
            "the credits taken (role, names, headline as LyricCreditRole's Kotlin name or null)."

    class Case(val name: String, val lines: List<String>, val placeholder: Boolean)
    class Phrase(val line: String, val phrase: Boolean)
    class Lrc(val name: String, val lrc: String, val lines: List<String>)

    val cases = listOf(
        // ── Placeholders ──
        Case(
            "NetEase, Ludovico Einaudi - Nuvole Bianche",
            listOf("作曲 : Ludovico Einaudi", "纯音乐，请欣赏"),
            placeholder = true,
        ),
        Case("QQ, any instrumental", listOf("此歌曲为没有填词的纯音乐，请您欣赏"), placeholder = true),
        Case(
            "QQ, title line first (Yiruma - River Flows in You)",
            listOf("River Flows in You - Yiruma (이루마)", "此歌曲为没有填词的纯音乐，请您欣赏"),
            placeholder = true,
        ),
        Case(
            "NetEase, Joe Hisaishi - Summer",
            listOf("作曲 : 久石譲", "编曲 : 久石譲", "纯音乐，请欣赏"),
            placeholder = true,
        ),
        Case(
            "Traditional Chinese, Ryuichi Sakamoto - Merry Christmas Mr. Lawrence",
            listOf("作曲：坂本龍一", "純音樂，請欣賞"),
            placeholder = true,
        ),
        Case("Bare 纯音乐", listOf("纯音乐"), placeholder = true),
        Case("暂无歌词", listOf("暂无歌词"), placeholder = true),
        Case("Credits only, 林海 - 琵琶语", listOf("作曲 : 林海"), placeholder = true),
        Case(
            "Credits only in English, Hans Zimmer - Time",
            listOf("Composer: Hans Zimmer", "Producer: Hans Zimmer"),
            placeholder = true,
        ),
        Case(
            "Credits and a notice only",
            listOf("作曲 : 久石譲", "版权所有 未经许可不得翻唱或使用"),
            placeholder = true,
        ),
        Case("English: Instrumental", listOf("Instrumental"), placeholder = true),
        Case("English: (Instrumental)", listOf("(Instrumental)"), placeholder = true),
        Case("English: ♪ Instrumental ♪", listOf("♪ Instrumental ♪"), placeholder = true),
        Case("English: This is an instrumental track", listOf("This is an instrumental track"), placeholder = true),
        Case(
            "Japanese: Yuki Kajiura, credit and インストゥルメンタル",
            listOf("作曲 : 梶浦由記", "インストゥルメンタル"),
            placeholder = true,
        ),
        Case("Japanese: 歌詞なし", listOf("歌詞なし"), placeholder = true),
        Case("Korean: 연주곡", listOf("연주곡"), placeholder = true),
        // ── Real lyrics: never dropped ──
        Case(
            "Credits over real lyrics (王菲 - 红豆)",
            listOf("作词 : 林夕", "作曲 : 柳重言", "还没好好的感受", "雪花绽放的气候"),
            placeholder = false,
        ),
        Case(
            "Japanese credits over real lyrics (米津玄師 - Lemon)",
            listOf("作詞：米津玄師", "作曲：米津玄師", "夢ならばどれほどよかったでしょう", "未だにあなたのことを夢にみる"),
            placeholder = false,
        ),
        Case(
            "An instrumental break between sung lines",
            listOf("Hello, it's me", "(Instrumental)", "I was wondering if after all these years"),
            placeholder = false,
        ),
        Case(
            "A sung line that names 纯音乐",
            listOf("你说这是一首纯音乐", "可我听见了你的声音"),
            placeholder = false,
        ),
        Case("Credit then one sung line", listOf("作曲 : 周杰伦", "窗外的麻雀在电线杆上多嘴"), placeholder = false),
        Case("Dialogue with colons", listOf("她说：别走", "我说：好"), placeholder = false),
        Case("One short sung line", listOf("La la la"), placeholder = false),
        Case("A sung line that starts with Instrumental", listOf("Instrumental, baby"), placeholder = false),
        Case("Only a title line", listOf("Nuvole Bianche - Ludovico Einaudi"), placeholder = false),
        Case("Only junk", listOf("♪", "..."), placeholder = false),
        Case("No lines", emptyList(), placeholder = false),
    )

    val phrases = listOf(
        Phrase("纯音乐，请欣赏", phrase = true),
        Phrase("此歌曲为没有填词的纯音乐，请您欣赏", phrase = true),
        Phrase("純音樂，請欣賞", phrase = true),
        Phrase("（纯音乐）", phrase = true),
        Phrase("纯音乐，暂无歌词", phrase = true),
        Phrase("暂时没有歌词", phrase = true),
        Phrase("Instrumental", phrase = true),
        Phrase("[INSTRUMENTAL]", phrase = true),
        Phrase("This song is instrumental.", phrase = true),
        Phrase("No lyrics available", phrase = true),
        Phrase("インストゥルメンタル", phrase = true),
        Phrase("この曲はインストです", phrase = true),
        Phrase("歌詞なし", phrase = true),
        Phrase("연주곡", phrase = true),
        Phrase("가사 없음", phrase = true),
        Phrase("Instrumental break", phrase = false),
        Phrase("Instrumentalist", phrase = false),
        Phrase("我爱纯音乐", phrase = false),
        Phrase("纯音乐爱好者", phrase = false),
        Phrase("作曲 : Ludovico Einaudi", phrase = false),
        Phrase("", phrase = false),
    )

    val lrcs = listOf(
        Lrc(
            "NetEase, Ludovico Einaudi - Nuvole Bianche",
            "[00:00.000] 作曲 : Ludovico Einaudi\n[99:00.00]纯音乐，请欣赏\n",
            lines = emptyList(),
        ),
        Lrc(
            "QQ, the one-line placeholder",
            "[ti:Summer]\n[ar:久石譲]\n[00:00.00]此歌曲为没有填词的纯音乐，请您欣赏\n",
            lines = emptyList(),
        ),
        Lrc(
            "Unsynced credits and placeholder",
            "作曲 : 梶浦由記\nインストゥルメンタル\n",
            lines = emptyList(),
        ),
        Lrc(
            "Credits over real lyrics stay as today",
            "[00:00.000] 作词 : 林夕\n[00:01.000] 作曲 : 柳重言\n[00:20.000]还没好好的感受\n[00:25.000]雪花绽放的气候\n",
            lines = listOf("还没好好的感受", "雪花绽放的气候"),
        ),
        Lrc(
            "A credit and one sung line stay (fewer than two would be left)",
            "[00:00.000] 作曲 : 周杰伦\n[00:20.000]窗外的麻雀在电线杆上多嘴\n",
            lines = listOf("作曲 : 周杰伦", "窗外的麻雀在电线杆上多嘴"),
        ),
    )

    fun render(): String = buildString {
        append("{\n")
        append("  \"about\": ").append(encode(JsonPrimitive(ABOUT))).append(",\n")
        append("  \"lines\": [\n")
        cases.forEachIndexed { i, case ->
            val vector = JsonObject(
                mapOf(
                    "name" to JsonPrimitive(case.name),
                    "lines" to JsonArray(case.lines.map(::JsonPrimitive)),
                    "placeholder" to JsonPrimitive(InstrumentalLyrics.isPlaceholder(case.lines)),
                ),
            )
            append("    ").append(encode(vector)).append(if (i == cases.lastIndex) "\n" else ",\n")
        }
        append("  ],\n  \"phrases\": [\n")
        phrases.forEachIndexed { i, phrase ->
            val vector = JsonObject(
                mapOf(
                    "line" to JsonPrimitive(phrase.line),
                    "phrase" to JsonPrimitive(InstrumentalLyrics.isPlaceholderPhrase(phrase.line)),
                ),
            )
            append("    ").append(encode(vector)).append(if (i == phrases.lastIndex) "\n" else ",\n")
        }
        append("  ],\n  \"lrc\": [\n")
        lrcs.forEachIndexed { i, lrc ->
            val parsed = LrcParser.parse(lrc.lrc)
            val credits = parsed.credits?.roles.orEmpty().map { credit ->
                JsonObject(
                    mapOf(
                        "role" to JsonPrimitive(credit.role),
                        "names" to JsonPrimitive(credit.names),
                        "headline" to (credit.headline?.name?.let(::JsonPrimitive) ?: JsonNull),
                    ),
                )
            }
            val vector = JsonObject(
                mapOf(
                    "name" to JsonPrimitive(lrc.name),
                    "lrc" to JsonPrimitive(lrc.lrc),
                    "lines" to JsonArray(parsed.lines.map { JsonPrimitive(it.text) }),
                    "credits" to JsonArray(credits),
                ),
            )
            append("    ").append(encode(vector)).append(if (i == lrcs.lastIndex) "\n" else ",\n")
        }
        append("  ]\n}\n")
    }

    private fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
