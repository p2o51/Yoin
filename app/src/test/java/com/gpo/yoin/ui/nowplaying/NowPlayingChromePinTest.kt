package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.component.ratingLabelFits
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android answers Now Playing's chrome golden vectors (shared/src/commonTest/resources/golden/now-playing-chrome.json),
 * which iOS and HarmonyOS replay, through the app's own Dp paths: the rating number at rest, the Sing capsule, the
 * tabs in the top bar, the lyric keys' visibility and fit, the dense two-column left column and the spine's fit.
 * The same vectors passed against the app's own code before the rules moved to :shared (2026-11-29), so the file
 * is what Android's PRs #377 / #382 / #383 shipped.
 */
class NowPlayingChromePinTest {

    private val golden: JsonObject = Json.parseToJsonElement(
        File(
            generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile },
            "shared/src/commonTest/resources/golden/now-playing-chrome.json",
        ).readText(),
    ).jsonObject

    private fun section(name: String) = golden.getValue(name).jsonArray.map { it.jsonObject }

    private fun JsonObject.bool(key: String) = getValue(key).jsonPrimitive.boolean
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
    private fun JsonObject.dp(key: String): Dp = getValue(key).jsonPrimitive.double.toFloat().dp
    private fun JsonObject.width(key: String): Dp =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.double?.toFloat()?.dp ?: Dp.Infinity
    private fun JsonObject.num(key: String) = getValue(key).jsonPrimitive.double

    private fun near(expected: Double, actual: Dp, what: String) =
        assertTrue("$what: expected $expected but was ${actual.value}", abs(expected - actual.value) < 1e-3)

    @Test
    fun should_answerRatingLabelFits_when_pinnedToTheGolden() {
        section("ratingLabelFits").forEach { v ->
            assertEquals(v.toString(), v.bool("fits"), ratingLabelFits(v.dp("length"), v.bool("vertical")))
        }
    }

    @Test
    fun should_answerSingCapsuleAndTabs_when_pinnedToTheGolden() {
        section("singCapsuleWidth").forEach { v -> near(v.num("width"), singCapsuleWidth(v.dp("iconSize")), v.toString()) }
        section("tabsInTopBar").forEach { v ->
            assertEquals(v.toString(), v.bool("inTopBar"), nowPlayingTabsInTopBar(v.bool("lyricOneLine")))
        }
    }

    @Test
    fun should_answerLyricKeys_when_pinnedToTheGolden() {
        section("lyricsVisibleKeys").forEach { v ->
            val keys = lyricsVisibleKeys(v.width("maxWidth"), v.dp("iconSize"), v.bool("singSupported")).map { it.name }
            assertEquals(v.toString(), v.getValue("keys").jsonArray.map { it.jsonPrimitive.content }, keys)
        }
        section("lyricsKeyFit").forEach { v ->
            val fit = lyricsKeyFit(
                v.width("maxWidth"), v.dp("iconSize"), v.int("keyCount"), v.bool("singSupported"), v.bool("singExpanded"),
            )
            near(v.num("keyWidth"), fit.keyWidth, "keyWidth $v")
            near(v.num("gap"), fit.gap, "gap $v")
            near(v.num("capsuleMax"), fit.capsuleMax, "capsuleMax $v")
        }
    }

    @Test
    fun should_answerDenseTwoColumn_when_pinnedToTheGolden() {
        section("resolveDenseTwoColumn").forEach { v ->
            val d = resolveDenseTwoColumn(v.dp("rowWidth"), v.dp("height"), v.dp("controls"), v.dp("controlsAtEase"))
            near(v.num("leftWidth"), d.leftWidth, "leftWidth $v")
            near(v.num("restCover"), d.restCover, "restCover $v")
            near(v.num("focusCover"), d.focusCover, "focusCover $v")
            near(v.num("easeCover"), d.easeCover, "easeCover $v")
        }
    }

    @Test
    fun should_answerSpineFit_when_pinnedToTheGolden() {
        section("spineFit").forEach { v ->
            val fit = spineFit(
                oneLineWidth = v.num("oneLineWidth").toFloat(),
                usable = v.num("usable").toFloat(),
                twoLineRoom = v.bool("twoLineRoom"),
                twoLinesFit = v.bool("twoLinesFit"),
                labelOverValueFits = v.bool("labelOverValueFits"),
            )
            assertEquals(v.toString(), v.getValue("fit").jsonPrimitive.content, fit.name)
        }
    }
}
