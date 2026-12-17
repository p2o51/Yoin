package com.gpo.yoin.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gpo.yoin.data.album.AlbumScrapbookAlbumNote
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.album.AlbumScrapbookPlays
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumScrapbookPage
import com.gpo.yoin.ui.detail.AlbumScrapbookUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.detail.AlbumTopHeader
import com.gpo.yoin.ui.detail.albumTornCardColor
import com.gpo.yoin.ui.detail.DetailBackButtonFace
import com.gpo.yoin.ui.detail.buildAlbumScrapbook
import com.gpo.yoin.ui.detail.rememberScrapbookColors
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders for the Torn (撕纸) top seam prototype (not a check: skipped unless YOIN_RENDER_OUT names a
 * folder). The album scrapbook under its header at rest / opening / scrolled in Torn, Dots and Tide, light and
 * dark; the Memories month-decks top bar (ported from the YOI-96 prototype) with its current fade and with Torn;
 * and the tear at 3× density for a close look at the white core.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*TornSeamRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TornSeamRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @After
    fun resetStyle() {
        SeamTopPreference.preview(null)
    }

    // The Pixel Tablet's density (320dpi): 2 px per dp.
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun albumLight() = album("light", widthDp = 412)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun albumDark() = album("dark", widthDp = 412)

    // The Pixel Tablet in landscape: the long edge (upright, this book fits the screen and cannot scroll).
    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun albumTabletLight() = album("tablet-light", widthDp = 1280, heightDp = 800, styles = listOf(SeamTopStyle.Torn))

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun decksLight() = decks("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun decksDark() = decks("dark")

    // 3×: the tear's core at a phone's density, for the close-up.
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun closeUpLight() = album("3x-light", widthDp = 412, styles = listOf(SeamTopStyle.Torn), states = listOf(State.Scrolled))

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun closeUpDark() = album("3x-dark", widthDp = 412, styles = listOf(SeamTopStyle.Torn), states = listOf(State.Scrolled))

    // The first round's warm, flat dark core, beside the fibre one above.
    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun closeUpDarkFelt() {
        SeamTorn.feltDarkCore = true
        try {
            album("3x-dark-felt", widthDp = 412, styles = listOf(SeamTopStyle.Torn), states = listOf(State.Scrolled))
        } finally {
            SeamTorn.feltDarkCore = false
        }
    }

    /** How far the page is scrolled, dp: nothing, a third of the way through the tear's reveal, well past it. */
    private enum class State(val file: String, val scrollDp: Float) {
        Rest("rest", 0f),
        Opening("opening", 11f),
        Scrolled("scrolled", 300f),
    }

    private fun album(
        theme: String,
        widthDp: Int,
        heightDp: Int = 915,
        styles: List<SeamTopStyle> = listOf(SeamTopStyle.Torn, SeamTopStyle.Dots, SeamTopStyle.Tide),
        states: List<State> = State.entries,
    ) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        var generation by mutableStateOf(0)
        var card by mutableStateOf(false)
        lateinit var scroll: ScrollState
        rule.setContent {
            val dark = isSystemInDarkTheme()
            val scheme = remember(dark) { ExpressiveColorSchemeFactory.fromSeed(CoverSeed, dark) }
            YoinTheme(colorSchemeOverride = scheme, darkTheme = dark) {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    androidx.compose.runtime.key(generation) {
                        scroll = rememberScrollState()
                        AlbumScrapbookScene(scroll, card)
                    }
                }
            }
        }
        // Torn: the header is a card of its own colour, as the album page now does it (albumTornCardColor).
        for (style in styles) {
            val withCard = style == SeamTopStyle.Torn
            SeamTopPreference.preview(style)
            for (state in states) {
                rule.runOnIdle {
                    card = withCard
                    generation++
                }
                settle(1_500L)
                val px = with(rule.density) { state.scrollDp.dp.toPx() }
                rule.runOnIdle { scroll.dispatchRawDelta(px) }
                settle(1_500L)
                val name = "album-${state.file}-${style.key}-$theme.png"
                save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, name))
            }
        }
    }

    private fun decks(theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        root!!.mkdirs()
        rule.mainClock.autoAdvance = false
        var variant by mutableStateOf(Decks.Fade)
        var generation by mutableStateOf(0)
        lateinit var scroll: ScrollState
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    androidx.compose.runtime.key(generation, variant) {
                        scroll = rememberScrollState()
                        DecksScene(variant = variant, scroll = scroll)
                    }
                }
            }
        }
        for (next in Decks.entries) {
            for (state in State.entries) {
                rule.runOnIdle {
                    variant = next
                    generation++
                }
                settle(1_000L)
                // A deck's foot, not the gap between two months, under the bar once scrolled.
                val dp = if (state == State.Scrolled) DecksScrolled else state.scrollDp
                val px = with(rule.density) { dp.dp.toPx() }
                rule.runOnIdle { scroll.dispatchRawDelta(px) }
                settle(1_000L)
                val name = "decks-${state.file}-${next.file}-$theme.png"
                save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, name))
            }
        }
    }

    private fun settle(ms: Long) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ── the album page, scrapbook side ─────────────────────────────────────────────────────────────────

    /**
     * The album page as it stands on page 2: the wash, the real header with its page dots, then the paper.
     * [card]: the header is a card of its own colour ([albumTornCardColor]) instead of the wash, as the app
     * does under Torn, and the tear is painted in it.
     */
    @Composable
    private fun AlbumScrapbookScene(scroll: ScrollState, card: Boolean) {
        val content = remember { album() }
        val book = remember { buildAlbumScrapbook(content, scrapbookData(), NOW) }
        val scheme = MaterialTheme.colorScheme
        val cardColor = if (card) albumTornCardColor(scheme) else Color.Unspecified
        ExpressivePageBackground(accentColor = scheme.primary) {
            Column(Modifier.fillMaxSize()) {
                AlbumTopHeader(
                    modifier = if (card) Modifier.background(cardColor) else Modifier,
                    albumName = content.albumName,
                    albumVersion = null,
                    albumExplicit = false,
                    releaseType = null,
                    artistName = content.artistName,
                    releaseDate = "19.4.5",
                    titleColor = scheme.primary,
                    accentText = scheme.secondary,
                    pageFraction = { 1f },
                    selectedPage = 1,
                    pageCount = 2,
                    onPageClick = {},
                    onBackClick = {},
                )
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalSeamTornCard provides cardColor) {
                    AlbumScrapbookPage(
                        state = AlbumScrapbookUiState.Ready(book),
                        content = content,
                        colors = rememberScrapbookColors(scheme),
                        currentTrackId = null,
                        pageOffset = { 0f },
                        onSongClick = {},
                        onNoteMomentClick = { _, _ -> },
                        onEditReview = {},
                        scrollState = scroll,
                        backlinks = emptyList(),
                        shareable = false,
                    )
                    }
                }
            }
        }
    }

    private fun t(n: Int) = MediaId("spotify", "t$n")

    private fun album(): AlbumDetailUiState.Content {
        val titles = listOf(
            "A Lot's Gonna Change", "Andromeda", "Everyday", "Something to Believe", "Titanic Rising",
            "Movies", "Mirror Forever", "Wild Time", "Picture Me Better", "Nearer to Thee",
        )
        return AlbumDetailUiState.Content(
            albumId = "spotify:titanic-rising",
            albumName = "Titanic Rising",
            artistName = "Weyes Blood",
            artistId = null,
            coverArtId = null,
            coverArtUrl = null,
            year = 2019,
            songCount = titles.size,
            totalDuration = 2_520,
            songs = titles.mapIndexed { i, title -> AlbumSong("spotify:t${i + 1}", title, "Weyes Blood", i + 1, 220 + i * 13, isStarred = false) },
            userRating = 9.1f,
            userReview = "整张像在水下看一部老电影。Movies 那段弦乐升起来的时候，房间都变大了。",
            averageTrackRating = 8.8f,
            ratedTrackCount = 3,
            ratedSongIds = setOf("spotify:t1", "spotify:t2", "spotify:t6"),
        )
    }

    private fun scrapbookData() = AlbumScrapbookData(
        ratings = mapOf(t(1) to 9.4f, t(2) to 8.7f, t(6) to 9.6f),
        notes = mapOf(
            t(1) to listOf(AlbumScrapbookNote("n1", "第一句就把人按进温水里", 21_000, 1)),
            t(2) to listOf(AlbumScrapbookNote("n2", "副歌的和声像从很远的地方飘过来", 95_000, 2)),
            t(6) to listOf(
                AlbumScrapbookNote("n3", "三分半那里弦乐整个涌上来，像银幕亮了", 212_000, 3),
                AlbumScrapbookNote("n4", "结尾一直不想让它停", 330_000, 4),
            ),
            t(9) to listOf(AlbumScrapbookNote("n5", "适合傍晚一个人走回家", 140_000, 5)),
        ),
        albumNotes = listOf(
            AlbumScrapbookAlbumNote("an1", "第一次听是在去海边的电车上，窗外一直在下雨。", updatedAt = 3L, createdAt = 3L),
            AlbumScrapbookAlbumNote("an2", "封面那间沉在水里的卧室，就是这张专辑的声音。", updatedAt = 4L, createdAt = 4L),
        ),
        plays = AlbumScrapbookPlays(count = 42, firstPlayedAt = NOW - 300L * DAY, lastPlayedAt = NOW - 2L * DAY),
    )

    // ── the Memories month decks (YOI-96 prototype's list, top bar ported as is) ──────────────────────────

    /** The decks page's top bar: as the prototype has it, or torn (a card in the theme's tonal colour). */
    private enum class Decks(val file: String) { Fade("fade"), Torn("torn") }

    /**
     * The decks list under its bar. [Decks.Fade]: the prototype's ListBar as it is (80dp of surface that fades
     * over its last quarter, the list scrolling under it). The Torn ones: the same bar, solid, with the seam.
     */
    @Composable
    private fun DecksScene(variant: Decks, scroll: ScrollState) {
        val surface = MaterialTheme.colorScheme.surface
        Box(Modifier.fillMaxSize().background(surface)) {
            if (variant != Decks.Fade) {
                val card = MaterialTheme.colorScheme.secondaryContainer
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().height(DecksBar).background(card)) { DecksBarRow() }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .seamDissolveViewport(
                                background = SeamBackground(listOf(surface)),
                                style = SeamTopStyle.Torn,
                                tornSeed = 96,
                                tornFace = card,
                            ) { scroll.value.toFloat() }
                            .verticalScroll(scroll),
                    ) {
                        Spacer(Modifier.height(DecksListTop - DecksBar))
                        Months()
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    Spacer(Modifier.height(DecksListTop))
                    Months()
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(DecksBar)
                        .background(Brush.verticalGradient(0f to surface, 0.75f to surface, 1f to surface.copy(alpha = 0f))),
                )
                DecksBarRow()
            }
        }
    }

    @Composable
    private fun DecksBarRow() {
        val scheme = MaterialTheme.colorScheme
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DetailBackButtonFace(containerColor = scheme.surfaceContainerHighest, contentColor = scheme.onSurface)
            Spacer(Modifier.width(8.dp))
            Text(
                "全部记忆",
                style = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
                color = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text("37 张", style = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.sp), color = scheme.onSurfaceVariant)
        }
    }

    @Composable
    private fun ColumnScope.Months() {
        DeckMonths.forEach { month -> MonthRow(month) }
        Spacer(Modifier.height(600.dp))
    }

    @Composable
    private fun MonthRow(month: DeckMonth) {
        val scheme = MaterialTheme.colorScheme
        val dark = isSystemInDarkTheme()
        Box(Modifier.fillMaxWidth().height(CardH + 64.dp)) {
            Box(Modifier.offset(x = 20.dp).size(CardW, CardH + 20.dp)) {
                month.colors.take(3).indices.reversed().forEach { k ->
                    val (a, b) = month.colors[k]
                    val depth = k.toFloat()
                    val scale = 1f - 0.035f * depth
                    Box(
                        Modifier
                            .zIndex(-depth)
                            .offset(y = 9.dp * depth)
                            .size(CardW, CardH)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                rotationZ = listOf(0f, -1.4f, 1.1f)[k]
                                transformOrigin = TransformOrigin(0.5f, 0f)
                            }
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.linearGradient(listOf(a, b))),
                    ) {
                        // The card face: a cover square and two lines of words.
                        Column(Modifier.padding(14.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(CardW - 28.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(lerp(a, Color.Black, 0.25f)),
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                month.headline,
                                style = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
                                color = Color.White,
                            )
                            Text(month.artist, style = TextStyle(fontSize = 11.sp), color = Color.White.copy(alpha = 0.75f))
                        }
                        if (k > 0) Box(Modifier.fillMaxSize().background(lerp(scheme.surface, a, if (dark) 0.22f else 0.55f).copy(alpha = 0.64f)))
                    }
                }
            }
            Column(Modifier.offset(x = 20.dp + CardW + 20.dp, y = 2.dp).width(176.dp)) {
                Text(
                    month.label,
                    style = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 27.sp),
                    color = scheme.onSurface,
                )
                Text("${month.count} 张", style = TextStyle(fontSize = 13.sp), color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(18.dp))
                month.rest.forEach { (title, artist) ->
                    Row(Modifier.padding(bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(scheme.surfaceContainerHighest))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(title, style = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp), color = scheme.onSurface, maxLines = 1)
                            Text(artist, style = TextStyle(fontSize = 11.5.sp), color = scheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    private class DeckMonth(
        val label: String,
        val count: Int,
        val headline: String,
        val artist: String,
        val colors: List<Pair<Color, Color>>,
        val rest: List<Pair<String, String>>,
    )

    private companion object {
        const val NOW = 1_791_000_000_000L
        const val DAY = 86_400_000L

        /** A warm brick red, as an album cover's seed. */
        const val CoverSeed = 0xFFB5543A.toInt()

        const val DecksScrolled = 250f
        val DecksBar = 80.dp
        val DecksListTop = 92.dp
        val CardW = 172.dp
        val CardH = CardW / 0.59f

        val DeckMonths = listOf(
            DeckMonth(
                "十二月", 6, "沉在水里的卧室", "Weyes Blood",
                listOf(Color(0xFF2F6F8F) to Color(0xFF173B57), Color(0xFFB5543A) to Color(0xFF7A2E22), Color(0xFFD9A441) to Color(0xFF9C6B1E)),
                listOf("关不住" to "伊能静", "Heaven or Las Vegas" to "Cocteau Twins", "小情歌" to "苏打绿"),
            ),
            DeckMonth(
                "十一月", 4, "傍晚的电车", "Tuno桐音",
                listOf(Color(0xFF7A5CFF) to Color(0xFF3F2E99), Color(0xFF2FA58A) to Color(0xFF1E6F86), Color(0xFFFF59CD) to Color(0xFFD9479F)),
                listOf("Oil of Every Pearl's Un-Insides" to "SOPHIE", "Garlands" to "Cocteau Twins", "日常" to "何欣穗"),
            ),
            DeckMonth(
                "十月", 3, "一个人走回家", "何欣穗",
                listOf(Color(0xFFE0702E) to Color(0xFF8F3A14), Color(0xFF192396) to Color(0xFF4253D6), Color(0xFF9113FF) to Color(0xFF5B2BD0)),
                listOf("Front Row Seat" to "Weyes Blood", "分裂" to "伊能静"),
            ),
        )
    }
}
