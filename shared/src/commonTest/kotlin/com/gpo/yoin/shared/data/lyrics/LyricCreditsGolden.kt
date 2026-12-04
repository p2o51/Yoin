package com.gpo.yoin.shared.data.lyrics

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The lyric-credits golden vectors (shared/src/commonTest/resources/golden/lyric-credits.json): every
 * [LyricCreditsCorpus] lyric with the lines Kotlin leaves and the credits it takes, for HarmonyOS (the Dart port)
 * and iOS (Swift through YoinShared) to replay. [LyricCreditsCorpusTest] holds Kotlin to the hand marks.
 */
internal object LyricCreditsGolden {

    const val FILE = "shared/src/commonTest/resources/golden/lyric-credits.json"

    private const val ABOUT =
        "Golden vectors for the lyric credits extractor (com.gpo.yoin.shared.data.lyrics.LyricCreditsExtractor, " +
            "YOI-42): production credits written into lyrics go to About, sung lines stay. Generated from :shared " +
            "Kotlin by LyricCreditsGoldenTest (androidHostTest) from LyricCreditsCorpus; do not edit by hand. " +
            "lrc: the lyrics as the source sends them. lines: the non-blank lines left after the lyric parser and " +
            "the extractor. credits: the roles taken (role, names, headline as LyricCreditRole's Kotlin name or " +
            "null), in file order. notices: the copyright and licensing lines taken."

    fun render(): String = buildString {
        append("{\n")
        append("  \"about\": ").append(encode(JsonPrimitive(ABOUT))).append(",\n")
        append("  \"cases\": [\n")
        val cases = LyricCreditsCorpus.cases
        cases.forEachIndexed { i, case ->
            val parsed = LrcParser.parse(case.lrc)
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
                    "name" to JsonPrimitive(case.name),
                    "lrc" to JsonPrimitive(case.lrc),
                    "lines" to JsonArray(
                        parsed.lines.map { it.text.trim() }.filter(String::isNotEmpty).map(::JsonPrimitive),
                    ),
                    "credits" to JsonArray(credits),
                    "notices" to JsonArray(parsed.credits?.notices.orEmpty().map(::JsonPrimitive)),
                ),
            )
            append("    ").append(encode(vector)).append(if (i == cases.lastIndex) "\n" else ",\n")
        }
        append("  ]\n}\n")
    }

    private fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
