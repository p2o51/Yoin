package com.gpo.yoin.wear.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.wear.ui.rating.RatingScreen
import com.gpo.yoin.wear.ui.theme.YoinWearTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class RatingScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun should_keepTheShownScore_when_doneIsTapped() {
        var saved: Int? = null
        compose.setContent {
            YoinWearTheme(null) {
                RatingScreen(title = "Satellites", initialTenths = 86, onDone = { saved = it }, crownEnabled = false)
            }
        }
        compose.onNodeWithText("8.6").assertExists()
        compose.onNodeWithText("Done").performClick()
        assertEquals(86, saved)
    }

    @Test
    fun should_waitForTheUser_when_nothingWasTurned() {
        var saved: Int? = null
        compose.setContent {
            YoinWearTheme(null) {
                RatingScreen(title = "Satellites", initialTenths = 86, onDone = { saved = it }, crownEnabled = false)
            }
        }
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals(null, saved)
    }
}
