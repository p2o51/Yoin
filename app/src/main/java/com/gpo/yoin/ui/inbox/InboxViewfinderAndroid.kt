@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import com.gpo.yoin.ui.addpanel.AddSprings
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.gpo.yoin.data.inbox.image.InboxImages
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.data.inbox.image.InboxPictureCodes
import com.gpo.yoin.shared.tidecode.TideGray
import com.gpo.yoin.shared.tidecode.TideScanner
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

/*
 * The "+" panel's viewfinder (Inbox v3): CameraX in the page itself, its frames read on the device for an album's
 * barcode, a QR code with a music link, or a Yoin tide code. Nothing leaves the phone from here; a frame is gone once it
 * is read. What the viewfinder shows is what the photo is (one view port for all three).
 */

/** [code] and where it is: its corners from its own upper left clockwise, 0..1 across the viewfinder. */
internal class InboxSighting(val code: InboxPictureCode, val corners: List<Offset>)

/** What the viewfinder and the stage around it share. */
@Stable
internal class InboxViewfinderState {
    /** What it rests on now; null when it has seen nothing for a moment. */
    var sighting by mutableStateOf<InboxSighting?>(null)

    /** The frame the shutter was pressed on, shown until the photo itself is there. */
    var held by mutableStateOf<ImageBitmap?>(null)

    /** The shutter was pressed; the photo is being written. */
    var taking by mutableStateOf(false)
        internal set

    /** Takes the photo; null until the camera runs. */
    internal var capture: (() -> Unit)? by mutableStateOf(null)

    @Volatile
    internal var holdNext = false

    fun take() {
        val capture = capture ?: return
        if (taking) return
        taking = true
        holdNext = true
        capture()
    }
}

/** A photo just taken: the picture as the Inbox reads one, its file to show, and how to throw it away. */
internal class InboxPhoto(val image: InboxImages.SharedImage, val file: File) {
    fun discard() {
        file.delete()
    }
}

/** What shows the camera in the panel's stage; a render or a test puts a still one in its place. */
internal fun interface InboxFinder {
    @Composable
    fun Show(state: InboxViewfinderState, aspect: Float, modifier: Modifier, onPhoto: (InboxPhoto?) -> Unit, onUnavailable: () -> Unit)

    companion object {
        val Camera = InboxFinder { state, aspect, modifier, onPhoto, onUnavailable -> Viewfinder(state, aspect, modifier, onPhoto, onUnavailable) }
    }
}

@Composable
private fun Viewfinder(state: InboxViewfinderState, aspect: Float, modifier: Modifier, onPhoto: (InboxPhoto?) -> Unit, onUnavailable: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val rotation = LocalView.current.display?.rotation ?: Surface.ROTATION_0
    val photoNow by rememberUpdatedState(onPhoto)
    val unavailableNow by rememberUpdatedState(onUnavailable)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    // The camera's first frames are black: the picture fades in once there is one.
    var lit by remember { mutableStateOf(false) }
    val light by animateFloatAsState(if (lit) 1f else 0f, AddSprings.fade(), label = "viewfinderLight")
    LaunchedEffect(context, owner, rotation, aspect) {
        val main = ContextCompat.getMainExecutor(context)
        val reading = Executors.newSingleThreadExecutor()
        val reader = SightReader(BarcodeScanning.getClient(InboxPictureCodes.scannerOptions()))
        var provider: ProcessCameraProvider? = null
        var forget: () -> Unit = {}
        val preview = Preview.Builder().setTargetRotation(rotation).build()
        preview.setSurfaceProvider(main) { request = it }
        val capture = ImageCapture.Builder()
            .setTargetRotation(rotation)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(around(PhotoSize))
            .build()
        val analysis = ImageAnalysis.Builder()
            .setTargetRotation(rotation)
            .setResolutionSelector(around(FrameSize))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        var dark = 0
        analysis.setAnalyzer(reading) { frame ->
            if (dark >= 0 && (dark++ >= DarkFrames || frame.brightness() > Black)) {
                dark = -1
                main.execute { lit = true }
            }
            if (state.holdNext) {
                state.holdNext = false
                val still = runCatching { frame.upright() }.getOrNull()
                if (still != null) main.execute { if (state.taking) state.held = still.asImageBitmap() }
            }
            val sighting = reader.read(frame)
            main.execute { if (!state.taking) state.sighting = sighting }
        }
        try {
            val cameras = ProcessCameraProvider.awaitInstance(context).also { provider = it }
            val selector = when {
                cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                else -> CameraSelector.DEFAULT_FRONT_CAMERA
            }
            val group = UseCaseGroup.Builder()
                .setViewPort(ViewPort.Builder(Rational((aspect * 1000).toInt().coerceAtLeast(1), 1000), rotation).build())
                .addUseCase(preview)
                .addUseCase(capture)
                .addUseCase(analysis)
                .build()
            val camera = cameras.bindToLifecycle(owner, selector, group)
            // Another app has it, or a policy turned it off: said in the panel, not a black square.
            val watch = Observer<CameraState> { now ->
                if (now.error?.type == CameraState.ErrorType.CRITICAL || now.error?.code == CameraState.ERROR_CAMERA_IN_USE) unavailableNow()
            }
            camera.cameraInfo.cameraState.observeForever(watch)
            forget = { camera.cameraInfo.cameraState.removeObserver(watch) }
            state.capture = {
                val file = newPhotoFile(context)
                capture.takePicture(
                    ImageCapture.OutputFileOptions.Builder(file).build(),
                    main,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(results: ImageCapture.OutputFileResults) = photoNow(InboxPhoto(photoImage(file), file))

                        override fun onError(exception: ImageCaptureException) {
                            file.delete()
                            photoNow(null)
                        }
                    },
                )
            }
            awaitCancellation()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            unavailableNow()
        } finally {
            state.capture = null
            forget()
            analysis.clearAnalyzer()
            runCatching { provider?.unbind(preview, capture, analysis) }
            reading.execute { reader.close() }
            reading.shutdown()
        }
    }
    request?.let { CameraXViewfinder(surfaceRequest = it, modifier = modifier.graphicsLayer { alpha = light }, implementationMode = ImplementationMode.EMBEDDED) }
}

private fun around(size: Size) = ResolutionSelector.Builder()
    .setResolutionStrategy(ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
    .build()

/** A photo of a poster keeps its small print at this size, and is written in a moment. */
private val PhotoSize = Size(1920, 1440)
private val FrameSize = Size(1280, 960)

/** Darker than this (of 255) is no picture yet, for this many frames at most: a room can be dark too. */
private const val Black = 14
private const val DarkFrames = 12

/** How bright the frame is on the whole, from a point here and there. */
private fun ImageProxy.brightness(): Int {
    val plane = planes[0]
    val buffer = plane.buffer
    var sum = 0L
    var count = 0
    for (y in 0 until height step 32) {
        for (x in 0 until width step 32) {
            sum += buffer.get(y * plane.rowStride + x * plane.pixelStride).toInt() and 0xFF
            count++
        }
    }
    return if (count == 0) 0 else (sum / count).toInt()
}

/** Reads frames, one at a time on its own thread. */
internal class SightReader(
    private val scanner: BarcodeScanner,
    /** All of what the viewfinder shows: a share card held up whole has its code down by the edge. */
    private val tide: TideScanner = TideScanner(reticle = 1.0, middleToo = true),
) {
    private var plane = ByteArray(0)

    fun close() = scanner.close()

    @OptIn(ExperimentalGetImage::class)
    fun read(frame: ImageProxy): InboxSighting? = frame.use {
        runCatching {
            val image = frame.image ?: return null
            val turned = frame.imageInfo.rotationDegrees
            val view = turned(frame.cropRect, frame.width, frame.height, turned)
            val codes = runCatching { Tasks.await(scanner.process(InputImage.fromMediaImage(image, turned))) }.getOrNull().orEmpty()
            val seen = codes.filter { code -> code.boundingBox?.let { view.contains(it.centerX(), it.centerY()) } == true }
            for (code in seen) {
                val value = code.rawValue ?: continue
                val known = InboxPictureCode.of(listOf(value to (code.format == Barcode.FORMAT_QR_CODE))) ?: continue
                return InboxSighting(known, code.cornerPoints.orEmpty().map { view.at(it.x.toFloat(), it.y.toFloat()) })
            }
            val gray = gray(frame, view, turned)
            val reading = tide.offer(gray) ?: return null
            val code = InboxPictureCode.tide(reading.id) ?: return null
            val corners = reading.corners.chunked(2).map { (x, y) -> Offset((x / gray.width).toFloat(), (y / gray.height).toFloat()) }
            InboxSighting(code, corners)
        }.getOrNull()
    }

    /** The part of [frame] in [view] (upright), its brightness alone. */
    private fun gray(frame: ImageProxy, view: Rect, degrees: Int): TideGray {
        val luma = frame.planes[0]
        val bytes = luma.buffer.duplicate().apply { rewind() }
        if (plane.size < bytes.remaining()) plane = ByteArray(bytes.remaining())
        bytes.get(plane, 0, bytes.remaining())
        return TideGray(view.width(), view.height(), upright(plane, luma.rowStride, luma.pixelStride, frame.width, frame.height, view, degrees))
    }

    private fun Rect.at(x: Float, y: Float) = Offset((x - left) / width(), (y - top) / height())
}

/** [crop] of a [width] × [height] frame, once the frame is turned upright by [degrees]. */
internal fun turned(crop: Rect, width: Int, height: Int, degrees: Int): Rect = when (degrees) {
    90 -> Rect(height - crop.bottom, crop.left, height - crop.top, crop.right)
    180 -> Rect(width - crop.right, height - crop.bottom, width - crop.left, height - crop.top)
    270 -> Rect(crop.top, width - crop.right, crop.bottom, width - crop.left)
    else -> Rect(crop)
}

/**
 * [view] (upright) of a [width] × [height] frame's [plane], [row] bytes a line and [pixel] bytes a pixel, turned by
 * [degrees]. Square by square: a turned line runs across the plane's, and going down whole columns misses the cache.
 */
internal fun upright(plane: ByteArray, row: Int, pixel: Int, width: Int, height: Int, view: Rect, degrees: Int): ByteArray {
    val lastRow = (height - 1) * row
    val lastPixel = (width - 1) * pixel
    val (first, right, down) = when (degrees) {
        90 -> Triple(lastRow, -row, pixel)
        180 -> Triple(lastRow + lastPixel, -pixel, -row)
        270 -> Triple(lastPixel, row, -pixel)
        else -> Triple(0, pixel, row)
    }
    val w = view.width()
    val h = view.height()
    val start = first + view.top * down + view.left * right
    val out = ByteArray(w * h)
    for (top in 0 until h step SQUARE) {
        for (left in 0 until w step SQUARE) {
            for (y in top until minOf(top + SQUARE, h)) {
                var at = start + y * down + left * right
                for (i in y * w + left until y * w + minOf(left + SQUARE, w)) {
                    out[i] = plane[at]
                    at += right
                }
            }
        }
    }
    return out
}

private const val SQUARE = 32

/** The frame as the viewfinder shows it. */
private fun ImageProxy.upright(): Bitmap {
    val whole = toBitmap()
    val turn = Matrix().apply { postRotate(imageInfo.rotationDegrees.toFloat()) }
    val crop = cropRect
    return Bitmap.createBitmap(whole, crop.left, crop.top, crop.width(), crop.height(), turn, true)
}

/** A fresh file for the camera to write, the last photo's (already copied in) cleared away. */
private fun newPhotoFile(context: Context): File {
    val dir = File(context.cacheDir, InboxImages.PHOTO_DIR).apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    return File(dir, "${UUID.randomUUID()}.jpg")
}

/** The photo just written, as the Inbox's pictures read one. */
private fun photoImage(file: File) = InboxImages.SharedImage(
    name = file.name,
    mimeType = "image/jpeg",
    sizeBytes = file.length(),
    open = { file.inputStream() },
)
