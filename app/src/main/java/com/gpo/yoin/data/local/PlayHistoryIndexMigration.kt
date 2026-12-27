package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * play_history's indexes by song, by album and by time alone, so Home, Echoes and a song change don't read the whole
 * history. v50 → v51. Only indexes are made: no row is dropped or rewritten. PlayHistoryQueryPlanTest holds the
 * queries that need them.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val PLAY_HISTORY_INDEX_FROM = INBOX_IMAGE_NAMES_FROM + 1

val MIGRATION_PLAY_HISTORY_INDEX: Migration =
    object : Migration(PLAY_HISTORY_INDEX_FROM, PLAY_HISTORY_INDEX_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_play_history_profileId_provider_songId_playedAt` " +
                    "ON `play_history` (`profileId`, `provider`, `songId`, `playedAt`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_play_history_profileId_provider_albumId_playedAt` " +
                    "ON `play_history` (`profileId`, `provider`, `albumId`, `playedAt`)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_history_playedAt` ON `play_history` (`playedAt`)")
        }
    }
