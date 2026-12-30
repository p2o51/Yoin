package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Medium page's cover steps in to make room for its sleeves, on a spring that swings past its end. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w800dp-h1280dp-mdpi")
class PlaylistMediumSleevesTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_keepThePageUp_when_theLastSleevesGo() {
        val bare = PlaylistPageFixtures.content(canWrite = true)
        var shown by mutableStateOf(bare.copy(sleeveCoverUrls = listOf("file:///one.png", "file:///two.png")))
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 800, heightDp = 1280) {
                    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
                        PlaylistDetailScreen(
                            uiState = shown,
                            onBackClick = {},
                            onPlayAllClick = {},
                            onSongClick = {},
                            onRetry = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        shown = bare
        rule.waitForIdle()
        rule.onNodeWithText("Rising").assertExists()
    }
}
