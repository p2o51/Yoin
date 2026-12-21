package com.gpo.yoin.widget

import android.content.Context
import android.content.Intent
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.MainActivity
import com.gpo.yoin.ui.inbox.InboxLaunch
import com.gpo.yoin.ui.inbox.InboxLaunches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Inbox widget (YOI-63, three keys since YOI-146): its keys, its layout per size, the Intent each key sends and the launch it leaves. */
@RunWith(RobolectricTestRunner::class)
class InboxWidgetTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun should_offerTheSheetsThreeGroups_noFile_and_leaveIdentifyOut_without_aRecognizer() {
        assertEquals(listOf(InboxLaunch.Camera, InboxLaunch.Identify, InboxLaunch.Text), inboxWidgetKeys(canRecognize = true).map { it.launch })
        assertEquals(listOf(InboxLaunch.Camera, InboxLaunch.Text), inboxWidgetKeys(canRecognize = false).map { it.launch })
    }

    @Test
    fun should_showIconsOnly_when_small_and_wordsOnceThereIsRoom() {
        assertEquals(InboxWidgetLayout.Icons, inboxWidgetLayout(DpSize(130.dp, 72.dp)))
        assertEquals(InboxWidgetLayout.Icons, inboxWidgetLayout(DpSize(274.dp, 92.dp)))
        assertEquals(InboxWidgetLayout.Pills, inboxWidgetLayout(DpSize(368.dp, 92.dp)))
        assertEquals(InboxWidgetLayout.Stack, inboxWidgetLayout(DpSize(180.dp, 192.dp)))
        assertEquals(InboxWidgetLayout.Tiles, inboxWidgetLayout(DpSize(368.dp, 192.dp)))
        assertEquals(InboxWidgetLayout.Stack, inboxWidgetLayout(DpSize(368.dp, 392.dp)))
    }

    @Test
    fun should_openMainActivityWithItsWay_and_aDistinctUri_for_eachKey() {
        val intents = InboxLaunch.entries.map { WidgetIntents.openInbox(context, it) }
        intents.zip(InboxLaunch.entries).forEach { (intent, launch) ->
            assertEquals(WidgetIntents.ACTION_OPEN_INBOX, intent.action)
            assertEquals(MainActivity::class.java.name, intent.component?.className)
            assertEquals(launch, InboxLaunch.parse(intent.getStringExtra(WidgetIntents.EXTRA_INBOX_WAY)))
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        }
        // PendingIntents must not collapse into one.
        assertEquals(intents.size, intents.map { it.data }.distinct().size)
        assertNotEquals(intents[0].data, intents[1].data)
    }

    @Test
    fun should_takeALaunchOnce_and_onlyTheNewest() {
        val launches = InboxLaunches()
        launches.request(InboxLaunch.Text)
        launches.request(InboxLaunch.Camera)
        assertFalse("replaced by the newer tap", launches.consume(InboxLaunch.Text))
        assertTrue(launches.consume(InboxLaunch.Camera))
        assertFalse("taken already", launches.consume(InboxLaunch.Camera))
        assertNull(launches.pending.value)
        assertNull(InboxLaunch.parse("nope"))
    }
}
