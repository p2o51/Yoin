package com.gpo.yoin.shared.inbox.image

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Checks the golden vectors of the names read in a picture (shared/src/commonTest/resources/golden/inbox-names.json)
 * that HarmonyOS's Dart port is tested against (harmony/test/data/inbox/image/inbox_names_golden_test.dart). The file
 * holds the pictures too: to add one, add its lines (and what a model said) there, then
 * `YOIN_WRITE_INBOX_NAMES_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*InboxNamesGoldenTest*'`.
 */
class InboxNamesGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinReadsEveryPicture() {
        val file = File(root(), "shared/src/commonTest/resources/golden/inbox-names.json")
        val golden = Json.parseToJsonElement(file.readText()).jsonObject
        val pictures = golden.getValue("pictures").jsonArray.joinToString(",\n") { answered(it.jsonObject).toString() }
        val json = "{\n\"about\": ${golden.getValue("about")},\n\"pictures\": [\n$pictures\n]\n}\n"
        if (System.getenv("YOIN_WRITE_INBOX_NAMES_GOLDEN") == "1") file.writeText(json)
        assertEquals(file.readText(), json)
    }

    private fun answered(picture: JsonObject): JsonObject {
        val read = OcrText(
            picture.getValue("lines").jsonArray.map { line ->
                val at = line.jsonArray.drop(1).map { it.jsonPrimitive.int }
                OcrLine(line.jsonArray[0].jsonPrimitive.content, at[0], at[1], at[2], at[3])
            },
        )
        val names = picture["names"]?.jsonArray?.map { name ->
            val (title, artist, album) = name.jsonArray.map { it.jsonPrimitive.contentOrNull }
            AiSongName(title!!, artist, album)
        }
        return JsonObject(
            buildMap {
                listOf("lines", "names", "plain").forEach { key -> picture[key]?.let { put(key, it) } }
                put("model", JsonPrimitive(SongNamePrompt.layout(read.forNames())))
                put("rules", songs(RuleSongExtractor.extract(read)))
                if (names != null) {
                    put(
                        "songs",
                        songs(if ("plain" in picture) SongNamePrompt.candidates(read, names) else SongNamePrompt.candidates(read.forNames(), names, read)),
                    )
                }
            },
        )
    }

    private fun songs(found: List<SongCandidate>): JsonElement = JsonArray(
        found.map {
            val marks = listOfNotNull("swappable".takeIf { _ -> it.swappable }, "doubtful".takeIf { _ -> it.doubtful }, "shared".takeIf { _ -> it.sharesTitle }, "weak".takeIf { _ -> it.weak })
            JsonArray(
                listOf(
                    JsonPrimitive(it.title),
                    it.artist?.let(::JsonPrimitive) ?: JsonNull,
                    it.album?.let(::JsonPrimitive) ?: JsonNull,
                    JsonPrimitive(it.rule.name.lowercase()),
                    JsonArray(it.lines.map(::JsonPrimitive)),
                    JsonPrimitive(marks.joinToString(" ")),
                ),
            )
        },
    )

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
}
