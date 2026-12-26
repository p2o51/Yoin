package com.gpo.yoin.ui.library

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.ui.inbox.InboxHitUi
import com.gpo.yoin.ui.inbox.InboxLanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Inbox chip's kind filter when something is added while it is on. */
@RunWith(RobolectricTestRunner::class)
class LibraryInboxKindTest {
    @get:Rule
    val rule = createComposeRule()

    private var landing by mutableStateOf<InboxLanding?>(null)
    private lateinit var kind: MutableState<InboxKind?>

    @Before
    fun show() {
        rule.setContent { kind = rememberInboxKind(landing) }
        rule.runOnIdle { kind.value = InboxKind.Album }
    }

    private fun land(id: String, of: InboxKind) {
        rule.runOnIdle {
            val draft = InboxDraft(of, id, "Someone", origin = InboxOrigin.Searched)
            landing = InboxLanding(id, InboxHitUi(key = id, kind = of, title = id, line = "Someone", coverUrl = null, inInbox = false, draft = draft))
        }
        rule.waitForIdle()
    }

    @Test
    fun should_showEveryKind_when_whatLandsIsOfAnother() {
        land("song", InboxKind.Song)
        assertNull(kind.value)
    }

    @Test
    fun should_keepTheKind_when_whatLandsIsOfIt() {
        land("album", InboxKind.Album)
        assertEquals(InboxKind.Album, kind.value)
    }

    @Test
    fun should_leaveTheNextPickAlone_when_theLandingIsOver() {
        land("song", InboxKind.Song)
        rule.runOnIdle { kind.value = InboxKind.Album }
        rule.runOnIdle { landing = landing?.copy(landed = true) }
        rule.runOnIdle { landing = null }
        rule.waitForIdle()
        assertEquals(InboxKind.Album, kind.value)
    }
}
