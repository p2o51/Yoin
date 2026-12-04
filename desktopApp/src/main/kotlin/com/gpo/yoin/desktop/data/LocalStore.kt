package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.data.TrackRatingScale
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
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AccountKind { SUBSONIC, APPLE_MUSIC, SPOTIFY }

/** A signed-in service. Secrets are in the Keychain under [id]; this holds only what's safe on disk. */
@Serializable
data class Account(
    val id: String,
    val kind: AccountKind,
    val label: String,
    val serverUrl: String? = null,
    val username: String? = null,
    /** Spotify: the account's plan (`/me` product: "premium", "free"); playback needs Premium. */
    val plan: String? = null,
    /** Spotify: the sign-in stopped working (refresh token revoked): sign in again. */
    val needsReconnect: Boolean = false,
    /** When it was added here (cloud sync: of two profiles for one account, the older syncs); null before 2026-12-04. */
    val createdAt: Long? = null,
)

@Serializable
data class Note(
    val id: String = UUID.randomUUID().toString(),
    /** The song second the note sits at; null for a note on the whole album or song. */
    val atMs: Long? = null,
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
    /**
     * The account the note belongs to (Android's `song_notes.profileId` / `album_notes.profileId`): cloud sync
     * publishes it under that account. Notes from before it was kept get their service's account
     * ([StoreData.migrated]).
     */
    val accountId: String? = null,
    /** Last change; null = [createdAt] (the Mac doesn't edit notes, a synced edit from Android sets it). */
    val updatedAt: Long? = null,
    /** The song's (or the album's) title and artist when the note was written, as Android keeps them. */
    val title: String? = null,
    val artist: String? = null,
) {
    val changedAt: Long get() = updatedAt ?: createdAt
}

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
    /**
     * The Spotify Client ID the user brought (Android's `spotify_config`, an app-wide setting): Yoin ships none. A
     * public identifier, not a secret — the tokens it gets are in the Keychain.
     */
    val spotifyClientId: String = "",
    /** The album page's one-time tip (click = scrapbook, double-click = play, right-click = menu) was shown. */
    val albumTipShown: Boolean = false,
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
    /**
     * Yoin's track scores, Android's `local_ratings`: one row per (account, provider, song), the score
     * 0.0–10.0 or null for a clear (kept so the clear reaches the server and, later, cloud sync).
     */
    val localRatings: List<LocalRating> = emptyList(),
    /** Album scores (mean of its rated songs) by album item key, kept when an album page is seen. */
    val albumScores: Map<String, Float> = emptyMap(),
    /** Newest first, capped at [MAX_PLAYS]. */
    val plays: List<PlayRecord> = emptyList(),
    /**
     * Scores from before they were per account (track key → score): moved into [localRatings] under the
     * account of the song's service as soon as there is one ([migrated]).
     */
    @SerialName("ratings") val legacyRatings: Map<String, Float> = emptyMap(),
    /**
     * Hearts from before they were the service's own (track key). Not shown any more — a heart is the
     * server's star now, as on Android — but kept so nothing the owner gave is lost.
     */
    @SerialName("likes") val legacyLikes: Set<String> = emptySet(),
    /**
     * Scores an earlier build moved out of [legacyRatings] were stamped with the time of that move, which would
     * make them beat the phone's real scores on cloud sync's first join. Once per store ([restampedLegacyScores])
     * they get [LEGACY_SCORE_TIME] instead; true once done (and for every store created since).
     */
    val legacyScoresRestamped: Boolean = false,
) {
    val activeAccount: Account? get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()

    /**
     * The account a [source]'s songs are scored under: the active account when it is that service, else
     * the first account of it (Android scores under the active profile; the Mac keeps one per service).
     */
    fun accountFor(source: DesktopSource): Account? {
        val kind = source.accountKind() ?: return null
        return accounts.firstOrNull { it.id == activeAccountId && it.kind == kind } ?: accounts.firstOrNull { it.kind == kind }
    }

    fun ratingRow(accountId: String, provider: String, songId: String): LocalRating? =
        localRatings.firstOrNull { it.accountId == accountId && it.provider == provider && it.songId == songId }

    /** Track key → score, for each service's account ([accountFor]); unrated and cleared songs are absent. */
    val ratings: Map<String, Float> by lazy {
        val accountByProvider = DesktopSource.entries.associate { it.provider() to accountFor(it)?.id }
        buildMap {
            localRatings.forEach { r ->
                val score = r.rating ?: return@forEach
                if (r.accountId != accountByProvider[r.provider]) return@forEach
                val source = sourceOfProvider(r.provider) ?: return@forEach
                put(trackKeyOf(source, macTrackId(source, r.songId)), score)
            }
        }
    }

    /** [legacyRatings] and notes without an account moved under their service's account where there is one now. */
    fun migrated(): StoreData = restampedLegacyScores().migratedRatings().withNoteAccounts()

    /**
     * The scores an earlier build migrated out of [legacyRatings] (all in one go: owed to no server and sharing the
     * one millisecond of the move — two scores given by hand never do) get [LEGACY_SCORE_TIME], so on cloud sync's
     * first join the phone's or the cloud's score for the same song wins, and songs only the Mac scored still upload.
     * Runs once per store, before this build could ever have synced.
     */
    private fun restampedLegacyScores(): StoreData {
        if (legacyScoresRestamped) return this
        val batch = localRatings.filter { !it.needsSync && it.updatedAt != LEGACY_SCORE_TIME }
            .groupBy { it.updatedAt }.filterValues { it.size >= 2 }.keys
        return copy(
            localRatings = localRatings.map { if (!it.needsSync && it.updatedAt in batch) it.copy(updatedAt = LEGACY_SCORE_TIME) else it },
            legacyScoresRestamped = true,
        )
    }

    /**
     * Notes written before they carried an account get the account of their song's (album's) service, once, with the
     * title and artist the plays remember — so cloud sync publishes each note under one account for good (a note that
     * moved between accounts would look deleted from the first).
     */
    private fun withNoteAccounts(): StoreData {
        fun orphans(m: Map<String, List<Note>>) = m.values.any { list -> list.any { it.accountId == null } }
        if (!orphans(notes) && !orphans(albumNotes)) return this
        fun fill(m: Map<String, List<Note>>, album: Boolean): Map<String, List<Note>> = m.mapValues { (key, list) ->
            if (list.none { it.accountId == null }) return@mapValues list
            val source = DesktopSource.entries.firstOrNull { it.name.lowercase() == key.substringBefore(':') } ?: return@mapValues list
            val account = accountFor(source) ?: return@mapValues list
            val play = if (album) {
                val id = key.substringAfter(':').substringAfter(':')
                plays.firstOrNull { it.track.source == source && it.track.albumId == id }?.track
            } else {
                val id = key.substringAfter(':')
                plays.firstOrNull { it.track.source == source && it.track.id == id }?.track
            }
            list.map { n ->
                if (n.accountId != null) n
                else n.copy(
                    accountId = account.id,
                    title = n.title ?: (if (album) play?.album else play?.title),
                    artist = n.artist ?: play?.artist,
                )
            }
        }
        return copy(notes = fill(notes, album = false), albumNotes = fill(albumNotes, album = true))
    }

    private fun migratedRatings(): StoreData {
        if (legacyRatings.isEmpty()) return this
        val rows = localRatings.toMutableList()
        val left = LinkedHashMap<String, Float>()
        legacyRatings.forEach { (key, score) ->
            val (sourceName, id) = key.split(":", limit = 2).takeIf { it.size == 2 } ?: return@forEach
            val source = DesktopSource.entries.firstOrNull { it.name.lowercase() == sourceName }
            val account = source?.let(::accountFor)
            if (source == null || account == null) {
                left[key] = score
                return@forEach
            }
            val songId = androidSongId(source, id)
            if (rows.none { it.accountId == account.id && it.provider == source.provider() && it.songId == songId }) {
                // Given while scores stayed on this Mac: kept here, not owed to the server (the owner never
                // asked for them to be sent); a new score on the song sends as usual. Their time isn't known:
                // the oldest possible, so cloud sync never lets them beat a score the phone has for the song.
                rows += LocalRating(account.id, source.provider(), songId, TrackRatingScale.clamp(score), TrackRatingScale.serverStars(score), needsSync = false, updatedAt = LEGACY_SCORE_TIME)
            }
        }
        return copy(localRatings = rows, legacyRatings = left)
    }

    companion object {
        const val MAX_PLAYS = 600

        /** The time of a score from before scores were kept per account (unknown): older than any real record. */
        const val LEGACY_SCORE_TIME = 0L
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

    fun update(block: (StoreData) -> StoreData) = _data.update { block(it).migrated() }

    fun flush() = save(_data.value)

    private fun load(): StoreData = (
        runCatching {
            file?.takeIf { Files.exists(it) }?.let { json.decodeFromString(StoreData.serializer(), Files.readString(it)) }
        }.getOrNull() ?: StoreData()
        ).migrated()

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

    /** Writes [row] over the one for its (account, provider, song) — Android `LocalRatingDao.upsert`. */
    fun putRating(row: LocalRating) = update { d ->
        d.copy(localRatings = d.localRatings.filterNot { it.sameSong(row) } + row)
    }

    /**
     * The server took [rating]: the row stops being owed, only while it still holds that rating (a newer
     * one written meanwhile keeps its flag) — Android `LocalRatingDao.markSynced`. True when it changed.
     */
    fun markRatingSynced(accountId: String, provider: String, songId: String, rating: Float?): Boolean {
        var changed = false
        update { d ->
            changed = false
            val i = d.localRatings.indexOfFirst { it.accountId == accountId && it.provider == provider && it.songId == songId }
            val row = d.localRatings.getOrNull(i)
            if (row == null || row.rating != rating || !row.needsSync) {
                d
            } else {
                changed = true
                d.copy(localRatings = d.localRatings.toMutableList().also { it[i] = row.copy(needsSync = false) })
            }
        }
        return changed
    }

    /** An account's rows its server hasn't taken yet, oldest first (Android `getRatingsNeedingSync`). */
    fun ratingsNeedingSync(accountId: String, provider: String): List<LocalRating> =
        data.value.localRatings.filter { it.accountId == accountId && it.provider == provider && it.needsSync }.sortedBy { it.updatedAt }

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
