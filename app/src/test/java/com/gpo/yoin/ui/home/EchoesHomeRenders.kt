package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.echoes.EchoesDay
import com.gpo.yoin.ui.echoes.EchoesCopy
import com.gpo.yoin.ui.echoes.EchoesSamples
import com.gpo.yoin.ui.echoes.HomeEchoes
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.memories.MemoryScoreKind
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
 * Review renders of Home's 回响 / Echoes (direction A, owner 2026-11-30) in Rediscover's slot, right under
 * Activities and beside Jump Back In in two columns (not a check: skipped unless YOIN_RENDER_OUT names a folder).
 * Each device, these days: written echoes (a pager of big cards over the row; and its second page, a review with its score), anniversaries only (the row alone), and
 * nothing on the day (Rediscover's picks). Covers come from YOIN_ECHOES_COVERS (`<name>-512.webp`).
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

    @Config(qualifiers = "zh-rCN-w393dp-h1100dp-notnight-xhdpi")
    @Test fun phoneLight() = render("phone", "light", 393, 1100)

    @Config(qualifiers = "zh-rCN-w393dp-h1100dp-night-xhdpi")
    @Test fun phoneDark() = render("phone", "dark", 393, 1100)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tablet800Light() = render("tablet-800", "light", 800, 1280)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tablet800Dark() = render("tablet-800", "dark", 800, 1280)

    @Config(qualifiers = "zh-rCN-w1280dp-h1000dp-notnight-xhdpi")
    @Test fun tablet1280Light() = render("tablet-1280", "light", 1280, 1000)

    @Config(qualifiers = "zh-rCN-w1280dp-h1000dp-night-xhdpi")
    @Test fun tablet1280Dark() = render("tablet-1280", "dark", 1280, 1000)

    private fun render(device: String, theme: String, widthDp: Int, heightDp: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val pager = echoes(EchoesSamples.day(zh = true), resources)
        val scenarios = listOf(
            "pager" to pager,
            // The pager's second page (the review, with its score) as the one on show.
            "pager-page2" to pager.copy(copy = pager.copy.copy(cards = pager.copy.cards.drop(1))),
            "row" to echoes(EchoesSamples.anniversariesOnly(), resources),
            "fallback" to echoes(EchoesSamples.empty(), resources),
        )
        // 回响 right under Activities, beside Jump Back In in two columns (the mock), two units tall there.
        val rest = HomeLayout.Default.enabledSections.filterNot {
            it == HomeSection.Activities || it == HomeSection.Rediscover || it == HomeSection.JumpBackIn
        }
        val layout = HomeLayout.Default
            .withArrangement(
                order = listOf(HomeSection.Activities, HomeSection.Rediscover, HomeSection.JumpBackIn) + rest,
                pairs = mapOf(HomeSection.Rediscover to HomeSection.JumpBackIn),
            )
            .withUnits(HomeSection.Rediscover, 2)
        var shown by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(
                LocalMotionProfile provides MotionProfile.Full,
                LocalHomeGreetingOverride provides "",
            ) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                        key(shown) {
                            val controller = rememberStandaloneHomeEditController(layout)
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                HomeEditorialContent(
                                    activities = activities(),
                                    widgetGrid = jumpBackIn(),
                                    rediscover = rediscover(),
                                    editController = controller,
                                    sections = layout.sections,
                                    echoes = scenarios[shown].second,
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
        }
        scenarios.forEachIndexed { index, (name, _) ->
            shown = index
            repeat(8) {
                rule.mainClock.advanceTimeBy(1_000L)
                Thread.sleep(150)
            }
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "echoes-$name-$device-$theme.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private fun cover(name: String): String? = covers?.let { File(it, "$name-512.webp") }?.takeIf { it.isFile }?.path

    private fun echoes(day: EchoesDay, resources: android.content.res.Resources): HomeEchoes {
        val copy = EchoesCopy.of(day, resources)
        val urls = copy.all.mapNotNull { card ->
            val name = card.coverKey?.removePrefix("sample:") ?: return@mapNotNull null
            cover(name)?.let { card.key to it }
        }.toMap()
        return HomeEchoes(copy, urls, activeProfileId = "sample")
    }

    private fun jumpBackIn(): List<HomeWidgetCard> = listOf(
        "cheetah" to ("午后のソーダ" to "Sora Hayama"),
        "hippie" to ("再生" to "洛天依"),
        "camila" to ("C,XOXO" to "Camila Cabello"),
        "illit" to ("bomb" to "ILLIT"),
        "hannah" to ("Spring Ahead" to "KAll"),
        "kim" to ("关不住" to "伊能静"),
    ).map { (name, titles) ->
        HomeWidgetCard(
            stableId = "jbi:$name",
            entityType = MemoryEntityType.ALBUM,
            title = titles.first,
            subtitle = titles.second,
            coverArtUrl = cover(name),
            target = HomeWidgetTarget.AlbumDetail("subsonic:$name"),
        )
    }

    private fun rediscover(): List<HomeRediscoverItem> {
        val now = System.currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        fun item(name: String, album: String, artist: String, score: Float?, daysAway: Long, notes: Int = 0) =
            HomeRediscoverItem(
                albumId = MediaId.subsonic(name),
                albumName = album,
                artistName = artist,
                coverArtUrl = cover(name),
                score = score,
                scoreText = score?.let(::rediscoverScoreText),
                scoreKind = if (score != null) MemoryScoreKind.ALBUM_RATING else MemoryScoreKind.NONE,
                lastPlayedAt = now - daysAway * day,
                firstPlayedAt = null,
                playCount = 12,
                noteCount = notes,
            )
        return listOf(
            item("rachel", "Sunbather", "Rachel", 9.0f, 214),
            item("hollis2", "Hollis", "Hollis", null, 400, notes = 3),
            item("yaeji", "With A Hammer", "Yaeji", 8.2f, 120),
            item("ciacia", "Ciacia", "Ciacia", null, 95, notes = 1),
            item("f5ve", "Sequence 01", "F5VE", 7.5f, 800),
        )
    }

    private fun activities(): List<ActivityEvent> {
        val now = System.currentTimeMillis()
        // Enough for Activities' two default units in two columns (three fill only the first unit row and leave
        // the second empty, on main too: the box is 40 + 2 × 150 + 14dp whatever it holds).
        val rows = listOf(
            Triple(ActivityEntityType.ALBUM, "关不住", "伊能静"),
            Triple(ActivityEntityType.ARTIST, "Clairo", ""),
            Triple(ActivityEntityType.ALBUM, "Heaven or Las Vegas", "Cocteau Twins"),
            Triple(ActivityEntityType.ALBUM, "Titanic Rising", "Weyes Blood"),
            Triple(ActivityEntityType.ALBUM, "Charm", "Clairo"),
            Triple(ActivityEntityType.ARTIST, "Halsey", ""),
            Triple(ActivityEntityType.ALBUM, "夏 / 狂熱", "苏打绿"),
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
