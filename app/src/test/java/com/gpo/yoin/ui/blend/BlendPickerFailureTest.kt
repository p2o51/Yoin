package com.gpo.yoin.ui.blend

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The picker's failed state keeps Retry in reach when the sheet is short: a phone on its side. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w914dp-h411dp-land")
class BlendPickerFailureTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_reachRetry_when_theSheetIsShort() {
        var retries = 0
        rule.setContent {
            YoinTheme {
                // What a 411dp tall window leaves the sheet, under its handle and the status bar.
                Box(Modifier.height(340.dp)) {
                    BlendPickerSheetBody(
                        state = BlendPickerUiState(
                            selectedProfileId = "demo",
                            selectedTab = BlendPickerTab.SONGS,
                            query = "night",
                            loadError = true,
                        ),
                        accountCards = emptyList(),
                        onSelectAccount = {},
                        onSelectTab = {},
                        onQueryChange = {},
                        onRetry = { retries++ },
                        onAddPlaylist = {},
                        onAddTrack = {},
                        onClose = {},
                    )
                }
            }
        }

        val retry = ApplicationProvider.getApplicationContext<android.content.Context>()
            .getString(R.string.blend_picker_retry)
        rule.onNodeWithText(retry).performScrollTo().performClick()
        rule.runOnIdle { assertEquals(1, retries) }
    }
}
