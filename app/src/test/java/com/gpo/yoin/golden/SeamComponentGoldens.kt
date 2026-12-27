package com.gpo.yoin.golden

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.LyricCredit
import com.gpo.yoin.data.model.LyricCreditRole
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.shared.nowplaying.YoinAboutLinks
import com.gpo.yoin.ui.component.ExpressiveBackdropPaletteCache
import com.gpo.yoin.ui.component.LyricsDisplay
import com.gpo.yoin.ui.component.NoteMarkupText
import com.gpo.yoin.ui.component.backdropColorsFrom
import com.gpo.yoin.ui.detail.ScrapSticky
import com.gpo.yoin.ui.detail.StickyEditing
import com.gpo.yoin.ui.detail.StickyPile
import com.gpo.yoin.ui.detail.rememberScrapbookColors
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.memories.emblem.GrooveEmblem
import com.gpo.yoin.ui.memories.emblem.GrooveSamples
import com.gpo.yoin.ui.memories.emblem.GrooveSurface
import com.gpo.yoin.ui.memories.showcase.MemoryPalette
import com.gpo.yoin.ui.memories.showcase.MemoryPaletteSamples
import com.gpo.yoin.ui.nowplaying.AboutParagraph
import com.gpo.yoin.ui.nowplaying.AboutParagraphSection
import com.gpo.yoin.ui.nowplaying.AboutReceipt
import com.gpo.yoin.ui.nowplaying.DashedRule
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.ReceiptRow
import com.gpo.yoin.ui.nowplaying.nowPlayingAuroraBackground
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the components KMP package K5 moves into `:ui:components` behind the image / colour / platform seams:
 * backdrop artwork, lyrics, the About receipt, the album's stickies, note markup, the Groove emblem and memory
 * palette, and Now Playing's aurora backdrop. `app/src/test/goldens/SeamComponents/`.
 *
 * Covers are not loaded (no image in a golden run): the artwork shows its fallback over a backdrop coloured from a
 * fixed seed, as a cover's palette would colour it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Category(GoldenTest::class)
class SeamComponentGoldens {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "w440dp-h1000dp-notnight-xhdpi")
    @Test fun lightEn() = check("light", "en")

    @Config(qualifiers = "w440dp-h1000dp-night-xhdpi")
    @Test fun darkEn() = check("dark", "en")

    @Config(qualifiers = "zh-rCN-w440dp-h1000dp-notnight-xhdpi")
    @Test fun lightZh() = check("light", "zh")

    @Config(qualifiers = "zh-rCN-w440dp-h1000dp-night-xhdpi")
    @Test fun darkZh() = check("dark", "zh")

    private fun check(theme: String, lang: String) {
        Seeds.forEach { (key, seed) -> ExpressiveBackdropPaletteCache.put(key, backdropColorsFrom(seed, emptyList())) }
        rule.checkScenes("SeamComponents", theme, lang, scenes)
    }

    private val scenes = listOf(
        GoldenScene("backdrop-artwork", widthDp = 420, textual = true) { BackdropArtworks() },
        GoldenScene("lyrics", textual = true) { zh -> Lyrics(zh) },
        GoldenScene("about-receipt", textual = true) { zh -> Receipt(zh) },
        GoldenScene("scrapbook-stickies", textual = true) { zh -> Stickies(zh) },
        GoldenScene("note-markup", textual = true) { zh -> NoteMarkup(zh) },
        GoldenScene("groove-emblem", textual = true) { GrooveEmblems() },
        GoldenScene("memory-palette") { MemoryPalettes() },
        GoldenScene("aurora") { Aurora() },
    )

    private companion object {
        val Seeds = listOf(
            "golden:brown" to Color(0xFF8A6A50),
            "golden:red" to Color(0xFFE0452D),
            "golden:blue" to Color(0xFF4A6FA5),
            "golden:yellow" to Color(0xFFF4D23C),
        )
    }
}

@Composable
private fun BackdropArtworks() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WidgetBackdropArtwork("golden:brown", WidgetShapeKind.Album, "", true, Modifier.size(88.dp), kindTag = "EP")
            WidgetBackdropArtwork("golden:red", WidgetShapeKind.Song, "", true, Modifier.size(88.dp), explicit = true)
            WidgetBackdropArtwork("golden:blue", WidgetShapeKind.Playlist, "", true, Modifier.size(88.dp))
            WidgetBackdropArtwork("golden:yellow", WidgetShapeKind.Artist, "", true, Modifier.size(88.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WidgetBackdropArtwork(
                "golden:blue",
                WidgetShapeKind.Album,
                "",
                true,
                Modifier.size(120.dp),
                version = "Deluxe",
                explicit = true,
                kindTag = "Single",
            )
            WidgetBackdropArtwork(null, WidgetShapeKind.Album, "", false, Modifier.size(120.dp))
        }
    }
}

@Composable
private fun Lyrics(zh: Boolean) {
    val lines = (0 until 12).map { i ->
        LyricLine(startMs = 30_000L + i * 9_000L, text = if (zh) "纸灯笼，带我回家 第${i + 1}行" else "Paper lantern, take me home, line ${i + 1}")
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LyricsDisplay(
            lyrics = lines,
            positionMs = { 66_000L },
            modifier = Modifier.height(240.dp),
            fixedHeight = 240.dp,
            durationMs = 240_000L,
        )
        LyricsDisplay(lyrics = emptyList(), positionMs = { 0L }, modifier = Modifier.height(120.dp), loading = true, fixedHeight = 120.dp)
    }
}

private fun aboutEntry(text: String) = SongAboutEntry(
    titleKey = "t", artistKey = "a", albumKey = "al",
    titleDisplay = "东京晚安", artistDisplay = "子午线", albumDisplay = "玻璃果园",
    kind = SongAboutEntry.KIND_CANONICAL, entryKey = "review", promptText = null, titleText = null,
    answerText = text, createdAt = 0L, updatedAt = 0L,
)

@Composable
private fun Receipt(zh: Boolean) {
    val rows = if (zh) {
        listOf(ReceiptRow("作词", "林川"), ReceiptRow("作曲", "林川 / 周夜"), ReceiptRow("时长", "4:05"), ReceiptRow("码率", "1411 kbps"))
    } else {
        listOf(ReceiptRow("Lyrics", "Lin Chuan"), ReceiptRow("Music", "Lin Chuan / Zhou Ye"), ReceiptRow("Length", "4:05"), ReceiptRow("Bitrate", "1411 kbps"))
    }
    val credits = LyricCredits(
        roles = listOf(
            LyricCredit(if (zh) "作词" else "Lyricist", "林川", LyricCreditRole.Lyricist),
            LyricCredit(if (zh) "混音" else "Mixing", "Hiro Sato"),
            LyricCredit(if (zh) "吉他" else "Guitar", "周夜"),
        ),
    )
    val paragraph = if (zh) {
        AboutParagraph("乐评", "一首写给深夜末班车的歌：鼓点像车窗外掠过的路灯，副歌在第二遍时才真正落地。", aboutEntry("review"))
    } else {
        AboutParagraph("Review", "A song for the last train home: the drums pass like street lights, and the chorus only lands the second time.", aboutEntry("review"))
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AboutReceipt(rows = rows, credits = credits)
        DashedRule(modifier = Modifier.fillMaxWidth())
        // Gemini's paragraph ends in the song's links to other sites (YOI-154, YOI-169).
        AboutParagraphSection(
            paragraph = paragraph,
            links = YoinAboutLinks.forSong("Night Bus", "Hiro Sato", if (zh) "zh" else "en"),
        )
    }
}

@Composable
private fun Stickies(zh: Boolean) {
    val colors = rememberScrapbookColors(MaterialTheme.colorScheme)
    val editing = remember { StickyEditing(autoFocus = false) }
    val stickies = if (zh) {
        listOf(ScrapSticky("n1", "副歌第二遍的和声**一定**要听", -1.2f), ScrapSticky("n2", "- 开头的哼唱\n- 结尾的口琴", 0.8f))
    } else {
        listOf(ScrapSticky("n1", "Listen for the **second** chorus harmony", -1.2f), ScrapSticky("n2", "- the hummed intro\n- the harmonica outro", 0.8f))
    }
    StickyPile(stickies = stickies, editing = editing, colors = colors, onSave = { _, _ -> })
}

@Composable
private fun NoteMarkup(zh: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NoteMarkupText(
            text = if (zh) {
                "# 现场版要记得\n- [x] 开头那段哼唱\n- [ ] 第二段副歌的和声\n" +
                    "**这一句**每次都会跟着唱，像 [@Titanic Rising](yoin:album/applemusic:1?a=Weyes%20Blood) 的 _白天版本_。"
            } else {
                "# Remember at the show\n- [x] the hummed intro\n- [ ] the second chorus harmony\n" +
                    "I sing **this line** every time, like the _daytime take_ on [@Titanic Rising](yoin:album/applemusic:1?a=Weyes%20Blood)."
            },
            onMentionClick = {},
        )
        NoteMarkupText(
            text = if (zh) "未解析：[@Hannah Diamond](yoin:artist/spotify:hd) 保持纯文本。" else "Unresolved: [@Hannah Diamond](yoin:artist/spotify:hd) stays plain.",
            isMentionResolved = { false },
        )
    }
}

@Composable
private fun GrooveEmblems() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(GrooveSamples.M1, GrooveSamples.M2, GrooveSamples.M3).forEach { GrooveEmblem(it, 96.dp, GrooveSurface.Cover) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(GrooveSamples.M1, GrooveSamples.M2, GrooveSamples.M3, GrooveSamples.M4).forEach { GrooveEmblem(it, 48.dp, GrooveSurface.Bar) }
        }
    }
}

@Composable
private fun MemoryPalettes() {
    val dark = MaterialTheme.colorScheme.surface.run { red + green + blue } < 1.5f
    val palettes = listOf(
        MemoryPaletteSamples.M1, MemoryPaletteSamples.M2, MemoryPaletteSamples.M3, MemoryPaletteSamples.M4, MemoryPaletteSamples.M5,
        MemoryPalette.fromBackdrop(Color(0xFF8A6A50), Color(0xFFE2C27A)),
        MemoryPalette.fromBackdrop(Color(0xFFE2E2E2), Color(0xFF141C33)),
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        palettes.forEach { p ->
            val t = p.tones(dark)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(p.base, p.accent, p.deep, p.soft, t.ink, t.highlight, t.button, t.onButton, t.dot, t.tint).forEach { c ->
                    Box(Modifier.size(28.dp).background(c))
                }
            }
        }
    }
}

@Composable
private fun Aurora() {
    val cs = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(true, false).forEach { active ->
            Box(
                modifier = Modifier
                    .size(160.dp, 280.dp)
                    .nowPlayingAuroraBackground(
                        background = cs.background,
                        darkTop = cs.surfaceContainer,
                        accentColors = listOf(cs.primary, cs.secondary, cs.tertiary),
                        neighbourTop = cs.secondaryContainer,
                        neighbourBottom = cs.tertiaryContainer,
                        auroraActive = active,
                        pulseTrigger = null,
                        isPlaying = true,
                        pressActive = false,
                        gatherFocalRoot = { null },
                        burstFocalRoot = null,
                    ),
            ) {
                Box(Modifier.height(1.dp))
            }
        }
    }
}
