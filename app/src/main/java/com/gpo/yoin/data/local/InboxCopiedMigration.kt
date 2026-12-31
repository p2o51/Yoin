package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * YOI-226, what was copied in another app comes back to a picture as what it is: `inbox_copied` ([InboxCopiedRow]), the
 * copied texts and links kept with their entry. v52 → v53, a new table; nothing there changes.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_COPIED_FROM = INBOX_PICTURES_FROM + 1

val MIGRATION_INBOX_COPIED: Migration =
    object : Migration(INBOX_COPIED_FROM, INBOX_COPIED_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `inbox_copied` (`id` TEXT NOT NULL, `entryId` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                    "`at` INTEGER NOT NULL, `position` INTEGER NOT NULL, `contentJson` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_inbox_copied_entryId_at_position` ON `inbox_copied` (`entryId`, `at`, `position`)")
        }
    }
