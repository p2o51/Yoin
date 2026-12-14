package com.gpo.yoin.data.lyrics

import com.gpo.yoin.data.model.Lyrics
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Replays the lyric-credits corpus (shared/src/commonTest/resources/golden/lyric-credits.json, YOI-42) through the
 * app's own parser: the app reads every lyric with [LrcParser], so it must leave the lines and take the credits
 * :shared does.
 */
class LyricCreditsGoldenTest {

    private val golden: JsonObject by lazy {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile }
        Json.parseToJsonElement(File(root, "shared/src/commonTest/resources/golden/lyric-credits.json").readText())
            .jsonObject
    }

    @Test
    fun should_leaveTheGoldenLinesAndCredits_when_eachCorpusLyricIsParsed() {
        val cases = golden.getValue("cases").jsonArray.map { it.jsonObject }
        assertTrue(cases.size >= 30)
        cases.forEach { case ->
            val name = case.getValue("name").jsonPrimitive.content
            val parsed = LrcParser.parse(case.getValue("lrc").jsonPrimitive.content)
            val lines = when (parsed) {
                is Lyrics.Synced -> parsed.lines.map { it.text }
                is Lyrics.Unsynced -> parsed.text.lines()
            }.map(String::trim).filter(String::isNotEmpty)
            assertEquals(name, case.getValue("lines").jsonArray.map { it.jsonPrimitive.content }, lines)

            val credits = case.getValue("credits").jsonArray.map { it.jsonObject }.map { c ->
                Triple(
                    c.getValue("role").jsonPrimitive.content,
                    c.getValue("names").jsonPrimitive.content,
                    c.getValue("headline").takeUnless { it is JsonNull }?.jsonPrimitive?.content,
                )
            }
            val roles = parsed.credits?.roles.orEmpty().map { Triple(it.role, it.names, it.headline?.name) }
            assertEquals(name, credits, roles)
            assertEquals(
                name,
                case.getValue("notices").jsonArray.map { it.jsonPrimitive.content },
                parsed.credits?.notices.orEmpty(),
            )
        }
    }
}
