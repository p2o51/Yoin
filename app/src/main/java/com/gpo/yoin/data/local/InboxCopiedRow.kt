package com.gpo.yoin.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * What the listener copied in another app and brought back to an Inbox entry's pictures (YOI-226), kept with the entry:
 * a [TEXT] as it was copied and how its lines were read, so it can be split again; or a [LINK] to an album, an artist, a
 * playlist or a page Yoin doesn't know. [contentJson] is the one or the other
 * ([com.gpo.yoin.data.inbox.image.CopiedText], [com.gpo.yoin.data.inbox.image.CopiedLink]). The songs of a text are on the
 * pictures' own list ([InboxImageRow.songsJson]) and name this row ([com.gpo.yoin.data.inbox.image.ImageSong.from]).
 * Local to this device, like the rest of the Inbox; goes with the entry's pictures.
 */
@Entity(tableName = "inbox_copied", indices = [Index("entryId", "at", "position")])
data class InboxCopiedRow(
    @PrimaryKey val id: String,
    val entryId: String,
    val kind: String,
    /** When it was brought back; [position]: which one of those that came together. */
    val at: Long,
    val position: Int,
    val contentJson: String,
) {
    companion object {
        const val TEXT = "text"
        const val LINK = "link"
    }
}
