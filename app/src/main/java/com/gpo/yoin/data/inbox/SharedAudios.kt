package com.gpo.yoin.data.inbox

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns

/**
 * An audio file behind [uri] as [InboxAudioFiles] reads it: its name, type and size from the provider, opened on
 * demand (a share, the "+" sheet's file picker). [fallbackType] is the type the share said when the provider won't.
 */
fun sharedAudioOf(resolver: ContentResolver, uri: Uri, fallbackType: String? = null): InboxAudioFiles.SharedAudio {
    var name: String? = null
    var size: Long? = null
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(cursor::getString)
                size = cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
            }
        }
    }
    return InboxAudioFiles.SharedAudio(
        name = name ?: uri.lastPathSegment,
        mimeType = runCatching { resolver.getType(uri) }.getOrNull() ?: fallbackType,
        sizeBytes = size,
        open = { resolver.openInputStream(uri) },
    )
}
