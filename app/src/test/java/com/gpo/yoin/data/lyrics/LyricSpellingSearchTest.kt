package com.gpo.yoin.data.lyrics

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricSpellingSearchTest {

    private data class Row(val id: String, val title: String, val artist: String)

    private val fold: (String) -> String = { it.replace('線', '线').replace('愛', '爱') }
    private val asked = CopyOnWriteArrayList<String>()

    private val unrelated = Row("1", "朋友关系", "6SP")
    private val otherArtist = Row("2", "線香花火", "スピカ")
    private val right = Row("3", "線香花火", "ガガガSP")
    private val alsoRight = Row("4", "線香花火", "ガガガSP")

    @Test
    fun should_askOnce_when_theWrittenQueryFindsTheSongExactly() = runTest {
        val given = listOf(unrelated, right)

        assertEquals(given, automatic(written = { given }, simplified = { listOf(alsoRight) }))
        assertEquals(listOf(WRITTEN), asked)
    }

    @Test
    fun should_askOnce_when_thereIsNothingToFold() = runTest {
        val rows = searchBothSpellings(SIMPLIFIED, Row::id, isEnough = { false }, fold) { asked += it; listOf(right) }

        assertEquals(listOf(right), rows)
        assertEquals(listOf(SIMPLIFIED), asked)
    }

    @Test
    fun should_addTheOtherSpellingsRows_when_theWrittenQueryHasNoExactMatch() = runTest {
        val live = Row("5", "線香花火 (Live)", "ガガガSP")

        assertEquals(
            listOf(live, otherArtist, right),
            automatic(written = { listOf(live, otherArtist) }, simplified = { listOf(right, otherArtist) }),
        )
        assertEquals(listOf(WRITTEN, SIMPLIFIED), asked)
    }

    @Test
    fun should_useTheOtherSpelling_when_theWrittenQueryFails() = runTest {
        assertEquals(listOf(right), automatic(written = { null }, simplified = { listOf(right) }))
        assertEquals(listOf(otherArtist), automatic(written = { listOf(otherArtist) }, simplified = { null }))
        assertNull(automatic(written = { null }, simplified = { null }))
    }

    @Test
    fun should_waitForOneTimeoutOnly_when_theProviderHangs() = runTest {
        automatic(written = { delay(15_000); null }, simplified = { delay(15_000); null })

        assertEquals(15_000L + LyricsProviderRegistry.HEDGE_DELAY_MS, currentTime)
    }

    @Test
    fun should_dropTheSecondRequest_when_aSlowWrittenAnswerIsExact() = runTest {
        val cancelled = CompletableDeferred<Unit>()
        val rows = automatic(
            written = { delay(1_000); listOf(right) },
            simplified = { try { awaitCancellation() } finally { cancelled.complete(Unit) } },
        )

        assertEquals(listOf(right), rows)
        assertTrue(cancelled.isCompleted)
        assertEquals(1_000L, currentTime)
    }

    private suspend fun automatic(written: suspend () -> List<Row>?, simplified: suspend () -> List<Row>?) =
        searchBothSpellings(WRITTEN, Row::id, isEnough = { it.any { row -> row.artist == "ガガガSP" && "(" !in row.title } }, fold) {
            answer(it, written, simplified)
        }

    private suspend fun answer(
        query: String,
        written: suspend () -> List<Row>?,
        simplified: suspend () -> List<Row>?,
    ): List<Row>? {
        asked += query
        return if (query == WRITTEN) written() else simplified()
    }

    private companion object {
        const val WRITTEN = "線香花火 ガガガSP"
        const val SIMPLIFIED = "线香花火 ガガガSP"
    }
}
