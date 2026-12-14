package com.gpo.yoin.shared.openin

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Writes and checks the music-link golden vectors (shared/src/commonTest/resources/golden/music-links.json) that
 * HarmonyOS's Dart port (harmony/lib/data/openin/music_link.dart) is tested against. Every answer is what this Kotlin
 * computes. Regenerate after an intentional change:
 * `YOIN_WRITE_MUSIC_LINKS_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*MusicLinksGoldenTest*'`.
 */
class MusicLinksGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinComputesEveryVector() {
        val json = MusicLinksGolden.render()
        val file = File(root(), MusicLinksGolden.FILE)
        if (System.getenv("YOIN_WRITE_MUSIC_LINKS_GOLDEN") == "1" || !file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
        assertEquals(file.readText(), json)
    }

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
}
