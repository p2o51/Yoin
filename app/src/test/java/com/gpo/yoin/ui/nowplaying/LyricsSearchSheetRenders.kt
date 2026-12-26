package com.gpo.yoin.ui.nowplaying

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberContainedSearchBarState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of the lyrics search (not a check: skipped unless YOIN_RENDER_OUT names a folder): at rest, a source
 * opened with More while a lyric is on its way, and still searching; phone and tablet, light and dark, and at rest in
 * the palettes of several covers. Opened from the lyrics search key, under a status bar and over a gesture bar.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LyricsSearchSheetRenders'`
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricsSearchSheetRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var state by mutableStateOf(LyricsSearchState())
    private var seed by mutableStateOf(Palettes.getValue("amber"))

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun phoneLight() = shots("phone-light", 412, 915, dark = false)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun phoneDark() = shots("phone-dark", 412, 915, dark = true)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = shots("tablet-light", 800, 1280, dark = false)

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-night-xhdpi")
    @Test fun tabletDark() = shots("tablet-dark", 800, 1280, dark = true)

    @Config(qualifiers = "en-w412dp-h915dp-notnight-xhdpi")
    @Test fun palettesLight() = palettes("light", dark = false)

    @Config(qualifiers = "en-w412dp-h915dp-night-xhdpi")
    @Test fun palettesDark() = palettes("dark", dark = true)

    private fun shots(device: String, widthDp: Int, heightDp: Int, dark: Boolean) {
        val dir = open(widthDp, heightDp, dark)
        save(File(dir, "$device-default.png"))

        rule.onAllNodesWithText("更多").onFirst().performClick()
        settle()
        save(File(dir, "$device-expanded.png"))

        state = state.copy(applyingCandidateKey = "qq:1")
        settle()
        rule.mainClock.advanceTimeBy(300)
        save(File(dir, "$device-loading.png"))

        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(17)
        settle()
        save(File(dir, "$device-end.png"))

        state = Rest.copy(
            loading = true,
            canRestoreOriginal = false,
            providers = Rest.providers.map { it.copy(results = emptyList()) },
            resultsQuery = null,
        )
        settle()
        save(File(dir, "$device-searching.png"))
    }

    private fun palettes(tone: String, dark: Boolean) {
        val dir = open(412, 915, dark)
        Palettes.forEach { (name, argb) ->
            seed = argb
            settle()
            save(File(dir, "palette-$name-$tone.png"))
        }
    }

    private fun open(widthDp: Int, heightDp: Int, dark: Boolean): File {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme(colorSchemeOverride = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = dark), darkTheme = dark) {
                ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                    val search = rememberContainedSearchBarState()
                    Box(Modifier.fillMaxSize()) {
                        LyricsActionBar(
                            actionInFlight = null, canTranslate = false, canSelect = false, canRecenter = false,
                            onSearchClick = {}, onTranslateClick = {}, onSelectClick = {}, onRecenterClick = {},
                            modifier = Modifier.offset(24.dp, 700.dp),
                            searchBarState = search,
                        )
                        LyricsSearchSheet(
                            state = state,
                            searchBarState = search,
                            onQueryChange = {},
                            onSearch = {},
                            onSelect = {},
                            onDismiss = {},
                        )
                    }
                }
            }
        }
        settle()
        state = Rest
        settle()
        val px = rule.density.density
        val bars = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, (STATUS_BAR * px).toInt(), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (GESTURE_BAR * px).toInt()))
            .build()
        rule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(window(), bars) }
        settle()
        return dir
    }

    // Idle in between: a window of its own is laid out only then.
    private fun settle() = repeat(6) {
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
    }

    private fun window(): View = ShadowDialog.getLatestDialog()!!.window!!.decorView

    /** The search's own window, with the gesture handle the system draws over it. */
    private fun save(file: File) {
        val decor = window()
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread {
            val canvas = Canvas(bitmap)
            decor.draw(canvas)
            val dp = rule.density.density
            val ink = Paint(Paint.ANTI_ALIAS_FLAG)
            ink.color = if (bitmap.getPixel(2, 2).luma() > 128) 0xCC000000.toInt() else 0xCCFFFFFF.toInt()
            val mid = decor.width / 2f
            val bottom = decor.height - 10 * dp
            canvas.drawRoundRect(mid - 54 * dp, bottom - 4 * dp, mid + 54 * dp, bottom, 2 * dp, 2 * dp, ink)
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun Int.luma(): Int = ((this shr 16 and 0xFF) * 3 + (this shr 8 and 0xFF) * 6 + (this and 0xFF)) / 10

    private companion object {
        const val STATUS_BAR = 40
        const val GESTURE_BAR = 24

        /** Seeds of covers of every kind: warm, cold, strong, pale, all but grey. */
        val Palettes = linkedMapOf(
            "amber" to 0xFFD98A1F.toInt(),
            "red" to 0xFFB3261E.toInt(),
            "olive" to 0xFF6B6B2E.toInt(),
            "teal" to 0xFF1F7A78.toInt(),
            "blue" to 0xFF2F5FB3.toInt(),
            "violet" to 0xFF6750A4.toInt(),
            "grey" to 0xFF7A7672.toInt(),
        )

        val Rest = LyricsSearchState(
            isOpen = true,
            query = "線香花火 ガガガSP",
            canRestoreOriginal = true,
            providerInUse = "netease",
            resultsQuery = "線香花火 ガガガSP",
            providers = listOf(
                found("qq", "線香花火" to "Gagaga SP / コザック前田", "線香花火" to "Gagaga SP / コザック前田", "線香花火 feat. 幾田りら" to "佐藤千亜妃 / 幾田りら"),
                found("netease", "線香花火" to "ガガガSP", "線香花火" to "ガガガSP", "線香花火" to "スピカ", "朋友关系" to "6SP"),
                found("huawei", "線香花火" to "富田栞(トミタ栞)", "線香花火" to "H△G/田中美海", "線香花火" to "ガガガSP"),
                found("lrclib", "線香花火" to "ガガガSP", "線香花火" to "Gagaga SP", "線香花火" to "ガガガSP"),
            ),
        )

        fun found(provider: String, vararg songs: Pair<String, String>) = LyricsSearchProviderUi(
            provider,
            songs.mapIndexed { i, (title, artist) -> LyricsSearchResultUi(provider, "$i", title, artist) },
        )
    }
}
