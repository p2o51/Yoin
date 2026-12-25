package com.gpo.yoin.ui.inbox

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import com.gpo.yoin.data.inbox.InboxAudioFiles
import com.gpo.yoin.data.inbox.image.InboxImages
import kotlin.math.max

/** [base], or longer where the listener asked for more time to act (Accessibility settings). */
internal fun inboxUndoMillis(context: Context, base: Long): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return base
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return base
    return manager.getRecommendedTimeoutMillis(
        base.toInt(),
        AccessibilityManager.FLAG_CONTENT_CONTROLS or AccessibilityManager.FLAG_CONTENT_ICONS,
    ).toLong()
}

/**
 * How long the copy of a file or picture outlives its entry leaving the wall: as long as the entry can be called back
 * for [undoMs], which the listener may have made longer than the usual grace.
 */
internal fun inboxFileGraceMillis(undoMs: Long): Long =
    max(max(InboxAudioFiles.GRACE_MS, InboxImages.GRACE_MS), undoMs + InboxViewModel.UNDO_SLACK_MS)
