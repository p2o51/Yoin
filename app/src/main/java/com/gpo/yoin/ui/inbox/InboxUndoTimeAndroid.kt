package com.gpo.yoin.ui.inbox

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager

/** [base], or longer where the listener asked for more time to act (Accessibility settings). */
internal fun inboxUndoMillis(context: Context, base: Long): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return base
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return base
    return manager.getRecommendedTimeoutMillis(
        base.toInt(),
        AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_ICONS,
    ).toLong()
}
