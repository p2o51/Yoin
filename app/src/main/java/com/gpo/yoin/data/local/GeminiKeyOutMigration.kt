package com.gpo.yoin.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * v45 → v46: the Gemini key leaves Room. `gemini_config.apiKey` sat in `yoin-database`, which Auto Backup
 * and device transfer copy (res/xml/data_extraction_rules.xml; on Android 11 and older every file but
 * noBackupFilesDir), while every other AI key already lived in AiProviderStore's no-backup file.
 */

/** The schema version this step starts from; the step ends at the next. */
internal const val GEMINI_KEY_OUT_FROM = INBOX_ORIGINAL_FROM + 1

/**
 * Hands the key `gemini_config` holds (if any) to [keepKey] once, then rebuilds the table without the
 * column; the target language and the row stay (cloud sync reads only the language). [keepKey] runs
 * inside the migration: it must not log or print the key.
 */
fun geminiKeyOutMigration(keepKey: (String) -> Unit): Migration =
    object : Migration(GEMINI_KEY_OUT_FROM, GEMINI_KEY_OUT_FROM + 1) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.query("SELECT `apiKey` FROM `gemini_config` WHERE `id` = 1").use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    cursor.getString(0).takeIf { it.isNotBlank() }?.let(keepKey)
                }
            }
            db.execSQL(
                """
                CREATE TABLE `gemini_config_new` (
                    `id` INTEGER NOT NULL,
                    `targetLanguage` TEXT NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO `gemini_config_new` (`id`, `targetLanguage`)
                SELECT `id`, `targetLanguage` FROM `gemini_config`
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE `gemini_config`")
            db.execSQL("ALTER TABLE `gemini_config_new` RENAME TO `gemini_config`")
        }
    }

/**
 * Where [geminiKeyOutMigration] puts the key it moves: into [this] store, unless a key is already
 * there (one typed since, which is the user's latest).
 */
fun AiProviderStore.adoptMovedGeminiKey(key: String) =
    update { prefs -> if (prefs.geminiKey.isEmpty()) prefs.copy(geminiKey = key) else prefs }
