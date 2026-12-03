package com.gpo.yoin.shared.echoes

import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The golden vectors of 回响 / Echoes (shared/src/commonTest/resources/golden/echoes.json). Each vector is its
 * inputs followed by what [YoinEchoes] answers for them ([outputs]); the file is written by `EchoesGoldenTest`
 * (androidHostTest) from [inputs], and [replay] reads every vector back and answers it again, on the JVM and on
 * the iOS simulator (through [ECHOES_GOLDEN], the file as a Kotlin string). A port (HarmonyOS) does what
 * [outputs] does, section by section.
 */
internal object EchoesGolden {

    const val FILE = "shared/src/commonTest/resources/golden/echoes.json"

    val sections: List<String> = listOf(
        "isLeapYear", "observedOn", "onThisDay", "queryDays", "anniversaryYears", "daysBetween", "day", "upcoming",
        "home",
    )

    const val ABOUT = "Golden vectors for 回响 / Echoes (com.gpo.yoin.shared.echoes, Android first 2026-11-29): " +
        "on this month-day, what was written in every past year, the library's albums released on this day (an " +
        "anniversary every year) and, for a past year with nothing written, what was played that day. Dates are " +
        "local calendar dates (the platform turns each timestamp into one in the device's time zone). February " +
        "29 echoes on February 29 in a leap year and on February 28 in a common year. Generated from :shared " +
        "Kotlin through YoinEchoes by EchoesGoldenTest (androidHostTest); do not edit by hand. Every vector is " +
        "its inputs followed by the answer; objects are the Kotlin classes' JSON (kotlinx.serialization, " +
        "defaults and nulls written). Scores are 32-bit floats: compare within 1e-4. home (owner 2026-11-30): " +
        "Home's layout for the day from YoinEchoes.day's answer, the big-card cap and how many Rediscover picks " +
        "the platform has: notes and reviews with words are big cards, the rest is the row, an empty day falls " +
        "back to Rediscover's picks or hides."

    private val json = Json {
        encodeDefaults = true
        explicitNulls = true
    }

    // ── inputs ──────────────────────────────────────────────────────────────────────────────────────────

    private fun d(y: Int, m: Int, day: Int) = EchoDate(y, m, day)

    private fun writing(
        id: String,
        kind: EchoWritingKind,
        on: EchoDate,
        at: Long,
        album: String? = null,
        artist: String? = null,
        song: String? = null,
        track: String? = null,
        text: String? = null,
        score: Float? = null,
        positionMs: Long? = null,
    ) = EchoWriting(
        id = id,
        kind = kind,
        date = on,
        at = at,
        albumKey = album?.let { "p1|spotify|$it" },
        albumName = album,
        artist = artist,
        coverKey = album?.let { "url:https://img.example/$it.jpg" },
        songKey = song?.let { "p1|spotify|$it" },
        trackTitle = track,
        text = text,
        score = score,
        positionMs = positionMs,
    )

    private fun release(album: String, artist: String, on: EchoDate, profile: String = "p1") =
        EchoRelease("$profile|spotify|$album", album, artist, "url:https://img.example/$album.jpg", on)

    private fun listen(album: String, artist: String, on: EchoDate, plays: Int, lastAt: Long) =
        EchoListen(on, "p1|subsonic|$album", album, artist, null, plays, lastAt)

    private class Scenario(
        val name: String,
        val today: EchoDate,
        val writings: List<EchoWriting> = emptyList(),
        val releases: List<EchoRelease> = emptyList(),
        val listens: List<EchoListen> = emptyList(),
    )

    // The proposal's mock day (2026-10-25), with the edges around it.
    private val mock = Scenario(
        name = "mock day: notes in two years, a listened year, anniversaries every year",
        today = d(2026, 10, 25),
        writings = listOf(
            writing("song-note:1", EchoWritingKind.SongNote, d(2025, 10, 25), 1_761_380_000_000, "Charm", "Clairo", song = "slow-dance", track = "Slow Dance", text = "Slow Dance 副歌那段贝斯像在慢慢走路。", positionMs = 153_000),
            writing("track-rating:1", EchoWritingKind.TrackRating, d(2025, 10, 25), 1_761_390_000_000, "Charm", "Clairo", song = "slow-dance", track = "Slow Dance", score = 9.0f),
            writing("review:1", EchoWritingKind.Review, d(2024, 10, 25), 1_729_850_000_000, "Titanic Rising", "Weyes Blood", text = "一张关于末日的专辑，却温柔得像一场很长的拥抱。"),
            writing("album-rating:1", EchoWritingKind.AlbumRating, d(2024, 10, 25), 1_729_860_000_000, "Titanic Rising", "Weyes Blood", score = 8.6f),
            writing("album-note:1", EchoWritingKind.AlbumNote, d(2024, 10, 25), 1_729_870_000_000, "Blonde", "Frank Ocean", text = "夜里开车听。"),
            writing("track-rating:2", EchoWritingKind.TrackRating, d(2024, 10, 25), 1_729_880_000_000, "Blonde", "Frank Ocean", song = "nights", track = "Nights", score = 9.5f),
            writing("song-note:today", EchoWritingKind.SongNote, d(2026, 10, 25), 1_793_000_000_000, "Charm", "Clairo", song = "juna", track = "Juna", text = "今天写的不算回响。"),
            writing("song-note:eve", EchoWritingKind.SongNote, d(2025, 10, 24), 1_761_300_000_000, "Charm", "Clairo", song = "juna", track = "Juna", text = "前一天。"),
        ),
        releases = listOf(
            release("The Great Impersonator", "Halsey", d(2024, 10, 25)),
            release("夏/狂熱", "Fever", d(2016, 10, 25)),
            release("Annie", "Annie", d(2004, 10, 25)),
            release("The Great Impersonator", "Halsey", d(2024, 10, 25), profile = "p2"),
            release("Brand New", "Someone", d(2026, 10, 25)),
            release("Twenty", "Band", d(2006, 10, 25)),
            release("Tomorrow", "Band", d(2010, 10, 26)),
        ),
        listens = listOf(
            listen("Heaven or Las Vegas", "Cocteau Twins", d(2023, 10, 25), 12, 1_698_240_000_000),
            listen("Treasure", "Cocteau Twins", d(2023, 10, 25), 3, 1_698_250_000_000),
            listen("Blonde", "Frank Ocean", d(2024, 10, 25), 20, 1_729_880_000_000),
            listen("Skipped", "Nobody", d(2022, 10, 25), 0, 1_666_700_000_000),
        ),
    )

    private val leapInputs = Scenario(
        name = "",
        today = d(2027, 2, 28),
        writings = listOf(
            writing("album-note:leap", EchoWritingKind.AlbumNote, d(2024, 2, 29), 1_709_200_000_000, "Leap", "Day", text = "闰日写的。"),
            writing("album-note:28", EchoWritingKind.AlbumNote, d(2025, 2, 28), 1_740_700_000_000, "Plain", "Day", text = "二月二十八。"),
            writing("album-note:mar1", EchoWritingKind.AlbumNote, d(2025, 3, 1), 1_740_800_000_000, "March", "Day", text = "三月一日。"),
        ),
        releases = listOf(
            release("Leap Release", "Artist", d(2000, 2, 29)),
            release("Feb 28 Release", "Artist", d(2001, 2, 28)),
        ),
        listens = listOf(listen("Leap Listen", "Artist", d(2020, 2, 29), 4, 1_582_990_000_000)),
    )

    private fun leap(name: String, today: EchoDate) =
        Scenario(name, today, leapInputs.writings, leapInputs.releases, leapInputs.listens)

    private val scenarios = listOf(
        mock,
        leap("Feb 28 in a common year: Feb 29 dates echo too", d(2027, 2, 28)),
        leap("Feb 29 in a leap year: only Feb 29 dates", d(2028, 2, 29)),
        leap("Feb 28 in a leap year: only Feb 28 dates", d(2028, 2, 28)),
        leap("Mar 1 in a common year: Feb 29 is not carried forward", d(2027, 3, 1)),
        Scenario(
            name = "five writing years and three anniversaries: two years, an anniversary, then in turn",
            today = d(2026, 6, 1),
            writings = (1..5).map { ago ->
                writing("album-note:$ago", EchoWritingKind.AlbumNote, d(2026 - ago, 6, 1), 1_000L * ago, "Album $ago", "Artist", text = "第 $ago 年。")
            },
            releases = listOf(
                release("Seven", "A", d(2019, 6, 1)),
                release("Fifteen", "B", d(2011, 6, 1)),
                release("Thirty", "C", d(1996, 6, 1)),
            ),
        ),
        Scenario(
            name = "only listened days",
            today = d(2026, 3, 14),
            listens = listOf(
                listen("Tie Later", "A", d(2025, 3, 14), 5, 2_000),
                listen("Tie Earlier", "B", d(2025, 3, 14), 5, 1_000),
                listen("Older", "C", d(2021, 3, 14), 1, 500),
            ),
        ),
        Scenario(
            name = "a day with nothing: the next anniversary (soonest, then the roundest)",
            today = d(2026, 11, 29),
            releases = listOf(
                release("Seven Years", "A", d(2019, 12, 3)),
                release("Ten Years", "B", d(2016, 12, 3)),
                release("Later", "C", d(2010, 12, 25)),
                release("This Year", "D", d(2026, 12, 1)),
                release("Future", "E", d(2027, 1, 1)),
            ),
        ),
        Scenario(name = "an empty library: nothing, nothing ahead", today = d(2026, 11, 29)),
        Scenario(
            name = "a review and an album note on one album the same day: the score goes to the review",
            today = d(2026, 5, 5),
            writings = listOf(
                writing("album-note:x", EchoWritingKind.AlbumNote, d(2022, 5, 5), 3_000, "X", "Y", text = "笔记。"),
                writing("review:x", EchoWritingKind.Review, d(2022, 5, 5), 1_000, "X", "Y", text = "乐评。"),
                writing("album-rating:x", EchoWritingKind.AlbumRating, d(2022, 5, 5), 2_000, "X", "Y", score = 7.5f),
                writing("album-rating:z", EchoWritingKind.AlbumRating, d(2022, 5, 5), 4_000, "Z", "Y", score = 6.0f),
                writing("song-note:nomatch", EchoWritingKind.SongNote, d(2022, 5, 5), 5_000, null, null, song = "s1", track = "Song", text = "专辑不知道。"),
                writing("track-rating:other", EchoWritingKind.TrackRating, d(2022, 5, 5), 6_000, null, null, song = "s2", track = "Other", score = 8.0f),
            ),
        ),
    )

    private val upcomingCases = listOf(
        d(2027, 1, 1) to listOf(release("New Year's Eve", "A", d(2026, 12, 31)), release("Jan 2", "B", d(2020, 1, 2))),
        d(2027, 2, 27) to listOf(release("Leap", "A", d(2000, 2, 29))),
        d(2028, 2, 28) to listOf(release("Leap", "A", d(2000, 2, 29))),
        d(2028, 2, 29) to listOf(release("Leap", "A", d(2000, 2, 29))),
        d(2026, 11, 29) to listOf(release("Today Only", "A", d(2025, 11, 29))),
        d(2026, 11, 29) to listOf(release("Dupe", "A", d(2025, 12, 1)), release("dupe ", "a", d(2015, 12, 1))),
        d(2026, 11, 29) to emptyList(),
    )

    private class HomeCase(val name: String, val scenario: Scenario, val maxCards: Int, val fallbackCount: Int)

    private val scoresOnly = Scenario(
        name = "",
        today = d(2026, 7, 7),
        writings = listOf(
            writing("album-rating:s", EchoWritingKind.AlbumRating, d(2024, 7, 7), 1_000, "Scored", "A", score = 7.0f),
            writing("track-rating:s", EchoWritingKind.TrackRating, d(2023, 7, 7), 2_000, "Scored", "A", song = "t", track = "Track", score = 9.0f),
            writing("album-note:blank", EchoWritingKind.AlbumNote, d(2022, 7, 7), 3_000, "Blank", "B", text = "   "),
        ),
        releases = listOf(release("Ten", "C", d(2016, 7, 7))),
    )

    private val twoAnniversaries = Scenario(
        name = "",
        today = d(2026, 12, 2),
        releases = listOf(
            release("Tigermouth", "Kelli Ali", d(2002, 12, 2)),
            release("MONTAGE (Remastered)", "YEN TOWN BAND", d(2015, 12, 2)),
        ),
    )

    private val fiveAnniversaries = Scenario(
        name = "",
        today = d(2026, 12, 2),
        releases = listOf(
            release("Album 25", "Artist A", d(2001, 12, 2)),
            release("Album 20", "Artist B", d(2006, 12, 2)),
            release("Album 15", "Artist C", d(2011, 12, 2)),
            release("Album 10", "Artist D", d(2016, 12, 2)),
            release("Album 3", "Artist E", d(2023, 12, 2)),
        ),
    )

    private val homeCases = listOf(
        HomeCase("mock day: three written echoes are the cards, the rest the row", mock, YoinEchoes.HOME_MAX_CARDS, 3),
        HomeCase("five writing years past a cap of 3: the other two join the row", scenarios[5], 3, 0),
        HomeCase("only listened days (<=3): promoted to big-card carousel with no row", scenarios[6], YoinEchoes.HOME_MAX_CARDS, 4),
        HomeCase("scores and a blank note (4 picks): top 3 promoted to cards, 1 in row", scoresOnly, YoinEchoes.HOME_MAX_CARDS, 2),
        HomeCase("two anniversaries only: big-card carousel with no row", twoAnniversaries, YoinEchoes.HOME_MAX_CARDS, 2),
        HomeCase("five anniversaries only: top 3 big cards, remaining 2 in row", fiveAnniversaries, YoinEchoes.HOME_MAX_CARDS, 2),
        HomeCase("nothing on this day, Rediscover has picks: the fallback", scenarios[7], YoinEchoes.HOME_MAX_CARDS, 4),
        HomeCase("nothing on this day and no Rediscover picks: hidden", scenarios[8], YoinEchoes.HOME_MAX_CARDS, 0),
        HomeCase("a cap of 0: every pick in the row", mock, 0, 0),
    )

    val inputs: Map<String, List<JsonObject>> = mapOf(
        "isLeapYear" to listOf(1900, 2000, 2023, 2024, 2100, 2400, 2028).map { obj("year" to JsonPrimitive(it)) },
        "observedOn" to listOf(
            Triple(2, 29, 2027), Triple(2, 29, 2028), Triple(2, 28, 2027), Triple(12, 31, 2026), Triple(1, 1, 2026),
        ).map { (m, day, y) -> obj("month" to JsonPrimitive(m), "day" to JsonPrimitive(day), "year" to JsonPrimitive(y)) },
        "onThisDay" to listOf(
            d(2025, 10, 25) to d(2026, 10, 25),
            d(2026, 10, 25) to d(2026, 10, 25),
            d(2027, 10, 25) to d(2026, 10, 25),
            d(2025, 10, 24) to d(2026, 10, 25),
            d(2024, 2, 29) to d(2027, 2, 28),
            d(2024, 2, 29) to d(2028, 2, 28),
            d(2024, 2, 29) to d(2028, 2, 29),
            d(2025, 2, 28) to d(2028, 2, 29),
            d(2024, 2, 29) to d(2027, 3, 1),
            d(1999, 12, 31) to d(2026, 12, 31),
        ).map { (date, today) -> obj("date" to json.encodeToJsonElement(date), "today" to json.encodeToJsonElement(today)) },
        "queryDays" to listOf(d(2027, 2, 28), d(2028, 2, 28), d(2028, 2, 29), d(2026, 10, 25), d(2100, 2, 28))
            .map { obj("today" to json.encodeToJsonElement(it)) },
        "anniversaryYears" to listOf(
            d(2024, 10, 25) to d(2026, 10, 25),
            d(2000, 2, 29) to d(2027, 2, 28),
            d(2026, 1, 1) to d(2026, 1, 1),
        ).map { (released, today) -> obj("released" to json.encodeToJsonElement(released), "today" to json.encodeToJsonElement(today)) },
        "daysBetween" to listOf(
            d(2026, 11, 29) to d(2026, 12, 3),
            d(2026, 12, 31) to d(2027, 1, 1),
            d(2027, 2, 28) to d(2027, 3, 1),
            d(2028, 2, 28) to d(2028, 3, 1),
            d(2026, 1, 1) to d(2025, 1, 1),
            d(1970, 1, 1) to d(2000, 3, 1),
        ).map { (from, to) -> obj("from" to json.encodeToJsonElement(from), "to" to json.encodeToJsonElement(to)) },
        "day" to scenarios.map { s ->
            obj(
                "name" to JsonPrimitive(s.name),
                "today" to json.encodeToJsonElement(s.today),
                "writings" to json.encodeToJsonElement(s.writings),
                "releases" to json.encodeToJsonElement(s.releases),
                "listens" to json.encodeToJsonElement(s.listens),
            )
        },
        "upcoming" to upcomingCases.map { (today, releases) ->
            obj("today" to json.encodeToJsonElement(today), "releases" to json.encodeToJsonElement(releases))
        },
        "home" to homeCases.map { c ->
            obj(
                "name" to JsonPrimitive(c.name),
                "today" to json.encodeToJsonElement(c.scenario.today),
                "writings" to json.encodeToJsonElement(c.scenario.writings),
                "releases" to json.encodeToJsonElement(c.scenario.releases),
                "listens" to json.encodeToJsonElement(c.scenario.listens),
                "maxCards" to JsonPrimitive(c.maxCards),
                "fallbackCount" to JsonPrimitive(c.fallbackCount),
            )
        },
    )

    // ── outputs ─────────────────────────────────────────────────────────────────────────────────────────

    private fun JsonObject.date(key: String): EchoDate = json.decodeFromJsonElement(getValue(key))

    fun outputs(section: String, v: JsonObject): JsonObject = when (section) {
        "isLeapYear" -> obj("leap" to JsonPrimitive(YoinEchoes.isLeapYear(v.getValue("year").jsonPrimitive.int)))
        "observedOn" -> obj(
            "observed" to json.encodeToJsonElement(
                YoinEchoes.observedOn(
                    v.getValue("month").jsonPrimitive.int,
                    v.getValue("day").jsonPrimitive.int,
                    v.getValue("year").jsonPrimitive.int,
                ),
            ),
        )
        "onThisDay" -> obj("echoes" to JsonPrimitive(YoinEchoes.onThisDay(v.date("date"), v.date("today"))))
        "queryDays" -> obj("days" to json.encodeToJsonElement(YoinEchoes.queryDays(v.date("today"))))
        "anniversaryYears" -> obj("years" to JsonPrimitive(YoinEchoes.anniversaryYears(v.date("released"), v.date("today"))))
        "daysBetween" -> obj("days" to JsonPrimitive(YoinEchoes.daysBetween(v.date("from"), v.date("to"))))
        "day" -> obj(
            "day" to json.encodeToJsonElement(
                YoinEchoes.day(
                    v.date("today"),
                    json.decodeFromJsonElement(v.getValue("writings")),
                    json.decodeFromJsonElement(v.getValue("releases")),
                    json.decodeFromJsonElement(v.getValue("listens")),
                ),
            ),
        )
        "upcoming" -> obj(
            "upcoming" to (
                YoinEchoes.upcoming(v.date("today"), json.decodeFromJsonElement(v.getValue("releases")))
                    ?.let { json.encodeToJsonElement(it) } ?: JsonNull
                ),
        )
        "home" -> obj(
            "home" to json.encodeToJsonElement(
                YoinEchoes.home(
                    YoinEchoes.day(
                        v.date("today"),
                        json.decodeFromJsonElement(v.getValue("writings")),
                        json.decodeFromJsonElement(v.getValue("releases")),
                        json.decodeFromJsonElement(v.getValue("listens")),
                    ),
                    v.getValue("maxCards").jsonPrimitive.int,
                    v.getValue("fallbackCount").jsonPrimitive.int,
                ),
            ),
        )
        else -> error("unknown section $section")
    }

    fun render(): String = buildString {
        append("{\n")
        append("  \"about\": ").append(encode(JsonPrimitive(ABOUT)))
        sections.forEach { section ->
            val inputs = inputs.getValue(section)
            append(",\n  \"").append(section).append("\": [\n")
            inputs.forEachIndexed { i, input ->
                append("    ").append(encode(JsonObject(input + outputs(section, input))))
                append(if (i == inputs.lastIndex) "\n" else ",\n")
            }
            append("  ]")
        }
        append("\n}\n")
    }

    /** Every vector of [text] answered again; one line per vector whose answer differs. */
    fun replay(text: String): List<String> {
        val root = Json.parseToJsonElement(text).jsonObject
        val mismatches = mutableListOf<String>()
        sections.forEach { section ->
            val vectors = root[section]?.jsonArray ?: return@forEach run { mismatches += "missing section $section" }
            vectors.forEachIndexed { i, element ->
                val vector = element.jsonObject
                outputs(section, vector).forEach { (key, actual) ->
                    if (!same(vector.getValue(key), actual)) {
                        mismatches += "$section[$i] $key: expected ${vector[key]} but was $actual"
                    }
                }
            }
        }
        return mismatches
    }

    /** Equal JSON, numbers within 1e-4 (scores are floats; Kotlin/Native prints them its own way). */
    private fun same(a: JsonElement, b: JsonElement): Boolean = when {
        a is JsonObject && b is JsonObject -> a.keys == b.keys && a.keys.all { same(a.getValue(it), b.getValue(it)) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { same(a[it], b[it]) }
        a is JsonPrimitive && b is JsonPrimitive && !a.isString && !b.isString &&
            a.doubleOrNull != null && b.doubleOrNull != null -> abs(a.double - b.double) < 1e-4
        else -> a == b
    }

    private fun obj(vararg entries: Pair<String, JsonElement>): JsonObject = JsonObject(linkedMapOf(*entries))

    private fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
