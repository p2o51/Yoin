package com.gpo.yoin.shared.release

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The golden vectors of the explicit / clean twins ([ExplicitTwins]; shared/src/commonTest/resources/golden/
 * release-twins.json). Each vector is its inputs followed by what [YoinReleaseMarks] / [ExplicitTwins] answer
 * ([outputs]); `ReleaseTwinsGoldenTest` (androidHostTest) writes the file from [inputs], and [replay] answers every
 * vector again on the JVM and the iOS simulator (through [RELEASE_TWINS_GOLDEN]). iOS (Swift through YoinShared)
 * and HarmonyOS (the Dart port) replay the same file.
 */
internal object ReleaseTwinsGolden {

    const val FILE = "shared/src/commonTest/resources/golden/release-twins.json"

    val sections: List<String> = listOf("twinName", "twinDates", "areTwins", "collapse")

    const val ABOUT = "Golden vectors for the explicit / clean twins (com.gpo.yoin.shared.release.ExplicitTwins): " +
        "the name two editions are compared by, whether their release dates match (within 2 days when both give a " +
        "full day; used only when a track count is missing), whether two copies are one release's explicit and clean editions, " +
        "and which copies an artist's list keeps (the indices, in order). Generated from :shared Kotlin by " +
        "ReleaseTwinsGoldenTest (androidHostTest); do not edit by hand. Every vector is its inputs followed by the " +
        "answer. A copy is {name, artist, releaseDate, trackCount, durationSec, rating, kind} with null = unknown; " +
        "ratings and kinds are their Kotlin names. A collapse release is {copy, plays, rated}."

    // ── inputs ──────────────────────────────────────────────────────────────────────────────────────────

    private fun copy(
        name: String,
        rating: String?,
        date: String? = "2024-12-20",
        tracks: Int? = 15,
        artist: String? = "SZA",
        kind: String? = "Album",
        duration: Int? = null,
    ): JsonObject = obj(
        "name" to JsonPrimitive(name),
        "artist" to str(artist),
        "releaseDate" to str(date),
        "trackCount" to int(tracks),
        "durationSec" to int(duration),
        "rating" to str(rating),
        "kind" to str(kind),
    )

    private fun single(name: String, rating: String?, date: String? = "2024-10-11") =
        copy(name, rating, date = date, tracks = 1, kind = "Single")

    private fun release(copy: JsonObject, plays: Int = 0, rated: Boolean = false) =
        obj("copy" to copy, "plays" to JsonPrimitive(plays), "rated" to JsonPrimitive(rated))

    private const val E = "Explicit"
    private const val C = "Clean"

    val inputs: Map<String, List<JsonObject>> = mapOf(
        "twinName" to listOf(
            "SOS Deluxe: LANA", "girl, get up. - Single", "Section.80 - EP", "Ctrl (Clean)", "Ctrl [Explicit]",
            "Ctrl (Clean Version)", "Ctrl [Explicit Version]", "Ctrl (Edited)", "Ctrl (Edited Version) - Single",
            "  ＣＴＲＬ　(CLEAN) ", "Clean", "(Clean)", " - Single", "Single", "Live - EP - EP", "Ctrl (Clean) (Clean)",
            "Ctrl (Deluxe)", "Ctrl (Clean Bandit Remix)", "Ctrl(Clean)", "Ctrl – Single", "",
        ).map { obj("name" to JsonPrimitive(it)) },
        "twinDates" to listOf(
            "2025-12-30" to "2025-12-30", "2025-12-30" to "2025-12-29", "2024-01-26" to "2024-01-24",
            "2024-06-28" to "2024-06-25", "2025-12-31" to "2026-01-01", "2024-02-28" to "2024-03-01",
            "2023-02-28" to "2023-03-02", "2025-02-08" to "2024-12-20", "2025-12" to "2025-12-30",
            "2025-11" to "2025-12-01", "2025" to "2025-12-30", "2025-02-30" to "2025-03-01",
            "2025-12-30" to null, null to null, "0000" to null, " 2025-12-30 " to "2025-12-29",
            "2025-12-30T08:00:00Z" to "2025-12-29",
        ).map { (a, b) -> obj("a" to str(a), "b" to str(b)) },
        "areTwins" to listOf(
            // The owner's tablet, 11-27 (Apple Music, US catalogue): "girl, get up." explicit on 2025-12-30 and
            // clean on 2025-12-29 (ids 1865239526 / 1865289044).
            single("girl, get up. - Single", E, date = "2025-12-30") to single("girl, get up. - Single", C, date = "2025-12-29"),
            // "SOS Deluxe: LANA" (US catalogue): explicit 38 tracks (2024-12-20, 1786643044), explicit 42 tracks
            // (2024-12-20, 1794644675) and clean 42 tracks (2025-02-08, 1796270264). The 42-track pair is one
            // release however far apart its dates (coordinator 2026-11-30); the 38-track edition is another
            // tracklist.
            copy("SOS Deluxe: LANA", E, tracks = 38) to copy("SOS Deluxe: LANA", C, date = "2025-02-08", tracks = 42),
            copy("SOS Deluxe: LANA", E, tracks = 42) to copy("SOS Deluxe: LANA", C, date = "2025-02-08", tracks = 42),
            copy("SOS", E, date = "2022-12-09", tracks = 23) to copy("SOS", C, date = "2022-12-09", tracks = 23),
            // Equal track counts years apart (Drake's "So Far Gone": explicit 2009, clean 2019).
            copy("So Far Gone", E, date = "2009-02-13", tracks = 18, artist = "Drake") to
                copy("So Far Gone", C, date = "2019-02-14", tracks = 18, artist = "Drake"),
            single("girl, get up. - Single", E) to single("girl, get up. - Single", C),
            // Without a track count on both sides the dates decide: two days apart still pair (The Kid LAROI
            // "HEAVEN"), three don't.
            single("HEAVEN - Single", E, date = "2024-01-26") to
                copy("HEAVEN - Single", C, date = "2024-01-24", tracks = null, kind = "Single"),
            single("GIRLS - Single", E, date = "2024-06-28") to
                copy("GIRLS - Single", C, date = "2024-06-25", tracks = null, kind = "Single"),
            copy("SOS Deluxe: LANA", E, tracks = null) to copy("SOS Deluxe: LANA", C, date = "2025-02-08", tracks = 42),
            copy("SOS Deluxe: LANA", E, tracks = null) to copy("SOS Deluxe: LANA", C, date = null),
            copy("SOS Deluxe: LANA", E, date = "2024-12", tracks = null) to copy("SOS Deluxe: LANA", C, date = "2024-12-21"),
            // Either order.
            copy("SOS Deluxe: LANA", C) to copy("SOS Deluxe: LANA", E),
            // Not twins: the same rating, or one unknown.
            copy("SOS Deluxe: LANA", E) to copy("SOS Deluxe: LANA", E),
            copy("SOS Deluxe: LANA", C) to copy("SOS Deluxe: LANA", C),
            copy("SOS Deluxe: LANA", E) to copy("SOS Deluxe: LANA", null),
            copy("SOS Deluxe: LANA", null) to copy("SOS Deluxe: LANA", null),
            // Not twins: another release (name, day, length of the tracklist, kind, artist).
            copy("SOS", E, date = "2022-12-09", tracks = 23) to copy("SOS Deluxe: LANA", C),
            copy("SOS Deluxe: LANA", E, tracks = null) to copy("SOS Deluxe: LANA", C, date = "2024-12-23"),
            copy("SOS Deluxe: LANA", E) to copy("SOS Deluxe: LANA", C, tracks = 14),
            single("Saturn", E) to copy("Saturn", C, date = "2024-10-11", tracks = 1, kind = "EP"),
            copy("Greatest Hits", E, artist = "SZA") to copy("Greatest Hits", C, artist = "Queen"),
            // Equal track counts: the dates aren't compared, even when one is missing.
            copy("SOS Deluxe: LANA", E) to copy("SOS Deluxe: LANA", C, date = null),
            // What only one side knows doesn't count; a year matches its day.
            copy("SOS Deluxe: LANA", E) to copy("SOS Deluxe: LANA", C, tracks = null, artist = null, kind = null),
            copy("Ctrl", E, date = "2017") to copy("Ctrl", C, date = "2017-06-09"),
            copy("Ctrl", E, date = null) to copy("Ctrl", C, date = null),
            // The length is not compared (a clean edit may run shorter).
            copy("Ctrl", E, duration = 2_940) to copy("Ctrl", C, duration = 2_921),
            // Names: case, width, dashes, Apple's kind suffix and the edition's own bracket don't count.
            copy("Ctrl", E) to copy("Ctrl (Clean)", C),
            copy("Ctrl [Explicit]", E) to copy("Ctrl (Clean Version)", C),
            single("Good Days - Single", E) to single("GOOD DAYS (Edited) – Single", C),
            single("Good Days - Single", E) to copy("Good Days", C, date = "2024-10-11", tracks = 1, kind = null),
            copy("ＣＴＲＬ", E) to copy("ctrl", C),
            // Brackets that name more than the edition do count.
            copy("Ctrl", E) to copy("Ctrl (Deluxe)", C),
            copy("Ctrl", E) to copy("Ctrl (Clean Bandit Remix)", C),
            copy("", E) to copy("", C),
            copy("   ", E) to copy("   ", C),
        ).map { (a, b) -> obj("a" to a, "b" to b) },
        "collapse" to collapseInputs(),
    )

    private fun collapseInputs(): List<JsonObject> {
        val lanaE = copy("SOS Deluxe: LANA", E)
        val lanaC = copy("SOS Deluxe: LANA", C)
        val girlE = single("girl, get up. - Single", E)
        val girlC = single("girl, get up. - Single", C)
        val saturn = single("Saturn - Single", E, date = "2024-09-27")
        val sos = copy("SOS", E, date = "2022-12-09", tracks = 23)
        val ctrl = copy("Ctrl", null, date = "2017-06-09", tracks = 14)
        val girlRealE = single("girl, get up. - Single", E, date = "2025-12-30")
        val girlRealC = single("girl, get up. - Single", C, date = "2025-12-29")
        val ptCruiser = single("PT Cruiser - Single", E, date = "2025-10-15")
        val lanaC42 = copy("SOS Deluxe: LANA", C, date = "2025-02-08", tracks = 42)
        val lanaE38 = copy("SOS Deluxe: LANA", E, date = "2024-12-20", tracks = 38)
        val lanaE42 = copy("SOS Deluxe: LANA", E, date = "2024-12-20", tracks = 42)
        val boyInRed = single("BOY IN RED - Single", E, date = "2026-04-30")
        val saturnReal = copy("Saturn - Single", null, date = "2024-02-22", tracks = 5, kind = "Single")
        val amLive = copy("Apple Music Live: SZA", E, date = "2024-01-31", tracks = 20)
        val cases: List<Pair<List<JsonObject>, Boolean>> = listOf(
            emptyList<JsonObject>() to false,
            listOf(release(sos), release(ctrl)) to false,
            // A pair: the explicit one unless the user wants clean; it stays in its own place.
            listOf(release(lanaE), release(lanaC)) to false,
            listOf(release(lanaC), release(lanaE)) to false,
            listOf(release(lanaE), release(lanaC)) to true,
            listOf(release(lanaC), release(lanaE)) to true,
            // Played beats the preference; rated beats played.
            listOf(release(lanaE), release(lanaC, plays = 3)) to false,
            listOf(release(lanaE, plays = 1), release(lanaC, plays = 3)) to false,
            listOf(release(lanaE, rated = true), release(lanaC, plays = 9)) to false,
            listOf(release(lanaE, plays = 2, rated = true), release(lanaC, plays = 5, rated = true)) to false,
            listOf(release(lanaE, plays = 4), release(lanaC, plays = 4)) to true,
            // The owner's list: two pairs among other releases.
            listOf(
                release(lanaE), release(lanaC), release(girlE), release(girlC, plays = 2), release(saturn), release(sos),
            ) to false,
            // Twins apart in the list: the kept one stays where it stands.
            listOf(release(lanaC, plays = 1), release(saturn), release(lanaE)) to false,
            listOf(release(lanaE), release(saturn), release(lanaC)) to true,
            // A third copy has no partner left and stays.
            listOf(release(lanaE), release(lanaC), release(lanaE)) to false,
            listOf(release(lanaE), release(lanaE), release(lanaC)) to false,
            // The owner's SZA page, newest first: the two "girl, get up." copies a day apart with "PT Cruiser" and
            // the clean "SOS Deluxe: LANA" between them; the LANA editions stay two rows.
            listOf(
                release(girlRealE), release(ptCruiser), release(lanaC42), release(girlRealC), release(lanaE38),
            ) to false,
            listOf(
                release(girlRealE), release(ptCruiser), release(lanaC42), release(girlRealC, plays = 1), release(lanaE38),
            ) to false,
            // The three LANA editions: the explicit 42 and the clean 42 are one row (the explicit one, in its own
            // place); the explicit 38 stays.
            listOf(release(lanaC42), release(lanaE38), release(lanaE42)) to false,
            listOf(release(lanaC42), release(lanaE38), release(lanaE42)) to true,
            listOf(
                release(girlRealE), release(ptCruiser), release(lanaC42), release(girlRealC), release(lanaE38),
                release(lanaE42),
            ) to false,
            // The owner's SZA page sorted newest first by date (tablet 11-30): the kept explicit 42-track LANA
            // (2024-12-20) lands under 2024 beside the 38-track one, not in the clean copy's 2025 slot; the list
            // stays in date order.
            listOf(
                release(boyInRed), release(girlRealE), release(girlRealC), release(ptCruiser), release(lanaC42),
                release(lanaE42), release(lanaE38), release(saturnReal), release(amLive),
            ) to false,
            listOf(
                release(boyInRed), release(girlRealE), release(girlRealC, plays = 2), release(ptCruiser),
                release(lanaC42), release(lanaE42), release(lanaE38), release(saturnReal), release(amLive),
            ) to false,
            listOf(
                release(boyInRed), release(girlRealE), release(girlRealC), release(ptCruiser), release(lanaC42),
                release(lanaE42), release(lanaE38), release(saturnReal), release(amLive),
            ) to true,
            // Unknown ratings never pair.
            listOf(release(copy("Ctrl", null)), release(copy("Ctrl", C))) to false,
        )
        return cases.map { (releases, preferClean) ->
            obj("releases" to JsonArray(releases), "preferClean" to JsonPrimitive(preferClean))
        }
    }

    // ── outputs ─────────────────────────────────────────────────────────────────────────────────────────

    fun outputs(section: String, v: JsonObject): JsonObject = when (section) {
        "twinName" -> obj("twinName" to JsonPrimitive(ExplicitTwins.twinName(v.string("name")!!)))
        "twinDates" -> {
            val same = ExplicitTwins.twinDates(v.string("a"), v.string("b"))
            check(same == ExplicitTwins.twinDates(v.string("b"), v.string("a"))) { "twinDates is not symmetric for $v" }
            obj("match" to JsonPrimitive(same))
        }
        "areTwins" -> {
            val a = albumCopy(v.getValue("a").jsonObject)
            val b = albumCopy(v.getValue("b").jsonObject)
            val twins = YoinReleaseMarks.explicitTwins(a, b)
            check(twins == ExplicitTwins.areTwins(b, a)) { "areTwins is not symmetric for $v" }
            obj("twins" to JsonPrimitive(twins))
        }
        "collapse" -> {
            val releases = v.getValue("releases").jsonArray.map { r ->
                val o = r.jsonObject
                TwinCandidate(
                    albumCopy(o.getValue("copy").jsonObject),
                    o.getValue("plays").jsonPrimitive.int,
                    o.getValue("rated").jsonPrimitive.boolean,
                )
            }
            val kept = YoinReleaseMarks.collapseExplicitTwins(releases, v.getValue("preferClean").jsonPrimitive.boolean)
            check(kept.zipWithNext().all { (x, y) -> x < y }) { "collapse must keep list order for $v" }
            obj("kept" to JsonArray(kept.map(::JsonPrimitive)))
        }
        else -> error("unknown section $section")
    }

    private fun albumCopy(o: JsonObject) = AlbumCopy(
        name = o.string("name")!!,
        artist = o.string("artist"),
        releaseDate = o.string("releaseDate"),
        trackCount = o.intOrNull("trackCount"),
        durationSec = o.intOrNull("durationSec"),
        rating = ContentRating.fromStorage(o.string("rating")),
        kind = YoinReleaseMarks.releaseTypeFromStorage(o.string("kind")),
    )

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
                    if (vector[key] != actual) mismatches += "$section[$i] $key: expected ${vector[key]} but was $actual"
                }
            }
        }
        return mismatches
    }

    // ── json helpers ────────────────────────────────────────────────────────────────────────────────────

    private fun str(value: String?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

    private fun int(value: Int?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

    private fun obj(vararg entries: Pair<String, JsonElement>): JsonObject = JsonObject(linkedMapOf(*entries))

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.intOrNull(key: String): Int? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
