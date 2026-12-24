package com.gpo.yoin.ui.memories.decks

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.memories.showcase.MemoryPaletteSamples
import com.gpo.yoin.ui.theme.YoinTheme
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.awaitCancellation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The covers All Memories holds on to ([heldCovers]): worn while the same cover loads again, and never a heap of them. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-mdpi")
class HeldCoversTest {

    @get:Rule
    val rule = createComposeRule()

    private var originalLoader: ImageLoader? = null
    private var loader: ImageLoader? = null

    /** A cover that never comes. */
    @Before
    fun keepLoading() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        originalLoader = SingletonImageLoader.get(context)
        loader = ImageLoader.Builder(context).memoryCache(null).diskCache(null)
            .components { add(Interceptor { awaitCancellation() }) }
            .build().also(SingletonImageLoader::setUnsafe)
    }

    @After
    fun restore() {
        originalLoader?.let(SingletonImageLoader::setUnsafe)
        loader?.shutdown()
    }

    private class Cover(private val edge: Float) : Painter() {
        override val intrinsicSize get() = Size(edge, edge)

        override fun DrawScope.onDraw() = drawRect(Color.Red)
    }

    @Test
    fun should_wearTheHeldCover_when_theCardIsDrawnAnewAndStillLoads() {
        val album = MemoryLedgerAlbum("p1", "spotify", "a", "Album", "Artist", null)
        val memory = buildMemoryCards(
            listOf(
                MemoryLedgerEntry(
                    id = "1", kind = MemoryLedgerKind.AlbumRating, at = 0L, profileId = "p1", album = album,
                    text = null, trackTitle = null, songId = null, score = 8f,
                ),
            ),
        ).single()
        val deck = MemoryCardSet(
            memories = listOf(memory),
            art = mapOf(album.key to CardArt(null, "https://covers.test/a", MemoryPaletteSamples.M1)),
            today = LocalDate.of(2026, 12, 17),
            zone = ZoneOffset.UTC,
            serif = FontFamily.Serif,
        )
        val covers = heldCovers().apply { put("https://covers.test/a", Cover(300f)) }
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalCardCovers provides covers) {
                    MemoryPortraitCard(
                        memory, deck, cardColors(MemoryPaletteSamples.M1, dark = false),
                        deckLayout(400.dp, 800.dp).full, 300.dp, 500.dp, Modifier.testTag("card"),
                    )
                }
            }
        }
        rule.waitForIdle()
        assertEquals(Color.Red, rule.onNodeWithTag("card").captureToImage().toPixelMap()[150, 60])
    }

    @Test
    fun should_letTheOldestGo_when_theCoversGetHeavy() {
        val covers = heldCovers()
        // Big ones, 4 MB each: a long month scrolled through.
        repeat(40) { covers.put("big $it", Cover(1024f)) }
        assertTrue("${covers.size()}", covers.size() <= HeldCoversKb)
        assertNull(covers.get("big 0"))
        assertNotNull(covers.get("big 39"))
        // The list's small ones: a screen of decks and more fit.
        covers.evictAll()
        repeat(40) { covers.put("small $it", Cover(300f)) }
        assertNotNull(covers.get("small 0"))
    }
}
