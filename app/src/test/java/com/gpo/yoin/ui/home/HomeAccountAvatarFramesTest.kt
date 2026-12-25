package com.gpo.yoin.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.settings.tone
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The account in use is drawn on every frame as its card closes: on the card, or on its way to the header. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h900dp-notnight-mdpi")
class HomeAccountAvatarFramesTest {

    @get:Rule
    val rule = createComposeRule()

    private var visible by mutableStateOf(true)
    private var accent = 0

    private fun open(profile: MotionProfile) {
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile) {
                YoinTheme {
                    accent = ProviderKind.SUBSONIC.serviceIdentity.hue.tone().accent.toArgb()
                    HomeAccountSwitcherDialog(
                        visible = visible,
                        anchor = Rect(340f, 60f, 372f, 92f),
                        cards = listOf(ProfileCard("a", "qa", "music.example.com", ProviderKind.SUBSONIC, isActive = true)),
                        onRequestClose = {},
                        onDismissed = {},
                        onSwitch = { _, _ -> },
                        onManageAccounts = {},
                        onAddAccount = {},
                        onOpenSettings = {},
                        onEditHome = {},
                        inPlace = true,
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
    }

    /** How much of the avatar's colour each frame shows. */
    private fun frames(count: Int): List<Int> = List(count) {
        rule.mainClock.advanceTimeByFrame()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        pixels.count { it == accent }
    }

    @Test
    fun closing_it_is_never_missing() {
        open(MotionProfile.Full)
        visible = false
        val shown = frames(30)
        assertTrue("$shown", shown.all { it > 50 })
    }

    @Test
    fun with_reduced_motion_it_stays_on_the_card_as_that_fades() {
        open(MotionProfile.AdaptiveReduced)
        visible = false
        val shown = frames(3)
        assertTrue("$shown", shown.take(2).all { it > 50 })
    }
}
