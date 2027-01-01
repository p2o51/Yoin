package com.gpo.yoin.ui.settings.sync

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.TransferPhase
import com.gpo.yoin.shared.portability.memories.TransferRunState
import com.gpo.yoin.ui.settings.backup.LiveSegment
import com.gpo.yoin.ui.settings.backup.RestoreLiveUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class MemoryTransferLiveUpdateTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val live = MemoryTransferLiveUpdate(app, null)
    private val posted get() = shadowOf(app.getSystemService(NotificationManager::class.java))

    @Before
    fun setUp() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun text(id: Int) = posted.getNotification(id)?.extras?.let { it.getString("android.title") to it.getString("android.text") }

    @Test
    fun should_sayHowFarItIs_inWhatTheChipHolds() {
        assertEquals("12/45", MemoryTransferLiveUpdate.chip(12, 45))
        assertEquals("120/450", MemoryTransferLiveUpdate.chip(120, 450))
        assertEquals("27%", MemoryTransferLiveUpdate.chip(1_234, 4_500))
        assertNull(MemoryTransferLiveUpdate.chip(0, 0))
    }

    @Test
    fun should_colourWhatIsSettled_andLeaveTheRestPlain() {
        val record = TransferSamples.done().copy(phase = TransferPhase.Running, total = 20)
        assertEquals(
            listOf(
                LiveSegment(8, RestoreLiveUpdate.COLOR_MATCHED),
                LiveSegment(1, RestoreLiveUpdate.COLOR_TO_CHECK),
                LiveSegment(1, RestoreLiveUpdate.COLOR_NOT_FOUND),
                LiveSegment(10, null),
            ),
            MemoryTransferLiveUpdate.segments(record),
        )
    }

    @Test
    fun should_sayWhyItRests_when_theServiceLimits() {
        live.show(TransferRunState(TransferSamples.done().copy(phase = TransferPhase.Running), PauseReason.Limited))
        val (title, text) = text(MemoryTransferLiveUpdate.LIVE_ID)!!
        assertEquals("Transferring to Apple Music", title)
        assertTrue(text!!.startsWith("Apple Music is limiting searches"))
    }

    @Test
    fun should_sayWhatCameOfIt_when_itEnds() {
        live.finished(TransferSamples.done())
        assertEquals("8 items transferred" to "2 items stay in Mika", text(MemoryTransferLiveUpdate.RESULT_ID))
        live.clearResult()
        live.finished(TransferSamples.done().copy(phase = TransferPhase.Stopped))
        assertNull("the person stopped it", text(MemoryTransferLiveUpdate.RESULT_ID))
        live.finished(TransferSamples.done().copy(phase = TransferPhase.Stopped, stoppedBy = PauseReason.Offline))
        assertEquals("Transfer stopped", text(MemoryTransferLiveUpdate.RESULT_ID)?.first)
    }
}
