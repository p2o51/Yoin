package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * 回响 / Echoes' release-date table (library_album_dates), on its own so its version is one constant: v39 → v40,
 * after PR #389's album links (v38 → v39). A later step renumbers by moving [LIBRARY_ALBUM_DATES_FROM].
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val LIBRARY_ALBUM_DATES_FROM = 39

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
