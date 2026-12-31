package com.gpo.yoin.desktop.share

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.YoinShareCards
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface

/** A rendered share image: the PNG's bytes and its size in pixels. */
class ShareCardPng(val bytes: ByteArray, val width: Int, val height: Int)

/**
 * Share images off screen, to the clipboard and to a file: the helper every share image on the desktop goes through
 * (song About / Note, album About / Review here; the lyrics card from selected lines the same way).
 *
 * ```
 * val png = ShareCardExport.render(ShareFormat.Card, seedArgb = seed, dark = false) {
 *     ShareCardFrame(ShareFormat.Card, tone, ShareRole.Lyrics) { colors, story -> MyLyricsBody(colors, story) }
 * }
 * ShareCardExport.copy(png)                                  // the clipboard, as an image
 * ShareCardExport.save(png, YoinShareCards.fileName(title, now), dialogTitle)   // a save dialog; the file or null
 * ```
 *
 * [render] lays [content] out at the format's logical size and draws it at :shared's export size
 * ([YoinShareCards.exportSize]: a Card 1440 px wide and as tall as it needs, a Story 1080 × 1920), so the image never
 * depends on the screen. Covers must already be in memory ([ShareCover] takes an [androidx.compose.ui.graphics.ImageBitmap]).
 */
object ShareCardExport {
    /** The tallest Card the export lays out (logical dp): far past any real card. */
    private const val MAX_CARD_HEIGHT_DP = 4000

    /** Frames rendered so a Story's zoom search settles ([ShareZoomToFit] moves one step a frame). */
    private const val SETTLE_FRAMES = 16

    /**
     * [content] as a PNG in [format], drawn in [ShareCardTheme] ([seedArgb]'s scheme, [dark] or light). [content] is
     * usually a [ShareCardFrame]; it is placed at the top-left and measured. [tideCode]: the code it prints, null for the
     * mark alone ([LocalShareTideCode]). Runs off the UI thread.
     */
    suspend fun render(format: ShareFormat, seedArgb: Int, dark: Boolean, tideCode: Long? = null, content: @Composable () -> Unit): ShareCardPng =
        withContext(Dispatchers.Default) { renderNow(format, seedArgb, dark, tideCode, content) }

    /** [render] on the calling thread (tests, scripts). */
    @OptIn(ExperimentalComposeUiApi::class)
    fun renderNow(format: ShareFormat, seedArgb: Int, dark: Boolean, tideCode: Long? = null, content: @Composable () -> Unit): ShareCardPng {
        val logicalWidth = when (format) {
            ShareFormat.Card -> YoinShareCards.cardDesignWidthDp
            ShareFormat.Story -> YoinShareCards.storyDesignWidthDp
        }
        val target = YoinShareCards.exportSize(format, 1f, 1f)
        val scale = target.width.toFloat() / logicalWidth
        val sceneHeight = when (format) {
            ShareFormat.Card -> (MAX_CARD_HEIGHT_DP * scale).toInt()
            ShareFormat.Story -> target.height
        }
        var measured = IntSize.Zero
        val scene = ImageComposeScene(target.width, sceneHeight, Density(scale, 1f)) {
            ShareCardTheme(seedArgb, dark) {
                CompositionLocalProvider(LocalShareTideCode provides tideCode) {
                    Box(Modifier.onSizeChanged { measured = it }) { content() }
                }
            }
        }
        try {
            var image = scene.render(0L)
            for (frame in 1..SETTLE_FRAMES) image = scene.render(frame * 16_000_000L)
            val height = when (format) {
                ShareFormat.Story -> target.height
                ShareFormat.Card -> YoinShareCards.exportSize(format, measured.width.toFloat().coerceAtLeast(1f), measured.height.toFloat()).height
                    .coerceIn(1, sceneHeight)
            }
            val surface = Surface.makeRasterN32Premul(target.width, height)
            surface.canvas.drawImage(image, 0f, 0f)
            val bytes = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)?.bytes
                ?: error("PNG encode failed")
            surface.close()
            return ShareCardPng(bytes, target.width, height)
        } finally {
            scene.close()
        }
    }

    /** Puts [png] on the clipboard as an image (pastes into chats, documents, image editors). False when refused. */
    fun copy(png: ShareCardPng): Boolean = runCatching {
        val image = ImageIO.read(ByteArrayInputStream(png.bytes)) ?: return false
        Toolkit.getDefaultToolkit().systemClipboard.setContents(ImageSelection(image, png.bytes), null)
        true
    }.getOrDefault(false)

    /**
     * The system's save dialog for [png], starting on [suggestedName] in Pictures (or the home folder); writes the file
     * and returns it, or null when cancelled or the write failed. Shows on the UI thread; writes off it.
     */
    suspend fun save(png: ShareCardPng, suggestedName: String, dialogTitle: String, owner: Frame? = null): File? {
        val chosen = withContext(Dispatchers.Swing) { chooseFile(suggestedName, dialogTitle, owner) } ?: return null
        return withContext(Dispatchers.IO) { runCatching { writeTo(png, chosen) }.getOrNull() }
    }

    /** Writes [png] to [file] (".png" added when missing); the file written. */
    fun writeTo(png: ShareCardPng, file: File): File {
        val target = if (file.name.lowercase().endsWith(".png")) file else File(file.parentFile, file.name + ".png")
        target.writeBytes(png.bytes)
        return target
    }

    private fun chooseFile(suggestedName: String, title: String, owner: Frame?): File? {
        val dialog = FileDialog(owner, title, FileDialog.SAVE)
        val pictures = File(System.getProperty("user.home"), "Pictures").takeIf { it.isDirectory }
        dialog.directory = (pictures ?: File(System.getProperty("user.home"))).absolutePath
        dialog.file = suggestedName
        dialog.isVisible = true
        val name = dialog.file ?: return null
        return File(dialog.directory, name)
    }

    /** An image on the clipboard: AWT's image flavor, plus the PNG itself for apps that read it as a file type. */
    private class ImageSelection(private val image: Image, private val png: ByteArray) : Transferable {
        private val pngFlavor = DataFlavor("image/png", "PNG image")

        override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor, pngFlavor)

        override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor || flavor == pngFlavor

        override fun getTransferData(flavor: DataFlavor): Any = when (flavor) {
            DataFlavor.imageFlavor -> image
            pngFlavor -> ByteArrayInputStream(png)
            else -> throw UnsupportedFlavorException(flavor)
        }
    }
}
