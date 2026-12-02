package com.gpo.yoin.shared.data.lyrics

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Writes and checks the instrumental-placeholder golden vectors
 * (shared/src/commonTest/resources/golden/instrumental-lyrics.json) that iOS (Swift through YoinShared) and
 * HarmonyOS (the Dart port in harmony/lib/nowplaying/lyrics_logic.dart) are tested against. Every answer is
 * what this Kotlin computes. Regenerate after an intentional change:
 * `YOIN_WRITE_INSTRUMENTAL_LYRICS_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*InstrumentalLyricsGoldenTest*'`.
 */
class InstrumentalLyricsGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinComputesEveryVector() {
        val json = InstrumentalLyricsGolden.render()
        val file = File(root(), InstrumentalLyricsGolden.FILE)
        if (System.getenv("YOIN_WRITE_INSTRUMENTAL_LYRICS_GOLDEN") == "1" || !file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
        assertEquals(file.readText(), json)
    }

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
}
