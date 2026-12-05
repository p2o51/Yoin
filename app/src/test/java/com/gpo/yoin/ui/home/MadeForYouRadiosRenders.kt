package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.source.spotify.MadeForYouKind
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.data.source.spotify.madeForYouShelf
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Home's Made For You with Spotify's radios after the account's own playlists (owner
 * 2026-12-05): the radio Spotify plays first among them ("More Radio", its cover from its first song), then
 * Recommended Stations. Fake data, generated covers (not a check: skipped unless YOIN_RENDER_OUT names a folder).
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MadeForYouRadiosRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MadeForYouRadiosRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Config(qualifiers = "zh-rCN-w393dp-h900dp-notnight-xhdpi")
    @Test fun phoneLight() = render("phone", "light", 393, 900)

    @Config(qualifiers = "en-w393dp-h900dp-night-xhdpi")
    @Test fun phoneDarkEnglish() = render("phone-en", "dark", 393, 900)

    @Config(qualifiers = "zh-rCN-w800dp-h1000dp-notnight-xhdpi")
    @Test fun tablet800Light() = render("tablet-800", "light", 800, 1000)

    @Config(qualifiers = "zh-rCN-w1280dp-h900dp-night-xhdpi")
    @Test fun tablet1280Dark() = render("tablet-1280", "dark", 1280, 900)

    private fun render(device: String, theme: String, widthDp: Int, heightDp: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val covers = File(dir, "covers").apply { mkdirs() }
        val shelf = shelf(covers)
        val layout = HomeLayout.Default
            .withEnabled(HomeSection.MadeForYou, true)
            .let { it.withEnabledOrder(listOf(HomeSection.MadeForYou) + it.enabledSections.filterNot { s -> s == HomeSection.MadeForYou }) }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(
                LocalMotionProfile provides MotionProfile.Full,
                LocalHomeGreetingOverride provides "",
            ) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                        val controller = rememberStandaloneHomeEditController(layout)
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            HomeEditorialContent(
                                activities = activities(),
                                madeForYou = shelf,
                                editController = controller,
                                sections = layout.sections,
                                onNavigateToSettings = {},
                                onNavigateToMemories = {},
                                onAlbumClick = { _, _ -> },
                                onArtistClick = {},
                                onPlaylistClick = {},
                                onSongClick = {},
                                buildCoverArtUrl = { "" },
                            )
                        }
                    }
                }
            }
        }
        repeat(8) {
            rule.mainClock.advanceTimeBy(1_000L)
            Thread.sleep(150)
        }
        capture(dir, "made-for-you-radios-$device-$theme")
        // Swiped along the shelf to its radios (a phone shows only the first few cards).
        if (widthDp < 1280) {
            rule.onNodeWithContentDescription("Daily Mix 1").performTouchInput { swipeLeft(startX = right, endX = left - 400f) }
            repeat(4) {
                rule.mainClock.advanceTimeBy(1_000L)
                Thread.sleep(150)
            }
            capture(dir, "made-for-you-radios-$device-$theme-swiped")
        }
    }

    private fun capture(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The shelf as the ViewModel builds it: own playlists, the playing radio, played ones, Recommended Stations. */
    private fun shelf(covers: File): List<MadeForYouPlaylist> {
        fun cover(name: String, from: Int, to: Int): String {
            val file = File(covers, "$name.png")
            val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawRect(
                0f,
                0f,
                512f,
                512f,
                Paint().apply { shader = LinearGradient(0f, 0f, 512f, 512f, from, to, Shader.TileMode.CLAMP) },
            )
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return file.path
        }
        fun mfy(id: String, title: String, subtitle: String, kind: MadeForYouKind, image: String?) =
            MadeForYouPlaylist(rawId = id, title = title, subtitle = subtitle, imageUrl = image, kind = kind)

        val own = listOf(
            mfy("37i9dQZF1EP6YuccBxUcC1", "electropop sunday afternoon", "", MadeForYouKind.Daylist, cover("daylist", 0xFFE36FA4.toInt(), 0xFFF6C26B.toInt())),
            mfy("37i9dQZEVXcDKfauVfjjas", "Discover Weekly", "", MadeForYouKind.DiscoverWeekly, cover("dw", 0xFF2D46B9.toInt(), 0xFF9AB7FF.toInt())),
            mfy("37i9dQZF1E36GY2ncdnlLE", "Daily Mix 1", "DJ_Dave, Rebecca Black, 2hollis and more", MadeForYouKind.DailyMix, cover("dm1", 0xFF1E8C5A.toInt(), 0xFFB6F0C8.toInt())),
            mfy("37i9dQZF1E3743gSU83Bwr", "Daily Mix 2", "Cobrah, Shygirl, Charli xcx and more", MadeForYouKind.DailyMix, cover("dm2", 0xFF8C1E5A.toInt(), 0xFFF0B6D8.toInt())),
        )
        // Spotify plays "More Radio": its player context gives no artists, its cover is its first song's.
        val playing = mfy("37i9dQZF1E8NrE3co9wTLn", "More Radio", "", MadeForYouKind.Radio, cover("more", 0xFFB9A2FF.toInt(), 0xFFFFE3F1.toInt()))
        val stations = listOf(
            mfy("37i9dQZF1E8LLxDWxGgfkT", "5:20AM Radio", "董唧唧, Winnie Jiang, 刀酱, 芊芊龍, 李嘉嘉", MadeForYouKind.Radio, cover("520", 0xFF0F3057.toInt(), 0xFF00587A.toInt())),
            mfy("37i9dQZF1E4nqqvBGCBXrj", "Caroline Polachek Radio", "Charli xcx, Hayley Williams, Caroline Polachek, Sky Ferreira, Sophia Stel", MadeForYouKind.Radio, cover("caroline", 0xFFDA4453.toInt(), 0xFF89216B.toInt())),
            mfy("37i9dQZF1E4ve3cX73IjxB", "Yves Radio", "PinkPantheress, underscores, Yves, Lexie Liu, ARTMS", MadeForYouKind.Radio, cover("yves", 0xFF3A1C71.toInt(), 0xFFD76D77.toInt())),
            mfy("37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "The Chainsmokers, Troye Sivan, Kim Petras, City Girls, Frost Children", MadeForYouKind.Radio, cover("kim", 0xFFFF9A8B.toInt(), 0xFFFF6A88.toInt())),
        )
        return madeForYouShelf(own, playing, listOf(playing), stations)
    }

    private fun activities(): List<ActivityEvent> {
        val now = System.currentTimeMillis()
        val rows = listOf(
            Triple(ActivityEntityType.ALBUM, "BREAK EVEN", "ILLIT"),
            Triple(ActivityEntityType.ARTIST, "Yves", ""),
            Triple(ActivityEntityType.ALBUM, "Detour", "Kim Petras"),
            Triple(ActivityEntityType.ALBUM, "The Great Impersonator", "Halsey"),
        )
        return rows.mapIndexed { i, (type, title, subtitle) ->
            ActivityEvent(
                id = i + 1L,
                entityType = type.name,
                actionType = ActivityActionType.PLAYED.name,
                entityId = "e$i",
                title = title,
                subtitle = subtitle,
                coverArtId = null,
                albumId = if (type == ActivityEntityType.ALBUM) "a$i" else null,
                timestamp = now - (i + 1) * 17 * 60_000L,
            )
        }
    }
}
