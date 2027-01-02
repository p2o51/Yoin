package com.gpo.yoin.data.lyrics

import com.gpo.yoin.data.source.TrackNames
import com.gpo.yoin.util.runSuspendCatching
import java.util.TreeMap
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The song a manual search is for, while its query is still the song's own. [otherNames] is read as it is needed. */
internal class LyricsSearchSong(
    val shown: TrackNames,
    val durationMs: Long?,
    val otherNames: Flow<TrackNames>,
)

/**
 * One manual lyrics search over all [providers], in sections. The query as typed goes first and its rows are out as
 * soon as every provider has answered; what else the song can be found under joins them as it arrives:
 *
 * - the query in Simplified characters, where that makes a difference ([LyricProvider.tellsSpellingsApart]);
 * - for the song's own query (a [LyricsSearchSong]), its title and artist as fields
 *   ([LyricProvider.searchesByField]) and up to [MAX_OTHER_NAMES] other names: 駅 is no spelling of 车站.
 *
 * Each answer gives its best [ROWS_PER_QUERY] rows, picked from its first [ROWS_TO_RANK] so that covers ahead of the
 * original can't push it out; a row once shown is never dropped. The best matches lead, see
 * [LyricCandidateMatcher.bestFirst]; typed text that is asked only once stays in the provider's own order.
 */
internal class LyricsManualSearch(
    private val providers: List<LyricProvider>,
    private val fold: (String) -> String = TraditionalToSimplified,
) {
    private val matcher = LyricCandidateMatcher(fold)

    fun results(query: String, song: LyricsSearchSong?): Flow<List<LyricsProviderRegistry.ProviderSearchResult>> =
        channelFlow {
            val board = Board(query, song)
            val typed = launch { board.ask(TYPED, query, artist = "", providers) }
            val others = launch {
                withTimeoutOrNull(OTHERS_TIMEOUT_MS) {
                    coroutineScope {
                        fun join(slot: Int, title: String, artist: String, among: List<LyricProvider>) = launch {
                            board.ask(slot, title, artist, among)
                            typed.join()
                            send(board.sections(finished = false))
                        }
                        board.simplified?.let {
                            join(SIMPLIFIED, it, "", providers.filter(LyricProvider::tellsSpellingsApart))
                        }
                        song?.shown?.let {
                            join(FIELDS, it.title, it.artist, providers.filter(LyricProvider::searchesByField))
                        }
                        val seen = mutableSetOf(song?.shown?.let(matcher::keyOf))
                        song?.otherNames
                            ?.filter { seen.add(matcher.keyOf(it)) }
                            ?.take(MAX_OTHER_NAMES)
                            ?.collectIndexed { index, names ->
                                board.know(names)
                                join(OTHER_NAMES + index, names.title, names.artist, providers)
                            }
                    }
                }
            }
            typed.join()
            send(board.sections(finished = false))
            others.join()
            send(board.sections(finished = true))
        }.distinctUntilChanged()

    /** What has come back so far. Rows keep the order of what was asked, not of when it answered. */
    private inner class Board(private val query: String, private val song: LyricsSearchSong?) {
        val simplified: String? = fold(query).takeIf { it != query }
        private val names = listOfNotNull(song?.shown).toMutableList()
        private val answers = providers.associate { it.name to TreeMap<Int, Result<List<FoundSong>>>() }

        fun know(other: TrackNames) = synchronized(this) { names += other }

        suspend fun ask(slot: Int, title: String, artist: String, among: List<LyricProvider>) = coroutineScope {
            for (provider in among) {
                launch {
                    val rows = if (ranks(provider)) ROWS_TO_RANK else ROWS_PER_QUERY
                    val answer = runSuspendCatching { provider.searchSongs(title, artist, rows) }
                    synchronized(this@Board) {
                        answers.getValue(provider.name)[slot] = answer.map { ordered(it, provider).take(ROWS_PER_QUERY) }
                    }
                }
            }
        }

        /** A provider's failure shows only once nothing else can bring rows ([finished]). */
        fun sections(finished: Boolean) = synchronized(this) {
            providers.map { provider ->
                val answered = answers.getValue(provider.name).values
                val rows = answered.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.match.songId }
                LyricsProviderRegistry.ProviderSearchResult(
                    providerName = provider.name,
                    matches = ordered(rows, provider).map(FoundSong::match),
                    errorMessage = answered.firstNotNullOfOrNull { it.exceptionOrNull()?.message }
                        ?.takeIf { finished && rows.isEmpty() },
                )
            }
        }

        /** Whether the provider's own order is replaced by how well a row matches. */
        private fun ranks(provider: LyricProvider) =
            song != null || simplified != null && provider.tellsSpellingsApart

        private fun ordered(rows: List<FoundSong>, provider: LyricProvider): List<FoundSong> = when {
            !ranks(provider) -> rows
            song != null -> matcher.bestFirst(rows, names, song.durationMs, FoundSong::candidate)
            else -> matcher.bestFirstForText(rows, query, FoundSong::candidate)
        }
    }

    companion object {
        /** Rows taken from each answer. */
        const val ROWS_PER_QUERY = 3

        /** Rows asked for where the best are picked: as many as a provider's automatic match looks at. */
        const val ROWS_TO_RANK = 10

        /** With the shown one, a song is searched under four names at most. */
        const val MAX_OTHER_NAMES = 3

        /** The rows on screen don't wait for these; a song's other names can take several requests to learn. */
        const val OTHERS_TIMEOUT_MS = 12_000L

        private const val TYPED = 0
        private const val SIMPLIFIED = 1
        private const val FIELDS = 2
        private const val OTHER_NAMES = 3
    }
}
