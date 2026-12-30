package com.gpo.yoin.ui.inbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.data.inbox.InboxAddResult
import com.gpo.yoin.data.inbox.OpenInInbox
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.openin.OpenInCard
import com.gpo.yoin.ui.openin.OpenInCardInbox
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Open in Yoin card's countdown starts again when it turns into the Inbox receipt, so Undo stays up. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w412dp-h900dp")
class OpenInCardInboxCountdownTest {

    @get:Rule
    val rule = createComposeRule()

    private val prompt = OpenInPrompt(
        serial = 7,
        link = YoinMusicLink(YoinMusicLinkService.Spotify, YoinMusicLinkKind.Track, "x", storefront = null, url = "https://example.invalid/t"),
        target = OpenInTarget.Hit("sp", "Spotify", MediaId.PROVIDER_SPOTIFY),
        way = OpenInWay.Routed,
        metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Ajala", "Ezra Collective"),
    )

    private var added by mutableStateOf<OpenInInbox.Added?>(null)
    private var dismissed = 0

    @Test
    fun should_stayUp_when_itAnswersALinkTypedIntoSearch() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                OpenInCard(prompt = prompt.copy(pastedQuery = prompt.link.url), onAccept = {}, onDismiss = { dismissed++ })
            }
        }
        rule.mainClock.advanceTimeBy(60_000)
        assertEquals(0, dismissed)
    }

    @Test
    fun should_restartTheCountdown_when_theCardTurnsIntoTheReceipt() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                OpenInCard(
                    prompt = prompt,
                    onAccept = {},
                    onDismiss = { dismissed++ },
                    inbox = OpenInCardInbox(added = added, canAdd = { true }, onAdd = { _, _ -> }, onUndo = {}),
                )
            }
        }
        // 加入收件箱 a second before the card would have gone.
        rule.mainClock.advanceTimeBy(11_000)
        assertEquals(0, dismissed)
        added = OpenInInbox.Added(prompt.serial, "Ajala", "Ezra Collective", InboxAddResult("e1", true, null, emptyList()))
        Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeBy(5_000)
        // Past the first countdown's end: the receipt is still up for its Undo.
        assertEquals(0, dismissed)
        rule.mainClock.advanceTimeBy(8_000)
        assertEquals(1, dismissed)
    }
}
