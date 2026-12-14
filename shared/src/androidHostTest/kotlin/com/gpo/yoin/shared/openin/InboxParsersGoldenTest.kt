package com.gpo.yoin.shared.openin

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Writes and checks the Inbox parser golden vectors (shared/src/commonTest/resources/golden/inbox-parsers.json) that
 * HarmonyOS's Dart ports (harmony/lib/data/inbox/text_song_list.dart, navidrome_share.dart) are tested against. Every
 * answer is what this Kotlin computes. Regenerate after an intentional change:
 * `YOIN_WRITE_INBOX_PARSERS_GOLDEN=1 ./gradlew :shared:testAndroidHostTest --tests '*InboxParsersGoldenTest*'`.
 */
class InboxParsersGoldenTest {

    @Test
    fun should_matchCheckedInGolden_when_kotlinComputesEveryVector() {
        val json = InboxParsersGolden.render()
        val file = File(root(), InboxParsersGolden.FILE)
        if (System.getenv("YOIN_WRITE_INBOX_PARSERS_GOLDEN") == "1" || !file.exists()) {
            file.parentFile?.mkdirs()
            file.writeText(json)
        }
        assertEquals(file.readText(), json)
    }

    private fun root(): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "shared").isDirectory && File(it, "settings.gradle.kts").isFile }
}
