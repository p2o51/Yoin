package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * Inbox phase 2: the audio an entry carries itself (a Navidrome public share, a shared audio file),
 * `inbox_originals`, one row per Inbox entry that has one. v44 → v45, after `inbox_playlist_matches`.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_ORIGINAL_FROM = INBOX_PLAYLIST_MATCH_FROM + 1

val MIGRATION_INBOX_ORIGINAL: Migration =
    object : Migration(INBOX_ORIGINAL_FROM, INBOX_ORIGINAL_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `inbox_originals` (
                    `entryId` TEXT NOT NULL,
                    `type` TEXT NOT NULL,
                    `pageUrl` TEXT,
                    `tracksJson` TEXT NOT NULL,
                    `coverUrl` TEXT,
                    `downloadable` INTEGER NOT NULL,
                    `format` TEXT,
                    `appName` TEXT,
                    `filePath` TEXT,
                    `sizeBytes` INTEGER,
                    `expiredAt` INTEGER,
                    `readAt` INTEGER NOT NULL,
                    PRIMARY KEY(`entryId`)
                )
                """.trimIndent(),
            )
        }
    }
