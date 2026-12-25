package com.gpo.yoin.ui.inbox

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.sharedImageOf

/** What the add panel needs of the phone itself: what it is allowed, and what is on the clipboard. */
internal class InboxPhone(
    val micGranted: () -> Boolean,
    val cameraGranted: () -> Boolean,
    val askForMic: () -> Unit,
    val openSettings: () -> Unit,
    val clipboardPicture: () -> InboxImages.SharedImage?,
    val clipboardText: () -> String?,
)

@Composable
internal fun rememberInboxPhone(onMic: (granted: Boolean, canAskAgain: Boolean) -> Unit): InboxPhone {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val askForMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // After a refusal Android still offers to ask while it would show a rationale; not after "don't ask again".
        val canAskAgain = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECORD_AUDIO) } ?: true
        onMic(granted, canAskAgain)
    }
    fun allowed(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return InboxPhone(
        micGranted = { allowed(Manifest.permission.RECORD_AUDIO) },
        cameraGranted = { allowed(Manifest.permission.CAMERA) },
        askForMic = { askForMic.launch(Manifest.permission.RECORD_AUDIO) },
        openSettings = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        },
        clipboardPicture = { readClipboardImage(context)?.let { sharedImageOf(context.contentResolver, it) } },
        clipboardText = { readClipboardText(context) },
    )
}

/**
 * The picture on the clipboard (a copied screenshot), read now (on 粘贴's tap, never ahead of it: Android 13+ shows
 * its "pasted from your clipboard" note); null when it holds none.
 */
private fun readClipboardImage(context: Context): Uri? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return runCatching {
        val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
        val description = clip.description
        val uri = clip.getItemAt(0).uri ?: return null
        val type = description.takeIf { it.mimeTypeCount > 0 }?.getMimeType(0) ?: context.contentResolver.getType(uri)
        uri.takeIf { type?.startsWith("image/") == true }
    }.getOrNull()
}

/** The clipboard's text, read now (on 粘贴's tap, never ahead of it); null when it holds none or can't be read. */
internal fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return runCatching {
        clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()?.takeIf(String::isNotBlank)
}
