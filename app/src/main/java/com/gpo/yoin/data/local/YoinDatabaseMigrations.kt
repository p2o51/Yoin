package com.gpo.yoin.data.local

import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room schema migrations and database creation callbacks for [YoinDatabase].
 *
 * Migrations are ordered numerically from v1 → v39, followed by [MIGRATION_LIBRARY_ALBUM_DATES]
 * (v39 → v40), [MIGRATION_INBOX] (v40 → v41), [MIGRATION_INBOX_LINK] (v41 → v42) and
 * [MIGRATION_INBOX_PLAYLIST] (v42 → v43) in [ALL].
 */
object YoinDatabaseMigrations {

    /** Rolling cap on rows retained in `activity_events`. */
    const val ACTIVITY_EVENTS_CAP: Int = 10_000

    /**
     * Installs the rolling-cap trigger on `activity_events`. Room creates entity tables only, not
     * triggers: existing databases get it in [MIGRATION_10_11] (and backfilled in
     * [MIGRATION_30_31]); fresh installs get it via [createCallback].
     */
    fun createActivityEventsCapTrigger(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trg_activity_events_cap`
            AFTER INSERT ON `activity_events`
            WHEN (SELECT COUNT(*) FROM `activity_events`) > $ACTIVITY_EVENTS_CAP
            BEGIN
                DELETE FROM `activity_events`
                WHERE `id` IN (
                    SELECT `id` FROM `activity_events`
                    ORDER BY `timestamp` ASC, `id` ASC
                    LIMIT ((SELECT COUNT(*) FROM `activity_events`) - $ACTIVITY_EVENTS_CAP)
                );
            END
            """.trimIndent(),
        )
    }

    /** Fresh-install callback that installs triggers Room does not emit from entity schemas. */
    val createCallback = object : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            createActivityEventsCapTrigger(db)
        }
    }

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `activity_events` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `entityType` TEXT NOT NULL,
                    `actionType` TEXT NOT NULL,
                    `entityId` TEXT NOT NULL,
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
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `song_info` (
                    `songId` TEXT NOT NULL PRIMARY KEY,
                    `creationTime` TEXT,
                    `creationLocation` TEXT,
                    `lyricist` TEXT,
                    `composer` TEXT,
                    `producer` TEXT,
                    `review` TEXT,
                    `cachedAt` INTEGER NOT NULL DEFAULT 0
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
        }
    }

    // v3 → v4: add `provider` column to every table that stores a remote
    // entity id, so Subsonic / Spotify / ... data can coexist. Existing
    // rows are tagged "subsonic". Also introduces the `profiles` table.
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // local_ratings: rebuild with composite PK (songId, provider)
            db.execSQL(
                """
                CREATE TABLE `local_ratings_new` (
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
                INSERT INTO `local_ratings_new`
                    (`songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`)
                SELECT `songId`, 'subsonic', `rating`, `serverRating`, `needsSync`, `updatedAt`
                FROM `local_ratings`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `local_ratings`")
            db.execSQL("ALTER TABLE `local_ratings_new` RENAME TO `local_ratings`")

            // song_info: rebuild with composite PK
            db.execSQL(
                """
                CREATE TABLE `song_info_new` (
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
                INSERT INTO `song_info_new`
                    (`songId`, `provider`, `creationTime`, `creationLocation`,
                     `lyricist`, `composer`, `producer`, `review`, `cachedAt`)
                SELECT `songId`, 'subsonic', `creationTime`, `creationLocation`,
                       `lyricist`, `composer`, `producer`, `review`, `cachedAt`
                FROM `song_info`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `song_info`")
            db.execSQL("ALTER TABLE `song_info_new` RENAME TO `song_info`")

            // cache_metadata: rebuild with composite PK
            db.execSQL(
                """
                CREATE TABLE `cache_metadata_new` (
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
                INSERT INTO `cache_metadata_new`
                    (`songId`, `provider`, `title`, `artist`, `album`,
                     `fileSizeBytes`, `cachedAt`, `lastAccessedAt`)
                SELECT `songId`, 'subsonic', `title`, `artist`, `album`,
                       `fileSizeBytes`, `cachedAt`, `lastAccessedAt`
                FROM `cache_metadata`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `cache_metadata`")
            db.execSQL("ALTER TABLE `cache_metadata_new` RENAME TO `cache_metadata`")

            // play_history: add `provider` column in place
            db.execSQL(
                """
                ALTER TABLE `play_history`
                ADD COLUMN `provider` TEXT NOT NULL DEFAULT 'subsonic'
                """.trimIndent(),
            )

            // activity_events: add `provider` column in place
            db.execSQL(
                """
                ALTER TABLE `activity_events`
                ADD COLUMN `provider` TEXT NOT NULL DEFAULT 'subsonic'
                """.trimIndent(),
            )

            // profiles: new table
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
        }
    }

    // v4 → v5: single-row spotify_config table for user-supplied OAuth client id.
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `spotify_config` (
                    `id` INTEGER NOT NULL PRIMARY KEY,
                    `clientId` TEXT NOT NULL
                )
                """.trimIndent(),
            )
        }
    }

    // v5 → v6: drop legacy single-row server_config table. Credentials now live in
    // profile rows + encrypted file store.
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `server_config`")
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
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
        }
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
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
    }

    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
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
    }

    // v9 → v10: 笔记支持多条 per 单曲。主键从 (trackId, provider) 组合换成独立
    // UUID `id`；(trackId, provider) 降级成普通索引。现有单条笔记通过
    // `hex(randomblob(16))` 赋 id 保留下来。
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `song_notes_new` (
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
                INSERT INTO `song_notes_new`
                    (id, trackId, provider, content, createdAt, updatedAt, title, artist)
                SELECT lower(hex(randomblob(16))), trackId, provider, content,
                       createdAt, updatedAt, title, artist
                FROM `song_notes`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `song_notes`")
            db.execSQL("ALTER TABLE `song_notes_new` RENAME TO `song_notes`")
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
    }

    /**
     * v10 → v11（0.3 冻结 schema，为 0.4 抛光期打基础）：
     *
     *  - `album_notes`: 专辑级多条笔记（镜像 song_notes 结构）。
     *  - `album_ratings`: 专辑 rating + review；NeoDB 双向同步的本地真源，
     *    分离 ratingNeedsSync / reviewNeedsSync 因为 Mark vs Review
     *    是两个 NeoDB 资源，离线写入时可能只脏一边。
     *  - `external_mappings`: Yoin 实体 ↔ 第三方 uuid（目前仅 NeoDB），
     *    复合 PK (provider, entityType, entityId, externalService)。
     *  - `memory_copy_cache`: 「余音 Gemini 文案」缓存；按
     *    (provider, entityType, entityId) 唯一。
     *  - `neodb_config`: 单行 BYOK 配置。v11 里还带 `accessToken` 列
     *    —— v12 会把它干掉，token 迁到 noBackupFilesDir 里的加密文件。
     *  - activity_events 加 index(provider, timestamp) 跑 Memory 抽样时
     *    不再全表扫；加 AFTER INSERT trigger 强制总条数 ≤ 10000
     *    （按 provider 分别滚动淘汰）。
     *  - play_history 加 index(provider, playedAt) 辅助历史页。
     */
    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `album_notes` (
                    `id` TEXT NOT NULL,
                    `albumId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL DEFAULT 'subsonic',
                    `content` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `albumName` TEXT NOT NULL,
                    `artist` TEXT NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            // v11 新表的 DEFAULT 只出现在 provider 列（和 entity 上的
            // `@ColumnInfo(defaultValue = …)` 对齐）。其它列故意不带
            // SQL DEFAULT，防止 Room schema 校验报 "expected DEFAULT …"。
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_album_notes_albumId_provider`
                ON `album_notes` (`albumId`, `provider`)
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_album_notes_albumName_artist`
                ON `album_notes` (`albumName`, `artist`)
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `album_ratings` (
                    `albumId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL DEFAULT 'subsonic',
                    `rating` REAL NOT NULL,
                    `review` TEXT,
                    `neoDbReviewUuid` TEXT,
                    `ratingNeedsSync` INTEGER NOT NULL,
                    `reviewNeedsSync` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`albumId`, `provider`)
                )
                """.trimIndent(),
            )

            // external_mappings 是「多对一」关联表：多个 Yoin 实体可以
            // 共享同一个 externalId（Subsonic 版 + Spotify 版同一张专辑
            // 指向同一个 NeoDB uuid）。PK 以 (externalService, externalId,
            // ...) 打头锚定 external 侧，正查走 PK 前缀；反查走
            // UNIQUE INDEX 保证「每个 Yoin 实体 per service 最多一个 uuid」。
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `external_mappings` (
                    `externalService` TEXT NOT NULL,
                    `externalId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `entityType` TEXT NOT NULL,
                    `entityId` TEXT NOT NULL,
                    `syncedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`externalService`, `externalId`, `provider`, `entityType`, `entityId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS `index_external_mappings_yoin_entity`
                ON `external_mappings` (`provider`, `entityType`, `entityId`, `externalService`)
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `memory_copy_cache` (
                    `provider` TEXT NOT NULL,
                    `entityType` TEXT NOT NULL,
                    `entityId` TEXT NOT NULL,
                    `copy` TEXT NOT NULL,
                    `promptHash` TEXT NOT NULL,
                    `generatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`provider`, `entityType`, `entityId`)
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `neodb_config` (
                    `id` INTEGER NOT NULL PRIMARY KEY,
                    `instance` TEXT NOT NULL DEFAULT 'https://neodb.social',
                    `accessToken` TEXT NOT NULL DEFAULT ''
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_activity_events_provider_timestamp`
                ON `activity_events` (`provider`, `timestamp`)
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_play_history_provider_playedAt`
                ON `play_history` (`provider`, `playedAt`)
                """.trimIndent(),
            )

            // 滚动淘汰：每插一条新 activity_event，若总数超过 10000
            // 就按 (timestamp ASC, id ASC) 顺序淘汰最老的。触发器
            // 全局（不按 provider 分），因为 Memory 的候选池由 provider
            // 过滤决定；整表容量才是真正的上限。
            createActivityEventsCapTrigger(db)
        }
    }

    /**
     * v11 → v12：把 `neodb_config.accessToken` 列干掉。Token 改走
     * [com.gpo.yoin.data.integration.neodb.NeoDbTokenStore] 落到
     * `noBackupFilesDir`，和 profile credentials 一样不进云备份。
     */
    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE `neodb_config_new` (
                    `id` INTEGER NOT NULL PRIMARY KEY,
                    `instance` TEXT NOT NULL DEFAULT 'https://neodb.social'
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `neodb_config_new` (`id`, `instance`)
                SELECT `id`, `instance` FROM `neodb_config`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `neodb_config`")
            db.execSQL("ALTER TABLE `neodb_config_new` RENAME TO `neodb_config`")
        }
    }

    /**
     * v12 → v13：给 `play_history` / `activity_events` 补 `profileId`，
     * 按 `(profileId, provider)` 分区隔离同 provider 多账号数据。
     */
    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                ALTER TABLE `play_history`
                ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''
                """.trimIndent(),
            )
            db.execSQL(
                """
                ALTER TABLE `activity_events`
                ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''
                """.trimIndent(),
            )
            db.execSQL("DROP INDEX IF EXISTS `index_play_history_provider_playedAt`")
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_play_history_profileId_provider_playedAt`
                ON `play_history` (`profileId`, `provider`, `playedAt`)
                """.trimIndent(),
            )
            db.execSQL("DROP INDEX IF EXISTS `index_activity_events_provider_timestamp`")
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_activity_events_profileId_provider_timestamp`
                ON `activity_events` (`profileId`, `provider`, `timestamp`)
                """.trimIndent(),
            )
        }
    }

    /**
     * v13 → v14：把 `local_ratings.rating` 从旧五分制翻到十分制。
     * `serverRating` 继续保存 provider-native 值（Subsonic 0–5）。
     */
    val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                UPDATE `local_ratings`
                SET `rating` = CASE
                    WHEN `rating` > 0 THEN MIN(`rating` * 2.0, 10.0)
                    ELSE `rating`
                END
                """.trimIndent(),
            )
        }
    }

    /**
     * v14 → v15：把 `song_info` 替换成统一的 Q&A 表 `song_about_entries`，
     * 按 normalized `title + artist + album` 为 key 跨 profile/provider 共享缓存。
     */
    val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `song_info`")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `song_about_entries` (
                    `titleKey` TEXT NOT NULL,
                    `artistKey` TEXT NOT NULL,
                    `albumKey` TEXT NOT NULL,
                    `titleDisplay` TEXT NOT NULL,
                    `artistDisplay` TEXT NOT NULL,
                    `albumDisplay` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `entryKey` TEXT NOT NULL,
                    `promptText` TEXT,
                    `answerText` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`titleKey`, `artistKey`, `albumKey`, `kind`, `entryKey`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `idx_about_lookup`
                ON `song_about_entries` (`titleKey`, `artistKey`, `albumKey`, `kind`, `updatedAt`)
                """.trimIndent(),
            )
        }
    }

    /**
     * v15 → v16：新增 `song_about_entries.titleText` 存储 Gemini 为 ask 生成的简洁标题。
     */
    val MIGRATION_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                ALTER TABLE `song_about_entries`
                ADD COLUMN `titleText` TEXT
                """.trimIndent(),
            )
        }
    }

    /**
     * v16 → v17：把评分、专辑长评和 notes 收进 `(profileId, provider)` 作用域，
     * 按同 provider 最早创建的 profile 回填旧行。
     */
    val MIGRATION_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            migratePrivateDataToProfileScope(db)
        }
    }

    /**
     * v17 → v18：幂等重跑 profile-local 私有表迁移，覆盖曾安装过旧 schema v17 的设备。
     */
    val MIGRATION_17_18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            migratePrivateDataToProfileScope(db)
        }
    }

    /**
     * v18 → v19：缓存 Gemini 歌词翻译，key 包含源歌词 hash、目标语言和模型。
     */
    val MIGRATION_18_19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `lyrics_translation_cache` (
                    `trackProvider` TEXT NOT NULL,
                    `trackRawId` TEXT NOT NULL,
                    `sourceHash` TEXT NOT NULL,
                    `targetLanguage` TEXT NOT NULL,
                    `model` TEXT NOT NULL,
                    `translationsJson` TEXT NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`trackProvider`, `trackRawId`, `sourceHash`, `targetLanguage`, `model`)
                )
                """.trimIndent(),
            )
        }
    }

    /**
     * v19 → v20：Gemini 输出统一目标语言，默认 `'English'`。
     */
    val MIGRATION_19_20 = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                ALTER TABLE `gemini_config`
                ADD COLUMN `targetLanguage` TEXT NOT NULL DEFAULT 'English'
                """.trimIndent(),
            )
        }
    }

    /**
     * v20 → v21：歌词缓存记住 provider 内部 song id，翻译可回到同一条 provider 记录。
     */
    val MIGRATION_20_21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                ALTER TABLE `lyrics_cache`
                ADD COLUMN `lyricsProviderSongId` TEXT
                """.trimIndent(),
            )
        }
    }

    /**
     * v21 → v22：Spotify Library 持久缓存（按 profile 隔离），支撑
     * cache-first Library 浏览、favorite 对账与 429 backoff。
     */
    val MIGRATION_21_22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `spotify_library_sync_meta` (
                    `profileId` TEXT NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    `backoffUntilMs` INTEGER NOT NULL,
                    `lastSyncError` TEXT,
                    PRIMARY KEY(`profileId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `spotify_library_track_cache` (
                    `profileId` TEXT NOT NULL,
                    `trackId` TEXT NOT NULL,
                    `title` TEXT,
                    `artist` TEXT,
                    `artistId` TEXT,
                    `album` TEXT,
                    `albumId` TEXT,
                    `coverArtKey` TEXT,
                    `durationSec` INTEGER,
                    `addedAt` TEXT,
                    `isSaved` INTEGER NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    `pendingFavoriteAction` INTEGER NOT NULL,
                    `lastSyncError` TEXT,
                    PRIMARY KEY(`profileId`, `trackId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `spotify_library_album_cache` (
                    `profileId` TEXT NOT NULL,
                    `albumId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `artist` TEXT,
                    `artistId` TEXT,
                    `coverArtKey` TEXT,
                    `songCount` INTEGER,
                    `year` INTEGER,
                    `isSaved` INTEGER NOT NULL,
                    `addedAt` TEXT,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `albumId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `spotify_library_artist_cache` (
                    `profileId` TEXT NOT NULL,
                    `artistId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `albumCount` INTEGER,
                    `coverArtKey` TEXT,
                    `isFollowed` INTEGER NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `artistId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `spotify_library_playlist_cache` (
                    `profileId` TEXT NOT NULL,
                    `playlistId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `owner` TEXT,
                    `coverArtKey` TEXT,
                    `songCount` INTEGER,
                    `durationSec` INTEGER,
                    `canWrite` INTEGER NOT NULL,
                    `snapshotId` TEXT,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `playlistId`)
                )
                """.trimIndent(),
            )
        }
    }

    val MIGRATION_22_23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `detail_cache` (
                    `profileId` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `entityId` TEXT NOT NULL,
                    `json` TEXT NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    `accessedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `kind`, `entityId`)
                )
                """.trimIndent(),
            )
        }
    }

    // v23 → v24: per-profile customizable home layout. One row per profile
    // holds the ordered/toggled section list as JSON; absence = catalog defaults.
    val MIGRATION_23_24 = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `home_layout` (
                    `profileId` TEXT NOT NULL,
                    `sectionsJson` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`)
                )
                """.trimIndent(),
            )
        }
    }

    // v24 → v25: memory_copy_cache 的 PK 加 profileId（重建可再生 AI 缓存表），
    // 并给 detail_cache.accessedAt 建索引支撑 LRU 淘汰。
    val MIGRATION_24_25 = object : Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TABLE IF EXISTS `memory_copy_cache`")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `memory_copy_cache` (
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `entityType` TEXT NOT NULL,
                    `entityId` TEXT NOT NULL,
                    `copy` TEXT NOT NULL,
                    `promptHash` TEXT NOT NULL,
                    `generatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `provider`, `entityType`, `entityId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_detail_cache_accessedAt`
                ON `detail_cache` (`accessedAt`)
                """.trimIndent(),
            )
        }
    }

    // v25 → v26: persisted candidate pools for the home Jump Back In widget grid.
    val MIGRATION_25_26 = object : Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `home_grid_pool_cache` (
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `itemType` TEXT NOT NULL,
                    `itemId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `subtitle` TEXT,
                    `coverArtKey` TEXT,
                    `albumId` TEXT,
                    `durationSec` INTEGER,
                    `sortOrder` INTEGER NOT NULL,
                    `cachedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `provider`, `itemType`, `itemId`)
                )
                """.trimIndent(),
            )
        }
    }

    // v26 → v27: song_notes 加歌内时间戳（旧行保持 NULL = 未锚定）。
    val MIGRATION_26_27 = object : Migration(26, 27) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE song_notes ADD COLUMN positionMs INTEGER")
        }
    }

    // v27 → v28: Memory 卡的 AI 拟题（memoryTitle）缓存进 memory_copy_cache
    // 同表两列 —— title 与 copy 同 key 同 TTL，失效跟随各自的 promptHash。
    val MIGRATION_27_28 = object : Migration(27, 28) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE memory_copy_cache ADD COLUMN title TEXT")
            db.execSQL("ALTER TABLE memory_copy_cache ADD COLUMN titlePromptHash TEXT")
        }
    }

    // v28 → v29: the user's own album Memory titles (album_memory_titles). One row per
    // (profile, provider, album); restoring Yoin's title deletes the row. Additive table.
    val MIGRATION_28_29 = object : Migration(28, 29) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `album_memory_titles` (
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `albumId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `provider`, `albumId`)
                )
                """.trimIndent(),
            )
        }
    }

    // v29 → v30: when the album review was written (album_ratings.reviewUpdatedAt). Old reviews take their
    // row's updatedAt — the best date there is (a later rating change may have moved it).
    val MIGRATION_29_30 = object : Migration(29, 30) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE album_ratings ADD COLUMN reviewUpdatedAt INTEGER")
            db.execSQL(
                "UPDATE album_ratings SET reviewUpdatedAt = updatedAt " +
                    "WHERE review IS NOT NULL AND TRIM(review) != ''",
            )
        }
    }

    // v30 → v31: Spotoolfy import (docs/spotoolfy-migration.md §4.6, §4.7). track_album_links lets a track
    // noted or rated but never played in Yoin find its album; import_batches / import_items are the import's
    // own bookkeeping. All three are additive. Also re-creates the activity_events cap trigger, which fresh
    // installs before v31 never got.
    val MIGRATION_30_31 = object : Migration(30, 31) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `track_album_links` (
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `trackId` TEXT NOT NULL,
                    `albumId` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `provider`, `trackId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `import_batches` (
                    `batchId` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `profileId` TEXT,
                    `fileSha256` TEXT NOT NULL,
                    `importedAt` INTEGER NOT NULL,
                    `noteCount` INTEGER NOT NULL,
                    `ratingCount` INTEGER NOT NULL,
                    `summaryJson` TEXT NOT NULL,
                    PRIMARY KEY(`batchId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `import_items` (
                    `batchId` TEXT NOT NULL,
                    `targetKind` TEXT NOT NULL,
                    `targetKey` TEXT NOT NULL,
                    PRIMARY KEY(`targetKind`, `targetKey`)
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_import_items_batchId` ON `import_items` (`batchId`)")
            createActivityEventsCapTrigger(db)
        }
    }

    // v31 → v32: playlist cloud backups (docs/playlist-transfer.md §7), one row per playlist, synced as
    // playlist_backup. Additive.
    val MIGRATION_31_32 = object : Migration(31, 32) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `playlist_backups` (
                    `id` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `sourceProvider` TEXT NOT NULL,
                    `sourceProfileLabel` TEXT NOT NULL,
                    `sourcePlaylistId` TEXT NOT NULL,
                    `sourceProfileId` TEXT,
                    `playlistCreatedAt` TEXT,
                    `firstBackedUpAt` INTEGER NOT NULL,
                    `lastBackedUpAt` INTEGER NOT NULL,
                    `lastChangedAt` INTEGER NOT NULL,
                    `sourceGoneAt` INTEGER,
                    `trackCount` INTEGER NOT NULL,
                    `unexportedCount` INTEGER NOT NULL,
                    `contentJson` TEXT NOT NULL,
                    `versionsJson` TEXT NOT NULL,
                    `restoresJson` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_playlist_backups_lastChangedAt` " +
                    "ON `playlist_backups` (`lastChangedAt`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_playlist_backups_sourceProvider_sourcePlaylistId` " +
                    "ON `playlist_backups` (`sourceProvider`, `sourcePlaylistId`)",
            )
        }
    }

    /**
     * v32 → v33: `local_ratings.rating` becomes nullable — null is "not rated",
     * 0.0 a real score. Existing stored 0 values become NULL; SQLite requires rebuilding the table
     * to drop NOT NULL.
     */
    val MIGRATION_32_33 = object : Migration(32, 33) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `local_ratings_new` (
                    `profileId` TEXT NOT NULL DEFAULT '',
                    `songId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL DEFAULT 'subsonic',
                    `rating` REAL,
                    `serverRating` INTEGER NOT NULL,
                    `needsSync` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `songId`, `provider`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "INSERT INTO `local_ratings_new` " +
                    "(profileId, songId, provider, rating, serverRating, needsSync, updatedAt) " +
                    "SELECT profileId, songId, provider, NULLIF(rating, 0), serverRating, needsSync, updatedAt " +
                    "FROM `local_ratings`",
            )
            db.execSQL("DROP TABLE `local_ratings`")
            db.execSQL("ALTER TABLE `local_ratings_new` RENAME TO `local_ratings`")
        }
    }

    // v33 → v34: playlist_backups.sourceAccount, the account a backup came from, so two accounts' playlists
    // with the same id (Subsonic's "1") stop sharing one backup. Additive; existing rows pick theirs up on
    // their next backup.
    val MIGRATION_33_34 = object : Migration(33, 34) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `playlist_backups` ADD COLUMN `sourceAccount` TEXT")
        }
    }

    // v34 → v35: Jump Back In album cards keep the release's version ("全景声") for its tag.
    val MIGRATION_34_35 = object : Migration(34, 35) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `home_grid_pool_cache` ADD COLUMN `version` TEXT")
        }
    }

    // v35 → v36: Gemini Nano lyric highlights (data/highlight/).
    val MIGRATION_35_36 = object : Migration(35, 36) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `lyric_highlights` (
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `songId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `artist` TEXT NOT NULL,
                    `album` TEXT NOT NULL,
                    `albumId` TEXT NOT NULL,
                    `coverArtId` TEXT,
                    `durationMs` INTEGER NOT NULL,
                    `text` TEXT,
                    `startMs` INTEGER,
                    `lyricsFingerprint` TEXT,
                    `model` TEXT,
                    `attemptedAt` INTEGER NOT NULL,
                    `lastShownAt` INTEGER,
                    PRIMARY KEY(`profileId`, `provider`, `songId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_lyric_highlights_shown` " +
                    "ON `lyric_highlights` (`profileId`, `provider`, `lastShownAt`)",
            )
        }
    }

    // v36 → v37: Album About — the scrapbook's credits line and About card (album_about_entries).
    val MIGRATION_36_37 = object : Migration(36, 37) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `album_about_entries` (
                    `provider` TEXT NOT NULL,
                    `albumId` TEXT NOT NULL,
                    `albumDisplay` TEXT NOT NULL,
                    `artistDisplay` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `entryKey` TEXT NOT NULL,
                    `promptText` TEXT,
                    `titleText` TEXT,
                    `answerText` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`provider`, `albumId`, `kind`, `entryKey`)
                )
                """.trimIndent(),
            )
        }
    }

    // v37 → v38: explicit / clean content ratings and Spotify release types.
    val MIGRATION_37_38 = object : Migration(37, 38) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `spotify_library_track_cache` ADD COLUMN `contentRating` TEXT")
            db.execSQL("ALTER TABLE `spotify_library_album_cache` ADD COLUMN `contentRating` TEXT")
            // Library's kind filter (EP / single): the saved albums keep Spotify's album_type too.
            db.execSQL("ALTER TABLE `spotify_library_album_cache` ADD COLUMN `releaseType` TEXT")
            db.execSQL("ALTER TABLE `home_grid_pool_cache` ADD COLUMN `contentRating` TEXT")
        }
    }

    // v38 → v39: album links — pairs of album ids linked by the listener as one release.
    val MIGRATION_38_39 = object : Migration(38, 39) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `album_links` (
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `albumIdA` TEXT NOT NULL,
                    `albumIdB` TEXT NOT NULL,
                    `state` TEXT NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `provider`, `albumIdA`, `albumIdB`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_album_links_profileId_provider_albumIdB` " +
                    "ON `album_links` (`profileId`, `provider`, `albumIdB`)",
            )
        }
    }

    /**
     * The ordered migration chain for [YoinDatabase] up to v45. v45 → v46 is [geminiKeyOutMigration], built
     * where the key's new home is (StorageGraph).
     */
    val ALL: Array<Migration> = arrayOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
        MIGRATION_13_14,
        MIGRATION_14_15,
        MIGRATION_15_16,
        MIGRATION_16_17,
        MIGRATION_17_18,
        MIGRATION_18_19,
        MIGRATION_19_20,
        MIGRATION_20_21,
        MIGRATION_21_22,
        MIGRATION_22_23,
        MIGRATION_23_24,
        MIGRATION_24_25,
        MIGRATION_25_26,
        MIGRATION_26_27,
        MIGRATION_27_28,
        MIGRATION_28_29,
        MIGRATION_29_30,
        MIGRATION_30_31,
        MIGRATION_31_32,
        MIGRATION_32_33,
        MIGRATION_33_34,
        MIGRATION_34_35,
        MIGRATION_35_36,
        MIGRATION_36_37,
        MIGRATION_37_38,
        MIGRATION_38_39,
        MIGRATION_LIBRARY_ALBUM_DATES,
        MIGRATION_INBOX,
        MIGRATION_INBOX_LINK,
        MIGRATION_INBOX_PLAYLIST,
        MIGRATION_INBOX_PLAYLIST_MATCH,
        MIGRATION_INBOX_ORIGINAL,
        MIGRATION_BLEND,
        MIGRATION_INBOX_IMAGE_WORDS,
        MIGRATION_INBOX_IMAGE_NAMES,
        MIGRATION_PLAY_HISTORY_INDEX,
        MIGRATION_INBOX_PICTURES,
        MIGRATION_INBOX_COPIED,
    )

    private fun migratePrivateDataToProfileScope(db: SupportSQLiteDatabase) {
        rebuildLocalRatingsForProfileScope(db)
        rebuildAlbumRatingsForProfileScope(db)
        ensureSongNotesProfileScope(db)
        ensureAlbumNotesProfileScope(db)
    }

    private fun rebuildLocalRatingsForProfileScope(db: SupportSQLiteDatabase) {
        val columns = db.tableColumns("local_ratings")
        if ("songId" !in columns) return
        val profileIdExpression = profileIdExpressionForProviderBackfill(
            tableName = "local_ratings",
            providerColumn = "provider",
            hasProfileIdColumn = "profileId" in columns,
        )
        db.execSQL("DROP TABLE IF EXISTS `local_ratings_new`")
        db.execSQL(
            """
            CREATE TABLE `local_ratings_new` (
                `profileId` TEXT NOT NULL DEFAULT '',
                `songId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `rating` REAL NOT NULL,
                `serverRating` INTEGER NOT NULL,
                `needsSync` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`profileId`, `songId`, `provider`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT OR REPLACE INTO `local_ratings_new`
                (`profileId`, `songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`)
            SELECT
                $profileIdExpression,
                `songId`, `provider`, `rating`, `serverRating`, `needsSync`, `updatedAt`
            FROM `local_ratings`
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE `local_ratings`")
        db.execSQL("ALTER TABLE `local_ratings_new` RENAME TO `local_ratings`")
    }

    private fun rebuildAlbumRatingsForProfileScope(db: SupportSQLiteDatabase) {
        val columns = db.tableColumns("album_ratings")
        if ("albumId" !in columns) return
        val profileIdExpression = profileIdExpressionForProviderBackfill(
            tableName = "album_ratings",
            providerColumn = "provider",
            hasProfileIdColumn = "profileId" in columns,
        )
        db.execSQL("DROP TABLE IF EXISTS `album_ratings_new`")
        db.execSQL(
            """
            CREATE TABLE `album_ratings_new` (
                `profileId` TEXT NOT NULL DEFAULT '',
                `albumId` TEXT NOT NULL,
                `provider` TEXT NOT NULL DEFAULT 'subsonic',
                `rating` REAL NOT NULL,
                `review` TEXT,
                `neoDbReviewUuid` TEXT,
                `ratingNeedsSync` INTEGER NOT NULL,
                `reviewNeedsSync` INTEGER NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                PRIMARY KEY(`profileId`, `albumId`, `provider`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT OR REPLACE INTO `album_ratings_new`
                (`profileId`, `albumId`, `provider`, `rating`, `review`, `neoDbReviewUuid`,
                 `ratingNeedsSync`, `reviewNeedsSync`, `updatedAt`)
            SELECT
                $profileIdExpression,
                `albumId`, `provider`, `rating`, `review`, `neoDbReviewUuid`,
                `ratingNeedsSync`, `reviewNeedsSync`, `updatedAt`
            FROM `album_ratings`
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE `album_ratings`")
        db.execSQL("ALTER TABLE `album_ratings_new` RENAME TO `album_ratings`")
    }

    private fun ensureSongNotesProfileScope(db: SupportSQLiteDatabase) {
        val columns = db.tableColumns("song_notes")
        if ("trackId" !in columns) return
        if ("profileId" !in columns) {
            db.execSQL("ALTER TABLE `song_notes` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''")
        }
        backfillProfileIdColumn(db, tableName = "song_notes", providerColumn = "provider")
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_song_notes_title_artist`
            ON `song_notes` (`title`, `artist`)
            """.trimIndent(),
        )
        db.execSQL("DROP INDEX IF EXISTS `index_song_notes_trackId_provider`")
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_song_notes_profileId_trackId_provider`
            ON `song_notes` (`profileId`, `trackId`, `provider`)
            """.trimIndent(),
        )
    }

    private fun ensureAlbumNotesProfileScope(db: SupportSQLiteDatabase) {
        val columns = db.tableColumns("album_notes")
        if ("albumId" !in columns) return
        if ("profileId" !in columns) {
            db.execSQL("ALTER TABLE `album_notes` ADD COLUMN `profileId` TEXT NOT NULL DEFAULT ''")
        }
        backfillProfileIdColumn(db, tableName = "album_notes", providerColumn = "provider")
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_album_notes_albumName_artist`
            ON `album_notes` (`albumName`, `artist`)
            """.trimIndent(),
        )
        db.execSQL("DROP INDEX IF EXISTS `index_album_notes_albumId_provider`")
        db.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_album_notes_profileId_albumId_provider`
            ON `album_notes` (`profileId`, `albumId`, `provider`)
            """.trimIndent(),
        )
    }

    private fun backfillProfileIdColumn(
        db: SupportSQLiteDatabase,
        tableName: String,
        providerColumn: String,
    ) {
        db.execSQL(
            """
            UPDATE `$tableName`
            SET `profileId` = COALESCE((
                SELECT `id` FROM `profiles`
                WHERE `profiles`.`provider` = `$tableName`.`$providerColumn`
                ORDER BY `createdAt` ASC
                LIMIT 1
            ), '')
            WHERE `profileId` = ''
            """.trimIndent(),
        )
    }

    private fun profileIdExpressionForProviderBackfill(
        tableName: String,
        providerColumn: String,
        hasProfileIdColumn: Boolean,
    ): String {
        val profileLookup = """
            (
                SELECT `id` FROM `profiles`
                WHERE `profiles`.`provider` = `$tableName`.`$providerColumn`
                ORDER BY `createdAt` ASC
                LIMIT 1
            )
        """.trimIndent()
        return if (hasProfileIdColumn) {
            "COALESCE(NULLIF(`$tableName`.`profileId`, ''), $profileLookup, '')"
        } else {
            "COALESCE($profileLookup, '')"
        }
    }

    private fun SupportSQLiteDatabase.tableColumns(tableName: String): Set<String> {
        val cursor = query("PRAGMA table_info(`$tableName`)")
        return cursor.use {
            val nameIndex = it.getColumnIndex("name")
            buildSet {
                while (it.moveToNext()) {
                    add(it.getString(nameIndex))
                }
            }
        }
    }
}
