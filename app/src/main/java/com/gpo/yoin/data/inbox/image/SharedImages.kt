package com.gpo.yoin.data.inbox.image

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns

/**
 * A picture behind [uri] as [InboxImages] reads it: its name, type and size from the provider, opened on demand
 * (a share, the photo picker, the clipboard). [fallbackType] is the type the share said when the provider won't.
 */
fun sharedImageOf(resolver: ContentResolver, uri: Uri, fallbackType: String? = null): InboxImages.SharedImage {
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
    return InboxImages.SharedImage(
        name = name ?: uri.lastPathSegment,
        mimeType = runCatching { resolver.getType(uri) }.getOrNull() ?: fallbackType,
        sizeBytes = size,
        uri = uri,
        open = { resolver.openInputStream(uri) },
    )
}
