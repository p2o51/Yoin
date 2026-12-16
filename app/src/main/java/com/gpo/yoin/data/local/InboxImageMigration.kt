package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * YOI-97, the Inbox as a junk drawer: screenshots and photos kept in it, `inbox_images`, one row per image entry,
 * holding the copy's place, the text read off it on the device and the songs found from that text. v46 → v47,
 * after the Gemini key left Room.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_IMAGE_FROM = GEMINI_KEY_OUT_FROM + 1

val MIGRATION_INBOX_IMAGE: Migration =
    object : Migration(INBOX_IMAGE_FROM, INBOX_IMAGE_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `inbox_images` (
                    `entryId` TEXT NOT NULL,
                    `filePath` TEXT NOT NULL,
                    `mimeType` TEXT,
                    `width` INTEGER NOT NULL,
                    `height` INTEGER NOT NULL,
                    `sizeBytes` INTEGER NOT NULL,
                    `contentHash` TEXT NOT NULL,
                    `screenshot` INTEGER NOT NULL,
                    `appName` TEXT,
                    `textState` TEXT NOT NULL,
                    `text` TEXT,
                    `linesJson` TEXT,
                    `readAt` INTEGER,
                    `songsState` TEXT NOT NULL,
                    `songsJson` TEXT,
                    `checkedAt` INTEGER,
                    `namesBy` TEXT,
                    PRIMARY KEY(`entryId`)
                )
                """.trimIndent(),
            )
        }
    }
