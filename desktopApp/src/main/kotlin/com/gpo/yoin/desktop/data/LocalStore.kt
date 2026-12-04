package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AccountKind { SUBSONIC, APPLE_MUSIC }

/** A signed-in service. Secrets are in the Keychain under [id]; this holds only what's safe on disk. */
@Serializable
data class Account(
    val id: String,
    val kind: AccountKind,
    val label: String,
    val serverUrl: String? = null,
    val username: String? = null,
)

@Serializable
data class Note(
    val id: String = UUID.randomUUID().toString(),
    /** The song second the note sits at; null for a note on the whole album or song. */
    val atMs: Long? = null,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class PlayRecord(
    val track: TrackSnapshot,
    val accountId: String? = null,
    val playedAt: Long = System.currentTimeMillis(),
)

/** Home's blocks, in the order the owner set in Edit Home, each shown or hidden. */
enum class HomeBlock { ACTIVITIES, JUMP_BACK_IN, RECENTLY_ADDED, MEMORIES, REDISCOVER, PLAYLISTS }

@Serializable
data class HomeBlockPref(val block: HomeBlock, val visible: Boolean = true)

val DefaultHomeBlocks = HomeBlock.entries.map { HomeBlockPref(it) }

@Serializable
data class Settings(
    val railExpanded: Boolean = false,
    val panelOpen: Boolean = false,
    val panelTab: String = "lyrics",
    val themeMode: String = "SYSTEM",
    val homeBlocks: List<HomeBlockPref> = DefaultHomeBlocks,
    val libraryFilter: String = "ALL",
    /** The player's play mode (PlayMode name) and the app's volume, 0…1. */
    val playMode: String = "REPEAT_ALL",
    val volume: Float = 1f,
)

@Serializable
data class StoreData(
    val settings: Settings = Settings(),
    val accounts: List<Account> = emptyList(),
    val activeAccountId: String? = null,
    /** Song notes by track key ([trackKey]). */
    val notes: Map<String, List<Note>> = emptyMap(),
    /** Album notes (the scrapbook's paper) by album item key. */
    val albumNotes: Map<String, List<Note>> = emptyMap(),
    /** Yoin scores, 0.0–10.0, by track key. */
    val ratings: Map<String, Float> = emptyMap(),
    /** Album scores (mean of its rated songs) by album item key, kept when an album page is seen. */
    val albumScores: Map<String, Float> = emptyMap(),
    /** Hearted track keys. */
    val likes: Set<String> = emptySet(),
    /** Newest first, capped at [MAX_PLAYS]. */
    val plays: List<PlayRecord> = emptyList(),
) {
    val activeAccount: Account? get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()

    companion object {
        const val MAX_PLAYS = 600
    }
}

/**
 * The desktop app's local store: one JSON file (owner-only permissions) under Application Support,
 * written a moment after each change. Small on purpose; Room / sync come with the shared data layer.
 */
@OptIn(FlowPreview::class)
class LocalStore(private val file: Path?, scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val _data = MutableStateFlow(load())
    val data: StateFlow<StoreData> = _data.asStateFlow()

    init {
        if (file != null) {
            _data.drop(1).debounce(400).onEach { save(it) }.launchIn(scope)
        }
    }

    fun update(block: (StoreData) -> StoreData) = _data.update(block)

    fun flush() = save(_data.value)

    private fun load(): StoreData = runCatching {
        file?.takeIf { Files.exists(it) }?.let { json.decodeFromString(StoreData.serializer(), Files.readString(it)) }
    }.getOrNull() ?: StoreData()

    @Synchronized
    private fun save(d: StoreData) {
        val f = file ?: return
        runCatching {
            Files.createDirectories(f.parent)
            val tmp = f.resolveSibling(f.fileName.toString() + ".tmp")
            Files.writeString(tmp, json.encodeToString(StoreData.serializer(), d))
            runCatching { Files.setPosixFilePermissions(tmp, PosixFilePermissions.fromString("rw-------")) }
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    // ---- small helpers the UI calls ----

    fun setRating(key: String, score: Float?) = update {
        it.copy(ratings = if (score == null) it.ratings - key else it.ratings + (key to score.coerceIn(0f, 10f)))
    }

    fun toggleLike(key: String) = update { it.copy(likes = if (key in it.likes) it.likes - key else it.likes + key) }

    fun addNote(trackKey: String, note: Note) = update { it.copy(notes = it.notes + (trackKey to (it.notes[trackKey].orEmpty() + note))) }

    fun deleteNote(trackKey: String, id: String) = update {
        it.copy(notes = it.notes + (trackKey to it.notes[trackKey].orEmpty().filterNot { n -> n.id == id }))
    }

    fun addAlbumNote(albumKey: String, note: Note) =
        update { it.copy(albumNotes = it.albumNotes + (albumKey to (it.albumNotes[albumKey].orEmpty() + note))) }

    fun recordPlay(record: PlayRecord) = update { d ->
        // The same song again within ten minutes is one play (a seek back, a replay of a skipped start).
        val last = d.plays.firstOrNull()
        if (last != null && last.track.id == record.track.id && record.playedAt - last.playedAt < 10 * 60_000) {
            d
        } else {
            d.copy(plays = (listOf(record) + d.plays).take(StoreData.MAX_PLAYS))
        }
    }

    fun setAlbumScore(albumKey: String, score: Float?) = update {
        if (it.albumScores[albumKey] == score) it
        else it.copy(albumScores = if (score == null) it.albumScores - albumKey else it.albumScores + (albumKey to score))
    }

    fun settings(block: (Settings) -> Settings) = update { it.copy(settings = block(it.settings)) }

    companion object {
        /** ~/Library/Application Support/Yoin Desktop/store.json, or -Dyoin.desktop.dataDir for tests and screenshots. */
        fun defaultFile(): Path {
            val dir = (System.getProperty("yoin.desktop.dataDir") ?: System.getenv("YOIN_DESKTOP_DATADIR"))?.let { Paths.get(it) }
                ?: Paths.get(System.getProperty("user.home"), "Library", "Application Support", "Yoin Desktop")
            return dir.resolve("store.json")
        }
    }
}

fun DesktopSource.short() = name.lowercase()
