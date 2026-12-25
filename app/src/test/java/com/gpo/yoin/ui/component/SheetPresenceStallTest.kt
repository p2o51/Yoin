package com.gpo.yoin.ui.component

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * What closes a sheet often stalls the frames behind it (the next song): the late frame holds the sheet, it never
 * finds it gone. On its own frames, because a Compose rule's clock cannot deliver one late.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
class SheetPresenceStallTest {

    private val frames = BroadcastFrameClock()
    private val scope = CoroutineScope(Handler(Looper.getMainLooper()).asCoroutineDispatcher() + frames)
    private val recomposer = Recomposer(scope.coroutineContext)
    private var nowMs = 1_000L
    private var open by mutableStateOf(true)
    private var sheet: SheetState? = null

    @After
    fun stop() {
        recomposer.cancel()
        scope.cancel()
    }

    @Test
    fun a_late_frame_holds_the_closing_sheet() {
        show()
        val sheet = checkNotNull(sheet)
        assertEquals(SheetValue.Expanded, sheet.currentValue)
        val rest = sheet.requireOffset()

        open = false
        var started = 0
        while (sheet.requireOffset() <= rest && started++ < 20) frame()
        val before = sheet.requireOffset()
        assertTrue("on its way down: $rest $before", before > rest)

        frame(late = 600L)
        assertNotNull("the late frame dropped the sheet", this.sheet)
        val held = sheet.requireOffset()

        // Every step after the stall is there to be seen, down to the end.
        val after = mutableListOf(held)
        while (this.sheet != null && after.size < 200) {
            frame()
            after += sheet.requireOffset()
        }
        assertNull("it never left", this.sheet)
        assertEquals("it only goes down: $after", after.sorted(), after)
        assertTrue("the late frame took it to the end: $rest $before $after", held < after.last())
        assertTrue("then nothing of its way down is left to see: $rest $before $after", after.distinct().size > 3)
    }

    private fun show() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val view = ComposeView(activity).apply {
            setParentCompositionContext(recomposer)
            setContent {
                YoinTheme {
                    SheetPresence(open) {
                        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        DisposableEffect(state) {
                            sheet = state
                            onDispose { sheet = null }
                        }
                        YoinModalBottomSheet(onDismissRequest = { open = false }, sheetState = state) {
                            Box(Modifier.fillMaxWidth().height(400.dp))
                        }
                    }
                }
            }
        }
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        activity.setContentView(view)
        repeat(120) { frame() }
    }

    /** One frame, [late] ms after the one before, with the layout and the work it starts. */
    private fun frame(late: Long = 16L) {
        Snapshot.sendApplyNotifications()
        idle()
        nowMs += late
        frames.sendFrame(nowMs * 1_000_000L)
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
}
