package com.gpo.yoin.ui.inbox

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.gpo.yoin.data.openin.OpenInWay
import com.gpo.yoin.ui.settings.backup.PlaylistBackupActivity

/** What Open in Yoin left for an Activity/Context to open: a shared playlist's page, or a link outside Yoin. */
data class InboxElsewhere(
    val entryId: String,
    val way: OpenInWay,
)

/** Opens the Inbox's song-list page for a NetEase / QQ Music playlist stored under [entryId]. */
internal fun Context.openInboxPlaylist(entryId: String) {
    val intent = PlaylistBackupActivity.inboxPlaylistIntent(this, entryId)
    if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(intent)
}

/** Opens an http(s) [url] in its own app or the browser, ignoring anything that cannot be handled. */
internal fun Context.openLinkOutside(url: String) {
    val uri = url.toUri()
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        if (this@openLinkOutside !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No browser or handler installed on the device.
    }
}

/** Handles the Activity-bound outcomes of [com.gpo.yoin.data.openin.OpenInCoordinator.openKept]. */
internal fun Context.openKeptElsewhere(way: OpenInWay, entryId: String) {
    when (way) {
        OpenInWay.SharedPlaylist -> openInboxPlaylist(entryId)
        is OpenInWay.External -> openLinkOutside(way.url)
        is OpenInWay.Hit, OpenInWay.Routed -> Unit
    }
}
