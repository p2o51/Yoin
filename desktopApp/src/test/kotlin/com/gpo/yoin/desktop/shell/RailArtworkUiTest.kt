package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.sun.net.httpserver.HttpServer
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The rail's artwork (YOI-43 round 2): each cover on its entity's Yoin shape (Home's backdrop: album → Bun,
 * playlist → Ghostish, tinted from the cover), no score on it, and the shape morphing into the Triangle token while
 * the pointer is over it and back when it leaves (Android's press morph). PNGs of rest / mid-morph / morphed, light
 * and dark, into -Dyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class RailArtworkUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var server: HttpServer
    private lateinit var base: String

    @BeforeTest
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            COVERS.forEachIndexed { i, (top, bottom) ->
                val png = coverPng(top, bottom)
                createContext("/c$i.png") { ex ->
                    ex.sendResponseHeaders(200, png.size.toLong())
                    ex.responseBody.use { it.write(png) }
                }
            }
            start()
        }
        base = "http://127.0.0.1:${server.address.port}"
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
    }

    private data class Entry(val key: String, val url: String?, val kind: ItemKind)

    /** A collapsed rail's strip: 76 dp wide, the rail's 8 dp spacing, each entry hoverable like a rail row. */
    @Composable
    private fun Strip(entries: List<Entry>, dark: Boolean) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).padding(8.dp)) {
                    Column(
                        Modifier.width(ShellLayout.RAIL_COLLAPSED.dp).clip(YoinShapeTokens.ExtraLarge)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        entries.forEach { e ->
                            val source = remember { MutableInteractionSource() }
                            Box(Modifier.testTag(RailTags.art(e.key)).hoverable(source)) {
                                BackdropArtwork(e.url, e.kind, size = RAIL_ART_COLLAPSED, interactionSource = source)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(16)
            Thread.sleep(4)
            t += 16
        }
    }

    private fun DesktopComposeUiTest.image() = onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()

    /** The colour at a point of entry [key]'s artwork given as fractions of its box. */
    private fun DesktopComposeUiTest.pixel(key: String, fx: Float, fy: Float): Int {
        val b = onNodeWithTag(RailTags.art(key)).getBoundsInRoot()
        val x = (b.left.value + (b.right.value - b.left.value) * fx) * SCALE
        val y = (b.top.value + (b.bottom.value - b.top.value) * fy) * SCALE
        return image().getRGB(x.toInt(), y.toInt())
    }

    private fun near(a: Int, b: Int, tol: Int = 10) =
        abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) <= tol &&
            abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) <= tol &&
            abs((a and 0xFF) - (b and 0xFF)) <= tol

    @Test
    fun hoverMorphsTheShapeIntoTheTriangleAndBack() = runDesktopComposeUiTest((120 * SCALE).toInt(), (240 * SCALE).toInt()) {
        mainClock.autoAdvance = false
        var shapeColor = Color.Unspecified
        var railColor = Color.Unspecified
        setContent {
            Strip(listOf(Entry("a", null, ItemKind.ALBUM), Entry("b", null, ItemKind.ALBUM)), dark = false)
            // No cover: the backdrop takes the theme's secondaryContainer.
            YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                shapeColor = MaterialTheme.colorScheme.secondaryContainer
                railColor = MaterialTheme.colorScheme.surfaceContainerLow
            }
        }
        frames(400)
        // Top-start, outside the cover (which sits in the bottom-end 72 %): inside the Bun, outside the Triangle.
        val fx = 0.18f
        val fy = 0.16f
        val rest = pixel("a", fx, fy)
        assertTrue(near(rest, shapeColor.toArgb()), "at rest the Bun covers the corner: ${Integer.toHexString(rest)}")

        onNodeWithTag(RailTags.art("a")).performMouseInput { moveTo(center) }
        frames(500)
        val hovered = pixel("a", fx, fy)
        assertTrue(near(hovered, railColor.toArgb()), "hovered, the Triangle leaves the corner: ${Integer.toHexString(hovered)}")
        assertTrue(near(pixel("b", fx, fy), shapeColor.toArgb()), "the other entry keeps its Bun")

        onNodeWithTag(RailTags.art("b")).performMouseInput { moveTo(center) }
        frames(500)
        assertTrue(near(pixel("a", fx, fy), shapeColor.toArgb()), "the pointer gone, the Bun comes back")
        assertTrue(near(pixel("b", fx, fy), railColor.toArgb()), "and the newly hovered entry morphs")
    }

    @Test
    fun railShapesShots() {
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            runDesktopComposeUiTest((120 * SCALE).toInt(), (300 * SCALE).toInt()) {
                mainClock.autoAdvance = false
                val entries = listOf(
                    Entry("al1", "$base/c0.png", ItemKind.ALBUM),
                    Entry("pl", "$base/c1.png", ItemKind.PLAYLIST),
                    Entry("al2", "$base/c2.png", ItemKind.ALBUM),
                    Entry("al3", "$base/c3.png", ItemKind.ALBUM),
                )
                setContent { Strip(entries, dark) }
                // Covers decode off the clock; their tint then eases in.
                repeat(30) { frames(50); Thread.sleep(30) }
                ImageIO.write(image(), "png", File(shots, "rail-shape-rest-$theme.png"))
                onNodeWithTag(RailTags.art("al2")).performMouseInput { moveTo(center) }
                frames(80)
                ImageIO.write(image(), "png", File(shots, "rail-shape-hover-mid-$theme.png"))
                frames(600)
                ImageIO.write(image(), "png", File(shots, "rail-shape-hover-$theme.png"))
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val SEED = 0xFF2F5D50.toInt()
        val COVERS = listOf(
            java.awt.Color(0x2F, 0x5D, 0x50) to java.awt.Color(0x9C, 0xC9, 0xB0),
            java.awt.Color(0x2B, 0x3E, 0x7A) to java.awt.Color(0x8E, 0xB4, 0xF0),
            java.awt.Color(0x6B, 0x2A, 0x55) to java.awt.Color(0xE8, 0x8C, 0x7A),
            java.awt.Color(0xC2, 0x7A, 0x2C) to java.awt.Color(0xF3, 0xD9, 0x9A),
        )

        fun coverPng(top: java.awt.Color, bottom: java.awt.Color): ByteArray {
            val n = 224
            val img = BufferedImage(n, n, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.paint = GradientPaint(0f, 0f, top, 0f, n.toFloat(), bottom)
            g.fillRect(0, 0, n, n)
            g.color = java.awt.Color(0xF6, 0xEB, 0xC8)
            g.fillOval(n / 2 - 34, n / 2 - 34, 68, 68)
            g.dispose()
            return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        }
    }
}
