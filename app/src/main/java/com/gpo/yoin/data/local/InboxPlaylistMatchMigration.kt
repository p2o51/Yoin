package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * Auto-matched tracks for shared Inbox playlists: `inbox_playlist_matches`, one row per
 * (Inbox entry, profile). v43 → v44, after `inbox_playlists`.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_PLAYLIST_MATCH_FROM = INBOX_PLAYLIST_FROM + 1

val MIGRATION_INBOX_PLAYLIST_MATCH: Migration =
    object : Migration(INBOX_PLAYLIST_MATCH_FROM, INBOX_PLAYLIST_MATCH_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `inbox_playlist_matches` (
                    `entryId` TEXT NOT NULL,
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL,
                    `checkedCount` INTEGER NOT NULL,
                    `totalTracks` INTEGER NOT NULL,
                    `tracksJson` TEXT NOT NULL,
                    `completed` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`entryId`, `profileId`)
                )
                """.trimIndent(),
            )
        }
    }
