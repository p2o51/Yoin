package com.gpo.yoin.desktop.image

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.ui.component.ExpressiveBackdropColors
import com.gpo.yoin.ui.component.LocalYoinCoverColors
import com.gpo.yoin.ui.component.backdropColorsFrom
import com.gpo.yoin.ui.image.LoadedPicture
import com.gpo.yoin.ui.image.LocalYoinImages
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/** What the desktop puts behind :ui:core's image and cover-colour interfaces. */
@OptIn(ExperimentalTestApi::class)
class DesktopSeamsTest {
    private lateinit var server: HttpServer
    private val base get() = "http://127.0.0.1:${server.address.port}"

    @BeforeTest
    fun setUp() {
        CoverImages.clearMemoryForTests()
        val surface = Surface.makeRasterN32Premul(64, 64)
        surface.canvas.drawRect(Rect.makeWH(64f, 64f), Paint().apply { color = Blue })
        val png = surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/cover") { ex ->
                ex.sendResponseHeaders(200, png.size.toLong())
                ex.responseBody.use { it.write(png) }
            }
            createContext("/broken") { ex ->
                ex.sendResponseHeaders(404, -1)
                ex.close()
            }
            start()
        }
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
        CoverImages.clearMemoryForTests()
    }

    @Test
    fun picture_reportsTheLoad_andSaysWhenItWasInMemory() = runComposeUiTest {
        val url = "$base/cover?id=${System.nanoTime()}"
        val loads = mutableListOf<LoadedPicture>()
        var shown by mutableStateOf(true)
        setContent {
            YoinDesktopTheme(Blue) {
                if (shown) LocalYoinImages.current.Picture(url, null, Modifier.size(40.dp), onLoaded = { loads += it })
            }
        }
        waitUntil(timeoutMillis = 10_000) { loads.isNotEmpty() }
        assertFalse(loads.first().fromMemory)
        loads.clear()
        shown = false
        waitForIdle()
        shown = true
        waitUntil(timeoutMillis = 10_000) { loads.isNotEmpty() }
        assertTrue(loads.single().fromMemory)
    }

    @Test
    fun picture_reportsAFailure() = runComposeUiTest {
        var error: Throwable? = null
        val url = "$base/broken?id=${System.nanoTime()}"
        setContent {
            YoinDesktopTheme(Blue) {
                LocalYoinImages.current.Picture(url, null, Modifier.size(40.dp), onError = { error = it })
            }
        }
        waitUntil(timeoutMillis = 20_000) { error != null }
    }

    @Test
    fun coverColors_startAtTheFallbacks_andEndAtAndroidsRules() = runComposeUiTest {
        val url = "$base/cover?id=${System.nanoTime()}"
        var colors: ExpressiveBackdropColors? = null
        val seen = mutableListOf<ExpressiveBackdropColors>()
        setContent {
            YoinDesktopTheme(Blue) {
                colors = LocalYoinCoverColors.current.backdrop(url, Color.Red, Color.Green, enabled = true).also { seen += it }
            }
        }
        val expected = backdropColorsFrom(Color(Blue), emptyList())
        waitUntil(timeoutMillis = 10_000) { colors == expected }
        assertEquals(ExpressiveBackdropColors(Color.Red, Color.Green), seen.first())
    }

    private companion object {
        /** What Palette's 5-bit quantizer gives back unchanged. */
        val Blue = 0xFF2050C0.toInt()
    }
}
