package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.data.TrackRatingScale
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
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
    /** Last change (an edit here or a synced one from Android); null = [createdAt]. */
    val updatedAt: Long? = null,
    /** The song's (or the album's) title and artist when the note was written, as Android keeps them. */
    val title: String? = null,
    val artist: String? = null,
) {
    val changedAt: Long get() = updatedAt ?: createdAt
}

/** What a note edit or delete did: [before] is the note as it was (Undo puts it back); [deleted] when it went. */
data class NoteChange(
    val before: Note,
    val deleted: Boolean,
    /** Where the note lives: the key asked for, or a linked album copy's (an album page shows its notes too). */
    val key: String? = null,
)

@Serializable
data class PlayRecord(
    val track: TrackSnapshot,
    val accountId: String? = null,
    val playedAt: Long = System.currentTimeMillis(),
)

/**
 * Home's blocks as the Mac kept them before Mac 0.8 WP13 (one order for every account, Mac-only). Read once from an
 * older store and moved into each account's [StoreData.homeLayouts] ([HomeLayouts.legacy]); never written again.
 */
enum class HomeBlock { ACTIVITIES, JUMP_BACK_IN, RECENTLY_ADDED, MEMORIES, REDISCOVER, PLAYLISTS }

@Serializable
data class HomeBlockPref(val block: HomeBlock, val visible: Boolean = true)

val DefaultHomeBlocks = HomeBlock.entries.map { HomeBlockPref(it) }

@Serializable
data class Settings(
    /** YOI-93: the Library panel is open (names, filters) rather than the rail of covers; the old name is kept. */
    val railExpanded: Boolean = false,
    /** YOI-93: the open Library panel's width, dp, as last dragged. */
    val libraryWidth: Float = 320f,
    val panelOpen: Boolean = false,
    val panelTab: String = "lyrics",
    val themeMode: String = "SYSTEM",
    /** The pre-WP13 Home order (legacy, see [HomeBlock]): default once moved into [StoreData.homeLayouts]. */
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
    /**
     * Settings › Spotify › Play through Spotify in the background (hidden), Mac only: with no device playing, Yoin starts
     * the Spotify app hidden and plays there ([com.gpo.yoin.desktop.spotify.SpotifyBackground]). Off by default.
     */
    val spotifyBackground: Boolean = false,
    /** The album page's one-time tip (click = scrapbook, double-click = play, right-click = menu) was shown. */
    val albumTipShown: Boolean = false,
    /**
     * Settings › Streaming quality for Navidrome / Subsonic ([com.gpo.yoin.shared.data.StreamQuality] key: "original",
     * "320", "192", "128"; Android's choices). One choice: a Mac has no mobile data.
     */
    val streamQuality: String = "original",
    /**
     * Settings › Playback › Volume leveling ([com.gpo.yoin.desktop.player.ReplayGainMode] key: "off", "track", "album";
     * Android's and iOS's, By album by default): which ReplayGain value Navidrome / Subsonic songs play at.
     */
    val volumeLeveling: String = "album",
    /**
     * Settings › Lyrics › Translate lyrics into (Android's translation language, [TranslationLanguages.ALL]); null = the
     * default for the app's language ([TranslationLanguages.defaultFor]).
     */
    val translationLanguage: String? = null,
    /**
     * The main window's frame per display ([com.gpo.yoin.desktop.app.WindowFrames.screenId] → frame) and the display it
     * was last on: the window opens where it was left, on that display.
     */
    val windowFrames: Map<String, com.gpo.yoin.desktop.app.WindowFrame> = emptyMap(),
    val windowScreen: String? = null,
    /** The window was left maximised: it opens maximised over its [windowFrames] frame (never set by full screen). */
    val windowMaximized: Boolean = false,
    /** All Memories' view (Android's `yoin_memory_ledger` / `view`): Timeline, Cards or List; Timeline by default. */
    val memoryLedgerView: String = "Timeline",
    /** Library's layout (Android `yoin_library_layout`): "Grid" or "List", one for every view and account. */
    val libraryLayout: String = "Grid",
    /** Library's order per account and view (Android `yoin_library_sort`, key "<account>/<view>" → LibrarySort name). */
    val librarySorts: Map<String, String> = emptyMap(),
    /** Library's one-time tip (Inbox, sort, list / grid) was shown. */
    val libraryTipShown: Boolean = false,
    /** Settings' Backup and migration one-time tip (Android's CloudExportTransfer tip) was shown. */
    val backupTipShown: Boolean = false,
    /** The free Inbox's archive note (archived entries aren't kept) was seen once. */
    val inboxArchiveNoteSeen: Boolean = false,
)

/**
 * One album About row as Android wrote it (`album_about_entries`, synced as `album_about`), with the AI language it
 * was written in ([language], the record's `targetLanguage`). [kind] is canonical (entryKey credits / blurb) or ask
 * (entryKey = the question's key); see :shared `YoinAlbumAbout`.
 */
@Serializable
data class AlbumAboutRecord(
    val language: String,
    val provider: String,
    val albumId: String,
    val albumDisplay: String,
    val artistDisplay: String,
    val kind: String,
    val entryKey: String,
    val promptText: String? = null,
    val titleText: String? = null,
    val answerText: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** The sync key's parts (language, provider, album, kind, entry): one row per key. */
    val id: List<String> get() = listOf(language, provider, albumId, kind, entryKey)
}

/**
 * Your own score and review of an album — Android's `album_ratings` row (one row holds both), synced as `album_rating`
 * (the score) and `album_review` (the words) by :shared's adapters. Keyed like a track score: the account, Android's
 * provider token and Android's album id ([androidAlbumId]). [rating] 0 = no score (Android's album 0 is its clear);
 * [review] null = none; [reviewUpdatedAt] is when the words were last written (null once cleared); [updatedAt] is the
 * row's last change, shared by both fields as on Android.
 */
@Serializable
data class AlbumRatingRecord(
    val accountId: String,
    val provider: String,
    val albumId: String,
    val rating: Float = 0f,
    val review: String? = null,
    val reviewUpdatedAt: Long? = null,
    val updatedAt: Long,
) {
    /** The score when there is one (> 0). */
    val score: Float? get() = rating.takeIf { it > 0f }

    /** The words when there are any. */
    val words: String? get() = review?.trim()?.takeIf(String::isNotEmpty)

    fun sameAlbum(o: AlbumRatingRecord) = accountId == o.accountId && provider == o.provider && albumId == o.albumId
}

/**
 * The title you gave an album's Memory — Android's `album_memory_titles` row, synced as `album_title` (:shared
 * `AlbumTitleSyncAdapter`). Keyed like an album score: the account, Android's provider token and Android's album id
 * ([androidAlbumId]). Stored trimmed; restoring Yoin's title deletes the row (never a blank title), as on Android.
 */
@Serializable
data class AlbumTitleRecord(
    val accountId: String,
    val provider: String,
    val albumId: String,
    val title: String,
    val updatedAt: Long,
)

/**
 * One Memory's Gemini lines as the phone wrote them — Android's `memory_copy_cache` row: the mood line ([copyText],
 * synced as `memory_copy`) and the AI title ([title], synced as `memory_title`), each kind writing only its half. The
 * Mac has no AI: it only keeps and shows what the phone made (and relays it), never writes a line of its own.
 * [entityType] is Android's (`album`).
 */
@Serializable
data class MemoryCopyRecord(
    val accountId: String,
    val provider: String,
    val entityType: String,
    val entityId: String,
    val copyText: String = "",
    val promptHash: String = "",
    val generatedAt: Long = 0L,
    val title: String? = null,
    val titlePromptHash: String? = null,
) {
    fun sameEntity(o: MemoryCopyRecord) = accountId == o.accountId && provider == o.provider && entityType == o.entityType && entityId == o.entityId

    companion object {
        /** Android `MemoryCopyCache.ENTITY_ALBUM`. */
        const val ALBUM = "album"
    }
}

/**
 * One song's album as a backup or a Memories transfer carried it (Android's `track_album_links` row): the account, Android's
 * provider token and ids ([androidSongId], [androidAlbumId]), where it was learned (`play`, `detail`, `import`) and when.
 */
@Serializable
data class TrackAlbumLinkRecord(
    val accountId: String,
    val provider: String,
    val trackId: String,
    val albumId: String,
    val source: String,
    val updatedAt: Long,
)

/** A Mac album id as Android keys it (Apple Music library ids as `library:<id>`, the others as they are). */
fun androidAlbumId(source: DesktopSource, macId: String): String =
    if (source == DesktopSource.APPLE_MUSIC) androidSongId(source, macId) else macId

/** [androidAlbumId] back to the id the Mac opens the album by. */
fun macAlbumId(source: DesktopSource, albumId: String): String =
    if (source == DesktopSource.APPLE_MUSIC) macTrackId(source, albumId) else albumId

/**
 * Lyrics chosen by hand for one song: the LRC text (or plain text) as applied, where it came from ([provider]: "qq",
 * "netease", "huawei", "lrclib", or [MANUAL] for lyrics pasted / edited here) and that provider's song id.
 */
@Serializable
data class LyricsPick(
    val lrc: String,
    val provider: String,
    val providerSongId: String? = null,
    val pickedAt: Long = 0L,
) {
    companion object {
        /** Lyrics typed or pasted in Edit lyrics (Android's `manual` provider). */
        const val MANUAL = "manual"
    }
}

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
    /** Plays the Subsonic server hasn't heard yet, oldest first ([com.gpo.yoin.desktop.player.MacScrobbler]). */
    val pendingScrobbles: List<com.gpo.yoin.desktop.player.PendingScrobble> = emptyList(),
    /**
     * Albums' About rows from the phone (cloud sync's `album_about`, Android's `album_about_entries`): read only on the
     * Mac (no AI here), every language kept as written ([AlbumAboutRecord]).
     */
    val albumAbouts: List<AlbumAboutRecord> = emptyList(),
    /** Songs' About rows from the phone (cloud sync's `song_about`): read only, every language kept ([SongAboutRecord]). */
    val songAbouts: List<SongAboutRecord> = emptyList(),
    /** Album link pairs per account (Android `album_links`, synced as `album_link`; [AlbumLinkRecord]). */
    val albumLinks: List<AlbumLinkRecord> = emptyList(),
    /**
     * Which album a song is on, as a backup or a Memories transfer brought it (Android `track_album_links`, the backup's
     * `track_album_link`; [TrackAlbumLinkRecord]). The Mac learns the rest from its own plays; never synced (as on Android).
     */
    val trackAlbumLinks: List<TrackAlbumLinkRecord> = emptyList(),
    /**
     * Transfer Memories' ledger kept here (what a transfer already copied, so a rerun only takes what is new), keyed by
     * [com.gpo.yoin.shared.portability.memories.TransferLedger.metaPrefix] then item key, as Android's sync_meta rows.
     * With a Cloud sync replica the ledger is also in its sync_meta; this one covers a Mac that never synced.
     */
    val transferLedger: Map<String, Map<String, String>> = emptyMap(),
    /**
     * Each account's Home layout (Android's `home_layout` row, synced as `home_layout`): the shared layout document
     * (:shared `HomeLayoutCodec`) as written here or received from the phone, kept verbatim. No row = the default
     * layout ("never customized"); Restore default deletes it, which syncs as a delete.
     */
    val homeLayouts: Map<String, HomeLayoutRecord> = emptyMap(),
    /**
     * Your album scores and reviews (Android's `album_ratings`, Mac 0.8 WP14): one row per (account, provider, album),
     * written on the album page's Rate and comment and synced with the phone ([AlbumRatingRecord]).
     */
    val albumRatings: List<AlbumRatingRecord> = emptyList(),
    /**
     * Your titles for album Memories (Android's `album_memory_titles`, Mac 0.8 WP16): written in Memories' title editor,
     * synced with the phone as `album_title` ([AlbumTitleRecord]).
     */
    val albumMemoryTitles: List<AlbumTitleRecord> = emptyList(),
    /**
     * The phone's AI lines for Memories (Android's `memory_copy_cache`, Mac 0.8 WP16): the mood line and the AI title,
     * synced as `memory_copy` / `memory_title`; shown on the Mac, never written here ([MemoryCopyRecord]).
     */
    val memoryCopies: List<MemoryCopyRecord> = emptyList(),
    /** The Inbox (Mac 0.8 WP17; Android `inbox_entries` + `inbox_matches`): local to this Mac, never synced. */
    val inbox: List<InboxEntryRecord> = emptyList(),
    /** When each library item was last opened here (item key → time; Library's Recents, Android `LibraryRecents`), newest 300. */
    val libraryOpens: Map<String, Long> = emptyMap(),
    /**
     * Lyrics you chose for a song (track key → [LyricsPick]): a search result applied or lyrics pasted / edited by hand
     * (Android's user-chosen `lyrics_cache` rows). They win over the server's and the automatic lookup, and never
     * expire; newest [MAX_LYRICS_PICKS] kept. Local to this Mac (Android doesn't sync them either).
     */
    val lyricsPicks: Map<String, LyricsPick> = emptyMap(),
) {
    fun albumMemoryTitle(accountId: String, provider: String, albumId: String): AlbumTitleRecord? =
        albumMemoryTitles.firstOrNull { it.accountId == accountId && it.provider == provider && it.albumId == albumId }

    fun memoryCopy(accountId: String, provider: String, entityType: String, entityId: String): MemoryCopyRecord? =
        memoryCopies.firstOrNull { it.accountId == accountId && it.provider == provider && it.entityType == entityType && it.entityId == entityId }

    val activeAccount: Account? get() = accounts.firstOrNull { it.id == activeAccountId } ?: accounts.firstOrNull()

    fun albumRatingRow(accountId: String, provider: String, albumId: String): AlbumRatingRecord? =
        albumRatings.firstOrNull { it.accountId == accountId && it.provider == provider && it.albumId == albumId }

    /** The album's own score / review row for its service's account ([accountFor], as track scores), or null. */
    fun albumRatingOf(source: DesktopSource, macAlbumId: String): AlbumRatingRecord? {
        val account = accountFor(source) ?: return null
        return albumRatingRow(account.id, source.provider(), androidAlbumId(source, macAlbumId))
    }

    /** Album item key → its score / review row, for each service's account ([accountFor]). */
    val albumRatingsByKey: Map<String, AlbumRatingRecord> by lazy {
        val accountByProvider = DesktopSource.entries.associate { it.provider() to accountFor(it)?.id }
        buildMap {
            albumRatings.forEach { r ->
                if (r.accountId != accountByProvider[r.provider]) return@forEach
                val source = sourceOfProvider(r.provider) ?: return@forEach
                put(itemKey(source, ItemKind.ALBUM, macAlbumId(source, r.albumId)), r)
            }
        }
    }

    /**
     * The score an album shows (Android `albumScore()`): your own album score when you gave one, else the mean of its
     * rated songs as last seen on its page ([albumScores]); null when neither.
     */
    fun shownAlbumScore(albumKey: String): Float? = albumRatingsByKey[albumKey]?.score ?: albumScores[albumKey]

    /** [shownAlbumScore] for every album that has one (Home's Jump Back In marks). */
    val shownAlbumScores: Map<String, Float> by lazy {
        albumScores + albumRatingsByKey.mapNotNull { (k, r) -> r.score?.let { k to it } }
    }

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

    /** Whether any legacy data or account-less note remains to be migrated when accounts change. */
    internal fun hasPendingMigration(): Boolean =
        !legacyScoresRestamped ||
            legacyRatings.isNotEmpty() ||
            settings.homeBlocks != DefaultHomeBlocks ||
            notes.values.any { list -> list.any { it.accountId == null } } ||
            albumNotes.values.any { list -> list.any { it.accountId == null } }

    /** [legacyRatings] and notes without an account moved under their service's account where there is one now. */
    fun migrated(): StoreData = restampedLegacyScores().migratedRatings().withNoteAccounts().migratedHomeBlocks()

    /**
     * The Mac's old Home order ([Settings.homeBlocks], one for every account) becomes each account's layout once, as
     * Android's document, stamped [LEGACY_SCORE_TIME] so the phone's layout wins cloud sync's first join. Waits for an
     * account; an unchanged order writes nothing (the default layout).
     */
    private fun migratedHomeBlocks(): StoreData {
        if (settings.homeBlocks == DefaultHomeBlocks || accounts.isEmpty()) return this
        val write = HomeLayouts.legacy(settings.homeBlocks)?.let(HomeLayouts::recordOf)
        val rows = if (write == null) homeLayouts else accounts.fold(homeLayouts) { m, a ->
            if (a.id in m) m else m + (a.id to HomeLayoutRecord(write, LEGACY_SCORE_TIME))
        }
        return copy(homeLayouts = rows, settings = settings.copy(homeBlocks = DefaultHomeBlocks))
    }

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

        /** Lyrics picks kept ([lyricsPicks]); the oldest go first. */
        const val MAX_LYRICS_PICKS = 400

        /** The time of a score from before scores were kept per account (unknown): older than any real record. */
        const val LEGACY_SCORE_TIME = 0L
    }
}

/** What [LocalStore] found when it opened its file. */
sealed interface StoreOpen {
    /** No file yet (first run), or a store kept in memory only. */
    data object Fresh : StoreOpen

    /** The file read as usual. */
    data object Loaded : StoreOpen

    /**
     * The file couldn't be read ([reason]: the error's type, never its content). It was moved to [corruptCopy] and
     * kept; [backup] is the rolling backup loaded instead, or null when none could be read (the store started
     * empty). When the file couldn't be moved aside either ([corruptCopy] null) the store doesn't save at all
     * ([LocalStore.readOnly]), so the unreadable file is never replaced.
     */
    data class Recovered(val corruptCopy: Path?, val backup: Path?, val reason: String) : StoreOpen
}

/**
 * The desktop app's local store: one JSON file (owner-only permissions) under Application Support,
 * written a moment after each change. Small on purpose; Room / sync come with the shared data layer.
 *
 * Durability (Mac 0.8 WP2):
 * - Each write goes to a temp file beside the store, is fsynced, then renamed over `store.json`, so a crash or a
 *   full disk mid-write leaves the previous file whole.
 * - Rolling backups `store.json.bak.1` (newest) … `.bak.[backups]`: the file on disk is copied there before the
 *   first write of each run and then at most once per [backupInterval] — a bad write can't reach all of them at once.
 * - An unreadable `store.json` is never replaced by an empty store: it is moved to `store.json.corrupt-<time>` and the
 *   newest readable backup is loaded ([opened]; the app shows a notice).
 * - A failed write is reported in [saveError] (the app shows a toast) and retried, never swallowed.
 */
@OptIn(FlowPreview::class)
class LocalStore(
    private val file: Path?,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val backups: Int = 3,
    private val backupInterval: Duration = 1.hours,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

    /** What opening the file found; set once, before [data] is first read. */
    var opened: StoreOpen = StoreOpen.Fresh
        private set

    /** True when the store can't be saved at all: its file was unreadable and couldn't be set aside. */
    var readOnly: Boolean = false
        private set

    /** True while legacy ratings, home blocks or orphan notes may still wait for an account to migrate under. */
    @Volatile
    private var migrationPending: Boolean = true

    private val _data = MutableStateFlow(load().also { migrationPending = it.hasPendingMigration() })
    val data: StateFlow<StoreData> = _data.asStateFlow()

    private val _saveError = MutableStateFlow<String?>(null)

    /** The last write's failure (the error's type and message, no store content); null once a write succeeds. */
    val saveError: StateFlow<String?> = _saveError.asStateFlow()

    /** When the last rolling backup was taken in this run; null = none yet (the first write takes one). */
    private var lastBackupAt: Long? = null

    init {
        if (file != null) {
            // A failed write is retried (2 s, 4 s … 1 min) until it lands or a newer change replaces it. Everything but
            // the value just read is written (not drop(1): a change made before this collector starts would be lost).
            val loaded = _data.value
            _data.filter { it !== loaded }.debounce(400).onEach { d ->
                var wait = 2_000L
                while (!save(d)) {
                    delay(wait)
                    if (_data.value !== d) break
                    wait = (wait * 2).coerceAtMost(60_000L)
                }
            }.launchIn(scope)
            // A recovered store is written straight away, so store.json is whole again.
            if (opened is StoreOpen.Recovered && !readOnly) save(_data.value)
        }
    }

    fun update(block: (StoreData) -> StoreData) = _data.update { prev ->
        val next = block(prev)
        if (next === prev) return@update prev
        // YOI-61 phase 4: skip full note/rating/homeBlock migration scans on routine hot updates (libraryOpens,
        // plays, settings, ratings, inbox) when nothing is pending and no migration-triggering field changed.
        val mayNeedMigration = migrationPending ||
            next.accounts !== prev.accounts ||
            next.legacyRatings !== prev.legacyRatings ||
            !next.legacyScoresRestamped ||
            next.settings.homeBlocks !== prev.settings.homeBlocks ||
            (next.notes !== prev.notes && next.notes.values.any { list -> list.any { it.accountId == null } }) ||
            (next.albumNotes !== prev.albumNotes && next.albumNotes.values.any { list -> list.any { it.accountId == null } })
        if (!mayNeedMigration) {
            next
        } else {
            val migrated = next.migrated()
            migrationPending = migrated.hasPendingMigration()
            migrated
        }
    }

    /** Writes the store now; false when the write failed (also reported in [saveError]). */
    fun flush(): Boolean = save(_data.value)

    private fun decode(path: Path): StoreData = json.decodeFromString(StoreData.serializer(), Files.readString(path))

    private fun load(): StoreData {
        val f = file ?: return StoreData().migrated()
        // A temp file left by a write that never finished: store.json is still the last whole write.
        runCatching { Files.deleteIfExists(tmpFile(f)) }
        if (!Files.exists(f)) return StoreData().migrated()
        val failure = try {
            return decode(f).migrated().also { opened = StoreOpen.Loaded }
        } catch (e: Exception) {
            e
        }
        val reason = failure::class.java.simpleName
        val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val corrupt = runCatching {
            var target = f.resolveSibling("${f.fileName}.corrupt-$stamp")
            var n = 1
            while (Files.exists(target)) target = f.resolveSibling("${f.fileName}.corrupt-$stamp-${n++}")
            Files.move(f, target, StandardCopyOption.ATOMIC_MOVE)
            target
        }.getOrNull()
        if (corrupt == null) readOnly = true
        val restored = backupFiles(f).firstNotNullOfOrNull { b ->
            runCatching { b to decode(b) }.getOrNull()
        }
        opened = StoreOpen.Recovered(corrupt, restored?.first, reason)
        com.gpo.yoin.desktop.app.CrashLog.warn(
            "store",
            "store.json unreadable ($reason); kept as ${corrupt?.fileName ?: "<not moved: read-only>"}; " +
                "loaded ${restored?.first?.fileName ?: "an empty store"}",
        )
        return (restored?.second ?: StoreData()).migrated()
    }

    @Synchronized
    private fun save(d: StoreData): Boolean {
        val f = file ?: return true
        if (readOnly) {
            _saveError.value = "read-only: ${f.fileName} could not be set aside"
            return false
        }
        return try {
            Files.createDirectories(f.parent)
            val now = clock()
            val last = lastBackupAt
            if (last == null || now - last >= backupInterval.inWholeMilliseconds) {
                rotateBackups(f)
                lastBackupAt = now
            }
            AtomicFiles.write(f, json.encodeToString(StoreData.serializer(), d).toByteArray(Charsets.UTF_8), tmpFile(f))
            _saveError.value = null
            true
        } catch (e: Exception) {
            val message = "${e::class.java.simpleName}: ${e.message}"
            if (_saveError.value == null) com.gpo.yoin.desktop.app.CrashLog.warn("store", "save failed: $message")
            _saveError.value = message
            false
        }
    }

    /** `.bak.N-1` → `.bak.N` …, then the store file on disk → `.bak.1` — only if it still reads (a bad file never pushes a good backup out). */
    private fun rotateBackups(f: Path) {
        if (backups <= 0 || !Files.exists(f)) return
        if (runCatching { decode(f) }.isFailure) return
        val list = backupFiles(f)
        for (i in list.size - 1 downTo 1) {
            if (Files.exists(list[i - 1])) Files.move(list[i - 1], list[i], StandardCopyOption.REPLACE_EXISTING)
        }
        Files.copy(f, list[0], StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
        runCatching { Files.setPosixFilePermissions(list[0], PosixFilePermissions.fromString("rw-------")) }
    }

    private fun backupFiles(f: Path): List<Path> = (1..backups).map { f.resolveSibling("${f.fileName}.bak.$it") }

    private fun tmpFile(f: Path): Path = f.resolveSibling("${f.fileName}.tmp")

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

    /**
     * Song note [id] under [trackKey] gets new words (Android `NotesAndMemoriesRepository.updateNote` /
     * `editNoteById`): trimmed; blank words delete it; else the words and `updatedAt` = now (cloud sync's version
     * time, so the edit wins over older copies on the phone). [atMs] files it at another second (Align to now).
     * Returns what changed (the note as it was, for Undo), or null when there is no such note or nothing changed.
     */
    fun editNote(trackKey: String, id: String, text: String, atMs: Long? = null, now: Long = clock()): NoteChange? =
        edit(SONG, trackKey, id, text, atMs, now)

    /** Deletes song note [id] (cloud sync publishes a tombstone); returns it for Undo ([restoreNote]). */
    fun deleteNote(trackKey: String, id: String): NoteChange? = remove(SONG, trackKey, id)

    /**
     * Puts a deleted song note back (Undo), stamped newer than both its last edit and now — Android `restoreNote`
     * (`updatedAt = max(now, updatedAt + 1)`) — so it beats the delete's tombstone if that already reached the cloud.
     */
    fun restoreNote(trackKey: String, note: Note, now: Long = clock()) = restore(SONG, trackKey, note, now)

    fun addAlbumNote(albumKey: String, note: Note) =
        update { it.copy(albumNotes = it.albumNotes + (albumKey to (it.albumNotes[albumKey].orEmpty() + note))) }

    /** [editNote] for an album note (Android `updateAlbumNote`). */
    fun editAlbumNote(albumKey: String, id: String, text: String, now: Long = clock()): NoteChange? =
        edit(ALBUM, albumKey, id, text, null, now)

    /** [deleteNote] for an album note (Android `deleteAlbumNoteById`). */
    fun deleteAlbumNote(albumKey: String, id: String): NoteChange? = remove(ALBUM, albumKey, id)

    /** [restoreNote] for an album note (Android `restoreAlbumNote`). */
    fun restoreAlbumNote(albumKey: String, note: Note, now: Long = clock()) = restore(ALBUM, albumKey, note, now)

    /** Song notes or album notes: which map of [StoreData] a note call works on. */
    private class NoteShelf(val get: (StoreData) -> Map<String, List<Note>>, val put: (StoreData, Map<String, List<Note>>) -> StoreData)

    private fun edit(shelf: NoteShelf, key: String, id: String, text: String, atMs: Long?, now: Long): NoteChange? {
        val words = text.trim()
        if (words.isEmpty()) return remove(shelf, key, id)
        var change: NoteChange? = null
        update { d ->
            change = null
            val home = homeOf(shelf, d, key, id) ?: return@update d
            val list = shelf.get(d)[home].orEmpty()
            val i = list.indexOfFirst { it.id == id }
            val old = list.getOrNull(i) ?: return@update d
            val newAt = atMs?.coerceAtLeast(0L) ?: old.atMs
            if (old.text == words && old.atMs == newAt) return@update d
            change = NoteChange(old, deleted = false, key = home)
            // Android writes the clock as it is (`updatedAt = clock()`), not "newer than the last edit".
            val edited = old.copy(text = words, atMs = newAt, updatedAt = now)
            shelf.put(d, shelf.get(d) + (home to list.toMutableList().also { it[i] = edited }))
        }
        return change
    }

    private fun remove(shelf: NoteShelf, key: String, id: String): NoteChange? {
        var change: NoteChange? = null
        update { d ->
            change = null
            val home = homeOf(shelf, d, key, id) ?: return@update d
            val list = shelf.get(d)[home].orEmpty()
            val old = list.firstOrNull { it.id == id } ?: return@update d
            change = NoteChange(old, deleted = true, key = home)
            val rest = list.filterNot { it.id == id }
            shelf.put(d, if (rest.isEmpty()) shelf.get(d) - home else shelf.get(d) + (home to rest))
        }
        return change
    }

    /**
     * The key note [id] is filed under: [key], or (a linked album copy's note shown on this album's page, pages/AlbumLinks)
     * wherever a note with that id is. Note ids are unique (UUIDs, Android's ids).
     */
    private fun homeOf(shelf: NoteShelf, d: StoreData, key: String, id: String): String? {
        val notes = shelf.get(d)
        if (notes[key].orEmpty().any { it.id == id }) return key
        return notes.entries.firstOrNull { (_, list) -> list.any { it.id == id } }?.key
    }

    private fun restore(shelf: NoteShelf, key: String, note: Note, now: Long) = update { d ->
        val back = note.copy(updatedAt = maxOf(now, note.changedAt + 1))
        val list = shelf.get(d)[key].orEmpty()
        val i = list.indexOfFirst { it.id == note.id }
        val updated = if (i >= 0) list.toMutableList().also { it[i] = back } else list + back
        shelf.put(d, shelf.get(d) + (key to updated))
    }

    /** Keeps [pick] as [trackKey]'s lyrics (replacing an earlier pick), the oldest dropped past [StoreData.MAX_LYRICS_PICKS]. */
    fun putLyricsPick(trackKey: String, pick: LyricsPick) = update { d ->
        val kept = (d.lyricsPicks - trackKey).entries.sortedByDescending { it.value.pickedAt }
            .take(StoreData.MAX_LYRICS_PICKS - 1).associate { it.key to it.value }
        d.copy(lyricsPicks = kept + (trackKey to pick))
    }

    fun recordPlay(record: PlayRecord) = update { d ->
        // The same song again within ten minutes is one play (a seek back, a replay of a skipped start).
        val last = d.plays.firstOrNull()
        if (last != null && last.track.id == record.track.id && record.playedAt - last.playedAt < 10 * 60_000) {
            d
        } else {
            d.copy(plays = (listOf(record) + d.plays).take(StoreData.MAX_PLAYS))
        }
    }

    /** The plays of [known]'s songs (by [trackKey]) in [accountId] get what they were kept without; what a row has stays. */
    fun fillPlays(accountId: String, known: Map<String, TrackItem>) = update { d ->
        val plays = d.plays.map { p ->
            val song = known[trackKeyOf(p.track.source, p.track.id)]?.takeIf { (p.accountId ?: accountId) == accountId }?.snapshot() ?: return@map p
            val t = p.track
            p.copy(
                track = t.copy(
                    title = t.title.ifBlank { song.title }, artist = t.artist.ifBlank { song.artist }, album = t.album?.ifBlank { null } ?: song.album,
                    albumId = t.albumId ?: song.albumId, artistId = t.artistId ?: song.artistId, coverRef = t.coverRef ?: song.coverRef,
                    durationMs = t.durationMs?.takeIf { it > 0 } ?: song.durationMs,
                ),
            )
        }
        if (plays == d.plays) d else d.copy(plays = plays)
    }

    fun setAlbumScore(albumKey: String, score: Float?) = update {
        if (it.albumScores[albumKey] == score) it
        else it.copy(albumScores = if (score == null) it.albumScores - albumKey else it.albumScores + (albumKey to score))
    }

    /**
     * Your album score (Android `NotesAndMemoriesRepository.setAlbumRating`): 0..10 in 0.1 steps, 0 clears it — the row
     * stays with rating 0 (so the clear syncs, and the review on it stays); `updatedAt` = now.
     */
    fun setAlbumRating(accountId: String, provider: String, albumId: String, rating: Float, now: Long = clock()) = update { d ->
        val existing = d.albumRatingRow(accountId, provider, albumId)
        val row = (existing ?: AlbumRatingRecord(accountId, provider, albumId, updatedAt = now))
            .copy(rating = rating.coerceIn(0f, 10f), updatedAt = now)
        d.copy(albumRatings = d.albumRatings.filterNot { it.sameAlbum(row) } + row)
    }

    /**
     * Your album review (Android `setAlbumReview`): trimmed, blank = none; `updatedAt` = now; `reviewUpdatedAt` = now
     * for new words, kept for the same words, null once cleared.
     */
    fun setAlbumReview(accountId: String, provider: String, albumId: String, review: String?, now: Long = clock()) = update { d ->
        val normalized = review?.trim()?.takeIf(String::isNotEmpty)
        val existing = d.albumRatingRow(accountId, provider, albumId)
        val row = (existing ?: AlbumRatingRecord(accountId, provider, albumId, updatedAt = now)).copy(
            review = normalized,
            updatedAt = now,
            reviewUpdatedAt = when {
                normalized == null -> null
                normalized == existing?.review -> existing.reviewUpdatedAt ?: now
                else -> now
            },
        )
        d.copy(albumRatings = d.albumRatings.filterNot { it.sameAlbum(row) } + row)
    }

    /**
     * You name an album's Memory (Android `AlbumMemoryTitleStore.setTitle`): stored trimmed with `updatedAt` = now; a
     * blank title is a restore ([clearAlbumMemoryTitle]); the same title as stored writes nothing (nothing new to sync).
     */
    fun setAlbumMemoryTitle(accountId: String, provider: String, albumId: String, title: String, now: Long = clock()) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return clearAlbumMemoryTitle(accountId, provider, albumId)
        update { d ->
            if (d.albumMemoryTitle(accountId, provider, albumId)?.title == trimmed) d
            else d.copy(
                albumMemoryTitles = d.albumMemoryTitles.filterNot { it.accountId == accountId && it.provider == provider && it.albumId == albumId } +
                    AlbumTitleRecord(accountId, provider, albumId, trimmed, now),
            )
        }
    }

    /** Back to Yoin's title (Android `clearTitle`): the row is deleted, which cloud sync sends as a delete. */
    fun clearAlbumMemoryTitle(accountId: String, provider: String, albumId: String) = update { d ->
        if (d.albumMemoryTitle(accountId, provider, albumId) == null) d
        else d.copy(albumMemoryTitles = d.albumMemoryTitles.filterNot { it.accountId == accountId && it.provider == provider && it.albumId == albumId })
    }

    fun settings(block: (Settings) -> Settings) = update { it.copy(settings = block(it.settings)) }

    /**
     * Keeps [layout] as [accountId]'s Home layout — Android `HomeViewModel.persist` through `HomeLayoutStore`: a default
     * layout with nothing retained deletes the row ("never customized"; cloud sync sends the delete), anything else
     * writes its document stamped [now], skipped when the row already holds that document.
     */
    fun putHomeLayout(accountId: String, layout: com.gpo.yoin.shared.home.HomeLayout, now: Long = clock()) = update { d ->
        when (val action = com.gpo.yoin.shared.home.homePersistAction(layout)) {
            com.gpo.yoin.shared.home.HomePersistAction.Clear ->
                if (accountId in d.homeLayouts) d.copy(homeLayouts = d.homeLayouts - accountId) else d
            is com.gpo.yoin.shared.home.HomePersistAction.Write -> {
                val stored = d.homeLayouts[accountId]?.sectionsJson?.let(com.gpo.yoin.shared.home.HomeLayoutCodec::decode)
                if (stored == action.document) d
                else d.copy(homeLayouts = d.homeLayouts + (accountId to HomeLayoutRecord(com.gpo.yoin.shared.home.HomeLayoutCodec.encode(action.document), now)))
            }
        }
    }

    companion object {
        private val SONG = NoteShelf({ it.notes }, { d, m -> d.copy(notes = m) })
        private val ALBUM = NoteShelf({ it.albumNotes }, { d, m -> d.copy(albumNotes = m) })

        /** ~/Library/Application Support/Yoin Desktop/store.json, or -Dyoin.desktop.dataDir for tests and screenshots. */
        fun defaultFile(): Path {
            val dir = (System.getProperty("yoin.desktop.dataDir") ?: System.getenv("YOIN_DESKTOP_DATADIR"))?.let { Paths.get(it) }
                ?: com.gpo.yoin.desktop.DesktopOs.dataDir()
            return dir.resolve("store.json")
        }
    }
}

fun DesktopSource.short() = name.lowercase()
