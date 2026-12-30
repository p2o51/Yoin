package com.gpo.yoin.shared.ondevice

import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The bench of the greetings' special days (YOI-227), off unless asked for:
 * `./gradlew :shared:jvmTest --tests '*HomeGreetingDaysReport*' -Pyoin.greetingDays=$PWD/build/greeting-days` writes
 * `prompts.json`, `swift scripts/greeting-days.swift prompts.json answers.json 5` asks this Mac's Apple Intelligence,
 * and the first command once more writes `answers.md`: every raw line, and whether Yoin would show it. The artists are
 * well-known ones, nobody's library.
 */
class HomeGreetingDaysReport {

    @Test
    fun report() {
        val directory = System.getProperty("greeting.days")?.let(::File) ?: return
        directory.mkdirs()
        val cases = prompts()
        File(directory, "prompts.json").writeText(cases.toString())
        // Any other prompts file (an older version's words) is checked by today's rules too.
        directory.listFiles { file -> file.name.startsWith("answers") && file.extension == "json" }?.forEach { file ->
            File(directory, file.nameWithoutExtension + ".md").writeText(table(Json.parseToJsonElement(file.readText()).jsonArray))
        }
    }

    private fun prompts(): JsonArray = buildJsonArray {
        for (date in DATES) for ((lang, cues) in CUES) for (noCues in listOf(false, true)) {
            val dated = dated(date, lang, noCues)
            add(
                buildJsonObject {
                    put("date", date)
                    put("lang", lang)
                    put("noCues", noCues)
                    put("instructions", HomeGreetingPrompt.systemInstruction(cues.hasAny() && !noCues, lang))
                    put("prompt", HomeGreetingPrompt.userPrompt(dated, lang))
                },
            )
        }
    }

    private fun dated(date: String, lang: String, noCues: Boolean): HomeGreetingPrompt.SlotCues =
        (if (noCues) HomeGreetingPrompt.SlotCues() else CUES.getValue(lang))
            .on(HomeGreetingCalendar.on(LocalDate.parse(date).toEpochDay(), lang, "Asia/Tokyo"))

    private fun table(answers: JsonArray): String = buildString {
        append("| Day | UI | Cues | # | Morning | Afternoon | Evening | Passed |\n|---|---|---|---|---|---|---|---|\n")
        val passed = LinkedHashMap<String, Pair<Int, Int>>()
        for (answer in answers.map { it.jsonObject }) {
            val date = answer.text("date")!!
            val lang = answer.text("lang")!!
            val noCues = answer.getValue("noCues").jsonPrimitive.content == "true"
            val cues = dated(date, lang, noCues)
            val raw = listOf("morning", "afternoon", "evening").map { answer.text(it) }
            val kept = HomeGreetingSlot.entries.map { slot ->
                HomeGreetingPrompt.passed(raw.mapIndexed { i, line -> line.takeIf { i == slot.ordinal } }, lang, cues) == 1
            }
            val name = cues.day?.occasion?.id ?: LocalDate.parse(date).dayOfWeek.name.lowercase()
            append("| $date $name | $lang | ${if (noCues) "none" else "three"} | ${answer.text("run")} | ")
            append(raw.zip(kept) { line, ok -> if (ok) line else "~~${line ?: answer.text("error")}~~" }.joinToString(" | "))
            append(" | ${kept.count { it }} |\n")
            val key = "$date $name $lang"
            val (good, all) = passed[key] ?: (0 to 0)
            passed[key] = good + kept.count { it } to all + kept.size
        }
        append("\n| Day | Lines passed |\n|---|---|\n")
        passed.forEach { (key, count) -> append("| $key | ${count.first} of ${count.second} |\n") }
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private companion object {
        /** New Year's, the lunar one, Mid-Autumn, Christmas; a plain Monday, Wednesday, Friday, Sunday, Tuesday; spring. */
        val DATES = listOf(
            "2026-12-31", "2027-01-01", "2027-02-05", "2027-02-06", "2027-09-15", "2026-12-25",
            "2027-01-11", "2027-01-13", "2027-01-15", "2027-01-17", "2027-01-12", "2027-03-02",
        )
        val CUES = mapOf(
            "zh" to cues("孙燕姿" to "风筝"),
            "en" to cues("Sade" to "Love Deluxe"),
        )

        fun cues(afternoon: Pair<String, String>) = HomeGreetingPrompt.SlotCues(
            HomeGreetingPrompt.RecentPlay("Daft Punk", "Discovery"),
            HomeGreetingPrompt.RecentPlay(afternoon.first, afternoon.second),
            HomeGreetingPrompt.RecentPlay("Björk", "Homogenic"),
        )
    }
}
