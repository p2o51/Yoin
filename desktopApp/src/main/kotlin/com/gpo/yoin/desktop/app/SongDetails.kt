package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.MarkConnection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.filled
import com.gpo.yoin.desktop.data.lacksDetails
import com.gpo.yoin.desktop.data.trackKeyOf
import com.gpo.yoin.desktop.player.DesktopPlayer
import com.gpo.yoin.desktop.player.DesktopTrack
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Asks the account in use for what queued songs lack ([lacksDetails]; iOS `SongDetailsFill`): a song played from the Inbox
 * is queued at once with what its entry knows, and its cover or length, where the entry has none, comes after. The sound
 * is never held up and nothing is loaded again. A song is asked about once a run; one that couldn't be asked about now
 * (no network) is asked about again when the next song starts.
 */
internal class SongDetails(
    private val scope: CoroutineScope,
    private val player: DesktopPlayer,
    private val connection: () -> MarkConnection?,
    private val rowOf: (DesktopTrack) -> TrackItem,
    /** The songs' rows with what was found, by song key, before the queue shows it. */
    private val onKnown: (accountId: String, known: Map<String, TrackItem>) -> Unit,
) {
    private val asked = ConcurrentHashMap.newKeySet<String>()

    /** Looks up what the queue lacks now, from the song that plays on; null when there is nothing to ask. */
    fun lookUp(): Job? {
        val c = connection() ?: return null
        val source = c.library.source
        val s = player.state.value
        val at = s.index.coerceIn(0, s.queue.size)
        fun askKey(id: String) = "${c.accountId}|${trackKeyOf(source, id)}"
        val songs = (s.queue.drop(at) + s.queue.take(at)).asSequence()
            .filter { it.source == source && rowOf(it).lacksDetails && asked.add(askKey(it.id)) }
            .take(c.library.songDetailsAtOnce).toList()
        if (songs.isEmpty()) return null
        val ids = songs.map { it.id }
        return scope.launch {
            var answer = emptyMap<String, TrackItem?>()
            try {
                answer = c.library.songDetails(ids)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Asked about again, as a song there was no answer for.
            } finally {
                ids.filterNot(answer::containsKey).forEach { asked -= askKey(it) }
            }
            if (connection() !== c) return@launch
            val known = songs.mapNotNull { t -> answer[t.id]?.let { trackKeyOf(source, t.id) to rowOf(t).filled(it) } }.toMap()
            if (known.isEmpty()) return@launch
            onKnown(c.accountId, known)
            player.fill(known.mapValues { it.value.track })
        }
    }
}
