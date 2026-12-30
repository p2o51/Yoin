package com.gpo.yoin.data.local

import androidx.room.Entity
import androidx.room.Fts4

/**
 * The words read off an Inbox entry's pictures, as the Inbox's search finds them (YOI-97): one row per entry whose
 * pictures' text was read, [words] that text (every picture's, in their order: YOI-226) cut into words by `:shared`'s
 * `InboxWords.document` (folded; each Chinese, Japanese or Korean
 * character a word of its own, so a word inside a sentence is found). A full-text index (FTS4, SQLite's simple
 * tokenizer), asked with `InboxWords.ftsMatch`; [entryId] says whose words they are and isn't indexed.
 *
 * Kept in step with `inbox_images.text` by [InboxDao]'s writes. Local to this device, like the rest of the Inbox.
 */
@Fts4(notIndexed = ["entryId"])
@Entity(tableName = "inbox_image_words")
data class InboxImageWordsRow(
    val entryId: String,
    val words: String,
)
