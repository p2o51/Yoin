package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * YOI-226, several pictures in one Inbox entry: `inbox_images` had the entry's id for its key, so an entry had one
 * picture; now a picture has an `id` of its own, a `position` among its entry's and a `takenOutAt`. v51 → v52. SQLite
 * can't change a key in place, so the table is made anew and every row copied as it was: each picture there is the only
 * one of its entry and goes by the entry's id. What was read and found (JSON) is copied, not looked at.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_PICTURES_FROM = PLAY_HISTORY_INDEX_FROM + 1

private const val KEPT =
    "`entryId`, `filePath`, `mimeType`, `width`, `height`, `sizeBytes`, `contentHash`, `screenshot`, `appName`, `textState`, " +
        "`text`, `linesJson`, `readAt`, `songsState`, `songsJson`, `checkedAt`, `namesBy`, `namesJson`"

val MIGRATION_INBOX_PICTURES: Migration =
    object : Migration(INBOX_PICTURES_FROM, INBOX_PICTURES_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `inbox_images_new` (`entryId` TEXT NOT NULL, `filePath` TEXT NOT NULL, " +
                    "`mimeType` TEXT, `width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `sizeBytes` INTEGER NOT NULL, " +
                    "`contentHash` TEXT NOT NULL, `screenshot` INTEGER NOT NULL, `appName` TEXT, `textState` TEXT NOT NULL, " +
                    "`text` TEXT, `linesJson` TEXT, `readAt` INTEGER, `songsState` TEXT NOT NULL, `songsJson` TEXT, " +
                    "`checkedAt` INTEGER, `namesBy` TEXT, `namesJson` TEXT, `id` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                    "`takenOutAt` INTEGER, PRIMARY KEY(`id`))",
            )
            db.execSQL("INSERT INTO `inbox_images_new` ($KEPT, `id`, `position`) SELECT $KEPT, `entryId`, 0 FROM `inbox_images`")
            db.execSQL("DROP TABLE `inbox_images`")
            db.execSQL("ALTER TABLE `inbox_images_new` RENAME TO `inbox_images`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_inbox_images_entryId_position` ON `inbox_images` (`entryId`, `position`)")
        }
    }
