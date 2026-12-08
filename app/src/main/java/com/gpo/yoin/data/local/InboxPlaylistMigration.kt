package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * Shared NetEase / QQ Music playlists in the Inbox (YOI-63): `inbox_playlists`, the songs of a playlist (or NetEase
 * radio program) kept from its link, one row per Inbox entry. v42 → v43, after the shared link column; a later step
 * renumbers by moving [INBOX_PLAYLIST_FROM].
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_PLAYLIST_FROM = INBOX_LINK_FROM + 1

val MIGRATION_INBOX_PLAYLIST: Migration =
    object : Migration(INBOX_PLAYLIST_FROM, INBOX_PLAYLIST_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `inbox_playlists` (
                    `entryId` TEXT NOT NULL,
                    `service` TEXT NOT NULL,
                    `owner` TEXT,
                    `description` TEXT,
                    `episode` INTEGER NOT NULL,
                    `totalTracks` INTEGER NOT NULL,
                    `tracksJson` TEXT NOT NULL,
                    `readAt` INTEGER NOT NULL,
                    PRIMARY KEY(`entryId`)
                )
                """.trimIndent(),
            )
        }
    }
