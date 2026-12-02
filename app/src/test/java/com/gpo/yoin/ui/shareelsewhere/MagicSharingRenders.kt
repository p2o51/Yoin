package com.gpo.yoin.ui.shareelsewhere

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.shareelsewhere.orderByFriends
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.landing.BubbleTailState
import com.gpo.yoin.ui.landing.FriendsScene
import com.gpo.yoin.ui.landing.LandingBubble
import com.gpo.yoin.ui.landing.LandingMascot
import com.gpo.yoin.ui.landing.LandingPill
import com.gpo.yoin.ui.landing.LandingPrimary
import com.gpo.yoin.ui.landing.rememberLandingMascotState
import com.gpo.yoin.ui.settings.MusicLinksPageBody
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
 * Review renders of Magic sharing (0.6.4): the landing's "What do your friends listen on?" step, the one-time
 * new-feature page, Settings › Smart assist › Magic links & sharing with its new section, and the share panel with
 * the friends' apps first. Skipped unless YOIN_RENDER_OUT names a folder; into `<YOIN_RENDER_OUT>/sharing-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MagicSharingRenders {
    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)
    private val picks = listOf(YoinMusicLinkService.QQMusic, YoinMusicLinkService.NetEaseMusic)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun landingLightZh() = shoot("sharing-landing-phone-light-zh") { LandingFriends(picks) }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun landingDarkZh() = shoot("sharing-landing-phone-dark-zh") { LandingFriends(picks) }

    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun landingLightEn() = shoot("sharing-landing-phone-light-en") { LandingFriends(picks) }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun landingEmptyLightZh() = shoot("sharing-landing-empty-phone-light-zh") { LandingFriends(emptyList()) }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun upgradeLightZh() = shoot("sharing-upgrade-phone-light-zh") {
        FriendsAppsPromptPage(initial = picks, onDone = {}, onSkip = {}, animate = false)
    }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun upgradeDarkZh() = shoot("sharing-upgrade-phone-dark-zh") {
        FriendsAppsPromptPage(initial = emptyList(), onDone = {}, onSkip = {}, animate = false)
    }

    @Config(qualifiers = "w412dp-h915dp-notnight-xxhdpi")
    @Test fun upgradeLightEn() = shoot("sharing-upgrade-phone-light-en") {
        FriendsAppsPromptPage(initial = picks, onDone = {}, onSkip = {}, animate = false)
    }

    @Config(qualifiers = "zh-rCN-w412dp-h1700dp-notnight-xxhdpi")
    @Test fun settingsLightZh() = shoot("sharing-settings-phone-light-zh", heightDp = 1700) { Settings() }

    @Config(qualifiers = "w412dp-h1700dp-notnight-xxhdpi")
    @Test fun settingsLightEn() = shoot("sharing-settings-phone-light-en", heightDp = 1700) { Settings() }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun panelOrderedLightZh() = shoot("sharing-panel-friends-phone-light-zh") { PanelOrdered() }

    @Composable
    private fun LandingFriends(friends: List<YoinMusicLinkService>) {
        val scheme = MaterialTheme.colorScheme
        val dark = androidx.compose.foundation.isSystemInDarkTheme()
        Column(
            Modifier
                .fillMaxSize()
                .background(scheme.surface)
                .padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LandingMascot(rememberLandingMascotState(haptics = null, reduced = true), Modifier.size(84.dp), breathing = false)
                Spacer(Modifier.width(8.dp))
                LandingBubble(
                    title = stringResource(R.string.friends_apps_question),
                    body = stringResource(R.string.friends_apps_landing_body),
                    tail = remember { BubbleTailState() },
                    background = if (dark) scheme.primaryFixed else scheme.surfaceBright,
                    content = if (dark) scheme.onPrimaryFixed else scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(scheme.surfaceContainer),
            ) {
                FriendsScene(friends = friends, onToggle = {}, animate = false)
            }
            Spacer(Modifier.height(16.dp))
            LandingPill(
                hello = false,
                primary = if (friends.isEmpty()) {
                    LandingPrimary(R.string.landing_skip, LandingPrimary.Style.Tonal)
                } else {
                    LandingPrimary(R.string.landing_next, LandingPrimary.Style.Filled)
                },
                dotCount = 7,
                dotIndex = 5,
                centered = false,
                onBack = {},
                onPrimary = {},
                contentAlpha = { 1f },
                // The stage sizes the pill (the shell bar's height); here it is laid out by hand.
                modifier = Modifier.height(68.dp),
            )
        }
    }

    @Composable
    private fun Settings() {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.settings_music_links_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(start = 8.dp, top = 24.dp, bottom = 24.dp),
            )
            MusicLinksPageBody(enabled = true, onEnabledChange = {}, friends = picks, onToggleFriend = {})
        }
    }

    @Composable
    private fun PanelOrdered() {
        val dir = out!!
        val fixtures = ShareElsewhereFixtures { key -> File(File(dir, ".covers"), "$key.png").takeIf { it.isFile }?.path }
        val base = fixtures.state(ShareElsewhereFixtures.Scenario.Track)
        val friends = listOf(YoinMusicLinkService.NetEaseMusic, YoinMusicLinkService.Tidal)
        val order = orderByFriends(base.slots.map { it.service }, friends)
        val state = base.copy(slots = order.map { s -> base.slots.first { it.service == s } }, friends = friends.toSet())
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 40.dp)) {
            ShareElsewhereContent(state, ShareElsewhereActions(), bottomPadding = 16.dp)
        }
    }

    private fun shoot(name: String, heightDp: Int = 915, content: @Composable () -> Unit) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = heightDp) { content() }
            }
        }
        repeat(6) {
            rule.mainClock.advanceTimeBy(500L)
            Thread.sleep(120)
        }
        rule.waitForIdle()
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
