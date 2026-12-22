package com.gpo.yoin.ui.experience

import android.app.Activity
import android.os.Looper
import androidx.activity.ComponentActivity
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/**
 * While a page slides in, the window beneath it keeps its last frame (YOI-157: the shell under another account's
 * album drew through the slide), and it draws again as soon as it can be seen.
 */
@RunWith(RobolectricTestRunner::class)
class CoveredWindowEnterHoldTest {
    private val revealed = MutableStateFlow<String?>(null)
    private val shell = window("shell")
    private val page = window("page")

    @After
    fun tearDown() {
        page.first.destroy()
        shell.first.destroy()
    }

    @Test
    fun should_hold_the_window_beneath_for_the_slide_and_let_it_draw_after() {
        cover()
        CoveredWindowAnimationGate.holdForEnterSlide()

        assertTrue(shell.skipsDraw())
        assertFalse(page.skipsDraw())
        elapse(CoveredWindowAnimationGate.EnterHoldMs - 10)
        assertTrue(shell.skipsDraw())
        elapse(20)
        assertFalse(shell.skipsDraw())
    }

    @Test
    fun should_draw_at_once_when_back_reveals_it_during_the_slide() {
        cover()
        CoveredWindowAnimationGate.holdForEnterSlide()

        shell.second.onRevealChanged("shell")

        assertFalse(shell.skipsDraw())
    }

    @Test
    fun should_draw_at_once_when_it_comes_back_to_the_front() {
        cover()
        CoveredWindowAnimationGate.holdForEnterSlide()

        page.first.pause()
        shell.first.resume()

        assertFalse(shell.skipsDraw())
    }

    @Test
    fun should_not_hold_a_window_already_revealed() {
        cover()
        revealed.value = "shell"

        CoveredWindowAnimationGate.holdForEnterSlide()

        assertFalse(shell.skipsDraw())
    }

    private fun cover() {
        shell.first.pause()
        page.first.resume()
    }

    private fun window(key: String): Pair<ActivityController<ComponentActivity>, CoveredWindowAnimationGate> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val gate = CoveredWindowAnimationGate(controller.get(), key, revealed)
        CoveredWindowAnimationGate.register(gate)
        controller.get().lifecycle.addObserver(gate)
        controller.start()
        if (key == "shell") controller.resume().visible() else controller.visible()
        return controller to gate
    }

    /** What the window's next traversal asks before it draws. */
    private fun Pair<ActivityController<ComponentActivity>, *>.skipsDraw(): Boolean =
        (first.get() as Activity).window.decorView.viewTreeObserver.dispatchOnPreDraw()

    private fun elapse(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
}
