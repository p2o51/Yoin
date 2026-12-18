package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import java.io.File
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The text recognizers on a fresh install (YOI-97 tablet test): optional Play services modules fetched on first use,
 * one after another. A read uses whichever are here; with none it waits, not fails; the watch asks for them up front
 * and lets what waited be read as they arrive.
 */
class TextModelsTest {

    private val chineseLine = OcrLine("下班路上随机到米津玄師的歌", 40, 100, 1000, 140)
    private val japaneseLine = OcrLine("さよーならまたいつか！", 40, 100, 1000, 140)
    private val koreanLine = OcrLine("밤편지", 40, 300, 400, 340)

    private fun lines(script: OcrScript): List<OcrLine> = when (script) {
        OcrScript.Chinese -> listOf(chineseLine)
        OcrScript.Japanese -> listOf(japaneseLine)
        OcrScript.Korean -> listOf(koreanLine)
    }

    // ---- A read with what is here ----

    @Test
    fun should_readWithEveryRecognizer_when_allAreHere() = runTest {
        val read = readWithReady(OcrScript.entries.toSet()) { lines(it) }

        assertFalse(read.partial)
        // The kana reading wins over the Chinese one in the same place; the Korean line is its own.
        assertEquals(listOf("さよーならまたいつか！", "밤편지"), read.text.lines.map { it.text })
    }

    @Test
    fun should_readWithTheOnesHere_when_someAreStillDownloading() = runTest {
        val asked = mutableListOf<OcrScript>()
        val read = readWithReady(setOf(OcrScript.Chinese)) { asked += it; lines(it) }

        assertEquals(listOf(OcrScript.Chinese), asked)
        assertEquals(setOf(OcrScript.Japanese, OcrScript.Korean), read.missing)
        assertEquals(listOf("下班路上随机到米津玄師的歌"), read.text.lines.map { it.text })
    }

    @Test
    fun should_countARecognizerMissing_when_itSaysItsModelIsStillDownloading() = runTest {
        // Play services said it was here, but the recognizer itself still waits for its module.
        val read = readWithReady(OcrScript.entries.toSet()) { if (it == OcrScript.Japanese) null else lines(it) }

        assertEquals(setOf(OcrScript.Japanese), read.missing)
        assertEquals(listOf("下班路上随机到米津玄師的歌", "밤편지"), read.text.lines.map { it.text })
    }

    @Test
    fun should_wait_when_noRecognizerIsHereYet() = runTest {
        try {
            readWithReady(emptySet()) { fail("nothing to ask"); null }
            fail("expected TextModelsMissing")
        } catch (_: TextModelsMissing) {
        }
        try {
            readWithReady(OcrScript.entries.toSet()) { null }
            fail("expected TextModelsMissing")
        } catch (_: TextModelsMissing) {
        }
    }

    // ---- What the read comes to ----

    @Test
    fun should_keepTheStateTheReadCameTo() {
        val full = InboxTextRead(OcrText(listOf(chineseLine)))
        val partial = InboxTextRead(OcrText(listOf(chineseLine)), missing = setOf(OcrScript.Korean))
        val emptyPartial = InboxTextRead(OcrText(emptyList()), missing = setOf(OcrScript.Korean))
        val empty = InboxTextRead(OcrText(emptyList()))

        assertEquals(InboxImageRow.TEXT_READ, InboxImages.textStateOf(Result.success(full)))
        // Read with what was here: kept, and read again once the rest arrives.
        assertEquals(InboxImageRow.TEXT_READ, InboxImages.textStateOf(Result.success(partial)))
        // Nothing found while some were missing: the missing ones may read it (a Korean picture), so it waits.
        assertEquals(InboxImageRow.TEXT_WAITING, InboxImages.textStateOf(Result.success(emptyPartial)))
        assertEquals(InboxImageRow.TEXT_NONE, InboxImages.textStateOf(Result.success(empty)))
        assertEquals(InboxImageRow.TEXT_WAITING, InboxImages.textStateOf(Result.failure(TextModelsMissing())))
        assertEquals(InboxImageRow.TEXT_FAILED, InboxImages.textStateOf(Result.failure(IllegalStateException("disk"))))
    }

    // ---- The watch ----

    /** Play services as the tablet showed it: each module here some time after it was asked for. */
    private class FakeModels(private val arrives: Map<OcrScript, Long>, private val clock: () -> Long) : InboxTextReader {
        var fetches = 0
        var fetchedAt: Long? = null
        var polls = 0

        override suspend fun read(file: File): InboxTextRead = error("not read here")

        override suspend fun ready(): Set<OcrScript> {
            polls++
            val asked = fetchedAt ?: return emptySet()
            return arrives.filterValues { clock() - asked >= it }.keys
        }

        override suspend fun fetch() {
            fetches++
            fetchedAt = clock()
        }
    }

    @Test
    fun should_askForTheModelsAndReadWhatWaited_when_theyArriveOneAfterAnother() = runTest {
        val models = FakeModels(
            arrives = mapOf(OcrScript.Chinese to 20_000L, OcrScript.Japanese to 50_000L, OcrScript.Korean to 80_000L),
            clock = { testScheduler.currentTime },
        )
        val calls = mutableListOf<Pair<Set<OcrScript>, Boolean>>()
        val watch = TextModelWatch(models, onMore = { ready, all -> calls += ready to all })

        watch.start(backgroundScope, emptySet())
        runCurrent()
        assertEquals(1, models.fetches)
        assertTrue(watch.watching)

        advanceTimeBy(40_000L)
        assertEquals(listOf(setOf(OcrScript.Chinese) to false), calls)

        advanceTimeBy(60_000L)
        assertEquals(
            listOf(
                setOf(OcrScript.Chinese) to false,
                setOf(OcrScript.Chinese, OcrScript.Japanese) to false,
                OcrScript.entries.toSet() to true,
            ),
            calls,
        )
        runCurrent()
        assertFalse(watch.watching)
        val polls = models.polls
        advanceTimeBy(10L * 60 * 1000)
        assertEquals("stops once all are here", polls, models.polls)
    }

    @Test
    fun should_lookAgainLessOften_when_nothingNewArrives_andGiveUpInTheEnd() = runTest {
        val models = FakeModels(arrives = emptyMap(), clock = { testScheduler.currentTime })
        val calls = mutableListOf<Boolean>()
        val watch = TextModelWatch(models, onMore = { _, all -> calls += all }, maxWaitMs = 5L * 60 * 1000)

        watch.start(backgroundScope, emptySet())
        advanceTimeBy(60_000L)
        // 2 s, 4 s, 8 s, 15 s, then every 30 s: 5 looks in the first minute, not 30.
        assertEquals(5, models.polls)

        advanceTimeBy(10L * 60 * 1000)
        runCurrent()
        assertFalse(watch.watching)
        assertTrue(calls.isEmpty())
        // 2+4+8+15 = 29 s, then every 30 s while under 5 min (the last at 329 s): 4 + 10 looks.
        assertEquals(14, models.polls)
    }

    @Test
    fun should_runOneWatchAtATime() = runTest {
        val models = FakeModels(arrives = mapOf(OcrScript.Chinese to 1_000L), clock = { testScheduler.currentTime })
        val watch = TextModelWatch(models, onMore = { _, _ -> })

        watch.start(backgroundScope, setOf(OcrScript.Japanese, OcrScript.Korean))
        watch.start(backgroundScope, emptySet())
        runCurrent()

        assertEquals(1, models.fetches)
    }

    @Test
    fun should_letWhatWaitedBeReadAgain_when_allWereHereAlready() = runTest {
        // A read that came short though Play services says all are here: one more try, then the watch is done.
        val models = FakeModels(arrives = OcrScript.entries.associateWith { 0L }, clock = { testScheduler.currentTime })
        val calls = mutableListOf<Pair<Set<OcrScript>, Boolean>>()
        val watch = TextModelWatch(models, onMore = { ready, all -> calls += ready to all })

        watch.start(backgroundScope, OcrScript.entries.toSet())
        advanceTimeBy(3_000L)
        runCurrent()

        assertEquals(listOf(OcrScript.entries.toSet() to true), calls)
        assertFalse(watch.watching)
    }

    @Test
    fun should_keepWatching_when_PlayServicesFailsToAnswerOnce() = runTest {
        var failNext = true
        val models = object : InboxTextReader {
            override suspend fun read(file: File): InboxTextRead = error("not read here")

            override suspend fun ready(): Set<OcrScript> {
                if (failNext) {
                    failNext = false
                    throw IllegalStateException("Play services busy")
                }
                return OcrScript.entries.toSet()
            }

            override suspend fun fetch() = throw IllegalStateException("no install API")
        }
        val calls = mutableListOf<Boolean>()
        val watch = TextModelWatch(models, onMore = { _, all -> calls += all })

        watch.start(backgroundScope, emptySet())
        advanceTimeBy(10_000L)

        assertEquals(listOf(true), calls)
    }
}
