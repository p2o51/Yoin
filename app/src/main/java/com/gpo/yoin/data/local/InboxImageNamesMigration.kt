package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * YOI-97, the Fold's device test: `inbox_images.namesJson`, the names picked out of a picture's words (Gemini Nano's
 * answer, the AI service's or the rules'), kept so a look-up that failed is tried again without asking the model
 * again. v49 → v50. Nothing is dropped or rewritten: the pictures already checked keep what they found.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val INBOX_IMAGE_NAMES_FROM = INBOX_IMAGE_WORDS_FROM + 1

val MIGRATION_INBOX_IMAGE_NAMES: Migration =
    object : Migration(INBOX_IMAGE_NAMES_FROM, INBOX_IMAGE_NAMES_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `inbox_images` ADD COLUMN `namesJson` TEXT")
        }
    }
