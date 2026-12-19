package com.gpo.yoin.ui.nowplaying

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.artworkRequestSize
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * YOI-147: the lyrics page rotated to landscape on a phone crashed ("px must be > 0." from Coil).
 * The posture swap still lays the single column out in the short window, whose budget drops the
 * cover to 0dp, and the cover's flight to the docked slot asked Coil for a 0px decode.
 */
@RunWith(RobolectricTestRunner::class)
class CoverFlightZeroSizeTest {
    @get:Rule
    val rule = createComposeRule()

    private var originalLoader: ImageLoader? = null
    private var loader: ImageLoader? = null

    @Before
    fun answerWithACover() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        originalLoader = SingletonImageLoader.get(context)
        loader = ImageLoader.Builder(context).memoryCache(null).diskCache(null).components {
            add(Interceptor { chain -> SuccessResult(ColorImage(Color.Red.toArgb()), chain.request, DataSource.NETWORK) })
        }.build().also(SingletonImageLoader::setUnsafe)
    }

    @After
    fun restore() {
        originalLoader?.let(SingletonImageLoader::setUnsafe)
        loader?.shutdown()
    }

    @Test
    fun noCoverMeansNoFlight() {
        // Mid-transition with a cover: the flight draws.
        assertTrue(coverFlightShown(progress = 0.5f, startSize = 280.dp, requestSize = 280.dp))
        // A short window's budget: no cover at rest or in focus.
        assertFalse(coverFlightShown(progress = 0.5f, startSize = 0.dp, requestSize = 0.dp))
        // No cover at rest (a focus cover only): nothing to fly from.
        assertFalse(coverFlightShown(progress = 0.5f, startSize = 0.dp, requestSize = 200.dp))
        // At either end the static covers own the frame.
        assertFalse(coverFlightShown(progress = 0f, startSize = 280.dp, requestSize = 280.dp))
        assertFalse(coverFlightShown(progress = 1f, startSize = 280.dp, requestSize = 280.dp))
    }

    @Test
    fun aSizeFromLayoutOfZeroAsksForNoFixedSize() {
        assertEquals(512, artworkRequestSize(512))
        assertNull(artworkRequestSize(0))
        assertNull(artworkRequestSize(-3))
        assertNull(artworkRequestSize(null))
    }

    @Test
    fun anArtworkAskedForZeroPixelsStillComposes() {
        // Threw IllegalArgumentException("px must be > 0.") from ImageRequest.Builder.size before.
        rule.setContent {
            YoinTheme {
                ExpressiveMediaArtwork(
                    model = "https://example.invalid/cover.jpg",
                    contentDescription = "Cover",
                    fallbackIcon = YoinSymbols.Album,
                    requestSizePx = 0,
                    modifier = Modifier.size(0.dp),
                )
            }
        }
        rule.waitForIdle()
    }
}
