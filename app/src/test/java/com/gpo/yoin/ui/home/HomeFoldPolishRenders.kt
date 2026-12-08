package com.gpo.yoin.ui.home

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.data.memory.MemoryGridScale
import com.gpo.yoin.data.memory.buildMemoryGrid
import com.gpo.yoin.data.memory.memoryLedgerStats
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.echoes.EchoesCopy
import com.gpo.yoin.ui.echoes.EchoesSamples
import com.gpo.yoin.ui.echoes.HomeEchoes
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.memories.ledger.LedgerProfile
import com.gpo.yoin.ui.memories.ledger.MemoryLedgerState
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Home on a foldable (YOI-53; not a check: skipped unless YOIN_RENDER_OUT names a folder):
 * Recently Added in half a two-column row (its tracks in two columns), 回响 / Echoes' pager at rest and
 * mid-swipe (the tide on its edges, as the half shelves have it) and All Memories' rated albums (the score
 * a band label). The inner screen landscape (two columns) and portrait (one). Files are
 * `<YOIN_RENDER_OUT>/<YOIN_RENDER_TAG>-<size>-<theme>-<state>.png`; covers come from YOIN_ECHOES_COVERS
 * (`<name>-512.webp`).
 *
 * `YOIN_RENDER_OUT=/path YOIN_ECHOES_COVERS=/path YOIN_RENDER_TAG=after ./gradlew :app:testDebugUnitTest --tests '*HomeFoldPolishRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeFoldPolishRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_ECHOES_COVERS")?.let(::File)
    private val tag: String = System.getenv("YOIN_RENDER_TAG") ?: "now"

    // The inner screen (2208 × 1840 @420dpi ≈ 841 × 701dp), drawn taller so every section is in one frame.
    @Config(qualifiers = "w841dp-h1500dp-notnight-xhdpi")
    @Test fun foldLandscapeLight() = render("fold-841", 841, 1500, "light")

    @Config(qualifiers = "w841dp-h1500dp-night-xhdpi")
    @Test fun foldLandscapeDark() = render("fold-841", 841, 1500, "dark")

    @Config(qualifiers = "w673dp-h1500dp-notnight-xhdpi")
    @Test fun foldPortraitLight() = render("fold-673", 673, 1500, "light")

    @Config(qualifiers = "w673dp-h1500dp-night-xhdpi")
    @Test fun foldPortraitDark() = render("fold-673", 673, 1500, "dark")

    private fun render(size: String, widthDp: Int, heightDp: Int, theme: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val resources = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val echoes = echoes(resources)
        // Recently Added beside Recently Played, one unit (51's screenshot), then 回响 and All Memories, each a full row.
        val first = listOf(HomeSection.RecentlyAdded, HomeSection.RecentlyPlayed, HomeSection.Rediscover, HomeSection.MemoryGrid)
        val layout = HomeLayout.Default.withArrangement(
            order = first + HomeLayout.Default.enabledSections.filterNot { it in first },
            pairs = mapOf(HomeSection.RecentlyAdded to HomeSection.RecentlyPlayed),
        ).withUnits(HomeSection.RecentlyAdded, 1)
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
                                activities = emptyList(),
                                editController = controller,
                                sections = layout.sections,
                                recentlyAddedTracks = tracks(),
                                recentlyAddedAlbums = albums(listOf("halsey", "soda", "annie", "tuno", "clairo", "sophie")),
                                recentlyPlayed = albums(listOf("cocteau", "weyes", "rachel", "yaeji", "f5ve", "hannah")),
                                echoes = echoes,
                                memoryLedger = ledger(),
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
        settle()
        save(dir, "$tag-$size-$theme-rest")

        // 回响's pager held a third of the way to its next card: both edges cut mid-swipe.
        val title = echoes.copy.cards.first().title
        rule.onAllNodesWithText(title, substring = true).onFirst().performTouchInput {
            down(center)
            moveBy(Offset(-24f, 0f))
            moveBy(Offset(-width * .14f, 0f))
            moveBy(Offset(-width * .14f, 0f))
        }
        repeat(6) { rule.mainClock.advanceTimeByFrame() }
        save(dir, "$tag-$size-$theme-echoes-swipe")
    }

    private fun settle() {
        repeat(8) {
            rule.mainClock.advanceTimeBy(1_000L)
            Thread.sleep(150)
        }
    }

    private fun save(dir: File, name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun cover(name: String): String? = covers?.let { File(it, "$name-512.webp") }?.takeIf { it.isFile }?.path

    private fun echoes(resources: android.content.res.Resources): HomeEchoes {
        val copy = EchoesCopy.of(EchoesSamples.day(zh = false), resources)
        val urls = copy.all.mapNotNull { card ->
            val name = card.coverKey?.removePrefix("sample:") ?: return@mapNotNull null
            cover(name)?.let { card.key to it }
        }.toMap()
        return HomeEchoes(copy, urls, activeProfileId = "sample")
    }

    private fun tracks(): List<Track> = listOf(
        Triple("illit", "Magnetic", "ILLIT"),
        Triple("hippie", "热烈之后", "希林娜依·高"),
        Triple("kim", "枉梏", "希林娜依·高"),
        Triple("camila", "I LUV IT", "Camila Cabello"),
        Triple("cheetah", "午後のソーダ", "Sora Hayama"),
        Triple("ciacia", "Ciacia", "Ciacia"),
        Triple("hollis2", "Hollis", "Hollis"),
        Triple("weyes", "Andromeda", "Weyes Blood"),
        Triple("tuno", "南北", "Tuno"),
        Triple("annie", "关不住", "伊能静"),
        Triple("hannah", "Spring Ahead", "KAll"),
        Triple("soda", "夏 / 狂熱", "苏打绿"),
    ).mapIndexed { i, (cover, title, artist) ->
        Track(
            id = MediaId.subsonic("t$i"),
            title = title,
            artist = artist,
            artistId = null,
            album = null,
            albumId = null,
            coverArt = cover(cover)?.let(CoverRef::Url),
            durationSec = null,
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
    }

    private fun albums(names: List<String>): List<Album> = names.mapIndexed { i, name ->
        Album(
            id = MediaId.subsonic("a-$name"),
            name = name.replaceFirstChar { it.uppercase() } + " " + (i + 1),
            artist = "Artist ${i + 1}",
            artistId = null,
            coverArt = cover(name)?.let(CoverRef::Url),
            songCount = null,
            durationSec = null,
            year = null,
            genre = null,
            releaseType = if (i == 1) ReleaseType.EP else null,
        )
    }

    /** Scored albums (one of them an Apple Music EP, so its band says both) over a few months of notes. */
    private fun ledger(): MemoryLedgerState {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val albums = listOf(
            Triple("weyes", "Titanic Rising", "Weyes Blood"),
            Triple("sophie", "Oil of Every Pearl's Un-Insides", "SOPHIE"),
            Triple("illit", "SUPER REAL ME - EP", "ILLIT"),
            Triple("rachel", "Sunbather", "Rachel"),
            Triple("halsey", "The Great Impersonator", "Halsey"),
            Triple("yaeji", "With A Hammer", "Yaeji"),
            Triple("f5ve", "Sequence 01 - Single", "F5VE"),
            Triple("clairo", "Charm", "Clairo"),
        ).mapIndexed { i, (cover, name, artist) ->
            val apple = name.endsWith(" - EP") || name.endsWith(" - Single")
            MemoryLedgerAlbum(
                profileId = "demo",
                provider = if (apple) MediaId.PROVIDER_APPLE_MUSIC else MediaId.PROVIDER_SUBSONIC,
                albumId = "m$i-$cover",
                name = name,
                artist = artist,
                coverKey = null,
            ) to cover
        }
        val scores = listOf(8.0f, 4.0f, 8.5f, 7.1f, 9.0f, 6.5f, 7.8f, 8.2f)
        val days = listOf(0, 2, 5, 9, 14, 20, 27, 33, 41, 48, 56, 63, 77, 90, 104)
        fun at(back: Int) = today.minusDays(back.toLong()).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
        val notes = days.mapIndexed { i, back ->
            MemoryLedgerEntry(
                id = "note-$i",
                kind = MemoryLedgerKind.Review,
                at = at(back),
                profileId = "demo",
                album = albums[i % albums.size].first,
                text = "Note $i",
            )
        }
        val rated = albums.mapIndexed { i, (album, _) ->
            MemoryLedgerEntry(
                id = "score-$i",
                kind = MemoryLedgerKind.AlbumRating,
                at = at(i * 3 + 1),
                profileId = "demo",
                album = album,
                score = scores[i],
            )
        }
        val entries = (notes + rated).sortedByDescending { it.at }
        val firstDay = WeekFields.of(Locale.getDefault()).firstDayOfWeek
        return MemoryLedgerState(
            entries = entries,
            stats = memoryLedgerStats(entries),
            grid = buildMemoryGrid(entries, today, zone, firstDay, scale = MemoryGridScale.Week),
            coverUrls = albums.mapNotNull { (album, name) -> cover(name)?.let { album.key to it } }.toMap(),
            profiles = listOf(LedgerProfile("demo", "Yoin", 0, ProviderKind.SUBSONIC, isActive = true)),
            activeProfileId = "demo",
            today = today,
            zone = zone,
        )
    }
}
