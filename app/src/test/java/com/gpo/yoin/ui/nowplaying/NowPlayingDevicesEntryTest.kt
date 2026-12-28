package com.gpo.yoin.ui.nowplaying

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Owner 2026-12-01 「Apple music的 devices 应该删掉，然后 chromecast 图标应该去掉」: Now Playing offers Devices
 * for every service but Apple Music, in the pills and in the top bar, and never a cast icon beside them.
 */
@RunWith(RobolectricTestRunner::class)
class NowPlayingDevicesEntryTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_offerDevices_when_theServiceIsNotAppleMusic() {
        assertEquals(
            mapOf("subsonic" to true, "spotify" to true, "applemusic" to false, "plex" to false, "local" to true),
            ServiceFeatureCatalog.entries.associate { it.id to it.hasDevices },
        )
    }

    @Test
    fun should_showQueueAndWriteOnly_when_thePillsHaveNoDevices() {
        rule.setContent {
            YoinTheme {
                BottomPills(
                    onQueueClick = {},
                    onDevicesClick = {},
                    onWriteClick = {},
                    showDevices = ServiceFeatureCatalog.appleMusic.hasDevices,
                )
            }
        }
        rule.onNodeWithContentDescription("Queue").assertIsDisplayed()
        rule.onNodeWithContentDescription("Write").assertIsDisplayed()
        rule.onNodeWithContentDescription("Devices").assertDoesNotExist()
        rule.onNodeWithContentDescription("Cast to device").assertDoesNotExist()
    }

    @Test
    fun should_leaveDevicesOutOfTheTopBar_when_theServiceHasNone() {
        rule.setContent {
            YoinTheme {
                TopBarActionIcons(
                    onQueueClick = {},
                    onDevicesClick = {},
                    onWriteClick = {},
                    showDevices = false,
                )
            }
        }
        rule.onNodeWithContentDescription("Queue").assertIsDisplayed()
        rule.onNodeWithContentDescription("Devices").assertDoesNotExist()
    }

    @Test
    fun should_keepDevices_when_subsonicPlays() {
        rule.setContent {
            YoinTheme {
                BottomPills(
                    onQueueClick = {},
                    onDevicesClick = {},
                    onWriteClick = {},
                    showDevices = ServiceFeatureCatalog.subsonic.hasDevices,
                )
            }
        }
        rule.onNodeWithContentDescription("Devices").assertIsDisplayed()
    }
}
