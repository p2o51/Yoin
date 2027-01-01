package com.gpo.yoin.ui.inbox

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageProxy
import androidx.core.graphics.PathParser
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.common.InputImage
import com.gpo.yoin.data.inbox.image.InboxPictureCode
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import com.gpo.yoin.shared.tidecode.TideMark
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.nio.ByteBuffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The viewfinder's reader: the frame as the camera gives it (on its side, lines padded), and all of what is shown read. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxSightReaderTest {
    private val content = TideCodeContent(TideCodeKind.Song, 1440857781L)
    private val scanner = mockk<BarcodeScanner>()

    @Before
    fun setUp() {
        // No barcode in any frame, and no native image behind it.
        mockkStatic(InputImage::class)
        every { InputImage.fromMediaImage(any(), any<Int>()) } returns mockk()
        every { scanner.process(any<InputImage>()) } returns Tasks.forResult(emptyList())
    }

    @After
    fun tearDown() = unmockkStatic(InputImage::class)

    @Test
    fun should_turnThePartShownUpright_whateverWayTheFrameLies() {
        val width = 70
        val height = 50
        for (pixel in 1..2) {
            val row = width * pixel + 9
            val plane = ByteArray(row * height) { (it * 31 + it / 7).toByte() }
            for (degrees in listOf(0, 90, 180, 270)) {
                val view = turned(Rect(3, 5, 68, 46), width, height, degrees)
                val expected = ByteArray(view.width() * view.height()) { i ->
                    val x = view.left + i % view.width()
                    val y = view.top + i / view.width()
                    val (sx, sy) = when (degrees) {
                        90 -> y to height - 1 - x
                        180 -> width - 1 - x to height - 1 - y
                        270 -> width - 1 - y to x
                        else -> x to y
                    }
                    plane[sy * row + sx * pixel]
                }
                assertArrayEquals("$degrees, $pixel a pixel", expected, upright(plane, row, pixel, width, height, view, degrees))
            }
        }
    }

    @Test
    fun should_readATideCode_atTheFootOfWhatTheViewfinderShows() {
        for (degrees in listOf(0, 90, 180, 270)) {
            val reader = SightReader(scanner)
            val reads = List(6) { reader.read(frame(codeAt = 0.9f, degrees)) }
            val seen = reads.firstNotNullOf { it }
            assertEquals("at $degrees", InboxPictureCode.Tide(content), seen.code)
            assertTrue("where the viewfinder shows it: ${seen.corners}", seen.corners.all { it.y in 0.85f..0.95f && it.x in 0.2f..0.8f })
        }
    }

    @Test
    fun should_readATideCodeInTheMiddle_fromTwoFrames() {
        val reader = SightReader(scanner)
        assertNull(reader.read(frame(codeAt = 0.5f, 90)))
        assertEquals(InboxPictureCode.Tide(content), reader.read(frame(codeAt = 0.5f, 90))?.code)
    }

    /** A camera's frame, 640 × 480 and 480 × 640 upright, its middle 480 × 576 shown, with the code [codeAt] of that down. */
    @ExperimentalGetImage
    private fun frame(codeAt: Float, degrees: Int): ImageProxy {
        val upright = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
        draw(Canvas(upright), 240f, 32f + 576f * codeAt)
        val sensor = Bitmap.createBitmap(upright, 0, 0, 480, 640, Matrix().apply { postRotate(-degrees.toFloat()) }, false)
        val row = sensor.width + 24
        val bytes = ByteArray(row * sensor.height)
        for (y in 0 until sensor.height) for (x in 0 until sensor.width) bytes[y * row + x] = Color.red(sensor.getPixel(x, y)).toByte()
        val luma = mockk<ImageProxy.PlaneProxy> {
            every { buffer } returns ByteBuffer.wrap(bytes)
            every { rowStride } returns row
            every { pixelStride } returns 1
        }
        val flat = sensor.width > sensor.height
        return mockk {
            every { width } returns sensor.width
            every { height } returns sensor.height
            every { cropRect } returns if (flat) Rect(32, 0, 608, 480) else Rect(0, 32, 480, 608)
            every { planes } returns arrayOf(luma)
            every { image } returns mockk()
            every { imageInfo } returns mockk { every { rotationDegrees } returns degrees }
            every { close() } returns Unit
        }
    }

    private fun draw(canvas: Canvas, x: Float, y: Float) {
        canvas.drawColor(Color.rgb(236, 236, 236))
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(38, 38, 38) }
        val layout = TideCode.encode(content.id)
        canvas.save()
        canvas.translate(x - (layout.width / 2).toFloat(), y - (layout.height / 2).toFloat())
        for (dot in layout.dots) canvas.drawCircle(dot.x.toFloat(), dot.y.toFloat(), (dot.diameter / 2).toFloat(), ink)
        layout.mark?.let { box ->
            val path = PathParser.createPathFromPathData(TideMark.PATH).apply { fillType = Path.FillType.EVEN_ODD }
            val k = TideMark.scale(box.size).toFloat()
            canvas.translate(box.x.toFloat(), box.y.toFloat())
            canvas.scale(k, k)
            canvas.translate(-TideMark.ORIGIN_X.toFloat(), -TideMark.ORIGIN_Y.toFloat())
            canvas.drawPath(path, ink)
        }
        canvas.restore()
    }
}
