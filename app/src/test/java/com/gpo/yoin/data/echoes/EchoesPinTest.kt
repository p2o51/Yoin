package com.gpo.yoin.data.echoes

import com.gpo.yoin.shared.echoes.EchoDate
import com.gpo.yoin.shared.echoes.EchoListen
import com.gpo.yoin.shared.echoes.EchoRelease
import com.gpo.yoin.shared.echoes.EchoWriting
import com.gpo.yoin.shared.echoes.EchoesDay
import com.gpo.yoin.shared.echoes.EchoesHome
import com.gpo.yoin.shared.echoes.YoinEchoes
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Android answers the 回响 golden vectors (shared/src/commonTest/resources/golden/echoes.json), which iOS and a
 * HarmonyOS port are to be tested against: every scenario's day, read through the facade the app calls, and the
 * app's own date conversion (a timestamp becomes a date in the device's zone before any rule sees it).
 */
class EchoesPinTest {

    private val json = Json { ignoreUnknownKeys = true }

    private val golden = Json.parseToJsonElement(
        File(
            generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile },
            "shared/src/commonTest/resources/golden/echoes.json",
        ).readText(),
    ).jsonObject

    @Test
    fun should_answerEveryDayVector_when_readThroughTheApp() {
        golden.getValue("day").jsonArray.map { it.jsonObject }.forEach { v ->
            val expected = json.decodeFromJsonElement<EchoesDay>(v.getValue("day"))
            val actual = YoinEchoes.day(
                json.decodeFromJsonElement<EchoDate>(v.getValue("today")),
                json.decodeFromJsonElement<List<EchoWriting>>(v.getValue("writings")),
                json.decodeFromJsonElement<List<EchoRelease>>(v.getValue("releases")),
                json.decodeFromJsonElement<List<EchoListen>>(v.getValue("listens")),
            )
            assertEquals(v.getValue("name").toString(), expected, actual)
        }
    }

    @Test
    fun should_answerEveryHomeVector_when_readThroughTheApp() {
        golden.getValue("home").jsonArray.map { it.jsonObject }.forEach { v ->
            val expected = json.decodeFromJsonElement<EchoesHome>(v.getValue("home"))
            val day = YoinEchoes.day(
                json.decodeFromJsonElement<EchoDate>(v.getValue("today")),
                json.decodeFromJsonElement<List<EchoWriting>>(v.getValue("writings")),
                json.decodeFromJsonElement<List<EchoRelease>>(v.getValue("releases")),
                json.decodeFromJsonElement<List<EchoListen>>(v.getValue("listens")),
            )
            val actual = YoinEchoes.home(
                day,
                json.decodeFromJsonElement<Int>(v.getValue("maxCards")),
                json.decodeFromJsonElement<Int>(v.getValue("fallbackCount")),
            )
            assertEquals(v.getValue("name").toString(), expected, actual)
        }
    }

    @Test
    fun should_dateATimestampInTheDevicesZone_when_itIsNearMidnight() {
        val at = ZonedDateTime.of(2025, 10, 25, 0, 30, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()

        assertEquals(EchoDate(2025, 10, 25), at.toEchoDate(ZoneId.of("Asia/Shanghai")))
        assertEquals(EchoDate(2025, 10, 24), at.toEchoDate(ZoneId.of("Europe/London")))
    }

    @Test
    fun should_bookTheMidnightRunAMinutePastMidnight_when_scheduled() {
        val now = ZonedDateTime.of(2026, 10, 25, 23, 0, 0, 0, ZoneId.of("Asia/Shanghai"))

        assertEquals(61L, EchoesWork.untilNextDay(now).toMinutes())
    }
}
