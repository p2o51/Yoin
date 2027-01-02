package com.gpo.yoin.shared.data.lyrics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A manual search tells a source that couldn't be asked from one that has nothing. */
class LyricsSearchOfflineTest {

    private val web = FakeWeb()
    private val registry = LyricsRegistry.withEngine(web.engine)

    private suspend fun section(name: String) = registry.search("Coldplay Yellow").single { it.providerName == name }

    @Test
    fun should_reportAnError_when_netEaseAndLrclibCannotBeReached() = runTest {
        web.on("/") { FakeReply.Disconnect }

        listOf("netease", "lrclib").forEach { name ->
            val failed = section(name)
            assertNotNull(failed.errorMessage, "$name was not asked")
            assertTrue(failed.candidates.isEmpty())
        }

        // Back online with nothing to find: an answer, no error.
        web.reset()
        web.onExact("/music.163.com/api/cloudsearch/pc") { ok("""{"result":{"songs":[]},"code":200}""") }
        web.onExact("/lrclib.net/api/search") { ok("[]") }
        assertNull(section("netease").errorMessage)
        assertNull(section("lrclib").errorMessage)
    }

    /** A Wi-Fi's sign-in page answers 200 too. */
    @Test
    fun should_reportAnError_when_netEaseAndLrclibTimeOutOrAnswerSomethingElse() = runTest {
        for (reply in listOf(FakeReply.TimeOut, ok("<html>Sign in</html>"))) {
            web.on("/") { reply }

            val sections = registry.search("Coldplay Yellow")

            sections.forEach { assertNotNull(it.errorMessage, "${it.providerName}: $reply") }
        }
    }

    @Test
    fun should_keepTheOtherSourcesHits_when_oneAnswersWithAnHttpError() = runTest {
        web.onExact("/music.163.com/api/cloudsearch/pc") { status(503) }
        web.onExact("/lrclib.net/api/search") { ok("""[{"id":7,"trackName":"Yellow","artistName":"Coldplay"}]""") }

        val sections = registry.search("Coldplay Yellow").associateBy { it.providerName }

        assertNotNull(sections.getValue("netease").errorMessage)
        assertNull(sections.getValue("lrclib").errorMessage)
        assertEquals(listOf("7"), sections.getValue("lrclib").candidates.map { it.songId })
    }
}
