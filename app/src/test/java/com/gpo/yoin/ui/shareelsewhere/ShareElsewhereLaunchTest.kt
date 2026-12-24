package com.gpo.yoin.ui.shareelsewhere

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.gpo.yoin.data.shareelsewhere.ShareKind
import com.gpo.yoin.data.shareelsewhere.ShareSubject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The sheet the panel is opened from waits for it, and never for good. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ShareElsewhereLaunchTest {
    private val subject = ShareSubject(kind = ShareKind.Track, title = "Paper Lanterns")

    private fun context(start: () -> Unit): Context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun startActivity(intent: Intent) = start()
    }

    @Test
    fun waits_until_the_panel_is_up() = runTest {
        var started = 0
        val opened = async { ShareElsewhere.openAndAwaitUp(context { started++ }, subject) }
        runCurrent()
        assertEquals(1, started)
        assertFalse(opened.isCompleted)
        ShareElsewhere.onPanelUp()
        runCurrent()
        assertTrue(opened.isCompleted)
    }

    @Test
    fun a_panel_that_never_comes_is_not_waited_for() = runTest {
        ShareElsewhere.openAndAwaitUp(context { }, subject)
        assertEquals(ShareElsewhere.PANEL_UP_TIMEOUT_MS, currentTime)
    }

    @Test
    fun a_panel_that_cannot_start_is_not_waited_for() = runTest {
        ShareElsewhere.openAndAwaitUp(context { throw ActivityNotFoundException() }, subject)
        assertEquals(0L, currentTime)
    }
}
