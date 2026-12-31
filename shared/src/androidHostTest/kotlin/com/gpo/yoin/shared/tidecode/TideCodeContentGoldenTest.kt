package com.gpo.yoin.shared.tidecode

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Writes and checks the golden vectors of a tide code's ID (shared/src/commonTest/resources/golden/tide-code-content.json).
 * Codes are printed on pictures people keep: a change here breaks every card already shared, so it is regenerated only
 * for added vectors: `YOIN_WRITE_TIDE_CODE_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*TideCodeContentGoldenTest*'`.
 */
class TideCodeContentGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinComputesEveryVector() {
        val json = TideCodeContentGolden.render()
        val file = File(root(), TideCodeContentGolden.FILE)
        if (System.getenv("YOIN_WRITE_TIDE_CODE_GOLDEN") == "1") file.writeText(json)
        assertEquals(file.readText(), json)
        TideCodeContentGolden.known.forEach { assertEquals(it, TideCodeContent.read(it.id)) }
        TideCodeContentGolden.unknown.forEach { assertNull(TideCodeContent.read(it), "$it") }
    }

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
}
