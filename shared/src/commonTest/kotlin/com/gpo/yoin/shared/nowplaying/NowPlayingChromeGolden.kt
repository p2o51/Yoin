package com.gpo.yoin.shared.nowplaying

import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The golden vectors of Now Playing's chrome rules (shared/src/commonTest/resources/golden/now-playing-chrome.json).
 * Each vector is its inputs followed by what [NowPlayingChrome] answers ([outputs]); the file is written by
 * `NowPlayingChromeGoldenTest` (androidHostTest) and [replay] answers every vector again on the JVM and the iOS
 * simulator (through [NOW_PLAYING_CHROME_GOLDEN]). HarmonyOS's Dart port replays the same file.
 */
internal object NowPlayingChromeGolden {

    const val FILE = "shared/src/commonTest/resources/golden/now-playing-chrome.json"

    val sections: List<String> = listOf(
        "ratingLabelFits", "timeLabelsBeside", "tabsInTopBar", "isDenseTwoColumn", "singCapsuleWidth",
        "lyricsVisibleKeys", "lyricsKeyFit", "resolveDenseTwoColumn", "denseTopRow", "spineTwoLineRoom", "spineFit",
    )

    const val ABOUT = "Golden vectors for Now Playing's chrome rules (com.gpo.yoin.shared.nowplaying.NowPlayingChrome, " +
        "Android PRs #377 / #382 / #383, 2026-11-27): the rating number at rest, where the time labels sit, the tabs " +
        "in the top bar by height, the dense two-column form under 480 tall, the lyrics page's bottom row (keys, " +
        "widths, gaps, the Sing capsule), the dense left column and top row, and the spine's two lines. Generated " +
        "from :shared Kotlin by NowPlayingChromeGoldenTest (androidHostTest); do not edit by hand. Every vector is " +
        "its inputs followed by the answer. Lengths are dp / pt; a null maxWidth is unbounded (infinite). " +
        "Fractional numbers are 32-bit floats written rounded to 6 decimals: compare within 1e-3."

    // ── inputs ──────────────────────────────────────────────────────────────────────────────────────────

    private val bools = listOf(true, false)

    val inputs: Map<String, List<JsonObject>> = mapOf(
        "ratingLabelFits" to listOf(0f, 60f, 119.9f, 120f, 150f, 159f, 160f, 195.9f, 196f, 240f, 400f).flatMap { l ->
            bools.map { v -> obj("length" to num(l), "vertical" to JsonPrimitive(v)) }
        },
        "timeLabelsBeside" to bools.map { obj("twoColumns" to JsonPrimitive(it)) },
        "tabsInTopBar" to bools.map { obj("lyricOneLine" to JsonPrimitive(it)) },
        "isDenseTwoColumn" to listOf(320f, 360f, 393f, 412f, 479f, 479.9f, 480f, 600f, 852f, 1280f)
            .map { obj("windowHeight" to num(it)) },
        "singCapsuleWidth" to listOf(40f, 44f, 48f, 49.9f, 50f, 52f, 56f).map { obj("iconSize" to num(it)) },
        "lyricsVisibleKeys" to listOf(null, 600f, 400f, 345f, 320f, 280f, 260f, 240f, 230f, 220f, 200f, 180f, 160f,
            150f, 140f, 120f, 100f, 60f).flatMap { w ->
            listOf(52f, 48f, 40f).flatMap { icon ->
                bools.map { sing -> obj("maxWidth" to w.orNull(), "iconSize" to num(icon), "singSupported" to JsonPrimitive(sing)) }
            }
        },
        "lyricsKeyFit" to listOf(null, 600f, 345f, 320f, 300f, 280f, 260f, 240f, 220f, 200f, 160f, 120f).flatMap { w ->
            listOf(52f, 48f).flatMap { icon ->
                listOf(4, 3, 2, 0).flatMap { keys ->
                    listOf("none" to (false to false), "closed" to (true to false), "open" to (true to true)).map { (_, s) ->
                        obj(
                            "maxWidth" to w.orNull(),
                            "iconSize" to num(icon),
                            "keyCount" to JsonPrimitive(keys),
                            "singSupported" to JsonPrimitive(s.first),
                            "singExpanded" to JsonPrimitive(s.second),
                        )
                    }
                }
            }
        },
        "resolveDenseTwoColumn" to listOf(
            // rowWidth, height, controls, controlsAtEase
            listOf(851f, 377f, 150f, 92f), listOf(883f, 396f, 150f, 92f), listOf(819f, 361f, 150f, 92f),
            listOf(708f, 344f, 150f, 92f), listOf(536f, 304f, 150f, 92f), listOf(472f, 304f, 150f, 92f),
            listOf(1000f, 460f, 170f, 100f), listOf(700f, 200f, 150f, 92f), listOf(400f, 120f, 150f, 92f),
            listOf(300f, 300f, 150f, 92f), listOf(2000f, 470f, 150f, 92f),
        ).map { (w, h, c, e) ->
            obj("rowWidth" to num(w), "height" to num(h), "controls" to num(c), "controlsAtEase" to num(e))
        },
        "denseTopRow" to listOf(
            // width, back, tabs, icons
            listOf(500f, 44f, 220f, 88f), listOf(440f, 44f, 220f, 88f), listOf(420f, 44f, 220f, 88f),
            listOf(410f, 44f, 220f, 88f), listOf(360f, 44f, 220f, 88f), listOf(300f, 44f, 220f, 88f),
            listOf(240f, 44f, 220f, 88f), listOf(180f, 44f, 220f, 88f), listOf(560f, 44f, 260f, 132f),
            listOf(400f, 44f, 200f, 44f),
        ).map { (w, b, t, i) -> obj("width" to num(w), "back" to num(b), "tabs" to num(t), "icons" to num(i)) },
        "spineTwoLineRoom" to listOf(24f to 20f, 40f to 20f, 43.9f to 20f, 44f to 20f, 47f to 20f, 47f to 21.5f,
            60f to 24f).map { (t, l) -> obj("thickness" to num(t), "lineHeight" to num(l)) },
        "spineFit" to listOf(100f to 120f, 120f to 120f, 121f to 120f, 300f to 120f, 500f to 120f).flatMap { (one, usable) ->
            bools.flatMap { room ->
                bools.flatMap { two ->
                    bools.map { lov ->
                        obj(
                            "oneLineWidth" to num(one),
                            "usable" to num(usable),
                            "twoLineRoom" to JsonPrimitive(room),
                            "twoLinesFit" to JsonPrimitive(two),
                            "labelOverValueFits" to JsonPrimitive(lov),
                        )
                    }
                }
            }
        },
    )

    // ── outputs ─────────────────────────────────────────────────────────────────────────────────────────

    private val C = NowPlayingChrome

    fun constants(): JsonObject = obj(
        "ratingColumn" to num(C.RATING_COLUMN),
        "ratingLabelMinVertical" to num(C.RATING_LABEL_MIN_VERTICAL),
        "ratingLabelMinHorizontal" to num(C.RATING_LABEL_MIN_HORIZONTAL),
        "denseMaxHeight" to num(C.DENSE_MAX_HEIGHT),
        "lyricsKeyGap" to num(C.LYRICS_KEY_GAP),
        "lyricsKeyMinGap" to num(C.LYRICS_KEY_MIN_GAP),
        "lyricsKeyMinWidth" to num(C.LYRICS_KEY_MIN_WIDTH),
        "dualPaneRatingSide" to num(C.DUAL_PANE_RATING_SIDE),
        "denseTransportMin" to num(C.DENSE_TRANSPORT_MIN),
        "denseLeftMaxShare" to num(C.DENSE_LEFT_MAX_SHARE),
        "denseRightMin" to num(C.DENSE_RIGHT_MIN),
        "denseColumnGap" to num(C.DENSE_COLUMN_GAP),
        "denseCoverToControls" to num(C.DENSE_COVER_TO_CONTROLS),
        "denseTopRowHeight" to num(C.DENSE_TOP_ROW_HEIGHT),
        "denseTopRowGap" to num(C.DENSE_TOP_ROW_GAP),
        "denseLabelMinWidth" to num(C.DENSE_LABEL_MIN_WIDTH),
        "denseFramePadding" to num(C.DENSE_FRAME_PADDING),
        "denseFrameVertical" to num(C.DENSE_FRAME_VERTICAL),
        "denseRowGap" to num(C.DENSE_ROW_GAP),
        "denseControlSize" to num(C.DENSE_CONTROL_SIZE),
        "focusIdleMs" to JsonPrimitive(C.FOCUS_IDLE_MS),
        "spineTwoLineAir" to num(C.SPINE_TWO_LINE_AIR),
        "lyricsKeyOrder" to JsonArray(NowPlayingChrome.LyricsKey.entries.map { JsonPrimitive(it.name) }),
    )

    fun outputs(section: String, v: JsonObject): Map<String, JsonElement> = when (section) {
        "ratingLabelFits" -> mapOf("fits" to JsonPrimitive(C.ratingLabelFits(v.float("length"), v.bool("vertical"))))
        "timeLabelsBeside" -> mapOf("beside" to JsonPrimitive(C.timeLabelsBeside(v.bool("twoColumns"))))
        "tabsInTopBar" -> mapOf("inTopBar" to JsonPrimitive(C.tabsInTopBar(v.bool("lyricOneLine"))))
        "isDenseTwoColumn" -> mapOf("dense" to JsonPrimitive(C.isDenseTwoColumn(v.float("windowHeight"))))
        "singCapsuleWidth" -> mapOf("width" to num(C.singCapsuleWidth(v.float("iconSize"))))
        "lyricsVisibleKeys" -> mapOf(
            "keys" to JsonArray(
                C.lyricsVisibleKeys(v.width("maxWidth"), v.float("iconSize"), v.bool("singSupported"))
                    .map { JsonPrimitive(it.name) },
            ),
        )
        "lyricsKeyFit" -> {
            val fit = C.lyricsKeyFit(
                v.width("maxWidth"), v.float("iconSize"), v.int("keyCount"), v.bool("singSupported"), v.bool("singExpanded"),
            )
            mapOf("keyWidth" to num(fit.keyWidth), "gap" to num(fit.gap), "capsuleMax" to num(fit.capsuleMax))
        }
        "resolveDenseTwoColumn" -> {
            val d = C.resolveDenseTwoColumn(v.float("rowWidth"), v.float("height"), v.float("controls"), v.float("controlsAtEase"))
            mapOf(
                "leftWidth" to num(d.leftWidth),
                "restCover" to num(d.restCover),
                "focusCover" to num(d.focusCover),
                "easeCover" to num(d.easeCover),
            )
        }
        "denseTopRow" -> {
            val w = v.float("width")
            val b = v.float("back")
            val t = v.float("tabs")
            val i = v.float("icons")
            mapOf(
                "oneLine" to JsonPrimitive(C.denseTopRowOneLine(w, b, t, i)),
                "labelWidth" to (C.denseTopRowLabelWidth(w, b, t, i)?.let(::num) ?: JsonNull),
            )
        }
        "spineTwoLineRoom" -> mapOf("room" to JsonPrimitive(C.spineTwoLineRoom(v.float("thickness"), v.float("lineHeight"))))
        "spineFit" -> mapOf(
            "fit" to JsonPrimitive(
                C.spineFit(
                    v.float("oneLineWidth"), v.float("usable"), v.bool("twoLineRoom"), v.bool("twoLinesFit"),
                    v.bool("labelOverValueFits"),
                ).name,
            ),
        )
        else -> error("unknown section $section")
    }

    // ── file ────────────────────────────────────────────────────────────────────────────────────────────

    fun render(): String = buildString {
        append("{\n  \"about\": ").append(encode(JsonPrimitive(ABOUT)))
        append(",\n  \"constants\": ").append(encode(constants()))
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
        if (!same(root.getValue("constants"), constants())) mismatches += "constants differ"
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

    private fun same(a: JsonElement, b: JsonElement): Boolean = when {
        a is JsonObject && b is JsonObject -> a.keys == b.keys && a.keys.all { same(a.getValue(it), b.getValue(it)) }
        a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { same(a[it], b[it]) }
        a is JsonPrimitive && b is JsonPrimitive && !a.isString && !b.isString &&
            a.doubleOrNull != null && b.doubleOrNull != null -> abs(a.double - b.double) < 1e-3
        else -> a == b
    }

    // ── json helpers ────────────────────────────────────────────────────────────────────────────────────

    private fun num(value: Float): JsonElement = JsonPrimitive((value.toDouble() * 1e6).roundToLong() / 1e6)

    private fun Float?.orNull(): JsonElement = if (this == null) JsonNull else num(this)

    private fun obj(vararg entries: Pair<String, JsonElement>): JsonObject = JsonObject(linkedMapOf(*entries))

    private fun JsonObject.bool(key: String): Boolean = getValue(key).jsonPrimitive.boolean

    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.int

    private fun JsonObject.float(key: String): Float = getValue(key).jsonPrimitive.double.toFloat()

    /** A width; null is unbounded. */
    private fun JsonObject.width(key: String): Float =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.double?.toFloat() ?: Float.POSITIVE_INFINITY

    private fun encode(e: JsonElement): String = Json.encodeToString(JsonElement.serializer(), e)
}
