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
 * YOI-96 round 2 review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder). All Memories as
 * portrait cards: V1 the card stream, V1b the stacked deck, V2 the staggered grid; phone 411dp and tablet
 * portrait 800dp, light and dark, Chinese; plus mid-scroll frames of V1 / V1b and the card kept a year ago today.
 * Files are `<YOIN_RENDER_OUT>/<design>-<size>-<theme>.png`. Covers come from YOIN_CARDS_COVERS
 * (`<name>-512.png`); YOIN_CARDS_SERIF may name a folder with SourceHanSerifCN-*.otf (the device's Noto Serif CJK
 * glyphs; the JVM has no CJK serif and would draw the titles in the sans).
 *
 * `YOIN_RENDER_OUT=… YOIN_CARDS_COVERS=… YOIN_CARDS_SERIF=~/Library/Fonts ./gradlew :app:testDebugUnitTest --tests '*MemoryCardsProtoRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MemoryCardsProtoRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_CARDS_COVERS")?.let(::File)
    private val serif: File? = System.getenv("YOIN_CARDS_SERIF")?.let(::File)
    private lateinit var deck: CardsDeck

    // ── V1: the stream ──

    @Config(qualifiers = PhoneLight)
    @Test fun v1PhoneLight() = render("v1-phone-light") { CardStreamProto(deck) }

    @Config(qualifiers = PhoneDark)
    @Test fun v1PhoneDark() = render("v1-phone-dark") { CardStreamProto(deck) }

    @Config(qualifiers = TabletLight)
    @Test fun v1TabletLight() = render("v1-tablet-light") { CardStreamProto(deck) }

    @Config(qualifiers = TabletDark)
    @Test fun v1TabletDark() = render("v1-tablet-dark") { CardStreamProto(deck) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1Scroll1() = render("v1-scroll-1-phone-light") { CardStreamProto(deck, position = 0.25f) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1Scroll2() = render("v1-scroll-2-phone-light") { CardStreamProto(deck, position = 0.5f) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1Scroll3() = render("v1-scroll-3-phone-light") { CardStreamProto(deck, position = 0.75f) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1Scroll4() = render("v1-scroll-4-phone-light") { CardStreamProto(deck, position = 1f) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1YearAgoLight() = render("v1-yearago-phone-light") { CardStreamProto(deck, position = YearAgo) }

    @Config(qualifiers = PhoneDark)
    @Test fun v1YearAgoDark() = render("v1-yearago-phone-dark") { CardStreamProto(deck, position = YearAgo) }

    // ── V1b: the deck ──

    @Config(qualifiers = PhoneLight)
    @Test fun v1bPhoneLight() = render("v1b-phone-light") { CardStreamProto(deck, stacked = true) }

    @Config(qualifiers = PhoneDark)
    @Test fun v1bPhoneDark() = render("v1b-phone-dark") { CardStreamProto(deck, stacked = true) }

    @Config(qualifiers = TabletLight)
    @Test fun v1bTabletLight() = render("v1b-tablet-light") { CardStreamProto(deck, stacked = true) }

    @Config(qualifiers = TabletDark)
    @Test fun v1bTabletDark() = render("v1b-tablet-dark") { CardStreamProto(deck, stacked = true) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1bScroll1() = render("v1b-scroll-1-phone-light") { CardStreamProto(deck, 0.25f, stacked = true) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1bScroll2() = render("v1b-scroll-2-phone-light") { CardStreamProto(deck, 0.5f, stacked = true) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1bScroll3() = render("v1b-scroll-3-phone-light") { CardStreamProto(deck, 0.75f, stacked = true) }

    @Config(qualifiers = PhoneLight)
    @Test fun v1bScroll4() = render("v1b-scroll-4-phone-light") { CardStreamProto(deck, 1f, stacked = true) }

    // ── V2: the grid ──

    @Config(qualifiers = PhoneLight)
    @Test fun v2PhoneLight() = render("v2-phone-light") { CardGridProto(deck) }

    @Config(qualifiers = PhoneDark)
    @Test fun v2PhoneDark() = render("v2-phone-dark") { CardGridProto(deck) }

    @Config(qualifiers = TabletLight)
    @Test fun v2TabletLight() = render("v2-tablet-light") { CardGridProto(deck) }

    @Config(qualifiers = TabletDark)
    @Test fun v2TabletDark() = render("v2-tablet-dark") { CardGridProto(deck) }

    @Config(qualifiers = "zh-rCN-w411dp-h2600dp-notnight-xhdpi")
    @Test fun v2PhoneLightTall() = render("v2-tall-phone-light") { CardGridProto(deck) }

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

        /** Heaven or Las Vegas, kept on this day last year (the 11th card). */
        const val YearAgo = 10f
    }
}
