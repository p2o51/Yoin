package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.addpanel.AddPanelButton
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A pasted link's line in the add panel goes to the wall on its own once the link is read (YOI-63). */
@RunWith(RobolectricTestRunner::class)
class InboxPastedReceiptTest {
    @get:Rule
    val rule = createComposeRule()

    private val link = YoinMusicLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!

    private fun kept(resolving: Boolean) = ShareToInboxState.Kept(
        entryId = "e1",
        link = link,
        kind = InboxKind.Playlist,
        title = "City Pop Essentials".takeUnless { resolving },
        resolving = resolving,
    )

    @Test
    fun should_leave_once_theLinkIsRead_and_seen() {
        var seen = 0
        var shared by mutableStateOf<ShareToInboxState>(kept(resolving = true))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                AddPanelHost {
                    AddPanelButton(open = true, label = "+", onClick = {}) {
                        InboxAddPanel(
                            state = it,
                            sheet = InboxSheetState(open = true, mode = InboxSheetMode.Link, shared = shared),
                            actions = InboxAddActions(linkSeen = { seen++ }),
                        )
                    }
                }
            }
        }
        // Still being read: it stays.
        rule.mainClock.advanceTimeBy(5_000)
        assertEquals(0, seen)

        shared = kept(resolving = false)
        rule.mainClock.advanceTimeBy(500)
        assertEquals("what it is can be read first", 0, seen)
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(1, seen)
    }
}
