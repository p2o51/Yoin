package com.gpo.yoin.testutil

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowContextImpl

/**
 * Gives Robolectric's activities the default display. They are attached to a context with none, so on API 30+
 * `Activity.getDisplay()` throws, and with it enableYoinEdgeToEdge's display-mode request; a real activity always has
 * one. Use as `@Config(shadows = [ActivityDisplayShadow::class])`.
 */
@Implements(className = "android.app.ContextImpl")
class ActivityDisplayShadow : ShadowContextImpl() {
    @RealObject
    private lateinit var context: Context

    @Implementation
    fun getDisplay(): Display? =
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
}
