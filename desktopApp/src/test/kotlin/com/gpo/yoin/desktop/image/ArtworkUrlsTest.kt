package com.gpo.yoin.desktop.image

import com.gpo.yoin.desktop.data.AppleMusicMapper
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * YOI-95: an Apple Music artwork template (`…/{w}x{h}bb.jpg`) is always filled before it's fetched — where Apple Music
 * builds its URLs, where another account's reference is used as a URL, and in the cover loader as a last resort (the log
 * had `URISyntaxException: Illegal character … {w}x{h}bb.jpg`).
 */
class ArtworkUrlsTest {
    private val paths = CopyOnWriteArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        val png = ByteArrayOutputStream().also { ImageIO.write(java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
        createContext("/art/") { ex ->
            paths += ex.requestURI.rawPath
            ex.sendResponseHeaders(200, png.size.toLong())
            ex.responseBody.use { it.write(png) }
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"

    @AfterTest
    fun tearDown() = server.stop(0)

    @Test
    fun should_fillEveryPlaceholder_andLeaveOtherUrlsAlone() {
        val t = "https://is1-ssl.mzstatic.com/image/thumb/Music211/v4/e7/ef/f6/e7eff66e/885288403442.jpg/{w}x{h}bb.jpg"
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/Music211/v4/e7/ef/f6/e7eff66e/885288403442.jpg/300x300bb.jpg", ArtworkUrls.fill(t, 300))
        assertEquals("https://a/600x600bb.jpg", ArtworkUrls.fill("https://a/{w}x{h}{c}.{f}", 600))
        val plain = "https://i.scdn.co/image/ab67616d0000b273"
        assertEquals(plain, ArtworkUrls.fill(plain, 300))
        assertEquals("https://a/160x160bb.jpg", ArtworkUrls.asUrl("https://a/{w}x{h}bb.jpg", 160))
        assertNull(ArtworkUrls.asUrl("al-0001", 160), "a server's cover id isn't a URL")
        assertNull(ArtworkUrls.asUrl(null, 160))
    }

    @Test
    fun should_fillApplesTemplate_withCropAndFormat() {
        val attrs = Json.parseToJsonElement("""{"artwork":{"url":"https://a/x/{w}x{h}{c}.{f}"}}""").jsonObject
        assertEquals("https://a/x/400x400bb.jpg", AppleMusicMapper.artwork(attrs, 400))
    }

    @Test
    fun should_fetchAFilledUrl_when_theLoaderIsHandedATemplate() = runBlocking {
        CoverImages.clearMemoryForTests()
        val bmp = CoverImages.load("$base/art/885288403442.jpg/{w}x{h}bb.jpg", 300)
        assertNotNull(bmp, "the cover loads")
        assertEquals(1, paths.size)
        assertTrue(Regex("/art/885288403442\\.jpg/\\d+x\\d+bb\\.jpg").matches(paths.single()), paths.single())
    }
}
