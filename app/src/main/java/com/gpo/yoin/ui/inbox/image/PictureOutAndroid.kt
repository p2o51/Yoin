package com.gpo.yoin.ui.inbox.image

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.ui.nowplaying.saveToGallery
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * An Inbox picture on its way out of the app: saved, it is byte for byte what the Inbox keeps; what another app is handed
 * says nothing of where it was taken ([PictureLocation]).
 */
internal object PictureOut {
    /** [file] into the system's gallery (Pictures/Yoin). False when it couldn't be. */
    suspend fun save(context: Context, file: File, mimeType: String?): Boolean {
        val type = typeOf(mimeType)
        return saveToGallery(context, nameOf(type), type) { out ->
            file.inputStream().use { it.copyTo(out) }
            true
        }
    }

    /** The system's share sheet for [file], [entryId]'s picture. Null when it couldn't be handed out. */
    suspend fun shareIntent(context: Context, entryId: String, file: File): Intent? {
        val handed = handOut(context, entryId, file) ?: return null
        return Intent.createChooser(sendIntent(handed.uri, handed.type), null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** A picture as another app may read it. */
    class Handed(val uri: Uri, val type: String)

    suspend fun handOut(context: Context, entryId: String, file: File): Handed? = withContext(Dispatchers.IO) {
        copy(File(context.cacheDir, InboxImages.SHARED_DIR), entryId, file)?.let {
            Handed(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it), typeOfName(it.name))
        }
    }

    /**
     * A copy of [file] of its own in [shared], for this one share: an app that was handed another picture, or this one
     * before, reads that one still. [InboxImages.sweep] takes it away again.
     */
    internal fun copy(shared: File, entryId: String, file: File): File? {
        val own = File(shared, "$entryId/${UUID.randomUUID()}")
        val copied = runCatching {
            val bytes = file.readBytes()
            val plain = PictureLocation.removed(bytes)
            // Not one Yoin can take apart: painted anew then.
            val (type, content) = if (plain != null) typeOf(bytes) to plain else "image/jpeg" to repainted(bytes)
            check(own.mkdirs())
            File(own, nameOf(type)).apply { writeBytes(content) }
        }.getOrNull()
        if (copied == null) own.deleteRecursively()
        return copied
    }

    private fun repainted(bytes: ByteArray): ByteArray {
        val picture = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        return ByteArrayOutputStream().also { check(picture.compress(Bitmap.CompressFormat.JPEG, 95, it)) }.toByteArray()
    }

    /** The share of [uri] ([type]): the read permission travels with it. */
    fun sendIntent(uri: Uri, type: String): Intent = Intent(Intent.ACTION_SEND)
        .setType(type)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(null, uri) }

    private fun nameOf(type: String): String = "Yoin-${LocalDateTime.now().format(NameFormat)}.${extensionOf(type)}"

    private fun typeOf(mimeType: String?): String = mimeType?.takeIf { it.startsWith("image/") } ?: "image/jpeg"

    /** What the picture is, whatever it was called. */
    private fun typeOf(bytes: ByteArray): String = when (bytes.first()) {
        0x89.toByte() -> "image/png"
        'R'.code.toByte() -> "image/webp"
        else -> "image/jpeg"
    }

    private fun typeOfName(name: String): String = when (name.substringAfterLast('.')) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }

    private fun extensionOf(type: String): String = when (type) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }

    private val NameFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
}
