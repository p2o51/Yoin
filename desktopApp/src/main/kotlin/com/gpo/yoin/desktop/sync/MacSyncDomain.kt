package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumLinkRecord
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.AlbumTitleRecord
import com.gpo.yoin.desktop.data.MemoryCopyRecord
import com.gpo.yoin.desktop.data.HomeLayoutRecord
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.macTrackId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.data.sourceOfProvider
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.backup.PlaylistBackupRow
import com.gpo.yoin.shared.data.TrackRatingScale
import com.gpo.yoin.shared.sync.ApplyOutcome
import com.gpo.yoin.shared.sync.DomainRow
import com.gpo.yoin.shared.sync.SkipReason
import com.gpo.yoin.shared.sync.SyncAdapter
import com.gpo.yoin.shared.sync.SyncSettingKeys
import com.gpo.yoin.shared.sync.SyncProviders
import com.gpo.yoin.shared.sync.adapters.AlbumAboutEntryRow
import com.gpo.yoin.shared.sync.adapters.AlbumLinkRow
import com.gpo.yoin.shared.sync.adapters.AlbumNoteRow
import com.gpo.yoin.shared.sync.adapters.AlbumRatingRow
import com.gpo.yoin.shared.sync.adapters.AlbumTitleRow
import com.gpo.yoin.shared.sync.adapters.HomeLayoutRow
import com.gpo.yoin.shared.sync.adapters.LyricsCacheRow
import com.gpo.yoin.shared.sync.adapters.LyricsTranslationRow
import com.gpo.yoin.shared.sync.adapters.MemoryCopyRow
import com.gpo.yoin.shared.sync.adapters.SettingsSyncAdapter
import com.gpo.yoin.shared.sync.adapters.SongAboutRow
import com.gpo.yoin.shared.sync.adapters.SongNoteRow
import com.gpo.yoin.shared.sync.adapters.SyncDomain
import com.gpo.yoin.shared.sync.adapters.TrackRatingRow
import com.gpo.yoin.shared.sync.identity.SyncProfile
import kotlinx.serialization.json.JsonObject

/**
 * What the Mac keeps, as cloud sync's shared adapters read it (iOS's `SyncDomainBridge`, over [LocalStore]):
 *
 * - **profiles**: the Mac's accounts (id = the local profile id; Subsonic server + user, Spotify user id) — the
 *   shared `AccountBinder` matches them to Android's accounts by fingerprint, as between two phones.
 * - **track ratings** (`local_ratings`): already Android's rows (provider token, Android song id, null = cleared).
 *   A score from another device lands as Android writes it: not owed to the server (`needsSync = false`).
 * - **song notes** and **album notes**: the Mac's notes, keyed by track / album key, with the note's account,
 *   title, artist and times; Android's ids are kept.
 * - **Spotify Client ID** (the one setting the Mac has; see [MacSettingsSyncAdapter]).
 *
 * - **album About** (`album_about`, read only, every language): through [MacAlbumAboutSyncAdapter], which reads and
 *   writes [com.gpo.yoin.desktop.data.StoreData.albumAbouts] itself (the methods here stay empty).
 * - **Home layout** (`home_layout`, per account): [com.gpo.yoin.desktop.data.StoreData.homeLayouts], the document kept
 *   verbatim both ways; Restore default deletes the row (a delete on the wire), as on Android.
 * - **album scores and reviews** (`album_rating`, `album_review`, per account; Mac 0.8 WP14): Android's `album_ratings`
 *   rows as [com.gpo.yoin.desktop.data.StoreData.albumRatings], through :shared's AlbumRatingSyncAdapter and
 *   AlbumReviewSyncAdapter (each writes only its own field of the shared row).
 *
 * - **Memories** (Mac 0.8 WP16): your album Memory titles (`album_title`, [com.gpo.yoin.desktop.data.StoreData.albumMemoryTitles],
 *   a restore is a delete) both ways, and the phone's AI lines (`memory_copy`, `memory_title` over one
 *   [com.gpo.yoin.desktop.data.StoreData.memoryCopies] row, each kind its own half) kept to show and relayed.
 *
 * - **album links** (`album_link`, per account): [com.gpo.yoin.desktop.data.StoreData.albumLinks], both ways through
 *   :shared's AlbumLinkSyncAdapter (never deleted: an unlink is the pair's `removed` state).
 * - **song About** (`song_about`, read only, every language): through [MacSongAboutSyncAdapter], which reads and writes
 *   [com.gpo.yoin.desktop.data.StoreData.songAbouts] itself (the methods here stay empty).
 *
 * Everything else (translations, playlist
 * backups) has no adapter on the Mac: the engine carries those records unchanged in this Mac's copy, so
 * nothing Android wrote is lost or rewritten. Their methods here are never called.
 *
 * Writes go to the store's memory at once; [MacCloudSync] writes the store file before the sync file after every
 * operation, so an apply is never recorded before the row is on disk.
 */
class MacSyncDomain(private val store: LocalStore) : SyncDomain {
    private val data get() = store.data.value

    override fun profiles(): List<SyncProfile> = data.accounts.map { a ->
        SyncProfile(
            id = a.id,
            provider = when (a.kind) {
                AccountKind.SUBSONIC -> SyncProviders.SUBSONIC
                AccountKind.APPLE_MUSIC -> SyncProviders.APPLE_MUSIC
                AccountKind.SPOTIFY -> SyncProviders.SPOTIFY
            },
            displayName = a.label,
            createdAt = a.createdAt ?: 0L,
            credentialsReadable = !a.needsReconnect,
            subsonicServerUrl = a.serverUrl.takeIf { a.kind == AccountKind.SUBSONIC },
            subsonicUsername = a.username.takeIf { a.kind == AccountKind.SUBSONIC },
            spotifyUserId = a.username.takeIf { a.kind == AccountKind.SPOTIFY },
        )
    }

    // ------------------------------------------------------------------ track ratings

    override fun trackRatings(profileId: String): List<TrackRatingRow> =
        data.localRatings.filter { it.accountId == profileId }.map { it.toRow() }

    override fun trackRating(profileId: String, provider: String, songId: String): TrackRatingRow? =
        data.ratingRow(profileId, provider, songId)?.toRow()

    override fun putTrackRating(profileId: String, row: TrackRatingRow): Boolean {
        val rating = row.rating?.toFloat()
        // Android's TrackRatingSyncAdapter: a synced score isn't sent to the server again (needsSync = false).
        store.putRating(LocalRating(profileId, row.provider, row.songId, rating, TrackRatingScale.serverStars(rating), needsSync = false, updatedAt = row.updatedAt))
        return true
    }

    override fun deleteTrackRating(profileId: String, provider: String, songId: String): Boolean {
        store.update { d -> d.copy(localRatings = d.localRatings.filterNot { it.accountId == profileId && it.provider == provider && it.songId == songId }) }
        return true
    }

    /** Float → Double through its decimal text, as the shared adapter reads it back (7.3f → 7.3). */
    private fun LocalRating.toRow() = TrackRatingRow(provider, songId, rating?.toString()?.toDouble(), updatedAt)

    // ------------------------------------------------------------------ song notes

    override fun notes(profileId: String): List<SongNoteRow> = data.notes.flatMap { (key, list) ->
        val ref = NoteKeys.parseTrack(key) ?: return@flatMap emptyList()
        list.filter { it.accountId == profileId }.map { it.toSongRow(ref) }
    }

    override fun note(id: String): SongNoteRow? {
        data.notes.forEach { (key, list) ->
            val n = list.firstOrNull { it.id == id } ?: return@forEach
            val ref = NoteKeys.parseTrack(key) ?: return null
            return n.toSongRow(ref)
        }
        return null
    }

    override fun putNote(row: SongNoteRow): Boolean {
        val key = NoteKeys.track(row.provider, row.trackId)
        val note = Note(
            id = row.id, atMs = row.positionMs, text = row.content, createdAt = row.createdAt, accountId = row.profileId,
            updatedAt = row.updatedAt, title = row.title, artist = row.artist,
        )
        store.update { d -> d.copy(notes = d.notes.replaceNote(key, note)) }
        return true
    }

    override fun deleteNote(id: String, profileId: String): Boolean {
        store.update { d -> d.copy(notes = d.notes.withoutNote(id, profileId)) }
        return true
    }

    private fun Note.toSongRow(ref: NoteKeys.Ref) = SongNoteRow(
        id = id, profileId = accountId.orEmpty(), trackId = ref.id, provider = ref.provider, content = text,
        createdAt = createdAt, updatedAt = changedAt, title = title.orEmpty(), artist = artist.orEmpty(), positionMs = atMs,
    )

    // ------------------------------------------------------------------ album notes

    override fun albumNotes(profileId: String): List<AlbumNoteRow> = data.albumNotes.flatMap { (key, list) ->
        val ref = NoteKeys.parseAlbum(key) ?: return@flatMap emptyList()
        list.filter { it.accountId == profileId }.map { it.toAlbumRow(ref) }
    }

    override fun albumNote(id: String): AlbumNoteRow? {
        data.albumNotes.forEach { (key, list) ->
            val n = list.firstOrNull { it.id == id } ?: return@forEach
            val ref = NoteKeys.parseAlbum(key) ?: return null
            return n.toAlbumRow(ref)
        }
        return null
    }

    override fun putAlbumNote(row: AlbumNoteRow): Boolean {
        val key = NoteKeys.album(row.provider, row.albumId)
        val note = Note(
            id = row.id, atMs = null, text = row.content, createdAt = row.createdAt, accountId = row.profileId,
            updatedAt = row.updatedAt, title = row.albumName, artist = row.artist,
        )
        store.update { d -> d.copy(albumNotes = d.albumNotes.replaceNote(key, note)) }
        return true
    }

    override fun deleteAlbumNote(id: String, profileId: String): Boolean {
        store.update { d -> d.copy(albumNotes = d.albumNotes.withoutNote(id, profileId)) }
        return true
    }

    private fun Note.toAlbumRow(ref: NoteKeys.Ref) = AlbumNoteRow(
        id = id, profileId = accountId.orEmpty(), albumId = ref.id, provider = ref.provider, content = text,
        createdAt = createdAt, updatedAt = changedAt, albumName = title.orEmpty(), artist = artist.orEmpty(),
    )

    // ------------------------------------------------------------------ settings

    override fun spotifyClientId(): String? = data.settings.spotifyClientId.takeIf(String::isNotBlank)

    override fun spotifyProfileCount(): Int = data.accounts.count { it.kind == AccountKind.SPOTIFY }

    override fun putSpotifyClientId(clientId: String): Boolean {
        store.settings { it.copy(spotifyClientId = clientId) }
        return true
    }

    /**
     * Settings › Lyrics › Translate lyrics into, as Android stores its translation language ("Simplified Chinese"): the
     * choice made here, else Android's default — the Mac's own default for its language (Chinese on a zh Mac) is not a
     * choice, so it isn't published (the shared adapter publishes explicit values only).
     */
    override fun aboutLanguage(): String =
        data.settings.translationLanguage?.let(com.gpo.yoin.desktop.data.TranslationLanguages::normalize) ?: SettingsSyncAdapter.DEFAULT_TARGET_LANGUAGE

    /** The phone's (or another desktop's) choice: kept as this Mac's Translate lyrics into. */
    override fun putTranslationLanguage(language: String): Boolean {
        if (language !in com.gpo.yoin.desktop.data.TranslationLanguages.ALL) return false
        store.settings { it.copy(translationLanguage = language) }
        return true
    }

    // ------------------------------------------------------------------ Home layout

    /** The account's Home layout document as stored (no row = the default), for :shared's HomeLayoutSyncAdapter. */
    override fun homeLayout(profileId: String): HomeLayoutRow? =
        data.homeLayouts[profileId]?.let { HomeLayoutRow(it.sectionsJson, it.updatedAt) }

    /** The phone's (or another Mac's) layout, kept exactly as received: unknown sections and keys ride along. */
    override fun putHomeLayout(profileId: String, row: HomeLayoutRow): Boolean {
        store.update { d -> d.copy(homeLayouts = d.homeLayouts + (profileId to HomeLayoutRecord(row.sectionsJson, row.updatedAt))) }
        return true
    }

    /** Restore default on another device: back to the default layout. */
    override fun deleteHomeLayout(profileId: String): Boolean {
        store.update { d -> d.copy(homeLayouts = d.homeLayouts - profileId) }
        return true
    }

    // ------------------------------------------------------------------ album scores and reviews

    override fun albumRatings(profileId: String): List<AlbumRatingRow> =
        data.albumRatings.filter { it.accountId == profileId }.map { it.toRow() }

    override fun albumRating(profileId: String, provider: String, albumId: String): AlbumRatingRow? =
        data.albumRatingRow(profileId, provider, albumId)?.toRow()

    /** A score or review from another device, as :shared's adapters wrote the row (both fields, the row's times). */
    override fun putAlbumRating(profileId: String, row: AlbumRatingRow): Boolean {
        val record = AlbumRatingRecord(
            accountId = profileId, provider = row.provider, albumId = row.albumId, rating = row.rating.toFloat(),
            review = row.review, reviewUpdatedAt = row.reviewUpdatedAt, updatedAt = row.updatedAt,
        )
        store.update { d -> d.copy(albumRatings = d.albumRatings.filterNot { it.sameAlbum(record) } + record) }
        return true
    }

    override fun deleteAlbumRating(profileId: String, provider: String, albumId: String): Boolean {
        store.update { d -> d.copy(albumRatings = d.albumRatings.filterNot { it.accountId == profileId && it.provider == provider && it.albumId == albumId }) }
        return true
    }

    /** Float → Double through its decimal text, as the shared adapter reads it back (8.7f → 8.7). */
    private fun AlbumRatingRecord.toRow() =
        AlbumRatingRow(provider, albumId, rating.toString().toDouble(), review, reviewUpdatedAt, updatedAt)

    // ------------------------------------------------------------------ Memories: your titles, the phone's AI lines

    override fun albumTitles(profileId: String): List<AlbumTitleRow> =
        data.albumMemoryTitles.filter { it.accountId == profileId }.map { AlbumTitleRow(it.provider, it.albumId, it.title, it.updatedAt) }

    override fun albumTitle(profileId: String, provider: String, albumId: String): AlbumTitleRow? =
        data.albumMemoryTitle(profileId, provider, albumId)?.let { AlbumTitleRow(it.provider, it.albumId, it.title, it.updatedAt) }

    /** A title from another device, as :shared's adapter wrote it (trimmed, the record's time). */
    override fun putAlbumTitle(profileId: String, row: AlbumTitleRow): Boolean {
        val record = AlbumTitleRecord(profileId, row.provider, row.albumId, row.title, row.updatedAt)
        store.update { d ->
            d.copy(albumMemoryTitles = d.albumMemoryTitles.filterNot { it.accountId == profileId && it.provider == row.provider && it.albumId == row.albumId } + record)
        }
        return true
    }

    /** Restore Yoin's title on another device: the row goes. */
    override fun deleteAlbumTitle(profileId: String, provider: String, albumId: String): Boolean {
        store.clearAlbumMemoryTitle(profileId, provider, albumId)
        return true
    }

    override fun memoryCopies(profileId: String): List<MemoryCopyRow> =
        data.memoryCopies.filter { it.accountId == profileId }.map { it.toRow() }

    override fun memoryCopy(profileId: String, provider: String, entityType: String, entityId: String): MemoryCopyRow? =
        data.memoryCopy(profileId, provider, entityType, entityId)?.toRow()

    /** The phone's mood line or AI title (each adapter writes only its half of the row, as on Android). */
    override fun putMemoryCopy(profileId: String, row: MemoryCopyRow): Boolean {
        val record = MemoryCopyRecord(
            accountId = profileId, provider = row.provider, entityType = row.entityType, entityId = row.entityId,
            copyText = row.copyText, promptHash = row.promptHash, generatedAt = row.generatedAt,
            title = row.title, titlePromptHash = row.titlePromptHash,
        )
        store.update { d -> d.copy(memoryCopies = d.memoryCopies.filterNot { it.sameEntity(record) } + record) }
        return true
    }

    private fun MemoryCopyRecord.toRow() =
        MemoryCopyRow(provider, entityType, entityId, copyText, promptHash, generatedAt, title, titlePromptHash)

    // ------------------------------------------------------------------ album links (both ways; :shared AlbumLinkSyncAdapter)

    /** [profileId]'s pairs as stored, every state (a newer client's state too: the adapter leaves those alone). */
    override fun albumLinks(profileId: String): List<AlbumLinkRow> =
        data.albumLinks.filter { it.accountId == profileId }.map { it.toRow() }

    override fun albumLink(profileId: String, provider: String, albumIdA: String, albumIdB: String): AlbumLinkRow? =
        data.albumLinks.firstOrNull { it.accountId == profileId && it.provider == provider && it.albumIdA == albumIdA && it.albumIdB == albumIdB }?.toRow()

    /** A pair from another device, as the shared adapter wrote it (its state and time). */
    override fun putAlbumLink(profileId: String, row: AlbumLinkRow): Boolean {
        val record = AlbumLinkRecord(profileId, row.provider, row.albumIdA, row.albumIdB, row.state, row.updatedAt)
        store.update { d -> d.copy(albumLinks = d.albumLinks.filterNot { it.samePair(record) } + record) }
        return true
    }

    private fun AlbumLinkRecord.toRow() = AlbumLinkRow(provider, albumIdA, albumIdB, state, updatedAt)

    // ------------------------------------------------------------------ kinds the Mac doesn't keep (no adapter)

    override fun songAbouts(): List<SongAboutRow> = emptyList()
    override fun songAbout(titleKey: String, artistKey: String, albumKey: String, kind: String, entryKey: String): SongAboutRow? = null
    override fun putSongAbout(row: SongAboutRow): Boolean = false
    override fun songAboutEntryCount(): Int = 0
    override fun albumAbouts(): List<AlbumAboutEntryRow> = emptyList()
    override fun albumAbout(provider: String, albumId: String, kind: String, entryKey: String): AlbumAboutEntryRow? = null
    override fun putAlbumAbout(row: AlbumAboutEntryRow): Boolean = false
    override fun albumAboutEntryCount(): Int = 0
    override fun paidLyricsTranslations(): List<LyricsTranslationRow> = emptyList()
    override fun lyricsTranslation(trackProvider: String, trackRawId: String, sourceHash: String, targetLanguage: String, model: String): LyricsTranslationRow? = null
    override fun insertLyricsTranslationIfAbsent(row: LyricsTranslationRow): Boolean = false
    override fun deleteLyricsTranslation(trackProvider: String, trackRawId: String, sourceHash: String, targetLanguage: String, model: String): Boolean = false
    override fun lyricsCache(trackProvider: String, trackRawId: String): LyricsCacheRow? = null
    override fun writeLyricsCache(row: LyricsCacheRow): Boolean = false
    override fun playlistBackups(): List<PlaylistBackupRow> = emptyList()
    override fun playlistBackup(id: String): PlaylistBackupRow? = null
    override fun putPlaylistBackup(row: PlaylistBackupRow): Boolean = false
    override fun deletePlaylistBackup(id: String): Boolean = false
}

/** [Note] [id] put in [key]'s list (taken out of any other list first), keeping the list's order. */
private fun Map<String, List<Note>>.replaceNote(key: String, note: Note): Map<String, List<Note>> {
    val rest = withoutNote(note.id, profileId = null)
    val list = this[key].orEmpty()
    val i = list.indexOfFirst { it.id == note.id }
    val updated = if (i >= 0) list.toMutableList().also { it[i] = note } else rest[key].orEmpty() + note
    return rest + (key to updated)
}

/** Without the note [id] (only [profileId]'s, when given); lists left empty are dropped. */
private fun Map<String, List<Note>>.withoutNote(id: String, profileId: String?): Map<String, List<Note>> =
    mapValues { (_, list) -> list.filterNot { it.id == id && (profileId == null || it.accountId == profileId) } }
        .filterValues { it.isNotEmpty() }

/**
 * Between the Mac's note keys and Android's (provider token, raw id): a song's notes sit under its track key
 * (`subsonic:<id>`, `apple_music:<id>`, `spotify_connect:spotify:track:<id>`), an album's under its item key
 * (`subsonic:album:<id>`); ids as Android keys them ([androidSongId]: Apple Music library ids as `library:<id>`,
 * Spotify's bare id). A provider the Mac doesn't play is kept under `provider:<token>:…` so it round-trips.
 */
object NoteKeys {
    data class Ref(val provider: String, val id: String)

    private const val OTHER = "provider:"

    fun track(provider: String, songId: String): String {
        val source = sourceOfProvider(provider) ?: return "$OTHER$provider:$songId"
        return source.name.lowercase() + ":" + macTrackId(source, songId)
    }

    fun album(provider: String, albumId: String): String {
        val source = sourceOfProvider(provider) ?: return "$OTHER$provider:album:$albumId"
        return source.name.lowercase() + ":album:" + if (source == DesktopSource.APPLE_MUSIC) macTrackId(source, albumId) else albumId
    }

    fun parseTrack(key: String): Ref? {
        if (key.startsWith(OTHER)) {
            val rest = key.removePrefix(OTHER)
            return Ref(rest.substringBefore(':'), rest.substringAfter(':', "")).takeIf { it.id.isNotEmpty() }
        }
        val source = sourceOf(key.substringBefore(':')) ?: return null
        val id = key.substringAfter(':', "").takeIf(String::isNotEmpty) ?: return null
        return Ref(source.provider(), androidSongId(source, id))
    }

    fun parseAlbum(key: String): Ref? {
        val (head, rest) = if (key.startsWith(OTHER)) {
            val r = key.removePrefix(OTHER)
            r.substringBefore(':') to r.substringAfter(':', "")
        } else {
            key.substringBefore(':') to key.substringAfter(':', "")
        }
        if (!rest.startsWith("album:")) return null // playlist scrapbooks stay on the Mac
        val id = rest.removePrefix("album:").takeIf(String::isNotEmpty) ?: return null
        if (key.startsWith(OTHER)) return Ref(head, id)
        val source = sourceOf(head) ?: return null
        return Ref(source.provider(), if (source == DesktopSource.APPLE_MUSIC) androidSongId(source, id) else id)
    }

    private fun sourceOf(name: String) = DesktopSource.entries.firstOrNull { it.name.lowercase() == name }
}

/**
 * Android's `setting` kind, as far as the Mac has it: `spotify_client_id` (the shared rules — bootstrap only: taken
 * when this Mac has no Client ID and no Spotify account; this Mac's own is published) and `translation_language`
 * (Settings › Lyrics › Translate lyrics into, Android's adapter rules: explicit values only, last writer wins). The
 * scroll-edge style is an Android setting the Mac doesn't have: it is skipped and carried unchanged.
 */
class MacSettingsSyncAdapter(private val inner: SettingsSyncAdapter) : SyncAdapter by inner {
    override suspend fun readAll(localProfileId: String?): List<DomainRow> =
        inner.readAll(localProfileId).filter { it.key in KEYS }

    override suspend fun apply(localProfileId: String?, key: String, payload: JsonObject, versionTs: Long, expectedLocalHash: String?): ApplyOutcome =
        if (key in KEYS) inner.apply(localProfileId, key, payload, versionTs, expectedLocalHash)
        else ApplyOutcome.Skipped(SkipReason.POLICY, null)

    override suspend fun delete(localProfileId: String?, key: String, expectedLocalHash: String?): ApplyOutcome =
        if (key in KEYS) inner.delete(localProfileId, key, expectedLocalHash)
        else ApplyOutcome.Skipped(SkipReason.POLICY, null)

    companion object {
        /** The settings the Mac keeps and syncs. */
        val KEYS: Set<String> = setOf(SyncSettingKeys.SPOTIFY_CLIENT_ID, SyncSettingKeys.TRANSLATION_LANGUAGE)
    }
}
