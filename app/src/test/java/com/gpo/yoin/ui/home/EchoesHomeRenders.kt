package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.ui.echoes.EchoesCopy
import com.gpo.yoin.ui.echoes.EchoesSamples
import com.gpo.yoin.ui.echoes.HomeEchoes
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
 * Review renders of Home with 回响 / Echoes turned on, right under Activities (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder). Covers come from YOIN_ECHOES_COVERS (`<name>-512.webp`).
 *
 * `YOIN_RENDER_OUT=/path YOIN_ECHOES_COVERS=/path ./gradlew :app:testDebugUnitTest --tests '*EchoesHomeRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EchoesHomeRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_ECHOES_COVERS")?.let(::File)

    @Config(qualifiers = "w393dp-h852dp-notnight-xhdpi")
    @Test fun lightEn() = render("light", "en")

    @Config(qualifiers = "w393dp-h852dp-night-xhdpi")
    @Test fun darkEn() = render("dark", "en")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight-xhdpi")
    @Test fun lightZh() = render("light", "zh")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night-xhdpi")
    @Test fun darkZh() = render("dark", "zh")

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLightZh() = render("light", "zh", "tablet", 800, 1280)

    @Config(qualifiers = "w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDarkEn() = render("dark", "en", "tablet", 800, 1280)

    private fun render(theme: String, lang: String, device: String = "phone", widthDp: Int = 393, heightDp: Int = 852) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val zh = lang == "zh"
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val copy = EchoesCopy.of(EchoesSamples.day(zh), resources)
        val urls = copy.cards.mapNotNull { card ->
            val name = card.coverKey?.removePrefix("sample:") ?: return@mapNotNull null
            covers?.let { File(it, "$name-512.webp") }?.takeIf { it.isFile }?.let { card.key to it.path }
        }.toMap()
        val echoes = HomeEchoes(copy, urls, activeProfileId = "sample")
        val layout = HomeLayout.Default.withEnabled(HomeSection.Echoes, true).moved(HomeSection.Echoes, 1)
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
                                activities = activities(zh),
                                widgetGrid = emptyList(),
                                editController = controller,
                                sections = layout.sections,
                                echoes = echoes,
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
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "home-section-$device-$theme-$lang.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun activities(zh: Boolean): List<ActivityEvent> {
        val now = System.currentTimeMillis()
        val rows = listOf(
            Triple(ActivityEntityType.ALBUM, if (zh) "关不住" else "Titanic Rising", if (zh) "伊能静" else "Weyes Blood"),
            Triple(ActivityEntityType.ARTIST, "Clairo", ""),
            Triple(ActivityEntityType.ALBUM, "Heaven or Las Vegas", "Cocteau Twins"),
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
