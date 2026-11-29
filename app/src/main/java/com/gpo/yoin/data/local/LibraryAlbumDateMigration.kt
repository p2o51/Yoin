package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * 回响 / Echoes' release-date table (library_album_dates), on its own so its version is two numbers in one place:
 * PR #389 (album links) also adds a v39 on main. Whichever lands second renumbers its step to 39 → 40
 * ([LIBRARY_ALBUM_DATES_FROM] here, YoinDatabase's version, and the 39.json export renamed to 40.json).
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val LIBRARY_ALBUM_DATES_FROM = 38

val MIGRATION_LIBRARY_ALBUM_DATES: Migration =
    object : Migration(LIBRARY_ALBUM_DATES_FROM, LIBRARY_ALBUM_DATES_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `library_album_dates` (
                    `profileId` TEXT NOT NULL,
                    `provider` TEXT NOT NULL DEFAULT 'subsonic',
                    `albumId` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `artist` TEXT NOT NULL,
                    `coverKey` TEXT,
                    `year` INTEGER NOT NULL,
                    `month` INTEGER,
                    `day` INTEGER,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`profileId`, `provider`, `albumId`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_library_album_dates_month_day` ON `library_album_dates` (`month`, `day`)",
            )
        }
    }
