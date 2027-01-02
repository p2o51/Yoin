package com.gpo.yoin.data.lyrics

import com.gpo.yoin.data.source.TrackNames
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsManualSearchTest {

    private val unrelated = SongMatch("1", "朋友关系", "6SP")
    private val otherArtist = SongMatch("2", "線香花火", "スピカ")
    private val right = SongMatch("3", "線香花火", "ガガガSP")
    private val alsoRight = SongMatch("4", "線香花火", "ガガガSP")

    @Test
    fun should_addTheSimplifiedAnswerAndKeepEveryRow_when_theTextHasTraditional() = runTest {
        val both = Source("both", tellsSpellingsApart = true) { query ->
            if (query == WRITTEN) listOf(unrelated, otherArtist, right) else listOf(right, alsoRight, otherArtist)
        }
        val one = Source("one") { listOf(unrelated, right) }

        val sections = search(both, one).results(WRITTEN, song = null).last()

        assertEquals(listOf(right, alsoRight, otherArtist, unrelated), sections[0].matches)
        assertEquals("asked once: in its own order", listOf(unrelated, right), sections[1].matches)
        assertEquals(listOf(WRITTEN to "", SIMPLIFIED to ""), both.asked)
        assertEquals(listOf(WRITTEN to ""), one.asked)
    }

    @Test
    fun should_keepTheOtherRows_when_oneRequestFails() = runTest {
        for (failing in listOf(WRITTEN, SIMPLIFIED)) {
            val source = Source("s", tellsSpellingsApart = true) { query ->
                if (query == failing) throw IOException("down") else listOf(right)
            }
            val section = search(source).results(WRITTEN, song = null).last().single()

            assertEquals(listOf(right), section.matches)
            assertNull(section.errorMessage)
        }
    }

    @Test
    fun should_showTheFailureOnlyAtTheEnd_when_everyRequestFails() = runTest {
        val source = Source("s", tellsSpellingsApart = true) { throw IOException("down") }

        val shown = search(source).results(WRITTEN, song = null).toList()

        assertNull(shown.first().single().errorMessage)
        assertEquals("down", shown.last().single().errorMessage)
    }

    @Test
    fun should_showTheTypedRowsFirstAndAddTheRest_when_otherNamesTakeLonger() = runTest {
        val station = SongMatch("駅", "駅", "竹内まりや")
        val cover = SongMatch("车站", "车站", "李翊君")
        val source = Source("s") { query -> if ("駅" in query) listOf(station) else listOf(cover) }
        val others = flow {
            delay(3_000)
            emit(TrackNames("駅", "竹内まりや"))
        }

        val shownAt = mutableListOf<Pair<Long, List<SongMatch>>>()
        search(source).results("车站 竹内玛莉亚", song("车站", "竹内玛莉亚", others)).collect {
            shownAt += currentTime to it.single().matches
        }

        assertEquals(listOf(0L to listOf(cover), 3_000L to listOf(station, cover)), shownAt)
        assertEquals(listOf("车站 竹内玛莉亚" to "", "駅" to "竹内まりや"), source.asked)
    }

    @Test
    fun should_askForThreeOtherNamesAtMost_when_theSongHasMore() = runTest {
        val source = Source("s") { emptyList() }
        var read = 0
        val others = flow {
            for (names in listOf("線香花火", "线香花火", "A", "a", "B", "C", "D")) {
                read++
                emit(TrackNames(names, "ガガガSP"))
            }
        }

        search(source).results(WRITTEN, song("線香花火", "ガガガSP", others)).last()

        assertEquals(listOf(WRITTEN, "A", "B", "C"), source.asked.map { it.first })
        assertEquals("the rest isn't even looked up", 6, read)
    }

    @Test
    fun should_askByField_when_theSourceSearchesThatWay() = runTest {
        val fields = Source("fields", searchesByField = true) { emptyList() }
        val text = Source("text") { emptyList() }

        search(fields, text).results(WRITTEN, song("線香花火", "ガガガSP")).last()

        assertEquals(listOf(WRITTEN to "", "線香花火" to "ガガガSP"), fields.asked)
        assertEquals(listOf(WRITTEN to ""), text.asked)
    }

    @Test
    fun should_bringTheOriginalUp_when_coversFillTheFirstRows() = runTest {
        val covers = (1..4).map { SongMatch("c$it", "線香花火", "Cover Band $it") }
        val source = Source("s") { covers + right }

        val own = search(source).results(WRITTEN, song("線香花火", "ガガガSP")).last().single().matches
        val typed = search(source).results(WRITTEN, song = null).last().single().matches

        assertEquals(listOf(right, covers[0], covers[1]), own)
        assertEquals("typed text asked once: the source's own first rows", covers.take(3), typed)
    }

    @Test
    fun should_bringTheOriginalUp_when_bothSpellingsOfTypedTextAreAsked() = runTest {
        val covers = (1..4).map { SongMatch("c$it", "線香花火", "Cover Band $it") }
        val source = Source("s", tellsSpellingsApart = true) { query -> if (query == WRITTEN) covers + right else emptyList() }

        val matches = search(source).results(WRITTEN, song = null).last().single().matches

        assertEquals(listOf(right, covers[0], covers[1]), matches)
    }

    @Test
    fun should_endWithWhatCame_when_anotherNameHangs() = runTest {
        val source = Source("s") { query -> if ("A" in query) awaitCancellation() else listOf(right) }

        val sections = search(source).results(WRITTEN, song("線香花火", "ガガガSP", flowOf(TrackNames("A", "B")))).last()

        assertEquals(listOf(right), sections.single().matches)
        assertTrue(currentTime <= LyricsManualSearch.OTHERS_TIMEOUT_MS)
    }

    private fun search(vararg sources: Source) =
        LyricsManualSearch(sources.toList(), fold = { it.replace('線', '线') })

    private fun song(title: String, artist: String, others: Flow<TrackNames> = flowOf()) =
        LyricsSearchSong(TrackNames(title, artist), durationMs = null, otherNames = others)

    private class Source(
        override val name: String,
        override val tellsSpellingsApart: Boolean = false,
        override val searchesByField: Boolean = false,
        private val answer: suspend (title: String) -> List<SongMatch>,
    ) : LyricProvider() {
        val asked = mutableListOf<Pair<String, String>>()

        override suspend fun search(title: String, artist: String, durationMs: Long?): SongMatch? = null

        override suspend fun searchMultiple(title: String, artist: String, limit: Int): List<SongMatch> {
            asked += title to artist
            return answer(title).take(limit)
        }

        override suspend fun fetchLyric(songId: String): String? = null
    }

    private companion object {
        const val WRITTEN = "線香花火 ガガガSP"
        const val SIMPLIFIED = "线香花火 ガガガSP"
    }
}
