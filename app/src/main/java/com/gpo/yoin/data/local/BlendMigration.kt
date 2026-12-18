package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * YOI-137 (Yoin Blend): cross-source mixed playlists (`blends`, `blend_blocks`,
 * `blend_block_tracks`). v47 → v48, after Inbox images.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val BLEND_FROM = INBOX_IMAGE_FROM + 1

val MIGRATION_BLEND: Migration =
    object : Migration(BLEND_FROM, BLEND_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `blends` (
                    `id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    `lastRefreshedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `blend_blocks` (
                    `id` TEXT NOT NULL,
                    `blendId` TEXT NOT NULL,
                    `position` INTEGER NOT NULL,
                    `kind` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `accountKey` TEXT,
                    `localProfileId` TEXT NOT NULL,
                    `accountDisplayName` TEXT NOT NULL,
                    `sourceId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `subtitle` TEXT,
                    `artist` TEXT,
                    `album` TEXT,
                    `albumId` TEXT,
                    `artistId` TEXT,
                    `coverArt` TEXT,
                    `durationSec` INTEGER,
                    `extrasJson` TEXT,
                    `lastSyncedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`blendId`) REFERENCES `blends`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_blend_blocks_blendId_position`
                ON `blend_blocks` (`blendId`, `position`)
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `blend_block_tracks` (
                    `id` TEXT NOT NULL,
                    `blockId` TEXT NOT NULL,
                    `position` INTEGER NOT NULL,
                    `sourceTrackId` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `artist` TEXT NOT NULL,
                    `album` TEXT,
                    `albumId` TEXT,
                    `artistId` TEXT,
                    `coverArt` TEXT,
                    `durationSec` INTEGER,
                    `extrasJson` TEXT,
                    `isHidden` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`blockId`) REFERENCES `blend_blocks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_blend_block_tracks_blockId_position`
                ON `blend_block_tracks` (`blockId`, `position`)
                """.trimIndent(),
            )
        }
    }
