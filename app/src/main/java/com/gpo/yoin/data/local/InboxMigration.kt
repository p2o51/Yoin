package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * The Inbox's tables (inbox_entries, inbox_matches), on their own so the version is one constant: v40 → v41,
 * after 回响's library_album_dates (v39 → v40). A later step renumbers by moving [INBOX_FROM].
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_FROM = LIBRARY_ALBUM_DATES_FROM + 1

val MIGRATION_INBOX: Migration =
    object : Migration(INBOX_FROM, INBOX_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `inbox_entries` (
                    `id` TEXT NOT NULL,
                    `kind` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `artist` TEXT NOT NULL,
                    `album` TEXT,
                    `artworkUrl` TEXT,
                    `coverKey` TEXT,
                    `coverProfileId` TEXT,
                    `isrc` TEXT,
                    `upc` TEXT,
                    `durationSec` INTEGER,
                    `origin` TEXT NOT NULL,
                    `originService` TEXT,
                    `originProvider` TEXT,
                    `originId` TEXT,
                    `dedupeKey` TEXT NOT NULL,
                    `state` TEXT NOT NULL,
                    `addedAt` INTEGER NOT NULL,
                    `listedAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_inbox_entries_dedupeKey` ON `inbox_entries` (`dedupeKey`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_inbox_entries_state_listedAt` ON `inbox_entries` (`state`, `listedAt`)",
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `inbox_matches` (
                    `entryId` TEXT NOT NULL,
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `state` TEXT NOT NULL,
                    `mediaId` TEXT,
                    `title` TEXT,
                    `detail` TEXT,
                    `year` INTEGER,
                    `trackCount` INTEGER,
                    `inLibrary` INTEGER NOT NULL,
                    `checkedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`entryId`, `profileId`)
                )
                """.trimIndent(),
            )
        }
    }
