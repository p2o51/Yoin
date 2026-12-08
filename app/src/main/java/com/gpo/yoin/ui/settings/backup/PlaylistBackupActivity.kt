package com.gpo.yoin.ui.settings.backup

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.enableYoinEdgeToEdge

/**
 * One playlist backup, opened from Settings › Playlist backups
 * (docs/playlist-transfer.md §7): its songs, what couldn't be backed up, its
 * restores, Restore and Delete. Also a shared NetEase / QQ Music playlist
 * opened from the Inbox ([inboxPlaylistIntent], YOI-63).
 *
 * Back surface: full-screen destination without shared chrome → native
 * cross-Activity predictive back (Pattern A). No back code here: the top-bar
 * arrow just finishes, and the restore sheet's own back is the shared
 * YoinModalBottomSheet bridge. In the Settings list-detail it opens over the
 * backups list in the right pane.
 */
class PlaylistBackupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableYoinEdgeToEdge()
        val backupId = intent.getStringExtra(EXTRA_BACKUP_ID)
        val inboxEntryId = intent.getStringExtra(EXTRA_INBOX_ENTRY_ID)
        if (backupId == null && inboxEntryId == null) {
            finish()
            return
        }
        val container = (application as YoinApplication).container
        val progress = RestoreLiveUpdate(this@PlaylistBackupActivity)
        setContent {
            YoinActivityRoot {
                val viewModel: PlaylistBackupViewModel = viewModel(
                    factory = if (inboxEntryId != null) {
                        PlaylistBackupViewModel.inboxFactory(container, inboxEntryId, progress)
                    } else {
                        PlaylistBackupViewModel.Factory(container, checkNotNull(backupId), progress)
                    },
                )
                PlaylistBackupRoute(
                    viewModel = viewModel,
                    onBackClick = { finish() },
                    modifier = Modifier.fillMaxSize(),
                    sharedPlaylist = inboxEntryId != null,
                )
            }
        }
    }

    companion object {
        private const val EXTRA_BACKUP_ID = "backup_id"

        private const val EXTRA_INBOX_ENTRY_ID = "inbox_entry_id"

        fun intent(context: Context, backupId: String): Intent =
            Intent(context, PlaylistBackupActivity::class.java).putExtra(EXTRA_BACKUP_ID, backupId)

        /**
         * A NetEase / QQ Music playlist (or NetEase radio program) kept in the Inbox (YOI-63), on this page: its songs
         * and Copy to an account (the restore sheet), nothing stored as a backup.
         */
        fun inboxPlaylistIntent(context: Context, entryId: String): Intent =
            Intent(context, PlaylistBackupActivity::class.java).putExtra(EXTRA_INBOX_ENTRY_ID, entryId)
    }
}
