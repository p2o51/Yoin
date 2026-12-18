package com.gpo.yoin.ui.inbox.image

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/**
 * 用 Google Lens 看 (YOI-97): an Inbox picture handed to Google Lens the one public way there is, a share
 * ([Intent.ACTION_SEND] with a content URI it may read). There is no public Lens or Circle to Search API: the
 * picture goes to Lens's own app when installed, else to the Google app's Lens, else to the share sheet so the
 * listener picks. Nothing goes anywhere until they tap.
 */
object GoogleLens {
    const val LENS_PACKAGE = "com.google.ar.lens"
    const val GOOGLE_APP_PACKAGE = "com.google.android.googlequicksearchbox"

    /** The packages tried, in order. */
    val PREFERRED = listOf(LENS_PACKAGE, GOOGLE_APP_PACKAGE)

    /** The share of [uri] ([mimeType]) as Lens takes it: the read permission travels with it. */
    fun sendIntent(uri: Uri, mimeType: String): Intent = Intent(Intent.ACTION_SEND)
        .setType(mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(null, uri) }

    /**
     * The activity to send [intent] to: Lens's own app first, then the Google app (its Lens activity when it has
     * more than one that takes an image); null when neither is there (the share sheet then).
     */
    fun resolve(packageManager: PackageManager, intent: Intent): ComponentName? {
        val takers = runCatching { packageManager.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
        for (pkg in PREFERRED) {
            val mine = takers.filter { it.activityInfo?.packageName == pkg }
            val pick = mine.firstOrNull { it.activityInfo.name.lowercase(Locale.ROOT).contains("lens") } ?: mine.firstOrNull()
            if (pick != null) return ComponentName(pkg, pick.activityInfo.name)
        }
        return null
    }

    /**
     * The intent that shows [file] to Lens: a copy in the shared cache folder (what the FileProvider hands out), sent
     * to [resolve]'s pick, else the share sheet titled [chooserTitle]. Null when the copy couldn't be made.
     */
    fun intentFor(context: Context, file: File, mimeType: String?, chooserTitle: CharSequence): Intent? {
        val shared = File(context.cacheDir, SHARED_DIR).apply { mkdirs() }
        val type = mimeType?.takeIf { it.startsWith("image/") } ?: "image/jpeg"
        val copy = File(shared, "lens.${extensionOf(type)}")
        val copied = runCatching { file.copyTo(copy, overwrite = true) }.isSuccess
        if (!copied) return null
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
        val send = sendIntent(uri, type)
        val target = resolve(context.packageManager, send)
        return if (target != null) {
            send.setComponent(target)
        } else {
            Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun extensionOf(type: String): String = when (type) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }

    private const val SHARED_DIR = "shared"
}
