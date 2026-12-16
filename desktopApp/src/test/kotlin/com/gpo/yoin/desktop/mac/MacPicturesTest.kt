package com.gpo.yoin.desktop.mac

import com.gpo.yoin.desktop.app.VisionTextReader
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.sun.jna.Native
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

/**
 * The Mac's picture calls for real (Swift TextReading.swift over JNA): Vision reads a rendered post, Android's rules
 * pick the song out of it, macOS's tokenizer cuts Chinese as ICU does, and ImageIO writes a JPEG. Skipped where the
 * Swift library isn't built (off the Mac, or before `swift build -c release` in mac/YoinMacPlayer).
 */
class MacPicturesTest {
    private val dylib = File("../mac/YoinMacPlayer/.build/release/libYoinMacPlayer.dylib")

    private fun mac(): MacPictures {
        assumeTrue("the Swift library isn't built", System.getProperty("os.name").startsWith("Mac") && dylib.isFile)
        return MacPictures(Native.load(dylib.absolutePath, YoinMacLib::class.java))
    }

    private fun post(): File {
        val img = BufferedImage(900, 360, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color.WHITE
        g.fillRect(0, 0, 900, 360)
        g.color = Color.BLACK
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, 40)
        g.drawString("On repeat all week:", 40, 90)
        g.drawString("Night Ferry - Kiri Ono", 40, 170)
        g.drawString("12 likes", 40, 250)
        g.dispose()
        return Files.createTempFile("post", ".png").toFile().also { ImageIO.write(img, "png", it) }
    }

    @Test
    fun should_readThePostsWords_and_pickTheSongOut() {
        val lines = VisionTextReader(mac()).read(post().toPath())
        assertTrue(lines.any { "Night Ferry" in it.text }, lines.toString())
        val names = RuleSongExtractor.extract(OcrText(lines))
        assertTrue(names.any { it.title == "Night Ferry" && it.artist == "Kiri Ono" }, names.toString())
        // Pixels of the picture, top-left origin: the second line sits below the first.
        val first = lines.first { "repeat" in it.text }
        val second = lines.first { "Night Ferry" in it.text }
        assertTrue(second.top > first.bottom - 5, "$first / $second")
    }

    @Test
    fun should_cutChineseIntoWords_as_icuDoes() {
        val tiles = WordTiles.words("今晚就循环周杰伦的晴天", breaker = mac().wordBreaker)
        assertEquals(listOf("今晚", "就", "循环", "周", "杰伦", "的", "晴天"), tiles.map { it.text })
    }

    @Test
    fun should_writeAJpeg_fromAnyPictureImageIoOpens() {
        val mac = mac()
        val tiff = Files.createTempFile("scan", ".tiff").toFile()
        ImageIO.write(BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB), "tiff", tiff)
        val out = Files.createTempFile("scan", ".jpg")
        assertTrue(mac.toJpeg(tiff.toPath(), out))
        assertEquals(64, ImageIO.read(out.toFile()).width)
    }
}
