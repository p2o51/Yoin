package com.gpo.yoin.ui.memories.cards

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * YOI-96 round 3 review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder): All Memories as
 * month decks ([MonthDecksProto]) — the list, December opened (its single in focus), its end with the fold hint,
 * the open and fold as frames, and the tablet. Files are `<YOIN_RENDER_OUT>/r3-*.png`; covers and the CJK serif
 * as in MemoryCardsProtoRenders.
 *
 * `YOIN_RENDER_OUT=… YOIN_CARDS_COVERS=… YOIN_CARDS_SERIF=~/Library/Fonts ./gradlew :app:testDebugUnitTest --tests '*MemoryDecksProtoRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MemoryDecksProtoRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_CARDS_COVERS")?.let(::File)
    private val serif: File? = System.getenv("YOIN_CARDS_SERIF")?.let(::File)
    private lateinit var deck: CardsDeck

    private fun open(t: Float, position: Float = 0f, pull: Int = 0) =
        MonthDeckMotion(t = t, position = position, pull = pull.dp)

    // ── the three states, phone ──

    @Config(qualifiers = PhoneLight)
    @Test fun listLight() = render("r3-list-phone-light") { MonthDecksProto(deck) }

    @Config(qualifiers = PhoneDark)
    @Test fun listDark() = render("r3-list-phone-dark") { MonthDecksProto(deck) }

    @Config(qualifiers = PhoneLight)
    @Test fun openLight() = render("r3-open-phone-light") { MonthDecksProto(deck, December, open(1f, 1f)) }

    @Config(qualifiers = PhoneDark)
    @Test fun openDark() = render("r3-open-phone-dark") { MonthDecksProto(deck, December, open(1f, 1f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun endLight() = render("r3-end-phone-light") { MonthDecksProto(deck, December, open(1f, 3f)) }

    @Config(qualifiers = PhoneDark)
    @Test fun endDark() = render("r3-end-phone-dark") { MonthDecksProto(deck, December, open(1f, 3f)) }

    // ── expand: tap, lift, dim, fan, settle ──

    @Config(qualifiers = PhoneLight)
    @Test fun expand1() = render("r3-expand-1") { MonthDecksProto(deck, December, open(0.08f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand2() = render("r3-expand-2") { MonthDecksProto(deck, December, open(0.15f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand3() = render("r3-expand-3") { MonthDecksProto(deck, December, open(0.34f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand4() = render("r3-expand-4") { MonthDecksProto(deck, December, open(0.48f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand5() = render("r3-expand-5") { MonthDecksProto(deck, December, open(0.64f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand6() = render("r3-expand-6") { MonthDecksProto(deck, December, open(1f)) }

    // ── collapse: pull past the end, fold, land ──

    @Config(qualifiers = PhoneLight)
    @Test fun collapse1() = render("r3-collapse-1") { MonthDecksProto(deck, December, open(1f, 3f, pull = 72)) }

    @Config(qualifiers = PhoneLight)
    @Test fun collapse2() = render("r3-collapse-2") { MonthDecksProto(deck, December, open(0.6f, 3f, pull = 50)) }

    @Config(qualifiers = PhoneLight)
    @Test fun collapse3() = render("r3-collapse-3") { MonthDecksProto(deck, December, open(0.42f, 3f, pull = 30)) }

    @Config(qualifiers = PhoneLight)
    @Test fun collapse4() = render("r3-collapse-4") { MonthDecksProto(deck, December, open(0.22f, 3f, pull = 10)) }

    // ── tablet ──

    @Config(qualifiers = TabletLight)
    @Test fun tabletListLight() = render("r3-list-tablet-light") { MonthDecksProto(deck) }

    @Config(qualifiers = TabletDark)
    @Test fun tabletListDark() = render("r3-list-tablet-dark") { MonthDecksProto(deck) }

    @Config(qualifiers = TabletLight)
    @Test fun tabletOpenLight() = render("r3-open-tablet-light") { MonthDecksProto(deck, December, open(1f, 1f)) }

    @Config(qualifiers = TabletDark)
    @Test fun tabletOpenDark() = render("r3-open-tablet-dark") { MonthDecksProto(deck, December, open(1f, 1f)) }

    // ── harness ──

    private fun render(name: String, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        deck = CardsProtoSamples.deck(covers, serif)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme {
                    val config = androidx.compose.ui.platform.LocalConfiguration.current
                    ProvidePreviewWindow(widthDp = config.screenWidthDp, heightDp = config.screenHeightDp) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
                    }
                }
            }
        }
        repeat(4) { rule.mainClock.advanceTimeBy(1_000L) }
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        const val PhoneLight = "zh-rCN-w411dp-h891dp-notnight-xhdpi"
        const val PhoneDark = "zh-rCN-w411dp-h891dp-night-xhdpi"
        const val TabletLight = "zh-rCN-w800dp-h1280dp-notnight-xhdpi"
        const val TabletDark = "zh-rCN-w800dp-h1280dp-night-xhdpi"

        /** The decks newest first: December first (four cards, one a single). */
        const val December = 0
    }
}
