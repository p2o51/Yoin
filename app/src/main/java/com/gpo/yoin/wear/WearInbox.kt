package com.gpo.yoin.wear

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.shared.wear.WearChange
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.shared.wear.WearWrite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Ratings, hearts and notes written on the watch, and the plays it streamed itself (P2) ([WearWrite] items under
 * [WearPaths.INBOX_PREFIX]). Each goes through the same repository calls Now Playing uses — local-first rating,
 * cloud sync, the provider push, the heart's overlay — so a watch rating is filed exactly like one made on the
 * phone, Spotify songs started from Yoin included. A watch play lands in the play history dated when it was heard
 * and, when it counted, in the phone's scrobble queue: the phone is the only one telling the server, so a play
 * counts once. Applied once, then the item is deleted: the delete reaches the watch as the receipt.
 */
internal object WearInbox {
    private val applying = Mutex()

    /** Write ids applied in this process: an item delivered twice (event + sweep) is applied once. */
    private val applied = object : LinkedHashMap<String, Unit>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?): Boolean = size > 128
    }

    /** Items that arrived while Yoin wasn't running and weren't delivered to [WearListenerService]. */
    suspend fun sweep(context: Context, container: AppContainer) {
        val dataClient = Wearable.getDataClient(context)
        val buffer = try {
            dataClient.getDataItems(Uri.parse("wear://*${WearPaths.INBOX_PREFIX}"), DataClient.FILTER_PREFIX).await()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            return
        }
        val items = try {
            buffer.map { it.freeze() }
        } finally {
            buffer.release()
        }
        items.forEach { handle(context, container, it) }
    }

    suspend fun handle(context: Context, container: AppContainer, item: DataItem) {
        val json = runCatching { DataMapItem.fromDataItem(item).dataMap.getString(WearPaths.KEY_JSON) }.getOrNull()
        val write = json?.let { runCatching { WearJson.decodeFromString(WearWrite.serializer(), it) }.getOrNull() }
        if (write != null) {
            applying.withLock {
                if (applied.put(write.id, Unit) == null) apply(container, write)
            }
        }
        try {
            Wearable.getDataClient(context).deleteDataItems(item.uri).await()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w(TAG, "Couldn't delete ${item.uri.path}", error)
        }
    }

    internal suspend fun apply(container: AppContainer, write: WearWrite) {
        val repository = container.repository
        val result = decide(
            write = write,
            activeProfileId = repository.currentProfileId(),
            storedRatingUpdatedAt = {
                repository.getRating(it).first()?.updatedAt
            },
            canFavorite = Capability.FAVORITES in repository.currentCapabilities(),
        )
        when (result) {
            is Decision.Skip -> Log.i(TAG, "Watch write ${write.id} skipped: ${result.reason}")
            is Decision.Rate -> if (result.value == null) {
                repository.clearRating(result.trackId)
            } else {
                repository.setRating(result.trackId, result.value)
            }
            is Decision.Note -> {
                val playing = withContext(Dispatchers.Main.immediate) {
                    container.playbackManager.playbackState.value.let(WearSnapshots::shownTrack)
                }?.takeIf { it.id == result.trackId }
                // The song may have moved on: the note stays with the one it was dictated on, as the phone's
                // note draft does, filed under the title and artist the watch sent.
                val track = playing ?: Track(
                    id = result.trackId,
                    title = result.title,
                    artist = result.artist,
                    artistId = null,
                    album = null,
                    albumId = null,
                    coverArt = null,
                    durationSec = null,
                    trackNumber = null,
                    year = null,
                    genre = null,
                    userRating = null,
                )
                repository.addNote(track, result.text, result.positionMs)
            }
            is Decision.Played -> {
                val played = result.change
                val track = Track(
                    id = result.trackId,
                    title = played.title,
                    artist = played.artist,
                    artistId = null,
                    album = played.album,
                    albumId = played.albumId?.takeIf { it.isNotBlank() }?.let { MediaId(result.trackId.provider, it) },
                    coverArt = CoverRef.fromStorageKey(played.coverArtId),
                    durationSec = (played.durationMs / 1_000L).toInt().takeIf { it > 0 },
                    trackNumber = null,
                    year = null,
                    genre = null,
                    userRating = null,
                )
                repository.recordPlay(
                    track = track,
                    durationMs = played.durationMs,
                    completedPercent = 0f,
                    activityContext = activityContextOf(played),
                    playedAtMs = played.startedAtMs,
                )
                if (played.counted && Capability.PLAY_REPORTING in repository.currentCapabilities()) {
                    container.playbackManager.reportPlayedElsewhere(write.profileId, track.id.rawId, played.startedAtMs)
                }
            }
            is Decision.Favorite -> withContext(Dispatchers.Main.immediate) {
                val playing = container.playbackManager.playbackState.value.let(WearSnapshots::shownTrack)
                    ?.takeIf { it.id == result.trackId }
                val outcome = if (playing != null) {
                    repository.setFavorite(playing, result.on)
                } else {
                    repository.setFavorite(result.trackId, result.on)
                }
                outcome.onFailure { Log.w(TAG, "Watch heart ${write.id} failed", it) }
            }
        }
    }

    sealed interface Decision {
        data class Skip(val reason: String) : Decision

        data class Rate(val trackId: MediaId, val value: Float?) : Decision

        data class Favorite(val trackId: MediaId, val on: Boolean) : Decision

        data class Note(
            val trackId: MediaId,
            val text: String,
            val positionMs: Long?,
            val title: String,
            val artist: String,
        ) : Decision

        /** A play the watch streamed itself, for the history and (when counted) the scrobble queue. */
        data class Played(val trackId: MediaId, val change: WearChange.Played) : Decision
    }

    private fun activityContextOf(played: WearChange.Played): ActivityContext {
        val context = played.context ?: return ActivityContext.None
        return when (context.entity) {
            WearEntity.ALBUM -> ActivityContext.Album(
                albumId = context.id,
                albumName = context.title.ifBlank { played.album },
                artistName = context.subtitle ?: played.artist.takeIf { it.isNotBlank() },
                coverArtId = played.coverArtId,
            )
            WearEntity.PLAYLIST -> ActivityContext.Playlist(
                playlistId = context.id,
                playlistName = context.title,
                owner = context.subtitle,
            )
        }
    }

    /**
     * What to do with [write]: only under the profile it was made for (another account's song id means
     * nothing here), and a rating only when the phone hasn't stored a newer one meanwhile — the later edit
     * wins, as in cloud sync.
     */
    internal suspend fun decide(
        write: WearWrite,
        activeProfileId: String?,
        storedRatingUpdatedAt: suspend (MediaId) -> Long?,
        canFavorite: Boolean,
    ): Decision {
        if (activeProfileId == null || activeProfileId != write.profileId) return Decision.Skip("profile")
        val trackId = MediaId.parseOrNull(write.trackId) ?: return Decision.Skip("track id")
        if (trackId.rawId.isBlank() || trackId.rawId == WearSnapshots.REMOTE_UNKNOWN_TRACK_ID) {
            return Decision.Skip("track id")
        }
        return when (val change = write.change) {
            is WearChange.Rating -> {
                val stored = storedRatingUpdatedAt(trackId)
                if (stored != null && stored > write.atMs) {
                    Decision.Skip("newer rating on the phone")
                } else {
                    Decision.Rate(trackId, change.value?.coerceIn(0f, 10f))
                }
            }
            is WearChange.Favorite -> if (canFavorite) {
                Decision.Favorite(
                    trackId,
                    change.on
                )
            } else {
                Decision.Skip("hearts")
            }
            is WearChange.Note -> change.text.trim().takeIf { it.isNotEmpty() }
                ?.let { Decision.Note(trackId, it, change.positionMs, change.title, change.artist) }
                ?: Decision.Skip("empty note")
            // Only the watch's own Subsonic plays come this way; a play older than the history keeps nothing.
            is WearChange.Played -> if (trackId.provider == MediaId.PROVIDER_SUBSONIC && change.startedAtMs > 0L) {
                Decision.Played(trackId, change)
            } else {
                Decision.Skip("play")
            }
        }
    }

    private const val TAG = "WearInbox"
}
