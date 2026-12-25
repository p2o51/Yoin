@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.sharedImageOf
import com.gpo.yoin.data.inbox.sharedAudioOf

/**
 * What stands behind the "+" panel's keys: [takePhoto] the viewfinder in the panel itself, once Android lets Yoin use the
 * camera (null on a device with none); [pickImages] the photo picker and [pickAudio] the file picker for audio, neither
 * of which needs a permission of Yoin's.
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
    val activity = LocalActivity.current
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // After a refusal Android still offers to ask while it would show a rationale; not after "don't ask again".
        val canAskAgain = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } ?: true
        viewModel.openCamera(
            when {
                granted -> InboxCameraAccess.Granted
                canAskAgain -> InboxCameraAccess.Denied
                else -> InboxCameraAccess.DeniedForGood
            },
        )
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
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        viewModel.openCamera(InboxCameraAccess.Granted)
                    } else {
                        camera.launch(Manifest.permission.CAMERA)
                    }
                }
            },
            pickImages = {
                runCatching { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            },
            pickAudio = { runCatching { audio.launch(arrayOf("audio/*")) } },
        )
    }
}
