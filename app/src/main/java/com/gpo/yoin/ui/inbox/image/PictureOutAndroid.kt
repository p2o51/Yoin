package com.gpo.yoin.ui.inbox.image

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.gpo.yoin.ui.nowplaying.saveToGallery
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** An Inbox picture on its way out of the app, always byte for byte as the Inbox keeps it. */
internal object PictureOut {
    /** [file] into the system's gallery (Pictures/Yoin). False when it couldn't be. */
    suspend fun save(context: Context, file: File, mimeType: String?): Boolean {
        val type = typeOf(mimeType)
        val name = "Yoin-${LocalDateTime.now().format(NameFormat)}.${extensionOf(type)}"
        return saveToGallery(context, name, type) { out ->
            file.inputStream().use { it.copyTo(out) }
            true
        }
    }

    /** The system's share sheet for [file]. Null when it couldn't be handed out. */
    fun shareIntent(context: Context, file: File, mimeType: String?): Intent? {
        val type = typeOf(mimeType)
        val uri = handOut(context, file, type, "yoin-picture") ?: return null
        return Intent.createChooser(sendIntent(uri, type), null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** [file] called [name], as another app may read it. */
    fun handOut(context: Context, file: File, type: String, name: String): Uri? =
        copy(context, file, type, name)?.let { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) }

    /** A copy of [file] in the shared cache folder: what the FileProvider hands out. */
    fun copy(context: Context, file: File, type: String, name: String): File? {
        val shared = File(context.cacheDir, SHARED_DIR).apply { mkdirs() }
        val copy = File(shared, "$name.${extensionOf(type)}")
        return copy.takeIf { runCatching { file.copyTo(copy, overwrite = true) }.isSuccess }
    }

    /** The share of [uri] ([type]): the read permission travels with it. */
    fun sendIntent(uri: Uri, type: String): Intent = Intent(Intent.ACTION_SEND)
        .setType(type)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(null, uri) }

    fun typeOf(mimeType: String?): String = mimeType?.takeIf { it.startsWith("image/") } ?: "image/jpeg"

    private fun extensionOf(type: String): String = when (type) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }

    private const val SHARED_DIR = "shared"
    private val NameFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
}
