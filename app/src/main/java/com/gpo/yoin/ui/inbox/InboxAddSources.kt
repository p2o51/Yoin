@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.sharedImageOf
import com.gpo.yoin.data.inbox.sharedAudioOf
import java.io.File
import java.util.UUID

/**
 * The system pickers behind the "+" sheet's sources (YOI-146), none needing a permission of Yoin's: [takePhoto] the
 * camera app (null on a device with no camera), [pickImages] the photo picker, [pickAudio] the file picker for audio.
 */
@Immutable
internal class InboxAddSources(
    val takePhoto: (() -> Unit)?,
    val pickImages: () -> Unit,
    val pickAudio: () -> Unit,
)

@Composable
internal fun rememberInboxAddSources(viewModel: InboxViewModel): InboxAddSources {
    val context = LocalContext.current
    // Where the camera app is writing (kept across the camera's own recreation of Yoin).
    var photoPath by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = photoPath?.let(::File)
        photoPath = null
        if (taken && file != null && file.length() > 0) {
            viewModel.takePictures(listOf(cameraImage(file)), InboxOrigin.Camera)
        }
    }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(InboxImages.MAX_PER_SHARE)) { uris ->
        viewModel.takePictures(uris.map { sharedImageOf(context.contentResolver, it) }, InboxOrigin.Picked)
    }
    val audio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.keepAudioFile(sharedAudioOf(context.contentResolver, uri))
    }
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    return remember(viewModel, hasCamera) {
        InboxAddSources(
            takePhoto = if (!hasCamera) {
                null
            } else {
                {
                    val file = newPhotoFile(context)
                    photoPath = file.absolutePath
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    runCatching { camera.launch(uri) }.onFailure { photoPath = null }
                }
            },
            pickImages = {
                runCatching { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            },
            pickAudio = { runCatching { audio.launch(arrayOf("audio/*")) } },
        )
    }
}

/** A fresh file for the camera app to write, the last photo's (already copied in) cleared away. */
private fun newPhotoFile(context: Context): File {
    val dir = File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    return File(dir, "${UUID.randomUUID()}.jpg")
}

/** The photo the camera app wrote, as the Inbox's pictures read one. */
private fun cameraImage(file: File) = InboxImages.SharedImage(
    name = file.name,
    mimeType = "image/jpeg",
    sizeBytes = file.length(),
    open = { file.inputStream() },
)

/** cacheDir/[CAMERA_DIR]: res/xml/file_paths.xml's "camera" path. */
private const val CAMERA_DIR = "inbox-camera"
