package com.gpo.yoin.ui.detail

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.album.AlbumScrapbookAlbumNote
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.album.AlbumScrapbookPlays
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.golden.GoldenTest
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of album links (not a check: skipped unless YOIN_RENDER_OUT names a folder): the dashed hint on an
 * empty scrapbook, the 链接到… picker, and a linked album showing the other copy's notes, each light and dark, in
 * Chinese and English, into `<YOIN_RENDER_OUT>/album-link-<scene>-<theme>-<lang>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*AlbumLinkRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlbumLinkRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("AlbumLink")

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun hintLightZh() = render("hint", "light", "zh") { Hint() }

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun hintDarkZh() = render("hint", "dark", "zh") { Hint() }

    @Config(qualifiers = "w393dp-h852dp-notnight")
    @Test fun hintLightEn() = render("hint", "light", "en") { Hint() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun pickerLightZh() = render("picker", "light", "zh") { Picker() }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun pickerDarkZh() = render("picker", "dark", "zh") { Picker() }

    @Config(qualifiers = "w393dp-h852dp-notnight")
    @Test fun pickerLightEn() = render("picker", "light", "en") { Picker() }

    @Category(GoldenTest::class)
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-notnight")
    @Test fun linkedLightZh() = render("linked", "light", "zh") { Linked(zh = true) }

    @Config(qualifiers = "zh-rCN-w393dp-h852dp-night")
    @Test fun linkedDarkZh() = render("linked", "dark", "zh") { Linked(zh = true) }

    @Config(qualifiers = "w393dp-h852dp-notnight")
    @Test fun linkedLightEn() = render("linked", "light", "en") { Linked(zh = false) }

    private fun render(scene: String, theme: String, lang: String, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", dir != null)
        dir!!.mkdirs()
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 393, heightDp = 852) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(top = 32.dp),
                    ) { content() }
                }
            }
        }
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        Goldens.saveRender(bitmap, File(dir, "album-link-$scene-$theme-$lang.png"), "AlbumLink/$scene-$theme-$lang")
    }

    // ── scenes ──────────────────────────────────────────────────────────────────────────────────────────

    @Composable
    private fun Hint() {
        val content = album()
        val hint = AlbumLinkHint(
            albumId = "spotify:lover-2",
            name = "Lover",
            artist = "Taylor Swift",
            year = 2019,
            notes = 3,
            ratings = 1,
            plays = 0,
        )
        Page(content, buildAlbumScrapbook(content, AlbumScrapbookData.Empty, NOW, linkHint = hint))
    }

    @Composable
    private fun Linked(zh: Boolean) {
        val content = album().copy(
            userRating = 8.6f,
            userReview = if (zh) "整张最喜欢的还是后半段，Cornelia Street 每次都听到结尾。" else "The back half is the one. Cornelia Street, every time, to the end.",
            averageTrackRating = 8.9f,
            ratedTrackCount = 2,
            ratedSongIds = setOf("spotify:t3", "spotify:t9"),
        )
        // What the other copy holds, laid onto this one's tracks (AlbumDetailViewModel does it through the link).
        val data = AlbumScrapbookData(
            ratings = mapOf(t(3) to 9.2f, t(9) to 8.6f),
            notes = mapOf(
                t(3) to listOf(
                    AlbumScrapbookNote(
                        "n1",
                        if (zh) "副歌那一下转调，像窗户突然被推开" else "That key change in the chorus, like a window thrown open",
                        62_000,
                        1,
                    ),
                ),
                t(9) to listOf(
                    AlbumScrapbookNote(
                        "n2",
                        if (zh) "“I'd never walk Cornelia Street again”——这句之后整首歌都安静了" else "After that line the whole song goes quiet",
                        171_000,
                        2,
                    ),
                ),
            ),
            albumNotes = listOf(
                AlbumScrapbookAlbumNote(
                    "an1",
                    if (zh) "第一次听是在去机场的出租车上。" else "First heard it in a cab to the airport.",
                    updatedAt = 3L,
                    createdAt = 3L,
                ),
            ),
            plays = AlbumScrapbookPlays(count = 18, firstPlayedAt = NOW - 120L * DAY, lastPlayedAt = NOW - 3L * DAY),
            linked = listOf(MediaId("spotify", "lover-2")),
        )
        Page(content, buildAlbumScrapbook(content, data, NOW, linkedNames = listOf("Lover")))
    }

    @Composable
    private fun Picker() {
        val state = AlbumLinkPickerState(
            rows = listOf(
                AlbumLinkPickerRow("spotify:lover-2", "Lover", "Taylor Swift", 2019, null, notes = 3, ratings = 1, plays = 12, likely = true),
                AlbumLinkPickerRow("spotify:lover-live", "Lover (Live From Paris)", "Taylor Swift", 2023, null, 1, 0, 2, likely = true),
                AlbumLinkPickerRow("spotify:midnights", "Midnights", "Taylor Swift", 2022, null, 5, 4, 30, likely = false),
                AlbumLinkPickerRow("spotify:folklore", "folklore", "Taylor Swift", 2020, null, 2, 6, 41, likely = false),
                AlbumLinkPickerRow("spotify:charm", "Charm", "Clairo", 2024, null, 2, 1, 0, likely = false),
            ),
        )
        // The sheet as it opens over the page: a scrim, then the sheet's own surface with its handle.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(top = 8.dp),
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .padding(vertical = 14.dp)
                            .size(width = 32.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                    )
                }
                AlbumLinkPickerContent(state = state, onQueryChange = {}, onPick = {})
            }
        }
    }

    @Composable
    private fun Page(content: AlbumDetailUiState.Content, book: AlbumScrapbook) {
        AlbumScrapbookPage(
            state = AlbumScrapbookUiState.Ready(book),
            content = content,
            colors = rememberScrapbookColors(MaterialTheme.colorScheme),
            currentTrackId = null,
            pageOffset = { 0f },
            onSongClick = {},
            onNoteMomentClick = { _, _ -> },
            onEditReview = {},
            backlinks = emptyList(),
        )
    }

    private fun t(n: Int) = MediaId("spotify", "t$n")

    private fun album(): AlbumDetailUiState.Content {
        val titles = listOf(
            "I Forgot That You Existed", "Cruel Summer", "Lover", "The Man", "The Archer", "I Think He Knows",
            "Miss Americana & The Heartbreak Prince", "Paper Rings", "Cornelia Street", "Death By A Thousand Cuts",
        )
        return AlbumDetailUiState.Content(
            albumId = "spotify:lover-1",
            albumName = "Lover",
            artistName = "Taylor Swift",
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = 2019,
            songCount = titles.size,
            totalDuration = 2_400,
            songs = titles.mapIndexed { i, title -> AlbumSong("spotify:t${i + 1}", title, "Taylor Swift", i + 1, 200 + i * 9, isStarred = false) },
        )
    }

    private companion object {
        const val NOW = 1_791_000_000_000L
        const val DAY = 86_400_000L
    }
}
