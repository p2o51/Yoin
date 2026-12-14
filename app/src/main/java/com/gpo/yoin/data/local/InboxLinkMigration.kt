package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * Share to Yoin saves to the Inbox (YOI-46): `inbox_entries.linkUrl`, the shared link an entry came from, so the
 * same link shared again is the same entry and a link not read yet can be read later. v41 → v42, after the
 * Inbox's own tables; a later step renumbers by moving [INBOX_LINK_FROM].
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_LINK_FROM = INBOX_FROM + 1

val MIGRATION_INBOX_LINK: Migration =
    object : Migration(INBOX_LINK_FROM, INBOX_LINK_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `inbox_entries` ADD COLUMN `linkUrl` TEXT")
        }
    }
