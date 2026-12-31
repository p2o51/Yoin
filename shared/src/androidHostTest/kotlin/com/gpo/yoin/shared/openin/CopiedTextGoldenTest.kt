package com.gpo.yoin.shared.openin

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Writes and checks the golden vectors of copied texts (shared/src/commonTest/resources/golden/copied-text.json) that
 * HarmonyOS's Dart ports are tested against (harmony/test/data/inbox/copied_text_golden_test.dart). Every answer is
 * what this Kotlin computes. Regenerate after an intentional change:
 * `YOIN_WRITE_COPIED_TEXT_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*CopiedTextGoldenTest*'`.
 */
class CopiedTextGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinComputesEveryVector() {
        val json = CopiedTextGolden.render()
        val file = File(root(), CopiedTextGolden.FILE)
        if (System.getenv("YOIN_WRITE_COPIED_TEXT_GOLDEN") == "1" || !file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
        assertEquals(file.readText(), json)
    }

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
}
