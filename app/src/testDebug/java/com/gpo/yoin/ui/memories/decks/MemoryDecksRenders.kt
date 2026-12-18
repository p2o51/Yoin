package com.gpo.yoin.ui.memories.decks

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
 * YOI-96 review renders (not a check: skipped unless YOIN_RENDER_OUT names a folder): All Memories as month
 * decks ([MemoryDecksFrame]). Round 4: the cover to the card's edges, the score beside the title (a track average
 * marked 平均), two columns of decks and the card on its side from 600 dp, the dark fill a step brighter. The
 * list, December opened at each card, its end with the fold hint, the open and fold as frames, the tablet held
 * both ways, and the three ways an album card scores side by side. Files are `<YOIN_RENDER_OUT>/r4-*.png`;
 * covers and the CJK serif as in MemoryCardsProtoRenders.
 *
 * `YOIN_RENDER_OUT=… YOIN_CARDS_COVERS=… YOIN_CARDS_SERIF=~/Library/Fonts ./gradlew :app:testDebugUnitTest --tests '*MemoryDecksRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MemoryDecksRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val covers: File? = System.getenv("YOIN_CARDS_COVERS")?.let(::File)
    private val serif: File? = System.getenv("YOIN_CARDS_SERIF")?.let(::File)
    private lateinit var deck: MemoryCardSet

    private fun open(t: Float, position: Float = 0f, pull: Int = 0, closing: Boolean = false) =
        MemoryDeckMotion(t = t, position = position, pull = pull.dp, closing = closing)

    // ── phone: the list, December at each card, its end ──

    @Config(qualifiers = PhoneLight)
    @Test fun listLight() = render("r4-list-phone-light") { MemoryDecksFrame(deck) }

    @Config(qualifiers = PhoneDark)
    @Test fun listDark() = render("r4-list-phone-dark") { MemoryDecksFrame(deck) }

    @Config(qualifiers = PhoneLight)
    @Test fun pressedLight() = render("r4-pressed-phone-light") { MemoryDecksFrame(deck, pressed = December) }

    @Config(qualifiers = PhoneLight)
    @Test fun openLight() = render("r4-open-phone-light") { MemoryDecksFrame(deck, December, open(1f, 0f)) }

    @Config(qualifiers = PhoneDark)
    @Test fun openDark() = render("r4-open-phone-dark") { MemoryDecksFrame(deck, December, open(1f, 0f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun singleLight() = render("r4-single-phone-light") { MemoryDecksFrame(deck, December, open(1f, 1f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun averageLight() = render("r4-average-phone-light") { MemoryDecksFrame(deck, December, open(1f, 2f)) }

    @Config(qualifiers = PhoneDark)
    @Test fun averageDark() = render("r4-average-phone-dark") { MemoryDecksFrame(deck, December, open(1f, 2f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun underGateLight() = render("r4-undergate-phone-light") { MemoryDecksFrame(deck, December, open(1f, 3f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun endLight() = render("r4-end-phone-light") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 30)) }

    @Config(qualifiers = PhoneDark)
    @Test fun endArmedDark() = render("r4-end-armed-phone-dark") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 72)) }

    // ── phone: open and fold as frames (light and dark: the fill against the page) ──

    @Config(qualifiers = PhoneLight)
    @Test fun expand1() = render("r4-expand-1") { MemoryDecksFrame(deck, December, open(0.15f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand2() = render("r4-expand-2") { MemoryDecksFrame(deck, December, open(0.34f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand3() = render("r4-expand-3") { MemoryDecksFrame(deck, December, open(0.48f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun expand4() = render("r4-expand-4") { MemoryDecksFrame(deck, December, open(0.64f)) }

    @Config(qualifiers = PhoneDark)
    @Test fun expandDark1() = render("r4-expand-dark-1") { MemoryDecksFrame(deck, December, open(0.2f)) }

    @Config(qualifiers = PhoneDark)
    @Test fun expandDark2() = render("r4-expand-dark-2") { MemoryDecksFrame(deck, December, open(0.4f)) }

    @Config(qualifiers = PhoneLight)
    @Test fun collapse1() = render("r4-collapse-1") { MemoryDecksFrame(deck, December, open(0.9f, 4f, 60, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun collapse2() = render("r4-collapse-2") { MemoryDecksFrame(deck, December, open(0.75f, 4f, 40, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun collapse3() = render("r4-collapse-3") { MemoryDecksFrame(deck, December, open(0.55f, 4f, 20, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun collapse4() = render("r4-collapse-4") { MemoryDecksFrame(deck, December, open(0.3f, 4f, 5, closing = true)) }

    // ── tablet portrait (800 × 1280) ──

    @Config(qualifiers = TabletLight)
    @Test fun tabletListLight() = render("r4-list-tablet-light") { MemoryDecksFrame(deck) }

    @Config(qualifiers = TabletDark)
    @Test fun tabletListDark() = render("r4-list-tablet-dark") { MemoryDecksFrame(deck) }

    @Config(qualifiers = TabletLight)
    @Test fun tabletOpenLight() = render("r4-open-tablet-light") { MemoryDecksFrame(deck, December, open(1f, 0f)) }

    @Config(qualifiers = TabletDark)
    @Test fun tabletOpenDark() = render("r4-open-tablet-dark") { MemoryDecksFrame(deck, December, open(1f, 2f)) }

    @Config(qualifiers = TabletLight)
    @Test fun tabletMidLight() = render("r4-scroll-tablet-light") { MemoryDecksFrame(deck, December, open(1f, 2.45f)) }

    @Config(qualifiers = TabletLight)
    @Test fun tabletEndLight() = render("r4-end-tablet-light") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 72)) }

    @Config(qualifiers = TabletLight)
    @Test fun tabletExpand1() = render("r4-expand-tablet-1") { MemoryDecksFrame(deck, December, open(0.34f)) }

    @Config(qualifiers = TabletLight)
    @Test fun tabletExpand2() = render("r4-expand-tablet-2") { MemoryDecksFrame(deck, December, open(0.5f)) }

    // ── round 5, tablet portrait: the bigger card, both neighbours peeking ──

    @Config(qualifiers = TabletLight)
    @Test fun r5OpenLight() = render("r5-tablet-portrait-light-open") { MemoryDecksFrame(deck, December, open(1f, 2f)) }

    @Config(qualifiers = TabletDark)
    @Test fun r5OpenDark() = render("r5-tablet-portrait-dark-open") { MemoryDecksFrame(deck, December, open(1f, 2f)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5FirstLight() = render("r5-tablet-portrait-light-first") { MemoryDecksFrame(deck, December, open(1f, 0f)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5MidLight() = render("r5-tablet-portrait-light-mid") { MemoryDecksFrame(deck, December, open(1f, 2.45f)) }

    @Config(qualifiers = TabletDark)
    @Test fun r5MidDark() = render("r5-tablet-portrait-dark-mid") { MemoryDecksFrame(deck, December, open(1f, 2.45f)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5EndLight() = render("r5-tablet-portrait-light-end-armed") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 72)) }

    @Config(qualifiers = TabletDark)
    @Test fun r5EndDark() = render("r5-tablet-portrait-dark-end-armed") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 72)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5Expand() = render("r5-tablet-portrait-light-expand") { MemoryDecksFrame(deck, December, open(0.5f)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5Fold() = render("r5-tablet-portrait-light-fold") { MemoryDecksFrame(deck, December, open(0.6f, 4f, 30, closing = true)) }

    // ── round 5, the fold: released at the end with the finger still moving up (the pull carries on, then the
    // cards gather one after another into the stack, the fill shrinking with them, the list back, the bounce) ──

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse1() = render("r5-collapse-1") { MemoryDecksFrame(deck, December, open(0.96f, 4f, 104, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse2() = render("r5-collapse-2") { MemoryDecksFrame(deck, December, open(0.9f, 4f, 118, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse3() = render("r5-collapse-3") { MemoryDecksFrame(deck, December, open(0.82f, 4f, 100, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse4() = render("r5-collapse-4") { MemoryDecksFrame(deck, December, open(0.73f, 4f, 60, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse5() = render("r5-collapse-5") { MemoryDecksFrame(deck, December, open(0.64f, 4f, 25, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse6() = render("r5-collapse-6") { MemoryDecksFrame(deck, December, open(0.55f, 4f, 8, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse7() = render("r5-collapse-7") { MemoryDecksFrame(deck, December, open(0.45f, 4f, 2, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Collapse8() = render("r5-collapse-8") { MemoryDecksFrame(deck, December, open(0.3f, 4f, 0, closing = true)) }

    @Config(qualifiers = PhoneDark)
    @Test fun r5CollapseDark() = render("r5-collapse-dark-4") { MemoryDecksFrame(deck, December, open(0.73f, 4f, 60, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5CollapseTablet1() = render("r5-collapse-tablet-1") { MemoryDecksFrame(deck, December, open(0.9f, 4f, 118, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5CollapseTablet2() = render("r5-collapse-tablet-2") { MemoryDecksFrame(deck, December, open(0.73f, 4f, 60, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5CollapseTablet3() = render("r5-collapse-tablet-3") { MemoryDecksFrame(deck, December, open(0.55f, 4f, 8, closing = true)) }

    // ── round 5, the hint under the last card as the pull grows: 20, 40, 56 (armed) and 90 dp ──

    @Config(qualifiers = PhoneLight)
    @Test fun r5Hint20() = render("r5-hint-20") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 20)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Hint40() = render("r5-hint-40") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 40)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Hint56() = render("r5-hint-56") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 56)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5Hint90() = render("r5-hint-90") { MemoryDecksFrame(deck, December, open(1f, 4f, pull = 90)) }

    // ── round 5b: the landing, upright tablet and phone: one face per card, then the deck's overshoot (peak t .444) ──

    @Config(qualifiers = TabletLight)
    @Test fun r5bLandTablet1() = render("r5b-land-tablet-1") { MemoryDecksFrame(deck, December, open(0.7f, 4f, 40, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5bLandTablet2() = render("r5b-land-tablet-2") { MemoryDecksFrame(deck, December, open(0.62f, 4f, 20, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5bLandTablet3() = render("r5b-land-tablet-3") { MemoryDecksFrame(deck, December, open(0.56f, 4f, 10, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5bLandTablet4() = render("r5b-land-tablet-4") { MemoryDecksFrame(deck, December, open(0.5f, 4f, 4, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5bLandTablet5() = render("r5b-land-tablet-5") { MemoryDecksFrame(deck, December, open(0.444f, 4f, 1, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5bLandTablet6() = render("r5b-land-tablet-6") { MemoryDecksFrame(deck, December, open(0.4f, 4f, 0, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5bLandTablet7() = render("r5b-land-tablet-7") { MemoryDecksFrame(deck, December, open(0.3f, 4f, 0, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5bLandPhone1() = render("r5b-land-phone-1") { MemoryDecksFrame(deck, December, open(0.7f, 4f, 40, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5bLandPhone2() = render("r5b-land-phone-2") { MemoryDecksFrame(deck, December, open(0.62f, 4f, 20, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5bLandPhone3() = render("r5b-land-phone-3") { MemoryDecksFrame(deck, December, open(0.56f, 4f, 10, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5bLandPhone4() = render("r5b-land-phone-4") { MemoryDecksFrame(deck, December, open(0.5f, 4f, 4, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5bLandPhone5() = render("r5b-land-phone-5") { MemoryDecksFrame(deck, December, open(0.444f, 4f, 1, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5bLandPhone6() = render("r5b-land-phone-6") { MemoryDecksFrame(deck, December, open(0.4f, 4f, 0, closing = true)) }

    @Config(qualifiers = PhoneLight)
    @Test fun r5bLandPhone7() = render("r5b-land-phone-7") { MemoryDecksFrame(deck, December, open(0.3f, 4f, 0, closing = true)) }

    @Config(qualifiers = LandLight)
    @Test fun r5bLandLandscape1() = render("r5b-land-landscape-1") { MemoryDecksFrame(deck, December, open(0.62f, 4f, 20, closing = true)) }

    @Config(qualifiers = LandLight)
    @Test fun r5bLandLandscape2() = render("r5b-land-landscape-2") { MemoryDecksFrame(deck, December, open(0.5f, 4f, 4, closing = true)) }

    @Config(qualifiers = LandLight)
    @Test fun r5bLandLandscape3() = render("r5b-land-landscape-3") { MemoryDecksFrame(deck, December, open(0.444f, 4f, 1, closing = true)) }

    @Config(qualifiers = TabletLight)
    @Test fun r5bRestTablet() = render("r5b-rest-tablet") { MemoryDecksFrame(deck) }

    // ── tablet landscape (1280 × 800) ──

    @Config(qualifiers = LandLight)
    @Test fun landListLight() = render("r4-list-land-light") { MemoryDecksFrame(deck) }

    @Config(qualifiers = LandDark)
    @Test fun landListDark() = render("r4-list-land-dark") { MemoryDecksFrame(deck) }

    @Config(qualifiers = LandLight)
    @Test fun landOpenLight() = render("r4-open-land-light") { MemoryDecksFrame(deck, December, open(1f, 0f)) }

    @Config(qualifiers = LandDark)
    @Test fun landOpenDark() = render("r4-open-land-dark") { MemoryDecksFrame(deck, December, open(1f, 2f)) }

    @Config(qualifiers = LandLight)
    @Test fun landUnderGate() = render("r4-undergate-land-light") { MemoryDecksFrame(deck, December, open(1f, 3f)) }

    @Config(qualifiers = LandLight)
    @Test fun landExpand() = render("r4-expand-land-1") { MemoryDecksFrame(deck, December, open(0.42f)) }

    // ── the three ways an album card scores: its own score, the songs' average (≥ 60 %), none (under) ──

    @Config(qualifiers = RatingsLight)
    @Test fun ratingsLight() = render("r4-ratings-light") { RatingStates(wide = false) }

    @Config(qualifiers = RatingsDark)
    @Test fun ratingsDark() = render("r4-ratings-dark") { RatingStates(wide = false) }

    @Config(qualifiers = RatingsWideLight)
    @Test fun ratingsWideLight() = render("r4-ratings-wide-light") { RatingStates(wide = true) }

    /** illit (album score), NewJeans (4 of 6 songs scored: average), Tuno (1 of 10: none), and the single. */
    @Composable
    private fun RatingStates(wide: Boolean) {
        val dark = androidx.compose.foundation.isSystemInDarkTheme()
        fun album(cover: String) = deck.memories.first { it.album.albumId == "al-$cover" && !it.isSingle }
        val cards = listOf(album("illit"), album("newjeans"), album("tuno"), deck.memories.first { it.isSingle })
        val gap = 24.dp
        if (!wide) {
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxSize().padding(gap),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap),
            ) {
                cards.forEach { MemoryPortraitCard(it, deck, cardColors(deck.art(it).palette, dark), PhoneCard, 340.dp, 576.dp) }
            }
        } else {
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxSize().padding(gap),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap),
            ) {
                cards.forEach {
                    MemoryLandscapeCard(it, deck, cardColors(deck.art(it).palette, dark), WideCard, 760.dp, 380.dp)
                }
            }
        }
    }

    // ── harness ──

    private fun render(name: String, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        deck = MemoryCardSamples.deck(covers, serif)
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
        const val LandLight = "zh-rCN-w1280dp-h800dp-land-notnight-xhdpi"
        const val LandDark = "zh-rCN-w1280dp-h800dp-land-night-xhdpi"
        const val RatingsLight = "zh-rCN-w1480dp-h624dp-land-notnight-xhdpi"
        const val RatingsDark = "zh-rCN-w1480dp-h624dp-land-night-xhdpi"
        const val RatingsWideLight = "zh-rCN-w808dp-h1664dp-notnight-xhdpi"

        /** The decks newest first: December first (five cards: album score, a single, average, under, score). */
        const val December = 0
    }
}
