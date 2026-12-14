package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.inbox.share.ShareToInboxActivity
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A pasted link's receipt in the "+" sheet leaves on its own once the link is read, as the share sheet does (YOI-63). */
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
    fun should_leave_once_theLinkIsRead_and_idle() {
        var done = 0
        var shared by mutableStateOf<ShareToInboxState>(kept(resolving = true))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                InboxAddSheetContent(
                    state = InboxSheetState(open = true, mode = InboxSheetMode.Link, shared = shared),
                    onPaste = {},
                    onPasteText = {},
                    onAdd = {},
                    onScan = {},
                    onModeChange = {},
                    autoFocus = false,
                    onDone = { done++ },
                    autoLeave = true,
                )
            }
        }
        // Still being read: it stays.
        rule.mainClock.advanceTimeBy(ShareToInboxActivity.IDLE_DISMISS_MS + 500)
        assertEquals(0, done)

        shared = kept(resolving = false)
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals(0, done)
        rule.mainClock.advanceTimeBy(ShareToInboxActivity.IDLE_DISMISS_MS)
        assertEquals(1, done)
    }
}
