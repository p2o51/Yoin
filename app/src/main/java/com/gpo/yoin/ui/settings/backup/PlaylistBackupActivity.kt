package com.gpo.yoin.ui.settings.backup

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpo.yoin.YoinActivityRoot
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.enableYoinEdgeToEdge
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.detail.DetailPageFrame
import com.gpo.yoin.ui.detail.applyDetailCloseTransition
import com.gpo.yoin.ui.detail.detailWindowKey
import com.gpo.yoin.ui.detail.launchDetailFromDetail
import com.gpo.yoin.ui.experience.installCoveredWindowAnimationGate
import com.gpo.yoin.ui.inbox.InboxPlaylistHeading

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
 * backups list in the right pane. [FromWall] has the detail pages' own back.
 */
open class PlaylistBackupActivity : ComponentActivity() {
    /** What the page comes and goes in; [content] is given the way back. */
    @Composable
    protected open fun Frame(content: @Composable (onBack: () -> Unit) -> Unit) = content(::finish)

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
                Frame { onBack ->
                    if (inboxEntryId != null) {
                        val inboxViewModel: com.gpo.yoin.ui.inbox.InboxPlaylistViewModel = viewModel(
                            factory = com.gpo.yoin.ui.inbox.InboxPlaylistViewModel.Factory(container, inboxEntryId, intent.inboxHeading()),
                        )
                        com.gpo.yoin.ui.inbox.InboxPlaylistRoute(
                            viewModel = inboxViewModel,
                            onBackClick = onBack,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val viewModel: PlaylistBackupViewModel = viewModel(
                            factory = PlaylistBackupViewModel.Factory(container, checkNotNull(backupId), progress),
                        )
                        PlaylistBackupRoute(
                            viewModel = viewModel,
                            onBackClick = onBack,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_BACKUP_ID = "backup_id"

        private const val EXTRA_INBOX_ENTRY_ID = "inbox_entry_id"
        private const val EXTRA_TITLE = "inbox_title"
        private const val EXTRA_ARTWORK = "inbox_artwork"
        private const val EXTRA_SERVICE = "inbox_service"
        private const val EXTRA_OWNER = "inbox_owner"

        fun intent(context: Context, backupId: String): Intent =
            Intent(context, PlaylistBackupActivity::class.java).putExtra(EXTRA_BACKUP_ID, backupId)

        /**
         * A NetEase / QQ Music playlist (or NetEase radio program) kept in the Inbox (YOI-63), on this page: its songs
         * and Copy to an account (the restore sheet), nothing stored as a backup.
         */
        fun inboxPlaylistIntent(context: Context, entryId: String): Intent =
            Intent(context, PlaylistBackupActivity::class.java).putExtra(EXTRA_INBOX_ENTRY_ID, entryId)

        /** The same grown out of its cover on the Inbox's wall ([launchDetailFromDetail]), under the [heading] it has there. */
        internal fun fromWall(context: Context, entryId: String, heading: InboxPlaylistHeading?): Intent =
            inboxPlaylistIntent(context, entryId).setClass(context, FromWall::class.java).apply {
                heading ?: return@apply
                putExtra(EXTRA_TITLE, heading.title)
                putExtra(EXTRA_ARTWORK, heading.artworkUrl)
                putExtra(EXTRA_SERVICE, heading.service?.name)
                putExtra(EXTRA_OWNER, heading.owner)
            }

        internal fun Intent.inboxHeading(): InboxPlaylistHeading? {
            val title = getStringExtra(EXTRA_TITLE) ?: return null
            val service = getStringExtra(EXTRA_SERVICE)?.let { name -> YoinMusicLinkService.entries.firstOrNull { it.name == name } }
            return InboxPlaylistHeading(title, getStringExtra(EXTRA_ARTWORK), service, getStringExtra(EXTRA_OWNER))
        }
    }

    /** Over the page it was opened from, which stays drawn under it: it grows out of its piece there, and goes back. */
    class FromWall : PlaylistBackupActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            installCoveredWindowAnimationGate(intent.detailWindowKey())
            applyDetailCloseTransition()
        }

        @Composable
        override fun Frame(content: @Composable (onBack: () -> Unit) -> Unit) = DetailPageFrame(onLeave = ::finish, content = content)
    }
}
