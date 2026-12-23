package com.gpo.yoin.ui.theme

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A cover's colours are read once, so the next page about it has them at once (YOI-157). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverColorSchemeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var originalLoader: ImageLoader? = null
    private var loader: ImageLoader? = null
    private val reads = AtomicInteger()

    @Volatile
    private var offline = false

    @Before
    fun setUp() {
        clearCoverColorSchemes()
        originalLoader = SingletonImageLoader.get(context)
        loader = ImageLoader.Builder(context)
            .memoryCache(null)
            .diskCache(null)
            .components {
                add(
                    Fetcher.Factory<Uri> { _, _, _ ->
                        Fetcher {
                            reads.incrementAndGet()
                            if (offline) throw IOException("offline")
                            val cover = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
                                .apply { eraseColor(0xFFC03A2B.toInt()) }
                            ImageFetchResult(cover.asImage(), isSampled = false, dataSource = DataSource.NETWORK)
                        }
                    },
                )
            }
            .build()
            .also(SingletonImageLoader::setUnsafe)
    }

    @After
    fun tearDown() {
        originalLoader?.let(SingletonImageLoader::setUnsafe)
        loader?.shutdown()
        clearCoverColorSchemes()
    }

    @Test
    fun should_readACoverOnce_when_itsSchemeIsAskedForAgain() = runBlocking {
        val url = "https://covers.example/a.jpg"
        val first = loadCoverColorScheme(context, url, isDark = false)
        assertNotNull(first)
        assertSame(first, loadCoverColorScheme(context, url, isDark = false))
        assertEquals(1, reads.get())

        // dark is a scheme of its own
        assertNotEquals(first?.primary, loadCoverColorScheme(context, url, isDark = true)?.primary)
        assertEquals(2, reads.get())
    }

    @Test
    fun should_shareTheScheme_when_aSubsonicCoverIsAskedForAtAnotherSize() = runBlocking {
        fun cover(size: Int) =
            "https://music.example/rest/getCoverArt.view?id=al-1&size=$size&u=me&t=abc&s=def&v=1.16.1&c=Yoin&f=json"
        assertSame(
            loadCoverColorScheme(context, cover(size = 800), isDark = false),
            loadCoverColorScheme(context, cover(size = 1024), isDark = false),
        )
        assertEquals(1, reads.get())
    }

    @Test
    fun should_readAgain_when_theCoverFailedToLoad() = runBlocking {
        val url = "https://covers.example/a.jpg"
        offline = true
        assertNull(loadCoverColorScheme(context, url, isDark = false))
        offline = false
        assertNotNull(loadCoverColorScheme(context, url, isDark = false))
    }
}
