package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [reportsTyping]: a field that goes away takes only its own focus with it. */
@OptIn(ExperimentalTestApi::class)
class TextFocusNewApiTest {
    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    @Test
    fun aFieldThatGoesAwayLeavesTypingToTheFieldThatTookFocus() = runDesktopComposeUiTest(400, 200) {
        val app = YoinApp(LocalStore(null), InMemorySecretStore(), NoTokens, FakeDesktopPlayer())
        var first by mutableStateOf(true)
        var second by mutableStateOf(true)
        setContent {
            Column {
                if (first) BasicTextField("", {}, Modifier.testTag("first").reportsTyping(app))
                if (second) BasicTextField("", {}, Modifier.testTag("second").reportsTyping(app))
            }
        }
        onNodeWithTag("first").requestFocus()
        waitForIdle()
        assertTrue(app.typing)
        onNodeWithTag("second").requestFocus()
        waitForIdle()
        first = false
        waitForIdle()
        assertTrue(app.typing, "the second field still has focus")
        second = false
        waitForIdle()
        assertFalse(app.typing, "no field left")
    }
}
