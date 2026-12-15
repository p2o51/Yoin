package com.gpo.yoin.desktop.about

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.desktop.theme.YoinVioletSeed
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Mac 0.8 WP7: the About window (version 0.8.0, licenses) and the licenses view, with PNGs light and dark. */
@OptIn(ExperimentalTestApi::class)
class AboutWindowsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private fun shoot(test: androidx.compose.ui.test.DesktopComposeUiTest, name: String) {
        ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    @Test
    fun should_showVersion080AndOpenLicenses_when_aboutIsShown() {
        listOf(false, true).forEach { dark ->
            runDesktopComposeUiTest(760, 1080) {
                var opened = 0
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) {
                        YoinDesktopTheme(YoinVioletSeed, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            AboutContent(openLicenses = { opened++ }, openUrl = {})
                        }
                    }
                }
                onNodeWithTag(AboutTags.VERSION).assertTextContains(if (com.gpo.yoin.desktop.DesktopOs.isMac) "Version 0.8.0" else "Version 0.8.", substring = true)
                shoot(this, "about-${if (dark) "dark" else "light"}")
                onNodeWithTag(AboutTags.LICENSES).performClick()
                assertEquals(1, opened)
            }
        }
    }

    @Test
    fun should_showAComponentsModulesAndLicenseText_when_chosen() {
        val components = OssCatalog.all()
        listOf(false, true).forEach { dark ->
            runDesktopComposeUiTest(1800, 1280) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) {
                        YoinDesktopTheme(YoinVioletSeed, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            LicensesContent(components, openUrl = {}, initial = "compose")
                        }
                    }
                }
                waitForIdle()
                onNodeWithTag(AboutTags.DETAIL_NAME).assertTextContains("Compose Multiplatform")
                shoot(this, "licenses-compose-${if (dark) "dark" else "light"}")
                onNodeWithTag(AboutTags.component("skiko")).performClick()
                waitForIdle()
                onNodeWithTag(AboutTags.DETAIL_NAME).assertTextContains("Skiko")
                if (!dark) shoot(this, "licenses-skiko-light")
            }
        }
    }
}
