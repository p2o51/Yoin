package com.gpo.yoin.data.local

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.inbox.InboxWords
import com.gpo.yoin.testutil.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class YoinDatabaseMigrationTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val dbName = "yoin-migration-test.db"

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun should_create_spotify_home_cache_tables_when_migrating_6_to_7() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(6) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion6Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_6_7,
                YoinDatabaseMigrations.MIGRATION_7_8,
                YoinDatabaseMigrations.MIGRATION_8_9,
                YoinDatabaseMigrations.MIGRATION_9_10,
                YoinDatabaseMigrations.MIGRATION_10_11,
                YoinDatabaseMigrations.MIGRATION_11_12,
                YoinDatabaseMigrations.MIGRATION_12_13,
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        migrated.openHelper.writableDatabase
        val albumTables = migrated.spotifyHomeCacheDao().getFreshAlbums("spotify-a", 0L)
        val artistTables = migrated.spotifyHomeCacheDao().getFreshArtists("spotify-a", 0L)

        assertTrue(albumTables.isEmpty())
        assertTrue(artistTables.isEmpty())

        migrated.spotifyHomeCacheDao().insertAlbums(
            listOf(
                SpotifyHomeAlbumCache(
                    profileId = "spotify-a",
                    albumId = MediaId.spotify("album-1").toString(),
                    name = "Album 1",
                    artist = "Artist 1",
                    artistId = MediaId.spotify("artist-1").toString(),
                    coverArtKey = "https://example.com/album-1.jpg",
                    songCount = 10,
                    year = 2024,
                    sortOrder = 0,
                    cachedAt = 1_000L,
                ),
            ),
        )
        migrated.spotifyHomeCacheDao().insertArtists(
            listOf(
                SpotifyHomeArtistCache(
                    profileId = "spotify-a",
                    artistId = MediaId.spotify("artist-1").toString(),
                    name = "Artist 1",
                    coverArtKey = "https://example.com/artist-1.jpg",
                    sortOrder = 0,
                    cachedAt = 1_000L,
                ),
            ),
        )

        assertEquals(
            1,
            migrated.spotifyHomeCacheDao().getFreshAlbums("spotify-a", 0L).size,
        )
        assertEquals(
            1,
            migrated.spotifyHomeCacheDao().getFreshArtists("spotify-a", 0L).size,
        )

        migrated.close()
    }

    @Test
    fun should_create_song_notes_table_when_migrating_8_to_10() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(8) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion8Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_8_9,
                YoinDatabaseMigrations.MIGRATION_9_10,
                YoinDatabaseMigrations.MIGRATION_10_11,
                YoinDatabaseMigrations.MIGRATION_11_12,
                YoinDatabaseMigrations.MIGRATION_12_13,
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        migrated.openHelper.writableDatabase

        migrated.songNoteDao().insert(
            SongNote(
                id = "note-1",
                trackId = "track-1",
                provider = MediaId.PROVIDER_SUBSONIC,
                content = "hello",
                createdAt = 100L,
                updatedAt = 100L,
                title = "Song",
                artist = "Artist",
            ),
        )

        val observed = migrated.songNoteDao()
            .observeForTrack("track-1", MediaId.PROVIDER_SUBSONIC, "")
            .first()

        assertEquals(listOf("hello"), observed.map(SongNote::content))

        migrated.close()
    }

    @Test
    fun should_preserve_v9_note_rows_when_migrating_9_to_10() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(9) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion9Schema(db)
                            db.execSQL(
                                """
                                INSERT INTO `song_notes`
                                    (trackId, provider, content, createdAt, updatedAt, title, artist)
                                VALUES
                                    ('track-1', 'subsonic', 'legacy note', 100, 200, 'Song', 'Artist')
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_9_10,
                YoinDatabaseMigrations.MIGRATION_10_11,
                YoinDatabaseMigrations.MIGRATION_11_12,
                YoinDatabaseMigrations.MIGRATION_12_13,
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        migrated.openHelper.writableDatabase

        val rows = migrated.songNoteDao()
            .observeForTrack("track-1", MediaId.PROVIDER_SUBSONIC, "")
            .first()

        assertEquals(1, rows.size)
        val preserved = rows.single()
        assertEquals("legacy note", preserved.content)
        assertEquals(100L, preserved.createdAt)
        assertEquals(200L, preserved.updatedAt)
        assertTrue("migration must assign a non-empty synthetic id", preserved.id.isNotBlank())
        // 26→27 adds the song-timeline anchor; legacy rows stay un-anchored.
        assertEquals(null, preserved.positionMs)

        migrated.close()
    }

    @Test
    fun should_create_album_notes_and_ratings_when_migrating_10_to_11() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(10) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion10Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_10_11,
                YoinDatabaseMigrations.MIGRATION_11_12,
                YoinDatabaseMigrations.MIGRATION_12_13,
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        migrated.openHelper.writableDatabase

        migrated.albumNoteDao().insert(
            AlbumNote(
                id = "album-note-1",
                albumId = "album-1",
                provider = MediaId.PROVIDER_SUBSONIC,
                content = "draft review",
                createdAt = 100L,
                updatedAt = 100L,
                albumName = "Album One",
                artist = "Artist One",
            ),
        )

        val notes = migrated.albumNoteDao()
            .observeForAlbum("album-1", MediaId.PROVIDER_SUBSONIC, "")
            .first()
        assertEquals(listOf("draft review"), notes.map(AlbumNote::content))

        migrated.albumRatingDao().upsert(
            AlbumRating(
                albumId = "album-1",
                provider = MediaId.PROVIDER_SUBSONIC,
                rating = 7.5f,
                review = "long review body",
                neoDbReviewUuid = null,
                ratingNeedsSync = true,
                reviewNeedsSync = true,
            ),
        )
        val rating = migrated.albumRatingDao()
            .observe("album-1", MediaId.PROVIDER_SUBSONIC, "")
            .first()
        assertEquals(7.5f, rating?.rating ?: 0f, 0.001f)
        assertEquals("long review body", rating?.review)
        assertTrue(rating?.ratingNeedsSync == true)
        assertTrue(rating?.reviewNeedsSync == true)

        migrated.close()
    }

    @Test
    fun should_allow_multiple_yoin_entities_to_share_one_external_uuid() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(10) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion10Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_10_11,
                YoinDatabaseMigrations.MIGRATION_11_12,
                YoinDatabaseMigrations.MIGRATION_12_13,
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        migrated.openHelper.writableDatabase
        val dao = migrated.externalMappingDao()

        // 同一张专辑的 Subsonic 版 + Spotify 版共享同一个 NeoDB uuid。
        dao.upsert(
            ExternalMapping(
                externalService = ExternalMapping.SERVICE_NEODB,
                externalId = "uuid-shared",
                provider = MediaId.PROVIDER_SUBSONIC,
                entityType = ExternalMapping.ENTITY_ALBUM,
                entityId = "subsonic-album-1",
            ),
        )
        dao.upsert(
            ExternalMapping(
                externalService = ExternalMapping.SERVICE_NEODB,
                externalId = "uuid-shared",
                provider = MediaId.PROVIDER_SPOTIFY,
                entityType = ExternalMapping.ENTITY_ALBUM,
                entityId = "spotify-album-1",
            ),
        )

        // 正查：uuid → 所有挂在下面的 Yoin 实体
        val all = dao.findAllForExternalId(ExternalMapping.SERVICE_NEODB, "uuid-shared")
        assertEquals(2, all.size)
        assertTrue(all.any { it.provider == MediaId.PROVIDER_SUBSONIC })
        assertTrue(all.any { it.provider == MediaId.PROVIDER_SPOTIFY })

        // 反查：Yoin 实体 → uuid
        val subsonic = dao.findForYoinEntity(
            provider = MediaId.PROVIDER_SUBSONIC,
            entityType = ExternalMapping.ENTITY_ALBUM,
            entityId = "subsonic-album-1",
            service = ExternalMapping.SERVICE_NEODB,
        )
        assertEquals("uuid-shared", subsonic?.externalId)

        migrated.close()
    }

    @Test
    fun should_drop_accessToken_column_when_migrating_11_to_13() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(11) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion11Schema(db)
                            // 模拟 0.3 开发版留下的 token 行 —— v12 会把列
                            // 清掉（token 迁出 Room），但 instance 必须保留。
                            db.execSQL(
                                """
                                INSERT INTO `neodb_config` (`id`, `instance`, `accessToken`)
                                VALUES (1, 'https://neodb.example', 'legacy-token')
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_11_12,
                YoinDatabaseMigrations.MIGRATION_12_13,
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        migrated.openHelper.writableDatabase
        val cfg = migrated.neoDbConfigDao().get()
        assertEquals("https://neodb.example", cfg?.instance)

        migrated.close()
    }

    @Test
    fun should_add_profile_id_columns_when_migrating_12_to_13() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(12) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion12Schema(db)
                            db.execSQL(
                                """
                                INSERT INTO `play_history`
                                    (`songId`, `provider`, `title`, `artist`, `album`, `albumId`,
                                     `coverArtId`, `playedAt`, `durationMs`, `completedPercent`)
                                VALUES
                                    ('song-1', 'subsonic', 'Song', 'Artist', 'Album', 'album-1',
                                     NULL, 1000, 180000, 0.8)
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `activity_events`
                                    (`entityType`, `actionType`, `entityId`, `provider`, `title`,
                                     `subtitle`, `coverArtId`, `songId`, `albumId`, `artistId`, `timestamp`)
                                VALUES
                                    ('ALBUM', 'PLAYED', 'album-1', 'subsonic', 'Album', 'Artist',
                                     NULL, 'song-1', 'album-1', NULL, 1000)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_12_13,
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val sqlDb = migrated.openHelper.writableDatabase
        sqlDb.query("SELECT `profileId` FROM `play_history` LIMIT 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("", cursor.getString(0))
        }
        sqlDb.query("SELECT `profileId` FROM `activity_events` LIMIT 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("", cursor.getString(0))
        }

        migrated.close()
    }

    @Test
    fun should_upgrade_local_track_ratings_to_ten_point_scale_when_migrating_13_to_14() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(13) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion13Schema(db)
                            db.execSQL(
                                """
                                INSERT INTO `local_ratings`
                                    (`songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`)
                                VALUES
                                    ('song-1', 'subsonic', 3.7, 4, 1, 1000),
                                    ('song-2', 'spotify', 5.0, 0, 0, 1001),
                                    ('song-3', 'subsonic', 0.0, 0, 0, 1002)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_13_14,
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val ratings = migrated.localRatingDao()
            .getRatings(listOf("song-1", "song-2", "song-3"), MediaId.PROVIDER_SUBSONIC, "")
        val subsonicRating = ratings.first { it.songId == "song-1" }
        assertEquals(7.4f, subsonicRating.rating!!, 0.001f)
        assertEquals(4, subsonicRating.serverRating)

        // v33 reads a stored 0 as "not rated" (the scrapbook's Clear wrote it).
        val zeroRating = ratings.first { it.songId == "song-3" }
        assertEquals(null, zeroRating.rating)

        val spotifyRatings = migrated.localRatingDao()
            .getRatings(listOf("song-2"), MediaId.PROVIDER_SPOTIFY, "")
        assertEquals(10f, spotifyRatings.single().rating!!, 0.001f)

        migrated.close()
    }

    @Test
    fun should_drop_song_info_and_create_song_about_entries_when_migrating_14_to_15() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(14) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion14Schema(db)
                            db.execSQL(
                                """
                                INSERT INTO `song_info`
                                    (`songId`, `provider`, `creationTime`, `creationLocation`,
                                     `lyricist`, `composer`, `producer`, `review`, `cachedAt`)
                                VALUES ('song-1', 'subsonic', '2024', 'LA', null, null, null, null, 0)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_14_15,
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val sqlDb = migrated.openHelper.writableDatabase
        sqlDb.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='song_info'",
        ).use { cursor ->
            assertEquals(0, cursor.count)
        }
        sqlDb.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='song_about_entries'",
        ).use { cursor ->
            assertEquals(1, cursor.count)
        }

        // Write-through round-trip on the new table: canonical + ask rows
        // coexist under the same (titleKey, artistKey, albumKey).
        sqlDb.execSQL(
            """
            INSERT INTO `song_about_entries`
                (titleKey, artistKey, albumKey, titleDisplay, artistDisplay, albumDisplay,
                 kind, entryKey, promptText, answerText, createdAt, updatedAt)
            VALUES
                ('fake love', 'drake', 'clb', 'Fake Love', 'Drake', 'CLB',
                 'canonical', 'creation_time', NULL, '2024', 1000, 1000),
                ('fake love', 'drake', 'clb', 'Fake Love', 'Drake', 'CLB',
                 'ask', 'what does the chorus mean?', 'What does the chorus mean?',
                 'Betrayal.', 2000, 2000)
            """.trimIndent(),
        )
        sqlDb.query(
            "SELECT COUNT(*) FROM `song_about_entries` WHERE titleKey = 'fake love'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
        }

        migrated.close()
    }

    @Test
    fun should_add_titleText_column_to_song_about_entries_when_migrating_15_to_16() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(15) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion14Schema(db)
                            YoinDatabaseMigrations.MIGRATION_14_15.migrate(db)
                            db.execSQL(
                                """
                                INSERT INTO `song_about_entries`
                                    (titleKey, artistKey, albumKey, titleDisplay, artistDisplay,
                                     albumDisplay, kind, entryKey, promptText, answerText,
                                     createdAt, updatedAt)
                                VALUES
                                    ('fake love', 'drake', 'clb', 'Fake Love', 'Drake', 'CLB',
                                     'ask', 'what is this song about?', 'What is this song about?',
                                     'Betrayal.', 1000, 1000)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_15_16,
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val sqlDb = migrated.openHelper.writableDatabase
        // New column exists + pre-migration rows have titleText = null.
        sqlDb.query(
            "SELECT titleText FROM `song_about_entries` WHERE entryKey = 'what is this song about?'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertTrue(cursor.isNull(0))
        }
        // Writing a titleText on a new row works end-to-end.
        sqlDb.execSQL(
            """
            INSERT INTO `song_about_entries`
                (titleKey, artistKey, albumKey, titleDisplay, artistDisplay,
                 albumDisplay, kind, entryKey, promptText, titleText, answerText,
                 createdAt, updatedAt)
            VALUES
                ('starlight', 'muse', 'bhr', 'Starlight', 'Muse', 'BHR',
                 'ask', 'why is it called starlight?',
                 'Why is it called Starlight?', 'Origin of the title',
                 'Matt Bellamy...', 3000, 3000)
            """.trimIndent(),
        )
        sqlDb.query(
            "SELECT titleText FROM `song_about_entries` WHERE titleKey = 'starlight'",
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Origin of the title", cursor.getString(0))
        }

        migrated.close()
    }

    @Test
    fun should_scope_private_memory_tables_by_profile_when_migrating_16_to_17() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(16) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion16Schema(db)
                            db.execSQL(
                                """
                                INSERT INTO `profiles`
                                    (`id`, `provider`, `displayName`, `credentialsJson`, `createdAt`)
                                VALUES
                                    ('sub-profile-a', 'subsonic', 'Sub A', '{}', 100),
                                    ('sub-profile-b', 'subsonic', 'Sub B', '{}', 200)
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `local_ratings`
                                    (`songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`)
                                VALUES ('song-1', 'subsonic', 8.0, 4, 1, 1000)
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `album_ratings`
                                    (`albumId`, `provider`, `rating`, `review`, `neoDbReviewUuid`,
                                     `ratingNeedsSync`, `reviewNeedsSync`, `updatedAt`)
                                VALUES ('album-1', 'subsonic', 8.0, 'album review', 'uuid-1', 0, 0, 1000)
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `song_notes`
                                    (`id`, `trackId`, `provider`, `content`, `createdAt`, `updatedAt`, `title`, `artist`)
                                VALUES ('note-1', 'song-1', 'subsonic', 'song note', 1000, 1000, 'Song', 'Artist')
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `album_notes`
                                    (`id`, `albumId`, `provider`, `content`, `createdAt`, `updatedAt`, `albumName`, `artist`)
                                VALUES ('album-note-1', 'album-1', 'subsonic', 'album note', 1000, 1000, 'Album', 'Artist')
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_16_17,
                YoinDatabaseMigrations.MIGRATION_17_18,
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val rating = migrated.localRatingDao()
            .getRating("song-1", MediaId.PROVIDER_SUBSONIC, "sub-profile-a")
            .first()
        assertEquals(8.0f, rating?.rating ?: 0f, 0.001f)

        val otherProfileRating = migrated.localRatingDao()
            .getRating("song-1", MediaId.PROVIDER_SUBSONIC, "sub-profile-b")
            .first()
        assertEquals(null, otherProfileRating)

        val albumRating = migrated.albumRatingDao()
            .get("album-1", MediaId.PROVIDER_SUBSONIC, "sub-profile-a")
        assertEquals("album review", albumRating?.review)

        val songNotes = migrated.songNoteDao()
            .observeForTrack("song-1", MediaId.PROVIDER_SUBSONIC, "sub-profile-a")
            .first()
        assertEquals(listOf("song note"), songNotes.map(SongNote::content))

        val albumNotes = migrated.albumNoteDao()
            .observeForAlbum("album-1", MediaId.PROVIDER_SUBSONIC, "sub-profile-a")
            .first()
        assertEquals(listOf("album note"), albumNotes.map(AlbumNote::content))

        migrated.close()
    }

    @Test
    fun should_create_lyrics_translation_cache_when_migrating_18_to_19() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(18) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion18Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_18_19,
                YoinDatabaseMigrations.MIGRATION_19_20,
                YoinDatabaseMigrations.MIGRATION_20_21,
                YoinDatabaseMigrations.MIGRATION_21_22,
                YoinDatabaseMigrations.MIGRATION_22_23,
                YoinDatabaseMigrations.MIGRATION_23_24,
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        migrated.lyricsTranslationCacheDao().upsert(
            LyricsTranslationCache(
                trackProvider = "spotify",
                trackRawId = "track-1",
                sourceHash = "source-hash",
                targetLanguage = "Simplified Chinese",
                model = "gemini-3.1-flash-lite",
                translationsJson = """["第一句"]""",
                cachedAt = 1_000L,
            ),
        )
        val cached = migrated.lyricsTranslationCacheDao().get(
            trackProvider = "spotify",
            trackRawId = "track-1",
            sourceHash = "source-hash",
            targetLanguage = "Simplified Chinese",
            model = "gemini-3.1-flash-lite",
        )
        assertEquals("""["第一句"]""", cached?.translationsJson)

        migrated.close()
    }

    @Test
    fun should_scope_memory_copy_cache_by_profile_when_migrating_24_to_25() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(24) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            // 旧 PK 没有 profileId —— 这行没法可靠归属到某个
                            // profile，v25 会整表重建把它丢掉（文案可再生）。
                            db.execSQL(
                                """
                                INSERT INTO `memory_copy_cache`
                                    (`provider`, `entityType`, `entityId`, `copy`, `promptHash`, `generatedAt`)
                                VALUES ('subsonic', 'album', 'album-1', 'legacy copy', 'hash-1', 1000)
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `detail_cache`
                                    (`profileId`, `kind`, `entityId`, `json`, `cachedAt`, `accessedAt`)
                                VALUES ('sub-profile-a', 'album', 'album-1', '{}', 1000, 1000)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val sqlDb = migrated.openHelper.writableDatabase
        // 重建表 = 丢掉无法归属 profile 的旧文案行。
        sqlDb.query("SELECT COUNT(*) FROM `memory_copy_cache`").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
        // detail_cache 行原样保留，新的 accessedAt 索引已建好。
        sqlDb.query("SELECT COUNT(*) FROM `detail_cache`").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1, cursor.getInt(0))
        }
        sqlDb.query(
            "SELECT name FROM sqlite_master WHERE type='index' AND name='index_detail_cache_accessedAt'",
        ).use { cursor ->
            assertEquals(1, cursor.count)
        }

        // 新 PK 按 profile 隔离：同一 (provider, entityType, entityId) 在
        // 两个 profile 下各存一份，互不覆盖。
        migrated.memoryCopyCacheDao().upsert(
            MemoryCopyCache(
                profileId = "sub-profile-a",
                provider = MediaId.PROVIDER_SUBSONIC,
                entityType = MemoryCopyCache.ENTITY_ALBUM,
                entityId = "album-1",
                copy = "copy for A",
                promptHash = "hash-a",
                generatedAt = 2000L,
            ),
        )
        migrated.memoryCopyCacheDao().upsert(
            MemoryCopyCache(
                profileId = "sub-profile-b",
                provider = MediaId.PROVIDER_SUBSONIC,
                entityType = MemoryCopyCache.ENTITY_ALBUM,
                entityId = "album-1",
                copy = "copy for B",
                promptHash = "hash-b",
                generatedAt = 2001L,
            ),
        )
        assertEquals(
            "copy for A",
            migrated.memoryCopyCacheDao()
                .get("sub-profile-a", MediaId.PROVIDER_SUBSONIC, MemoryCopyCache.ENTITY_ALBUM, "album-1")
                ?.copy,
        )
        assertEquals(
            "copy for B",
            migrated.memoryCopyCacheDao()
                .get("sub-profile-b", MediaId.PROVIDER_SUBSONIC, MemoryCopyCache.ENTITY_ALBUM, "album-1")
                ?.copy,
        )

        migrated.close()
    }

    @Test
    fun should_add_memory_title_columns_when_migrating_27_to_28() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(24) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val sqlDb = migrated.openHelper.writableDatabase
        // 旧形态的行（没有 title 列的 INSERT）在 v28 下读出 NULL 拟题 ——
        // 这就是升级用户第一次打开时的行形态，读 NULL 走 deterministic fallback。
        sqlDb.execSQL(
            """
            INSERT INTO `memory_copy_cache`
                (`profileId`, `provider`, `entityType`, `entityId`, `copy`, `promptHash`, `generatedAt`)
            VALUES ('sub-profile-a', 'subsonic', 'album', 'album-1', 'a copy', 'hash-1', 1000)
            """.trimIndent(),
        )
        val legacyShaped = migrated.memoryCopyCacheDao()
            .get("sub-profile-a", MediaId.PROVIDER_SUBSONIC, MemoryCopyCache.ENTITY_ALBUM, "album-1")
        assertEquals("a copy", legacyShaped?.copy)
        assertEquals(null, legacyShaped?.title)
        assertEquals(null, legacyShaped?.titlePromptHash)

        // 拟题与文案同行共存，各自的 hash 独立更新。
        migrated.memoryCopyCacheDao().upsert(
            legacyShaped!!.copy(title = "Three summers", titlePromptHash = "title-hash-1"),
        )
        val withTitle = migrated.memoryCopyCacheDao()
            .get("sub-profile-a", MediaId.PROVIDER_SUBSONIC, MemoryCopyCache.ENTITY_ALBUM, "album-1")
        assertEquals("a copy", withTitle?.copy)
        assertEquals("Three summers", withTitle?.title)
        assertEquals("title-hash-1", withTitle?.titlePromptHash)

        migrated.close()
    }

    @Test
    fun should_create_album_memory_titles_table_when_migrating_28_to_29() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(24) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        // Room validated the v29 schema on open (the migration's table matches the entity); the table starts
        // empty: every album shows Yoin's own title until the user names it.
        val dao = migrated.albumMemoryTitleDao()
        assertTrue(dao.getAllForProfile("sub-profile-a").isEmpty())

        dao.upsert(AlbumMemoryTitle("sub-profile-a", MediaId.PROVIDER_SUBSONIC, "album-1", "Three summers", 1_000L))
        // the same album id under another profile and another provider never collides (composite PK)
        dao.upsert(AlbumMemoryTitle("sub-profile-b", MediaId.PROVIDER_SUBSONIC, "album-1", "Other server", 2_000L))
        dao.upsert(AlbumMemoryTitle("sub-profile-a", MediaId.PROVIDER_SPOTIFY, "album-1", "Spotify twin", 3_000L))
        assertEquals("Three summers", dao.get("sub-profile-a", MediaId.PROVIDER_SUBSONIC, "album-1")?.title)
        assertEquals(2, dao.getAllForProfile("sub-profile-a").size)

        // restore = hard delete: the row is gone, not nulled
        assertEquals(1, dao.delete("sub-profile-a", MediaId.PROVIDER_SUBSONIC, "album-1"))
        assertEquals(null, dao.get("sub-profile-a", MediaId.PROVIDER_SUBSONIC, "album-1"))
        assertEquals("Other server", dao.get("sub-profile-b", MediaId.PROVIDER_SUBSONIC, "album-1")?.title)

        migrated.close()
    }

    @Test
    fun should_dateExistingReviews_when_migrating_29_to_30() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(24) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            db.execSQL(
                                """
                                INSERT INTO `album_ratings`
                                    (`profileId`, `albumId`, `provider`, `rating`, `review`, `neoDbReviewUuid`,
                                     `ratingNeedsSync`, `reviewNeedsSync`, `updatedAt`)
                                VALUES
                                    ('p', 'with-review', 'subsonic', 8.0, 'night bus music', NULL, 0, 0, 1000),
                                    ('p', 'rating-only', 'subsonic', 7.0, NULL, NULL, 0, 0, 2000),
                                    ('p', 'blank-review', 'subsonic', 6.0, '   ', NULL, 0, 0, 3000)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val dao = migrated.albumRatingDao()
        // A review takes its row's date; no review (or a blank one) has no written date.
        assertEquals(1000L, dao.get("with-review", "subsonic", "p")?.reviewUpdatedAt)
        assertEquals(null, dao.get("rating-only", "subsonic", "p")?.reviewUpdatedAt)
        assertEquals(null, dao.get("blank-review", "subsonic", "p")?.reviewUpdatedAt)

        migrated.close()
    }

    @Test
    fun should_createImportTablesAndCapTrigger_when_migrating_30_to_31() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(24) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            // A fresh install before v31 never had the trigger.
                            db.execSQL("DROP TRIGGER IF EXISTS `trg_activity_events_cap`")
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        // Room validated the v31 schema on open; the new tables start empty and take rows.
        val batches = migrated.importBatchDao()
        assertEquals(0, batches.countUserData("p"))
        batches.upsert(
            ImportBatch(
                batchId = "b1",
                source = ImportBatch.SOURCE_SPOTOOLFY,
                status = ImportBatch.STATUS_STAGED,
                profileId = null,
                fileSha256 = "sha",
                importedAt = 1L,
                noteCount = 1,
                ratingCount = 0,
                summaryJson = "{}",
            ),
        )
        assertEquals(1, batches.markCommitted("b1", "p", noteCount = 1, ratingCount = 0))
        assertEquals(1, batches.countUserData("p"))
        migrated.trackAlbumLinkDao().upsert(
            TrackAlbumLink("p", MediaId.PROVIDER_SPOTIFY, "t1", "a1", TrackAlbumLink.SOURCE_IMPORT, 1L),
        )
        assertEquals("a1", migrated.trackAlbumLinkDao().get("p", MediaId.PROVIDER_SPOTIFY, "t1")?.albumId)
        assertTrue(hasCapTrigger(migrated.openHelper.writableDatabase))

        migrated.close()
    }

    @Test
    fun should_createPlaylistBackupsTable_when_migrating_31_to_32() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(24) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        // Room validated the v32 schema on open; the new table starts empty and takes rows.
        val backups = migrated.playlistBackupDao()
        assertTrue(backups.getAll().isEmpty())
        backups.upsert(
            PlaylistBackup(
                id = "b1",
                name = "Road trip",
                sourceProvider = MediaId.PROVIDER_SPOTIFY,
                sourceProfileLabel = "Spotify",
                sourcePlaylistId = "spotify:p1",
                sourceProfileId = null,
                playlistCreatedAt = null,
                firstBackedUpAt = 10L,
                lastBackedUpAt = 10L,
                lastChangedAt = 10L,
                sourceGoneAt = null,
                trackCount = 0,
                unexportedCount = 0,
                contentJson = "{}",
                versionsJson = "[]",
                restoresJson = "[]",
                updatedAt = 10L,
            ),
        )
        assertEquals("Road trip", backups.get("b1")?.name)

        migrated.close()
    }

    @Test
    fun should_readStoredZeroAsUnrated_when_migrating_32_to_33() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(24) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            db.execSQL(
                                """
                                INSERT INTO `local_ratings`
                                    (`profileId`, `songId`, `provider`, `rating`, `serverRating`, `needsSync`,
                                     `updatedAt`)
                                VALUES
                                    ('p', 'rated', 'subsonic', 7.5, 4, 1, 1000),
                                    ('p', 'cleared', 'subsonic', 0.0, 0, 0, 2000)
                                """.trimIndent(),
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_24_25,
                YoinDatabaseMigrations.MIGRATION_25_26,
                YoinDatabaseMigrations.MIGRATION_26_27,
                YoinDatabaseMigrations.MIGRATION_27_28,
                YoinDatabaseMigrations.MIGRATION_28_29,
                YoinDatabaseMigrations.MIGRATION_29_30,
                YoinDatabaseMigrations.MIGRATION_30_31,
                YoinDatabaseMigrations.MIGRATION_31_32,
                YoinDatabaseMigrations.MIGRATION_32_33,
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val dao = migrated.localRatingDao()
        val rows = dao.getRatings(listOf("rated", "cleared"), MediaId.PROVIDER_SUBSONIC, "p")
        val rated = rows.single { it.songId == "rated" }
        assertEquals(7.5f, rated.rating!!, 0.001f)
        assertEquals(4, rated.serverRating)
        assertTrue(rated.needsSync)
        assertEquals(1000L, rated.updatedAt)
        // The row stays (its clear still syncs), with no score.
        val cleared = rows.single { it.songId == "cleared" }
        assertEquals(null, cleared.rating)
        assertEquals(2000L, cleared.updatedAt)
        // A real 0.0 written after the upgrade is kept as a score.
        dao.upsert(LocalRating("p", "zero", MediaId.PROVIDER_SUBSONIC, 0f, 0, false, 3000L))
        assertEquals(0f, dao.getRatings(listOf("zero"), MediaId.PROVIDER_SUBSONIC, "p").single().rating)

        migrated.close()
    }

    @Test
    fun should_keepBackupsWithNoAccount_when_migrating_33_to_34() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(33) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            listOf(
                                YoinDatabaseMigrations.MIGRATION_24_25,
                                YoinDatabaseMigrations.MIGRATION_25_26,
                                YoinDatabaseMigrations.MIGRATION_26_27,
                                YoinDatabaseMigrations.MIGRATION_27_28,
                                YoinDatabaseMigrations.MIGRATION_28_29,
                                YoinDatabaseMigrations.MIGRATION_29_30,
                                YoinDatabaseMigrations.MIGRATION_30_31,
                                YoinDatabaseMigrations.MIGRATION_31_32,
                                YoinDatabaseMigrations.MIGRATION_32_33,
                            ).forEach { it.migrate(db) }
                            db.execSQL(
                                "INSERT INTO playlist_backups (id, name, sourceProvider, sourceProfileLabel, " +
                                    "sourcePlaylistId, sourceProfileId, playlistCreatedAt, firstBackedUpAt, " +
                                    "lastBackedUpAt, lastChangedAt, sourceGoneAt, trackCount, unexportedCount, " +
                                    "contentJson, versionsJson, restoresJson, updatedAt) VALUES ('b1', 'Mix', " +
                                    "'subsonic', 'Home', 'subsonic:1', 'p1', NULL, 10, 10, 10, NULL, 0, 0, '{}', " +
                                    "'[]', '[]', 10)",
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_33_34,
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        // Room validated the latest schema on open; the backup is still there, its account not known yet.
        val backup = migrated.playlistBackupDao().get("b1")
        assertEquals("Mix", backup?.name)
        assertEquals("p1", backup?.sourceProfileId)
        assertEquals(null, backup?.sourceAccount)
        migrated.playlistBackupDao().upsert(checkNotNull(backup).copy(sourceAccount = "s-abc"))
        assertEquals("s-abc", migrated.playlistBackupDao().get("b1")?.sourceAccount)

        migrated.close()
    }

    @Test
    fun should_createCapTrigger_when_databaseIsCreatedFresh() = runTest {
        val fresh = Room.inMemoryDatabaseBuilder(context, YoinDatabase::class.java)
            .addCallback(YoinDatabaseMigrations.createCallback)
            .allowMainThreadQueries()
            .build()

        assertTrue(hasCapTrigger(fresh.openHelper.writableDatabase))

        fresh.close()
    }

    private fun hasCapTrigger(db: SupportSQLiteDatabase): Boolean =
        db.query("SELECT name FROM sqlite_master WHERE type = 'trigger' AND name = 'trg_activity_events_cap'")
            .use { cursor -> cursor.moveToFirst() }

    private fun createVersion11Schema(db: SupportSQLiteDatabase) {
        createVersion10Schema(db)
        // 复用 YoinDatabaseMigrations.MIGRATION_10_11 创建的 v11 新表结构。直接调
        // migrate() 而不是重写 SQL，避免 schema 漂移。
        YoinDatabaseMigrations.MIGRATION_10_11.migrate(db)
    }

    private fun createVersion12Schema(db: SupportSQLiteDatabase) {
        createVersion11Schema(db)
        YoinDatabaseMigrations.MIGRATION_11_12.migrate(db)
    }

    private fun createVersion13Schema(db: SupportSQLiteDatabase) {
        createVersion12Schema(db)
        YoinDatabaseMigrations.MIGRATION_12_13.migrate(db)
    }

    private fun createVersion14Schema(db: SupportSQLiteDatabase) {
        createVersion13Schema(db)
        YoinDatabaseMigrations.MIGRATION_13_14.migrate(db)
    }

    private fun createVersion15Schema(db: SupportSQLiteDatabase) {
        createVersion14Schema(db)
        YoinDatabaseMigrations.MIGRATION_14_15.migrate(db)
    }

    private fun createVersion16Schema(db: SupportSQLiteDatabase) {
        createVersion15Schema(db)
        YoinDatabaseMigrations.MIGRATION_15_16.migrate(db)
    }

    private fun createVersion18Schema(db: SupportSQLiteDatabase) {
        createVersion16Schema(db)
        YoinDatabaseMigrations.MIGRATION_16_17.migrate(db)
        YoinDatabaseMigrations.MIGRATION_17_18.migrate(db)
    }

    private fun createVersion24Schema(db: SupportSQLiteDatabase) {
        createVersion18Schema(db)
        YoinDatabaseMigrations.MIGRATION_18_19.migrate(db)
        YoinDatabaseMigrations.MIGRATION_19_20.migrate(db)
        YoinDatabaseMigrations.MIGRATION_20_21.migrate(db)
        YoinDatabaseMigrations.MIGRATION_21_22.migrate(db)
        YoinDatabaseMigrations.MIGRATION_22_23.migrate(db)
        YoinDatabaseMigrations.MIGRATION_23_24.migrate(db)
    }

    private fun createVersion10Schema(db: SupportSQLiteDatabase) {
        createVersion9Schema(db)
        // v9 song_notes → v10 UUID-keyed song_notes. Minimal form needed
        // for migration-level tests that don't touch song_notes rows.
        db.execSQL("DROP TABLE IF EXISTS `song_notes`")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `song_notes` (
                `id` TEXT NOT NULL,
                `trackId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `content` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                `title` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_song_notes_title_artist`
            ON `song_notes` (`title`, `artist`)
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_song_notes_trackId_provider`
            ON `song_notes` (`trackId`, `provider`)
            """.trimIndent(),
        )
    }

    private fun createVersion6Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `local_ratings` (
                `songId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `rating` REAL NOT NULL,
                `serverRating` INTEGER NOT NULL,
                `needsSync` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`songId`, `provider`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `cache_metadata` (
                `songId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `title` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL,
                `fileSizeBytes` INTEGER NOT NULL,
                `cachedAt` INTEGER NOT NULL,
                `lastAccessedAt` INTEGER NOT NULL,
                PRIMARY KEY(`songId`, `provider`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `play_history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `songId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `title` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT NOT NULL,
                `albumId` TEXT NOT NULL,
                `coverArtId` TEXT,
                `playedAt` INTEGER NOT NULL,
                `durationMs` INTEGER NOT NULL,
                `completedPercent` REAL NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `activity_events` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `entityType` TEXT NOT NULL,
                `actionType` TEXT NOT NULL,
                `entityId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `title` TEXT NOT NULL,
                `subtitle` TEXT NOT NULL,
                `coverArtId` TEXT,
                `songId` TEXT,
                `albumId` TEXT,
                `artistId` TEXT,
                `timestamp` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `song_info` (
                `songId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `creationTime` TEXT,
                `creationLocation` TEXT,
                `lyricist` TEXT,
                `composer` TEXT,
                `producer` TEXT,
                `review` TEXT,
                `cachedAt` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`songId`, `provider`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `gemini_config` (
                `id` INTEGER NOT NULL PRIMARY KEY,
                `apiKey` TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `profiles` (
                `id` TEXT NOT NULL PRIMARY KEY,
                `provider` TEXT NOT NULL,
                `displayName` TEXT NOT NULL,
                `credentialsJson` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `spotify_config` (
                `id` INTEGER NOT NULL PRIMARY KEY,
                `clientId` TEXT NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun createVersion8Schema(db: SupportSQLiteDatabase) {
        createVersion6Schema(db)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `spotify_home_album_cache` (
                `profileId` TEXT NOT NULL,
                `albumId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `artist` TEXT,
                `artistId` TEXT,
                `coverArtKey` TEXT,
                `songCount` INTEGER,
                `year` INTEGER,
                `sortOrder` INTEGER NOT NULL,
                `cachedAt` INTEGER NOT NULL,
                PRIMARY KEY(`profileId`, `albumId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `spotify_home_artist_cache` (
                `profileId` TEXT NOT NULL,
                `artistId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `coverArtKey` TEXT,
                `sortOrder` INTEGER NOT NULL,
                `cachedAt` INTEGER NOT NULL,
                PRIMARY KEY(`profileId`, `artistId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `lyrics_cache` (
                `trackProvider` TEXT NOT NULL,
                `trackRawId` TEXT NOT NULL,
                `lyricsProvider` TEXT NOT NULL,
                `lrc` TEXT NOT NULL,
                `cachedAt` INTEGER NOT NULL,
                PRIMARY KEY(`trackProvider`, `trackRawId`)
            )
            """.trimIndent(),
        )
    }

    private fun createVersion9Schema(db: SupportSQLiteDatabase) {
        createVersion8Schema(db)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `song_notes` (
                `trackId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `content` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                `title` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                PRIMARY KEY(`trackId`, `provider`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_song_notes_title_artist`
            ON `song_notes` (`title`, `artist`)
            """.trimIndent(),
        )
    }

    @Test
    fun should_keepGridPoolRowsWithNoVersion_when_migrating_34_to_35() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(34) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            listOf(
                                YoinDatabaseMigrations.MIGRATION_24_25,
                                YoinDatabaseMigrations.MIGRATION_25_26,
                                YoinDatabaseMigrations.MIGRATION_26_27,
                                YoinDatabaseMigrations.MIGRATION_27_28,
                                YoinDatabaseMigrations.MIGRATION_28_29,
                                YoinDatabaseMigrations.MIGRATION_29_30,
                                YoinDatabaseMigrations.MIGRATION_30_31,
                                YoinDatabaseMigrations.MIGRATION_31_32,
                                YoinDatabaseMigrations.MIGRATION_32_33,
                                YoinDatabaseMigrations.MIGRATION_33_34,
                            ).forEach { it.migrate(db) }
                            db.execSQL(
                                "INSERT INTO home_grid_pool_cache (profileId, provider, itemType, itemId, title, " +
                                    "subtitle, coverArtKey, albumId, durationSec, sortOrder, cachedAt) VALUES " +
                                    "('p1', 'subsonic', 'album', 'al-1', '再生 (全景声)', '洛天依', NULL, NULL, NULL, 0, 10)",
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                YoinDatabaseMigrations.MIGRATION_34_35,
                YoinDatabaseMigrations.MIGRATION_35_36,
                YoinDatabaseMigrations.MIGRATION_36_37,
                YoinDatabaseMigrations.MIGRATION_37_38,
                YoinDatabaseMigrations.MIGRATION_38_39,
                MIGRATION_LIBRARY_ALBUM_DATES,
                MIGRATION_INBOX,
                MIGRATION_INBOX_LINK,
                MIGRATION_INBOX_PLAYLIST,
                MIGRATION_INBOX_PLAYLIST_MATCH,
                MIGRATION_INBOX_ORIGINAL,
                geminiKeyOutMigration {},
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        val dao = migrated.homeGridPoolDao()
        val row = dao.getForProfile("p1", "subsonic").single()
        assertEquals("再生 (全景声)", row.title)
        assertEquals(null, row.version)
        dao.insertAll(listOf(row.copy(version = "全景声")))
        assertEquals("全景声", dao.getForProfile("p1", "subsonic").single().version)

        migrated.close()
    }

    @Test
    fun should_createLyricHighlights_when_migrating_35_to_36() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(35) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            listOf(
                                YoinDatabaseMigrations.MIGRATION_24_25,
                                YoinDatabaseMigrations.MIGRATION_25_26,
                                YoinDatabaseMigrations.MIGRATION_26_27,
                                YoinDatabaseMigrations.MIGRATION_27_28,
                                YoinDatabaseMigrations.MIGRATION_28_29,
                                YoinDatabaseMigrations.MIGRATION_29_30,
                                YoinDatabaseMigrations.MIGRATION_30_31,
                                YoinDatabaseMigrations.MIGRATION_31_32,
                                YoinDatabaseMigrations.MIGRATION_32_33,
                                YoinDatabaseMigrations.MIGRATION_33_34,
                                YoinDatabaseMigrations.MIGRATION_34_35,
                            ).forEach { it.migrate(db) }
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(YoinDatabaseMigrations.MIGRATION_35_36, YoinDatabaseMigrations.MIGRATION_36_37, YoinDatabaseMigrations.MIGRATION_37_38, YoinDatabaseMigrations.MIGRATION_38_39, MIGRATION_LIBRARY_ALBUM_DATES, MIGRATION_INBOX, MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()

        // Room validated the latest schema on open; the new table takes a row.
        val dao = migrated.lyricHighlightDao()
        dao.upsert(
            LyricHighlight(
                profileId = "p1",
                provider = "subsonic",
                songId = "s1",
                title = "潮汐表",
                artist = "森川",
                album = "低空",
                albumId = "al-1",
                coverArtId = null,
                durationMs = 200_000L,
                text = "第一行\n第二行",
                startMs = 72_000L,
                lyricsFingerprint = "v2:abc",
                model = "nano-v3",
                attemptedAt = 10L,
            ),
        )
        assertEquals(1, dao.usableCount("p1", "subsonic"))
        assertEquals(listOf("s1"), dao.settledSongIds("p1", "subsonic", retryAfter = 0L, fingerprintPrefix = "v2:"))
        // Picked under an older question: queued again.
        assertEquals(emptyList<String>(), dao.settledSongIds("p1", "subsonic", retryAfter = 0L, fingerprintPrefix = "v3:"))

        migrated.close()
    }

    @Test
    fun should_createAlbumAboutEntries_when_migrating_36_to_37() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(36) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            listOf(
                                YoinDatabaseMigrations.MIGRATION_24_25,
                                YoinDatabaseMigrations.MIGRATION_25_26,
                                YoinDatabaseMigrations.MIGRATION_26_27,
                                YoinDatabaseMigrations.MIGRATION_27_28,
                                YoinDatabaseMigrations.MIGRATION_28_29,
                                YoinDatabaseMigrations.MIGRATION_29_30,
                                YoinDatabaseMigrations.MIGRATION_30_31,
                                YoinDatabaseMigrations.MIGRATION_31_32,
                                YoinDatabaseMigrations.MIGRATION_32_33,
                                YoinDatabaseMigrations.MIGRATION_33_34,
                                YoinDatabaseMigrations.MIGRATION_34_35,
                                YoinDatabaseMigrations.MIGRATION_35_36,
                            ).forEach { it.migrate(db) }
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(YoinDatabaseMigrations.MIGRATION_36_37, YoinDatabaseMigrations.MIGRATION_37_38, YoinDatabaseMigrations.MIGRATION_38_39, MIGRATION_LIBRARY_ALBUM_DATES, MIGRATION_INBOX, MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()

        // Room validated the v37 schema on open; the new table takes a row and reads it back by album.
        val dao = migrated.albumAboutEntryDao()
        dao.upsert(
            AlbumAboutEntry(
                provider = "subsonic",
                albumId = "al-1",
                albumDisplay = "潮汐表",
                artistDisplay = "森川",
                kind = AlbumAboutEntry.KIND_CANONICAL,
                entryKey = AlbumAboutEntry.CANON_BLURB,
                promptText = null,
                titleText = null,
                answerText = "段落。",
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )
        assertEquals(1, dao.getCanonical("subsonic", "al-1").size)
        assertEquals(0, dao.getCanonical("spotify", "al-1").size)

        migrated.close()
    }

    @Test
    fun should_keepCachedRowsAsUnrated_when_migrating_37_to_38() = runTest {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(37) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createVersion24Schema(db)
                            listOf(
                                YoinDatabaseMigrations.MIGRATION_24_25,
                                YoinDatabaseMigrations.MIGRATION_25_26,
                                YoinDatabaseMigrations.MIGRATION_26_27,
                                YoinDatabaseMigrations.MIGRATION_27_28,
                                YoinDatabaseMigrations.MIGRATION_28_29,
                                YoinDatabaseMigrations.MIGRATION_29_30,
                                YoinDatabaseMigrations.MIGRATION_30_31,
                                YoinDatabaseMigrations.MIGRATION_31_32,
                                YoinDatabaseMigrations.MIGRATION_32_33,
                                YoinDatabaseMigrations.MIGRATION_33_34,
                                YoinDatabaseMigrations.MIGRATION_34_35,
                                YoinDatabaseMigrations.MIGRATION_35_36,
                                YoinDatabaseMigrations.MIGRATION_36_37,
                            ).forEach { it.migrate(db) }
                            db.execSQL(
                                "INSERT INTO home_grid_pool_cache (profileId, provider, itemType, itemId, title, " +
                                    "subtitle, coverArtKey, albumId, durationSec, sortOrder, cachedAt) VALUES " +
                                    "('p1', 'spotify', 'album', 'al-1', 'DAMN.', 'Kendrick Lamar', NULL, NULL, NULL, 0, 10)",
                            )
                            db.execSQL(
                                "INSERT INTO spotify_library_track_cache (profileId, trackId, title, artist, artistId, " +
                                    "album, albumId, coverArtKey, durationSec, addedAt, isSaved, cachedAt, " +
                                    "pendingFavoriteAction, lastSyncError) VALUES " +
                                    "('p1', 't1', 'HUMBLE.', 'Kendrick Lamar', NULL, 'DAMN.', 'al-1', NULL, 177, NULL, 1, 10, 0, NULL)",
                            )
                            db.execSQL(
                                "INSERT INTO spotify_library_album_cache (profileId, albumId, name, artist, artistId, " +
                                    "coverArtKey, songCount, year, isSaved, addedAt, cachedAt) VALUES " +
                                    "('p1', 'al-1', 'DAMN.', 'Kendrick Lamar', NULL, NULL, 14, 2017, 1, NULL, 10)",
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(YoinDatabaseMigrations.MIGRATION_37_38, YoinDatabaseMigrations.MIGRATION_38_39, MIGRATION_LIBRARY_ALBUM_DATES, MIGRATION_INBOX, MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()

        // Rows from before the mark read as unknown; a rewrite keeps the mark.
        val pools = migrated.homeGridPoolDao()
        val pooled = pools.getForProfile("p1", "spotify").single()
        assertEquals(null, pooled.contentRating)
        pools.insertAll(listOf(pooled.copy(contentRating = "Explicit")))
        assertEquals("Explicit", pools.getForProfile("p1", "spotify").single().contentRating)

        val library = migrated.spotifyLibraryCacheDao()
        val track = requireNotNull(library.getTrack("p1", "t1"))
        assertEquals(null, track.contentRating)
        library.upsertTrack(track.copy(contentRating = "Explicit"))
        assertEquals("Explicit", library.getTrack("p1", "t1")?.contentRating)
        val album = requireNotNull(library.getAlbum("p1", "al-1"))
        assertEquals(null, album.contentRating)
        library.upsertAlbum(album.copy(contentRating = "Clean"))
        assertEquals("Clean", library.getAlbum("p1", "al-1")?.contentRating)
        assertEquals(null, album.releaseType)
        library.upsertAlbum(album.copy(releaseType = "EP"))
        assertEquals("EP", library.getAlbum("p1", "al-1")?.releaseType)

        migrated.close()
    }

    /**
     * From the v37 schema exactly as shipped (`app/schemas/.../37.json`, main's export, not rebuilt
     * from the v24 chain): MIGRATION_37_38 must give what Room expects of v38, or the open throws. Guards
     * the export itself too (a v37 export rewritten with v38's columns would hide a missing ALTER).
     */
    @Test
    fun should_migrateTheShipped37Schema_to_38() = runTest {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/37.json").readText(),
        ).getJSONObject("database")
        assertEquals(37, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            if (table == "spotify_library_album_cache" || table == "spotify_library_track_cache") {
                val columns = entity.getJSONArray("fields")
                val names = (0 until columns.length()).map { columns.getJSONObject(it).getString("columnName") }
                assertTrue("$table at v37 has no contentRating yet", "contentRating" !in names)
            }
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(37) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                            db.execSQL(
                                "INSERT INTO spotify_library_album_cache (profileId, albumId, name, artist, artistId, " +
                                    "coverArtKey, songCount, year, isSaved, addedAt, cachedAt) VALUES " +
                                    "('p1', 'al-1', 'DAMN.', 'Kendrick Lamar', NULL, NULL, 14, 2017, 1, NULL, 10)",
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(YoinDatabaseMigrations.MIGRATION_37_38, YoinDatabaseMigrations.MIGRATION_38_39, MIGRATION_LIBRARY_ALBUM_DATES, MIGRATION_INBOX, MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val album = requireNotNull(migrated.spotifyLibraryCacheDao().getAlbum("p1", "al-1"))
        assertEquals(null, album.contentRating)
        assertEquals(null, album.releaseType)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)

        migrated.close()
    }

    /**
     * From the v38 schema exactly as shipped (`app/schemas/.../38.json`): MIGRATION_38_39 adds `album_links`, which
     * Room then validates against v39, and leaves every record table as it was (a link is a layer over the records).
     */
    @Test
    fun should_addAlbumLinksAndKeepRecords_when_migrating_38_to_39() = runTest {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/38.json").readText(),
        ).getJSONObject("database")
        assertEquals(38, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        val tables = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }
        assertTrue("album_links is new in v39", "album_links" !in tables)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(38) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                            db.execSQL(
                                "INSERT INTO album_ratings (profileId, albumId, provider, rating, review, " +
                                    "neoDbReviewUuid, ratingNeedsSync, reviewNeedsSync, updatedAt, reviewUpdatedAt) " +
                                    "VALUES ('p1', 'al-1', 'spotify', 8.5, 'Kept', NULL, 0, 0, 10, 10)",
                            )
                            db.execSQL(
                                "INSERT INTO album_notes (id, profileId, albumId, provider, content, createdAt, " +
                                    "updatedAt, albumName, artist) VALUES ('n1', 'p1', 'al-1', 'spotify', 'Sticky', 1, 2, " +
                                    "'Lover', 'Taylor Swift')",
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(YoinDatabaseMigrations.MIGRATION_38_39, MIGRATION_LIBRARY_ALBUM_DATES, MIGRATION_INBOX, MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        val links = migrated.albumLinkDao()
        assertEquals(emptyList<AlbumLink>(), links.forAccount("p1", "spotify"))
        links.upsert(listOf(AlbumLink("p1", "spotify", "al-1", "al-2", "linked", 20)))
        links.upsert(listOf(AlbumLink("p1", "spotify", "al-1", "al-2", "removed", 30)))
        assertEquals(listOf(AlbumLink("p1", "spotify", "al-1", "al-2", "removed", 30)), links.forAccount("p1", "spotify"))
        assertEquals(emptyList<AlbumLink>(), links.allLinked())
        // The records the link sits on are untouched.
        assertEquals(8.5f, requireNotNull(migrated.albumRatingDao().get("al-1", "spotify", "p1")).rating)
        assertEquals(listOf("al-1"), links.notedAlbums("p1", "spotify").map { it.albumId })

        migrated.close()
    }

    /**
     * From the v39 schema exactly as shipped (`app/schemas/.../39.json`, #389's): the 回响 / Echoes step must give what
     * Room expects (the open throws otherwise), and the table must answer a month-day read through its index.
     */
    @Test
    fun should_migrateTheShippedSchema_to_libraryAlbumDates() = runTest {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/$LIBRARY_ALBUM_DATES_FROM.json").readText(),
        ).getJSONObject("database")
        assertEquals(LIBRARY_ALBUM_DATES_FROM, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(LIBRARY_ALBUM_DATES_FROM) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                assertTrue(table != "library_album_dates")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_LIBRARY_ALBUM_DATES, MIGRATION_INBOX, MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.libraryAlbumDateDao()
        dao.replaceLibrary(
            "p1",
            MediaId.PROVIDER_SUBSONIC,
            listOf(
                LibraryAlbumDate("p1", MediaId.PROVIDER_SUBSONIC, "a1", "Leap", "A", null, 2000, 2, 29, 10L),
                LibraryAlbumDate("p1", MediaId.PROVIDER_SUBSONIC, "a2", "Year only", "B", null, 2001, null, null, 10L),
            ),
            now = 10L,
        )
        assertEquals(listOf("a1"), dao.onMonthDays(2, listOf(28, 29)).map { it.albumId })
        assertEquals(listOf("a1"), dao.dayPrecise().map { it.albumId })
        // A later read that no longer lists a2 drops it.
        dao.replaceLibrary(
            "p1",
            MediaId.PROVIDER_SUBSONIC,
            listOf(LibraryAlbumDate("p1", MediaId.PROVIDER_SUBSONIC, "a1", "Leap", "A", null, 2000, 2, 29, 20L)),
            now = 20L,
        )
        assertEquals(1, dao.count("p1", MediaId.PROVIDER_SUBSONIC))
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /**
     * From the v40 schema exactly as shipped (`app/schemas/.../40.json`): the Inbox step must give what Room
     * expects (the open throws otherwise), and its tables must take an entry and a match.
     */
    @Test
    fun should_migrateTheShippedSchema_to_inbox() = runTest {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/$INBOX_FROM.json").readText(),
        ).getJSONObject("database")
        assertEquals(INBOX_FROM, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(INBOX_FROM) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                assertTrue(!table.startsWith("inbox_"))
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX, MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        dao.insert(
            InboxEntryRow(
                id = "e1", kind = "song", title = "Ajala", artist = "Ezra Collective", album = null,
                artworkUrl = null, coverKey = null, coverProfileId = null, isrc = null, upc = null,
                durationSec = null, origin = "searched", originService = null, originProvider = null,
                originId = null, dedupeKey = "song|ajala|ezra collective", state = InboxEntryRow.STATE_INBOX,
                addedAt = 1L, listedAt = 1L, updatedAt = 1L,
            ),
        )
        dao.upsertMatch(
            InboxMatchRow("e1", "p1", MediaId.PROVIDER_SPOTIFY, InboxMatchRow.STATE_FOUND, "t1", "Ajala", null, null, null, false, 1L),
        )
        assertEquals(listOf("e1"), dao.listed().map { it.id })
        assertEquals(1, dao.matches("e1").size)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /**
     * From the v41 schema exactly as shipped (`app/schemas/.../41.json`): the shared-link column must give what
     * Room expects, keep the entries already there, and take a link.
     */
    @Test
    fun should_keepEntriesAndTakeALink_when_migratingTheShippedSchema_to_inboxLink() = runTest {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/$INBOX_LINK_FROM.json").readText(),
        ).getJSONObject("database")
        assertEquals(INBOX_LINK_FROM, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(INBOX_LINK_FROM) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                            db.execSQL(
                                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, " +
                                    "listedAt, updatedAt) VALUES ('e1', 'song', 'Ajala', 'Ezra Collective', 'searched', " +
                                    "'song|ajala|ezra collective', 'inbox', 1, 1, 1)",
                            )
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_LINK, MIGRATION_INBOX_PLAYLIST, MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        assertEquals(listOf("e1"), dao.listed().map { it.id })
        assertEquals(null, dao.byId("e1")?.linkUrl)
        dao.upsert(dao.byId("e1")!!.copy(linkUrl = "https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B"))
        assertEquals("e1", dao.byLinkUrl("https://open.spotify.com/track/2takcwOaAZWiXQijPHIx7B")?.id)
        // v43 (YOI-63): a shared playlist's songs kept beside its entry.
        dao.upsertPlaylist(InboxPlaylistRow("e1", "NetEaseMusic", "Owner", null, false, 1, "[]", 1L))
        assertEquals("Owner", dao.playlist("e1")?.owner)
        // v44: per-account auto-match snapshots for shared playlists.
        dao.upsertPlaylistMatch(
            InboxPlaylistMatchRow("e1", "p1", MediaId.PROVIDER_SPOTIFY, 1, 1, "[]", true, 2L),
        )
        assertEquals(1, dao.playlistMatch("e1", "p1")?.checkedCount)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /**
     * From the shipped v43 schema (`app/schemas/.../43.json`): migrating to v44 creates
     * `inbox_playlist_matches` cleanly while preserving existing `inbox_entries` and `inbox_playlists`.
     */
    @Test
    fun should_createInboxPlaylistMatchesTable_when_migratingFromV43ToV44() = runTest {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/$INBOX_PLAYLIST_MATCH_FROM.json").readText(),
        ).getJSONObject("database")
        assertEquals(INBOX_PLAYLIST_MATCH_FROM, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(INBOX_PLAYLIST_MATCH_FROM) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                            db.execSQL(
                                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, " +
                                    "listedAt, updatedAt, linkUrl) VALUES ('pl1', 'playlist', 'Night Drive', 'Curator', " +
                                    "'shared', 'playlist|night drive|curator', 'inbox', 1, 1, 1, " +
                                    "'https://music.163.com/playlist?id=1001')",
                            )
                            db.execSQL(
                                "INSERT INTO inbox_playlists (entryId, service, owner, description, episode, totalTracks, " +
                                    "tracksJson, readAt) VALUES ('pl1', 'NetEaseMusic', 'Curator', NULL, 0, 2, '[]', 1)",
                            )
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_PLAYLIST_MATCH, MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        assertEquals("Night Drive", dao.byId("pl1")?.title)
        assertEquals("Curator", dao.playlist("pl1")?.owner)
        dao.upsertPlaylistMatch(
            InboxPlaylistMatchRow("pl1", "sp", MediaId.PROVIDER_SPOTIFY, 2, 2, "[]", true, 99L),
        )
        val saved = dao.playlistMatch("pl1", "sp")
        assertEquals(2, saved?.checkedCount)
        assertEquals(true, saved?.completed)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /**
     * From the shipped v44 schema (`app/schemas/.../44.json`): migrating to v45 creates `inbox_originals` (an Inbox
     * entry's own audio, Inbox phase 2) cleanly while keeping `inbox_entries`, `inbox_playlists` and their matches.
     */
    @Test
    fun should_createInboxOriginalsTable_when_migratingFromV44ToV45() = runTest {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/$INBOX_ORIGINAL_FROM.json").readText(),
        ).getJSONObject("database")
        assertEquals(INBOX_ORIGINAL_FROM, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(INBOX_ORIGINAL_FROM) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                            db.execSQL(
                                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, " +
                                    "listedAt, updatedAt, linkUrl) VALUES ('s1', 'song', 'Ajala', 'Ezra Collective', " +
                                    "'shared', 'song|ajala|ezra collective', 'inbox', 1, 1, 1, NULL)",
                            )
                            db.execSQL(
                                "INSERT INTO inbox_playlist_matches (entryId, profileId, provider, checkedCount, totalTracks, " +
                                    "tracksJson, completed, updatedAt) VALUES ('s1', 'sp', 'spotify', 1, 1, '[]', 1, 1)",
                            )
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_ORIGINAL, geminiKeyOutMigration {}, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        assertEquals("Ajala", dao.byId("s1")?.title)
        assertEquals(1, dao.playlistMatch("s1", "sp")?.checkedCount)
        dao.upsertOriginal(
            InboxOriginalRow(
                entryId = "s1",
                type = InboxOriginalRow.TYPE_NAVIDROME_SHARE,
                pageUrl = "https://music.example.com/share/AbC123xyz0",
                tracksJson = "[]",
                coverUrl = null,
                downloadable = true,
                format = null,
                appName = null,
                filePath = null,
                sizeBytes = null,
                expiredAt = null,
                readAt = 9L,
            ),
        )
        assertEquals("https://music.example.com/share/AbC123xyz0", dao.original("s1")?.pageUrl)
        assertEquals(1, dao.originals().size)
        dao.setOriginalExpired("s1", 10L)
        assertEquals(10L, dao.original("s1")?.expiredAt)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /** A database at the shipped v45 schema (`app/schemas/.../45.json`), with [seed] run on it. */
    private fun createShippedV45(seed: (SupportSQLiteDatabase) -> Unit) = createShipped(GEMINI_KEY_OUT_FROM, seed)

    /** A database at the shipped [version]'s schema (`app/schemas/.../<version>.json`), with [seed] run on it. */
    private fun createShipped(version: Int, seed: (SupportSQLiteDatabase) -> Unit) {
        val schema = org.json.JSONObject(
            java.io.File("schemas/com.gpo.yoin.data.local.YoinDatabase/$version.json").readText(),
        ).getJSONObject("database")
        assertEquals(version, schema.getInt("version"))
        val entities = schema.getJSONArray("entities")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(version) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            for (i in 0 until entities.length()) {
                                val entity = entities.getJSONObject(i)
                                val table = entity.getString("tableName")
                                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                                val indices = entity.optJSONArray("indices") ?: continue
                                for (j in 0 until indices.length()) {
                                    db.execSQL(
                                        indices.getJSONObject(j).getString("createSql")
                                            .replace("\${TABLE_NAME}", table),
                                    )
                                }
                            }
                            schema.optJSONArray("views")?.let { views ->
                                for (i in 0 until views.length()) {
                                    val view = views.getJSONObject(i)
                                    db.execSQL(
                                        view.getString("createSql")
                                            .replace("\${VIEW_NAME}", view.getString("viewName")),
                                    )
                                }
                            }
                            seed(db)
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        helper.writableDatabase.close()
        helper.close()
    }

    /**
     * From the shipped v45 schema: migrating to v46 hands the Gemini key to the no-backup store once and takes
     * the column out of `gemini_config` (so out of Auto Backup), keeping the row and its target language.
     */
    @Test
    fun should_moveTheGeminiKeyOutOfRoom_when_migratingFromV45ToV46() = runTest {
        createShippedV45 { db ->
            db.execSQL("INSERT INTO gemini_config (id, apiKey, targetLanguage) VALUES (1, 'AIza-test-key', 'Japanese')")
        }
        val store = AiProviderStore.InMemory()
        val handed = mutableListOf<String>()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(
                geminiKeyOutMigration { key ->
                    handed += key
                    store.adoptMovedGeminiKey(key)
                },
                MIGRATION_INBOX_IMAGE,
                MIGRATION_BLEND,
                MIGRATION_INBOX_IMAGE_WORDS,
                MIGRATION_INBOX_IMAGE_NAMES,
                MIGRATION_PLAY_HISTORY_INDEX,
                MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED,
            )
            .allowMainThreadQueries()
            .build()

        assertEquals(GeminiConfig(targetLanguage = "Japanese"), migrated.geminiConfigDao().getConfig().first())
        assertEquals(listOf("AIza-test-key"), handed)
        assertEquals("AIza-test-key", store.prefs.value.geminiKey)
        val columns = migrated.openHelper.readableDatabase.query("PRAGMA table_info(`gemini_config`)").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }
        assertEquals(listOf("id", "targetLanguage"), columns)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    @Test
    fun should_handNoKeyAndKeepTheLanguage_when_theV45RowHasNone() = runTest {
        createShippedV45 { db ->
            db.execSQL("INSERT INTO gemini_config (id, apiKey, targetLanguage) VALUES (1, '  ', 'German')")
        }
        val handed = mutableListOf<String>()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(geminiKeyOutMigration { handed += it }, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()

        assertEquals(GeminiConfig(targetLanguage = "German"), migrated.geminiConfigDao().getConfig().first())
        assertTrue(handed.isEmpty())
        migrated.close()
    }

    @Test
    fun should_migrateWithoutAKey_when_theV45TableIsEmpty() = runTest {
        createShippedV45 { }
        val handed = mutableListOf<String>()

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(geminiKeyOutMigration { handed += it }, MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()

        assertEquals(null, migrated.geminiConfigDao().getConfig().first())
        assertTrue(handed.isEmpty())
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    @Test
    fun should_keepAKeyAlreadyInTheStore_when_theMovedOneArrives() {
        val store = AiProviderStore.InMemory(com.gpo.yoin.data.remote.ai.AiProviderPrefs(geminiKey = "typed-since"))
        store.adoptMovedGeminiKey("from-room")
        assertEquals("typed-since", store.prefs.value.geminiKey)

        val empty = AiProviderStore.InMemory()
        empty.adoptMovedGeminiKey("from-room")
        assertEquals("from-room", empty.prefs.value.geminiKey)
    }
    /**
     * From the shipped v46 schema (YOI-97): migrating to v47 adds `inbox_images` and leaves the Inbox's entries as
     * they were; a picture's row, its words and its songs then go in and come out through the DAO.
     */
    @Test
    fun should_addInboxImages_when_migratingFromV46ToV47() = runTest {
        createShipped(INBOX_IMAGE_FROM) { db ->
            db.execSQL(
                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, listedAt, updatedAt) " +
                    "VALUES ('e1', 'song', 'Lemon', '米津玄師', 'shared', 'song|lemon|米津玄師', 'inbox', 1, 1, 1)",
            )
        }

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_IMAGE, MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()

        assertEquals("Lemon", dao.byId("e1")?.title)
        assertEquals(null, dao.image("e1"))
        dao.upsertImage(
            InboxImageRow(
                entryId = "e1",
                filePath = "/data/inbox-images/a",
                mimeType = "image/png",
                width = 1080,
                height = 2400,
                sizeBytes = 1_234,
                contentHash = "abc",
                screenshot = true,
                appName = "微博",
                textState = InboxImageRow.TEXT_PENDING,
                text = null,
                linesJson = null,
                readAt = null,
                songsState = InboxImageRow.SONGS_PENDING,
                songsJson = null,
                checkedAt = null,
            ),
        )
        assertEquals("abc", dao.imagesByHash("abc").single().contentHash)
        dao.setImageText("e1", InboxImageRow.TEXT_READ, "《Lemon》", "[]", 5L)
        assertEquals("《Lemon》", dao.image("e1")?.text)
        dao.clearImageReading("e1", InboxImageRow.TEXT_CLEARED)
        assertEquals(InboxImageRow.TEXT_CLEARED, dao.image("e1")?.textState)
        assertEquals(null, dao.image("e1")?.text)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        migrated.close()
    }

    /**
     * From the shipped v47 schema (YOI-137): migrating to v48 adds `blends`, `blend_blocks`, and
     * `blend_block_tracks` with CASCADE foreign keys while preserving existing tables.
     */
    @Test
    fun should_addBlendTables_when_migratingFromV47ToV48() = runTest {
        createShipped(BLEND_FROM) { db ->
            db.execSQL(
                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, listedAt, updatedAt) " +
                    "VALUES ('e-v47', 'song', '夜に駆ける', 'YOASOBI', 'shared', 'song|夜に駆ける|yoasobi', 'inbox', 1, 1, 1)",
            )
        }

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_BLEND, MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val blendDao = migrated.blendDao()

        assertEquals("夜に駆ける", migrated.inboxDao().byId("e-v47")?.title)
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)

        val blend = BlendEntity(
            id = "blend-1",
            title = "Roadtrip",
            createdAt = 100L,
            updatedAt = 100L,
            lastRefreshedAt = 0L,
        )
        blendDao.insertBlend(blend)
        val block = BlendBlockEntity(
            id = "block-1",
            blendId = "blend-1",
            position = 0,
            kind = BlendBlockEntity.KIND_PLAYLIST,
            provider = MediaId.PROVIDER_SUBSONIC,
            accountKey = "acc-nav-1",
            localProfileId = "prof-nav",
            accountDisplayName = "Home Navidrome",
            sourceId = "pl-1",
            title = "Favorites",
            subtitle = "demo",
            artist = null,
            album = null,
            albumId = null,
            artistId = null,
            coverArt = "pl-cover",
            durationSec = 300,
            extrasJson = null,
            lastSyncedAt = 100L,
        )
        val track = BlendBlockTrackEntity(
            id = "row-1",
            blockId = "block-1",
            position = 0,
            sourceTrackId = "song-1",
            title = "Track One",
            artist = "Artist One",
            album = "Album One",
            albumId = "al-1",
            artistId = "ar-1",
            coverArt = "al-1",
            durationSec = 200,
            extrasJson = null,
            isHidden = false,
        )
        blendDao.insertPlaylistBlockWithTracks(block, listOf(track), updatedAt = 200L)

        assertEquals(1, blendDao.getBlocks("blend-1").size)
        assertEquals(1, blendDao.getTracksForBlock("block-1").size)

        // Deleting the Blend cascades cleanly to blocks and block tracks.
        blendDao.deleteBlend("blend-1")
        assertTrue(blendDao.getBlocks("blend-1").isEmpty())
        assertTrue(blendDao.getTracksForBlock("block-1").isEmpty())

        migrated.close()
    }

    /**
     * From the shipped v48 schema (YOI-97): migrating to v49 adds the `inbox_image_words` full-text index and fills
     * it from the words already read, so a picture read before the update is found by its words at once; nothing
     * else changes. Reading, clearing and deleting a picture then keep the index in step.
     */
    @Test
    fun should_indexThePicturesWords_when_migratingFromV48ToV49() = runTest {
        createShipped(INBOX_IMAGE_WORDS_FROM) { db ->
            db.execSQL(
                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, listedAt, updatedAt) " +
                    "VALUES ('pic', 'image', '', '', 'shared', 'image|abc', 'inbox', 1, 1, 1)",
            )
            db.execSQL(
                "INSERT INTO inbox_images (entryId, filePath, mimeType, width, height, sizeBytes, contentHash, screenshot, " +
                    "textState, text, songsState) VALUES ('pic', '/p', 'image/png', 1, 1, 1, 'abc', 1, 'read', " +
                    "'今天循环 周杰伦的《晴天》\nBohemian Rhapsody - Queen', 'pending')",
            )
            db.execSQL(
                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, listedAt, updatedAt) " +
                    "VALUES ('blank', 'image', '', '', 'shared', 'image|def', 'inbox', 2, 2, 2)",
            )
            db.execSQL(
                "INSERT INTO inbox_images (entryId, filePath, mimeType, width, height, sizeBytes, contentHash, screenshot, " +
                    "textState, text, songsState) VALUES ('blank', '/q', 'image/png', 1, 1, 1, 'def', 0, 'pending', NULL, 'pending')",
            )
        }

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_IMAGE_WORDS, MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        suspend fun found(query: String) = dao.searchImageWords(InboxWords.ftsMatch(query)!!).map { it.entryId }

        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        assertEquals("image", dao.byId("pic")?.kind)
        assertEquals(listOf("pic"), found("晴天"))
        assertEquals(listOf("pic"), found("bohem queen"))
        assertEquals(listOf("pic"), found("QUEEN"))
        assertTrue(found("晴朗").isEmpty())
        assertTrue(found("rhapsodies").isEmpty())

        // The words read later go into the index; cleared, they come out.
        dao.setImageText("blank", InboxImageRow.TEXT_READ, "Lemon 米津玄師", "[]", 5L)
        assertEquals(listOf("blank"), found("米津"))
        dao.clearImageReading("blank", InboxImageRow.TEXT_CLEARED)
        assertTrue(found("米津").isEmpty())
        dao.deleteImage("pic")
        assertTrue(found("晴天").isEmpty())
        migrated.close()
    }

    /**
     * From the v49 schema (YOI-97, the Fold): migrating to v50 adds `inbox_images.namesJson`, the names picked out of a
     * picture kept so a look-up that failed is tried again without asking the model again; what was checked stays.
     * Reading the words again forgets the names, as it forgets the songs.
     */
    @Test
    fun should_keepThePicturesAsTheyWere_when_migratingFromV49ToV50() = runTest {
        createShipped(INBOX_IMAGE_NAMES_FROM) { db ->
            db.execSQL(
                "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, listedAt, updatedAt) " +
                    "VALUES ('pic', 'image', '', '', 'shared', 'image|abc', 'inbox', 1, 1, 1)",
            )
            db.execSQL(
                "INSERT INTO inbox_images (entryId, filePath, mimeType, width, height, sizeBytes, contentHash, screenshot, " +
                    "textState, text, songsState, songsJson, namesBy) VALUES ('pic', '/p', 'image/png', 1, 1, 1, 'abc', 1, " +
                    "'read', 'Lemon - 米津玄師', 'checked', '[]', 'device')",
            )
        }

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_IMAGE_NAMES, MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        val before = dao.image("pic")!!
        assertEquals(InboxImageRow.SONGS_CHECKED, before.songsState)
        assertEquals("device", before.namesBy)
        assertNull(before.namesJson)

        dao.setImageNames("pic", "device", "[{\"title\":\"Lemon\",\"rule\":\"Model\"}]")
        assertEquals("[{\"title\":\"Lemon\",\"rule\":\"Model\"}]", dao.image("pic")!!.namesJson)
        // Not reached, then tried again: back to pending with the names kept.
        dao.setImageSongs("pic", InboxImageRow.SONGS_UNREACHED, "[]", 2L)
        assertEquals(1, dao.retryUnreachedImages())
        assertEquals(InboxImageRow.SONGS_PENDING, dao.image("pic")!!.songsState)
        assertTrue(dao.image("pic")!!.namesJson != null)
        // Read anew: the names go with the songs.
        dao.setImageText("pic", InboxImageRow.TEXT_READ, "晴天", "[]", 3L)
        assertNull(dao.image("pic")!!.namesJson)
        migrated.close()
    }

    /**
     * From the v50 schema: migrating to v51 adds play_history's indexes by song, by album and by time, and changes no
     * row; Room's own check on opening holds the migrated table to the entity.
     */
    @Test
    fun should_keepEveryPlay_when_migratingFromV50ToV51() = runTest {
        createShipped(PLAY_HISTORY_INDEX_FROM) { db ->
            db.execSQL(
                "INSERT INTO play_history (id, songId, profileId, provider, title, artist, album, albumId, coverArtId, " +
                    "playedAt, durationMs, completedPercent) VALUES " +
                    "(1, 's1', 'p1', 'subsonic', 'Lemon', '米津玄師', 'STRAY SHEEP', 'al1', 'c1', 300, 1000, 0.5), " +
                    "(2, 's1', 'p1', 'subsonic', 'Lemon', '米津玄師', 'STRAY SHEEP', 'al1', NULL, 100, 1000, 1.0), " +
                    "(7, 's1', 'p2', 'spotify', 'Lemon', '米津玄師', '', '', NULL, 200, 1000, 1.0)",
            )
        }

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_PLAY_HISTORY_INDEX, MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val db = migrated.openHelper.readableDatabase
        assertEquals(INBOX_COPIED_FROM + 1, db.version)

        fun play(id: Long, profileId: String, playedAt: Long, coverArtId: String?, percent: Float) = PlayHistory(
            id = id,
            songId = "s1",
            profileId = profileId,
            provider = MediaId.PROVIDER_SUBSONIC,
            title = "Lemon",
            artist = "米津玄師",
            album = "STRAY SHEEP",
            albumId = "al1",
            coverArtId = coverArtId,
            playedAt = playedAt,
            durationMs = 1000L,
            completedPercent = percent,
        )
        val dao = migrated.playHistoryDao()
        assertEquals(
            listOf(play(1L, "p1", 300L, "c1", 0.5f), play(2L, "p1", 100L, null, 1f)),
            dao.getRecentHistory("p1", MediaId.PROVIDER_SUBSONIC, 10).first(),
        )
        assertEquals(
            listOf(play(7L, "p2", 200L, null, 1f).copy(provider = MediaId.PROVIDER_SPOTIFY, album = "", albumId = "")),
            dao.getRecentHistory("p2", MediaId.PROVIDER_SPOTIFY, 10).first(),
        )

        val indexes = db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'play_history'").use {
            buildSet { while (it.moveToNext()) add(it.getString(0)) }
        }
        assertEquals(
            setOf(
                "index_play_history_profileId_provider_playedAt",
                "index_play_history_profileId_provider_songId_playedAt",
                "index_play_history_profileId_provider_albumId_playedAt",
                "index_play_history_playedAt",
            ),
            indexes,
        )
        migrated.close()
    }

    /**
     * From the v51 schema, as `main` and as the picture page's own branch left it (YOI-226; both are v51: what the branch
     * added is inside `songsJson`): migrating to v52 gives every picture a row of its own, the entry's id its id, with
     * all that was read, found and done by hand; the entry can take a second one then.
     */
    @Test
    fun should_keepEveryPictureAndItsSongs_when_migratingFromV51ToV52() = runTest {
        val onMain = """[{"key":"lemon|","candidateTitle":"Lemon","candidateArtist":"米津玄師","state":"found","lines":[0],"profileId":"nav",""" +
            """"provider":"subsonic","mediaId":"l1","title":"Lemon","artist":"米津玄師","saved":true},""" +
            """{"key":"sunny|","candidateTitle":"晴天","state":"not_found","lines":[1],"dismissed":true}]"""
        val onBranch = """[{"key":"add:糸 中島みゆき","candidateTitle":"糸 中島みゆき","state":"found","lines":[1],"profileId":"nav",""" +
            """"provider":"subsonic","mediaId":"t1","title":"糸","artist":"中島みゆき","added":true,"words":"糸 中島みゆき",""" +
            """"spans":[{"line":1,"start":0,"end":1}],"wordsPerLine":[2],"addedAt":7,""" +
            """"matches":{"sp":{"state":"found","provider":"spotify","mediaId":"s1","title":"糸","fixed":true}},""" +
            """"also":[{"title":"糸","artist":null,"lines":[3]}]}]"""
        createShipped(INBOX_PICTURES_FROM) { db ->
            listOf("main" to onMain, "branch" to onBranch, "bare" to null).forEachIndexed { i, (id, songs) ->
                db.execSQL(
                    "INSERT INTO inbox_entries (id, kind, title, artist, origin, dedupeKey, state, addedAt, listedAt, updatedAt) " +
                        "VALUES ('$id', 'image', '', '', 'shared', 'image|$id', '${if (i == 1) "archived" else "inbox"}', 1, $i, 1)",
                )
                db.execSQL(
                    "INSERT INTO inbox_images (entryId, filePath, mimeType, width, height, sizeBytes, contentHash, screenshot, " +
                        "appName, textState, text, linesJson, readAt, songsState, songsJson, checkedAt, namesBy, namesJson) VALUES " +
                        "(?, ?, 'image/png', 1080, 2400, 99, ?, 1, '微博', ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    if (songs == null) {
                        arrayOf<Any?>(id, "/p/$id.png", id, "pending", null, null, null, "pending", null, null, null, null)
                    } else {
                        arrayOf<Any?>(id, "/p/$id.png", id, "read", "Lemon - 米津玄師", "[]", 5L, "checked", songs, 6L, "device", "[]")
                    },
                )
            }
            db.execSQL("INSERT INTO inbox_image_words (entryId, words) VALUES ('main', 'lemon 米 津 玄 師')")
        }

        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_PICTURES, MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)

        fun row(id: String, songs: String) = InboxImageRow(
            entryId = id, filePath = "/p/$id.png", mimeType = "image/png", width = 1080, height = 2400, sizeBytes = 99L,
            contentHash = id, screenshot = true, appName = "微博", textState = "read", text = "Lemon - 米津玄師", linesJson = "[]",
            readAt = 5L, songsState = "checked", songsJson = songs, checkedAt = 6L, namesBy = "device", namesJson = "[]",
            id = id, position = 0, takenOutAt = null,
        )
        assertEquals(listOf(row("main", onMain)), dao.imagesOf("main"))
        assertEquals(listOf(row("branch", onBranch)), dao.imagesOf("branch"))
        assertEquals(InboxImageRow.TEXT_PENDING, dao.imagesOf("bare").single().textState)
        assertEquals("the search still finds it", listOf("main"), dao.entriesWithImageWords("lemon"))

        dao.upsertImage(row("main", "[]").copy(id = "second", position = 1, contentHash = "2", text = "晴天"))
        assertEquals(listOf("main", "second"), dao.imagesOf("main").map { it.id })
        assertEquals(listOf("main"), dao.entriesWithImageWords("lemon"))
        migrated.close()
    }

    /** From the v52 schema: migrating to v53 adds the place for what was copied elsewhere (YOI-226); the pictures stay as they are. */
    @Test
    fun should_keepThePictures_andTakeACopiedText_when_migratingFromV52ToV53() = runTest {
        createShipped(INBOX_COPIED_FROM) { db ->
            db.execSQL(
                "INSERT INTO inbox_images (id, entryId, position, filePath, mimeType, width, height, sizeBytes, contentHash, screenshot, " +
                    "textState, songsState, songsJson) VALUES ('p', 'e', 0, '/p/p.png', 'image/png', 1, 2, 3, 'h', 1, 'read', 'checked', '[]')",
            )
        }
        val migrated = Room.databaseBuilder(context, YoinDatabase::class.java, dbName)
            .addMigrations(MIGRATION_INBOX_COPIED)
            .allowMainThreadQueries()
            .build()
        val dao = migrated.inboxDao()
        assertEquals(INBOX_COPIED_FROM + 1, migrated.openHelper.readableDatabase.version)
        assertEquals("[]", dao.imagesOf("e").single().songsJson)

        val text = InboxCopiedRow("t", "e", InboxCopiedRow.TEXT, 5L, 0, "{}")
        dao.upsertCopied(listOf(text))
        assertEquals(listOf(text), dao.copiedOf("e"))
        dao.deleteImage("p")
        assertEquals("it goes with the last picture", emptyList<InboxCopiedRow>(), dao.copiedOf("e"))
        migrated.close()
    }
}
