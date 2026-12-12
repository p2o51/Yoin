package com.gpo.yoin.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * The audio an Inbox entry carries itself (Inbox phase 2, the "temporary source"): a friend's Navidrome public share
 * ([TYPE_NAVIDROME_SHARE], played from the share's own streams) or an audio file shared in from another app
 * ([TYPE_FILE], copied into the app's Inbox folder). One row per [InboxEntryRow] that has one. Local to this device
 * only, like the rest of the Inbox; never a library, never synced.
 *
 * No foreign key: the row follows its entry by id, and goes (with a file's copy) once the entry leaves the list.
 */
@Entity(tableName = "inbox_originals")
data class InboxOriginalRow(
    @PrimaryKey val entryId: String,
    /** [TYPE_NAVIDROME_SHARE] or [TYPE_FILE]. */
    val type: String,
    /** A share's page (`<base>/share/<id>`); null for a file. */
    val pageUrl: String?,
    /** [com.gpo.yoin.data.inbox.InboxOriginalTrack] list as JSON, in play order. */
    val tracksJson: String,
    /** A share's cover, or a file's embedded cover saved beside it (a file: URI). */
    val coverUrl: String?,
    /** The share's owner allows downloading it. */
    val downloadable: Boolean,
    /** A file's extension, lower case ("flac"); null for a share. */
    val format: String?,
    /** The app a file was shared from, as it names itself ("微信"); null when unknown. */
    val appName: String?,
    /** A file's copy in the app's Inbox folder (absolute path); null for a share. */
    val filePath: String?,
    val sizeBytes: Long?,
    /** When the share last answered "not found" or "expired"; null while it plays. */
    val expiredAt: Long?,
    val readAt: Long,
) {
    companion object {
        const val TYPE_NAVIDROME_SHARE = "navidrome_share"
        const val TYPE_FILE = "file"
    }
}
