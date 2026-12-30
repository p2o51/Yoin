package com.gpo.yoin.di

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.Room
import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.album.LinkedSongRatings
import com.gpo.yoin.data.backup.PlaylistBackupStore
import com.gpo.yoin.data.blend.BlendLabsStore
import com.gpo.yoin.data.cache.DetailCacheStore
import com.gpo.yoin.data.echoes.EchoesRepository
import com.gpo.yoin.data.echoes.EchoesSnapshotStore
import com.gpo.yoin.data.highlight.HomeGreetingStore
import com.gpo.yoin.data.home.HomeLayoutStore
import com.gpo.yoin.data.home.HomeSnapshotStore
import com.gpo.yoin.data.integration.neodb.NeoDbTokenStore
import com.gpo.yoin.data.library.LibrarySnapshotStore
import com.gpo.yoin.data.local.AiProviderStore
import com.gpo.yoin.data.local.FileAiProviderStore
import com.gpo.yoin.data.local.YoinDatabase
import com.gpo.yoin.data.local.YoinDatabaseMigrations
import com.gpo.yoin.data.local.adoptMovedGeminiKey
import com.gpo.yoin.data.local.geminiKeyOutMigration
import com.gpo.yoin.data.lyrics.LyricsSourceOrderStore
import com.gpo.yoin.data.lyrics.SharedPrefsLyricsSourceOrderStore
import com.gpo.yoin.data.memory.AlbumMemoryTitleStore
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.offline.OfflineCollection
import com.gpo.yoin.data.openin.OpenInSettingsStore
import com.gpo.yoin.data.profile.AndroidKeyStoreCredentialsCipher
import com.gpo.yoin.data.profile.AppleMusicNameRegionStore
import com.gpo.yoin.data.profile.EncryptedProfileCredentialsCodec
import com.gpo.yoin.data.profile.FileBackedProfileCredentialsStore
import com.gpo.yoin.data.profile.PlaintextProfileCredentialsCodec
import com.gpo.yoin.data.profile.ProfileAvatarStore
import com.gpo.yoin.data.profile.ProfileCredentialsCodec
import com.gpo.yoin.data.profile.ProfileCredentialsStore
import com.gpo.yoin.data.remote.applemusic.AppleMusicDeveloperTokenStore
import com.gpo.yoin.data.remote.applemusic.EncryptedDeveloperTokenStore
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.repository.RoomLibraryRecentsSource
import com.gpo.yoin.ui.home.HomeEditHintStore
import com.gpo.yoin.ui.home.JbiHiddenStore
import com.gpo.yoin.ui.home.JbiMemoryTurn
import com.gpo.yoin.ui.home.SharedPrefsHomeEditHintStore
import com.gpo.yoin.ui.home.SharedPrefsJbiHiddenStore
import com.gpo.yoin.ui.library.LibraryOpenStore
import com.gpo.yoin.ui.library.LibraryPinStore
import com.gpo.yoin.ui.library.LibrarySortStore
import com.gpo.yoin.ui.library.SharedPrefsLibraryOpenStore
import com.gpo.yoin.ui.library.SharedPrefsLibraryPinStore
import com.gpo.yoin.ui.library.SharedPrefsLibrarySortStore
import com.gpo.yoin.ui.nowplaying.LyricHintStore
import com.gpo.yoin.ui.nowplaying.SharedPrefsLyricHintStore
import com.gpo.yoin.ui.nowplaying.SharedPrefsSpotifyDeviceMemory
import com.gpo.yoin.ui.nowplaying.SpotifyDeviceMemory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Owns local persistence singletons: the Room [database], device-local encrypted credential stores
 * under `noBackupFilesDir`, file/Room caches, and SharedPreferences UI hint/layout stores.
 */
internal class StorageGraph(
    private val context: Context,
    private val scope: CoroutineScope,
    private val activeProfileId: () -> StateFlow<String?>,
    private val holdsOfflineCollection: suspend (profileId: String, kind: OfflineCollection.Kind, id: String) -> Boolean,
    private val cachedAlbumFor: suspend (profileId: String, id: MediaId) -> Album?,
    private val albumTracks: suspend (id: MediaId) -> List<Track>?,
    private val songRating: (id: MediaId) -> Flow<Float?>,
    private val echoesRepository: () -> EchoesRepository,
) {
    val database: YoinDatabase by lazy {
        Room.databaseBuilder(context, YoinDatabase::class.java, "yoin-database")
            .addMigrations(*YoinDatabaseMigrations.ALL)
            // v45 → v46: the Gemini key moves out of Room (Auto Backup) into the no-backup AI store.
            .addMigrations(geminiKeyOutMigration { key -> aiProviderStore.adoptMovedGeminiKey(key) })
            // v46 → v47: the Inbox's screenshots and photos (YOI-97).
            .addMigrations(com.gpo.yoin.data.local.MIGRATION_INBOX_IMAGE)
            .addCallback(YoinDatabaseMigrations.createCallback)
            // Safeguard for restoring a newer schema backup onto an older app build.
            .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = false)
            .build()
    }

    /** Legacy plaintext codec used only by one-shot startup migration of inline `credentialsJson`. */
    val legacyCredentialsCodec: ProfileCredentialsCodec = PlaintextProfileCredentialsCodec()

    /**
     * Device-local AES-GCM encrypted credential store under `noBackupFilesDir/profile_credentials/`,
     * excluded from Android Auto Backup so secrets stay on-device.
     */
    val credentialsStore: ProfileCredentialsStore by lazy {
        FileBackedProfileCredentialsStore(
            storageDir = File(context.noBackupFilesDir, "profile_credentials"),
            codec = EncryptedProfileCredentialsCodec(
                cipher = AndroidKeyStoreCredentialsCipher(),
            ),
        )
    }

    /** Device-local AES-GCM NeoDB token store under `noBackupFilesDir/neodb/`. */
    val neoDbTokenStore: NeoDbTokenStore by lazy {
        NeoDbTokenStore(
            cipher = AndroidKeyStoreCredentialsCipher(),
            storageDir = File(context.noBackupFilesDir, "neodb"),
        )
    }

    /** Yoin's Apple Music developer token between starts, AES-GCM encrypted under `noBackupFilesDir/apple_music/`. */
    val appleMusicDeveloperTokenStore: AppleMusicDeveloperTokenStore by lazy {
        EncryptedDeveloperTokenStore(
            cipher = AndroidKeyStoreCredentialsCipher(),
            storageDir = File(context.noBackupFilesDir, "apple_music"),
        )
    }

    /** AI settings v2: service, tier, and non-Gemini keys (`data/local/AiProviderStore`). */
    val aiProviderStore: AiProviderStore by lazy { FileAiProviderStore(context.applicationContext) }

    /** Cached profile avatar URLs by profile id. */
    val profileAvatarStore: ProfileAvatarStore by lazy { ProfileAvatarStore(context) }

    val appleMusicNameRegionStore: AppleMusicNameRegionStore by lazy { AppleMusicNameRegionStore(context) }

    /** "Open in Yoin" and clipboard prompt settings (`docs/open-in-yoin.md`). */
    val openInSettingsStore: OpenInSettingsStore by lazy { OpenInSettingsStore(context) }

    /** Cached 3-slot daily Home greetings pre-generated on-device for instant first paint. */
    val homeGreetingStore: HomeGreetingStore by lazy { HomeGreetingStore(context) }

    /** Playlist backups stored in Room and synced via Cloud Sync (`docs/playlist-transfer.md`). */
    val playlistBackupStore: PlaylistBackupStore by lazy { PlaylistBackupStore(database) }

    /** Device-local Yoin Labs toggle for Yoin Blend (default false). */
    val blendLabsStore: BlendLabsStore by lazy { BlendLabsStore(context) }

    val detailCacheStore: DetailCacheStore by lazy {
        DetailCacheStore(
            database.detailCacheDao(),
            scope = scope,
            // Downloaded albums and playlists retain their detail cache so they open offline.
            keeps = { profileId, kind, id ->
                val offlineKind = when (kind) {
                    DetailCacheStore.KIND_ALBUM -> OfflineCollection.Kind.Album
                    DetailCacheStore.KIND_PLAYLIST -> OfflineCollection.Kind.Playlist
                    else -> null
                }
                offlineKind != null && holdsOfflineCollection(profileId, offlineKind, id)
            },
        )
    }

    val homeLayoutStore: HomeLayoutStore by lazy { HomeLayoutStore(database.homeLayoutDao()) }

    /**
     * Per-account Home feed snapshots under `noBackupFilesDir` (excluded from cloud backup and
     * system cache eviction). Constructing it touches no disk.
     */
    val homeSnapshotStore: HomeSnapshotStore by lazy {
        HomeSnapshotStore(
            directory = { File(context.noBackupFilesDir, HomeSnapshotStore.DIRECTORY_NAME) },
            scope = scope,
        )
    }

    /** What each account's library held last time, under `noBackupFilesDir` as [homeSnapshotStore]'s feeds are. */
    val librarySnapshotStore: LibrarySnapshotStore by lazy {
        LibrarySnapshotStore(
            directory = { File(context.noBackupFilesDir, LibrarySnapshotStore.DIRECTORY_NAME) },
            scope = scope,
        )
    }

    /** Device-local Library sort preferences per profile and tab. */
    val librarySortStore: LibrarySortStore by lazy { SharedPrefsLibrarySortStore(context) }

    /** Device-local Library recent-open timestamps per profile. */
    val libraryOpenStore: LibraryOpenStore by lazy { SharedPrefsLibraryOpenStore(context) }

    /** What each profile pinned in Library, kept on this device and in its backup. */
    val libraryPinStore: LibraryPinStore by lazy { SharedPrefsLibraryPinStore(context) }

    /** Library Recents sourced from existing Room activity events and play history. */
    val libraryRecentsSource: LibraryRecentsSource by lazy {
        RoomLibraryRecentsSource(database.activityEventDao(), database.playHistoryDao())
    }

    val albumScrapbookSource: AlbumScrapbookSource by lazy {
        AlbumScrapbookSource.from(database, activeProfileId())
    }

    /** User-linked album release edges (`data/album/AlbumLinkStore.kt`). */
    val albumLinkStore: AlbumLinkStore by lazy {
        AlbumLinkStore(
            dao = database.albumLinkDao(),
            activeProfileId = activeProfileId(),
            cachedAlbum = cachedAlbumFor,
        )
    }

    /** Song ratings resolved across linked copies of an album for Now Playing. */
    val linkedSongRatings: LinkedSongRatings by lazy {
        LinkedSongRatings(
            edges = albumLinkStore::observeEdges,
            albumTracks = albumTracks,
            rating = songRating,
        )
    }

    /** User-edited album Memory titles. */
    val albumMemoryTitleStore: AlbumMemoryTitleStore by lazy {
        AlbumMemoryTitleStore(database.albumMemoryTitleDao(), activeProfileId())
    }

    /** Precomputed Echoes day snapshots for Home's first frame. */
    val echoesSnapshots: EchoesSnapshotStore by lazy {
        EchoesSnapshotStore(File(context.noBackupFilesDir, "echoes_snapshot.json"), echoesRepository())
    }

    /** Device-local order of the lyrics sources (Settings › Smart assist › Lyrics). */
    val lyricsSourceOrderStore: LyricsSourceOrderStore by lazy { SharedPrefsLyricsSourceOrderStore(context) }

    /** Once-a-day Now Playing lyric expansion hints. */
    val lyricHintStore: LyricHintStore by lazy { SharedPrefsLyricHintStore(context) }

    /** Recently seen Spotify Connect devices per account. */
    val spotifyDeviceMemory: SpotifyDeviceMemory by lazy { SharedPrefsSpotifyDeviceMemory(context) }

    /** Device-local Home edit-mode onboarding hints. */
    val homeEditHintStore: HomeEditHintStore by lazy { SharedPrefsHomeEditHintStore(context) }

    /** Temporarily hidden Jump Back In cards per account. */
    val jbiHiddenStore: JbiHiddenStore by lazy { SharedPrefsJbiHiddenStore(context) }

    /** Tracks rotation turns for Home's Jump Back In memory cards across app sessions. */
    val jbiMemoryTurn: JbiMemoryTurn by lazy {
        JbiMemoryTurn(context.getSharedPreferences("yoin_home_jbi", Context.MODE_PRIVATE)).also { turn ->
            ProcessLifecycleOwner.get().lifecycle.addObserver(turn)
        }
    }
}
