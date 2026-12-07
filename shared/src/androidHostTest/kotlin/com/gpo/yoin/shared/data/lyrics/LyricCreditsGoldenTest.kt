package com.gpo.yoin.shared.data.lyrics

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Writes and checks the lyric-credits golden vectors (shared/src/commonTest/resources/golden/lyric-credits.json)
 * that HarmonyOS (the Dart port in harmony/lib/nowplaying/lyrics_logic.dart) and iOS are tested against. Every
 * answer is what this Kotlin computes. Regenerate after an intentional change:
 * `YOIN_WRITE_LYRIC_CREDITS_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*LyricCreditsGoldenTest*'`.
 */
class LyricCreditsGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinComputesEveryVector() {
        val json = LyricCreditsGolden.render()
        val file = File(root(), LyricCreditsGolden.FILE)
        if (System.getenv("YOIN_WRITE_LYRIC_CREDITS_GOLDEN") == "1" || !file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
        assertEquals(file.readText(), json)
    }

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
}
