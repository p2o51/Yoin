package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.gpo.yoin.shared.inbox.InboxWords

/*
 * YOI-97, searching the Inbox by the words in its pictures: `inbox_image_words`, a full-text index (FTS4) of the text
 * read off each picture. v48 → v49, after Blend. Nothing is dropped or rewritten: the index is made, then filled from
 * the pictures already read.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_IMAGE_WORDS_FROM = BLEND_FROM + 1

val MIGRATION_INBOX_IMAGE_WORDS: Migration =
    object : Migration(INBOX_IMAGE_WORDS_FROM, INBOX_IMAGE_WORDS_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `inbox_image_words` USING FTS4(" +
                    "`entryId` TEXT NOT NULL, `words` TEXT NOT NULL, notindexed=`entryId`)",
            )
            // The pictures read before there was an index: their words go in now.
            val read = ArrayList<Pair<String, String>>()
            db.query("SELECT entryId, text FROM inbox_images WHERE text IS NOT NULL AND text != ''").use { rows ->
                while (rows.moveToNext()) read += rows.getString(0) to rows.getString(1)
            }
            read.forEach { (entryId, text) ->
                db.execSQL(
                    "INSERT INTO `inbox_image_words` (entryId, words) VALUES (?, ?)",
                    arrayOf<Any?>(entryId, InboxWords.document(text)),
                )
            }
        }
    }
