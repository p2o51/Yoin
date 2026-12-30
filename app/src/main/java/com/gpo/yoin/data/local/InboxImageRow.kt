package com.gpo.yoin.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A screenshot or photo kept in the Inbox (YOI-97, the Inbox as a junk drawer): one row per picture of an image entry
 * (`inbox_entries.kind = 'image'`), which may have several (YOI-226), in the order of [position]. The picture itself is a copy in the app's own Inbox folder ([filePath]); the
 * text read off it on the device ([text], [linesJson]) and the songs that text named and Yoin found
 * ([songsJson]) are kept here so neither is worked out twice.
 *
 * Local to this device, like the rest of the Inbox: nothing in cloud sync or backup export reads this table.
 */
@Entity(
    tableName = "inbox_images",
    indices = [Index(value = ["entryId", "position"], name = "index_inbox_images_entryId_position")],
)
data class InboxImageRow(
    val entryId: String,
    /** The copy in the app's Inbox image folder (absolute path). */
    val filePath: String,
    val mimeType: String?,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    /** SHA-256 of the copy's bytes: the same picture shared twice is one entry, and once in it. */
    val contentHash: String,
    /** Looks like a screenshot (its name, its shape) rather than a photo. */
    val screenshot: Boolean,
    /** The app it was shared from, as it names itself ("微博"); null when picked or not known. */
    val appName: String?,
    /**
     * [TEXT_PENDING], [TEXT_READ], [TEXT_NONE] (read, nothing there), [TEXT_WAITING] (no text recognizer on the device
     * yet: Play services is still fetching them; read once one is), [TEXT_FAILED], or [TEXT_CLEARED] (清除识别结果:
     * the listener took what was read away; read again only when asked).
     */
    val textState: String,
    /** What was read, line by line in reading order; null until read. */
    val text: String?,
    /** The lines with where they sit and how tall their letters are, as JSON ([com.gpo.yoin.data.inbox.image.OcrLine]). */
    val linesJson: String?,
    val readAt: Long?,
    /**
     * [SONGS_PENDING] until the names in [text] have been looked for, then [SONGS_CHECKED]; [SONGS_UNREACHED] when
     * they were picked out but no account could be asked (offline, signed out, none at all, too slow): the names show
     * ([songsJson], [com.gpo.yoin.data.inbox.image.ImageSong.UNLOOKED]) and are looked for again later.
     */
    val songsState: String,
    /** Every name looked for and what was found for it, as JSON ([com.gpo.yoin.data.inbox.image.ImageSong]). */
    val songsJson: String?,
    val checkedAt: Long?,
    /**
     * Who picked the names out of [text] ([com.gpo.yoin.data.inbox.image.NamesBy]: "device", "cloud" when the text
     * went to the AI service set up in Settings, "rules"); null until checked.
     */
    val namesBy: String? = null,
    /**
     * The names picked out of [text] ([com.gpo.yoin.data.inbox.image.ImageName], JSON) by [namesBy]: kept so they are
     * looked for again without asking a model again. Null until picked out, and again once the text is read anew.
     */
    val namesJson: String? = null,
    /** The picture's own id. One kept before an entry could have several goes by its entry's. */
    @PrimaryKey val id: String = entryId,
    /** Its place among the entry's pictures, as they were shared. Gaps mean nothing. */
    val position: Int = 0,
    /** Taken out of the entry then: it shows nowhere, and its row and copy wait for the Undo to be over. */
    val takenOutAt: Long? = null,
) {
    companion object {
        const val TEXT_PENDING = "pending"
        const val TEXT_READ = "read"
        const val TEXT_NONE = "none"
        const val TEXT_WAITING = "waiting"
        const val TEXT_FAILED = "failed"
        const val TEXT_CLEARED = "cleared"

        const val SONGS_PENDING = "pending"
        const val SONGS_CHECKED = "checked"
        const val SONGS_UNREACHED = "unreached"
    }
}
