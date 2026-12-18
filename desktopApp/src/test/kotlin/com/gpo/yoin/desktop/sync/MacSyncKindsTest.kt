package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.shared.sync.SyncKinds
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * YOI-81: Settings › Cloud sync › What syncs says what really syncs. Its lines are [MacSyncKinds]; this pins them to the
 * adapters [MacCloudSync] runs, so a kind given an adapter (or losing one) can't leave the explainer behind again —
 * album scores, reviews, Home layout and album About once synced while the sheet said they didn't.
 */
class MacSyncKindsTest {
    @Test
    fun should_describeExactlyTheKindsTheMacHasAdaptersFor() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val tmp = Files.createTempDirectory("yoin-sync-kinds")
        try {
            val sync = MacCloudSync(LocalStore(null), InMemorySecretStore(), scope, openUrl = {}, syncDir = null, backupDir = tmp, driveBase = null)
            val kinds = sync.adapterKinds()
            assertEquals(kinds.size, kinds.toSet().size, "one adapter a kind: $kinds")
            assertEquals(MacSyncKinds.bothWays + MacSyncKinds.shownOnly, kinds.toSet())
            assertTrue((MacSyncKinds.bothWays intersect MacSyncKinds.shownOnly).isEmpty())
            // What the sheet used to call "kept in your Drive" — they sync both ways on the Mac.
            listOf(SyncKinds.ALBUM_RATING, SyncKinds.ALBUM_REVIEW, SyncKinds.HOME_LAYOUT).forEach { assertTrue(it in MacSyncKinds.bothWays, it) }
            assertTrue(SyncKinds.ALBUM_ABOUT in MacSyncKinds.shownOnly)
            // Album links sync both ways; the phone's song About is kept to show and share.
            assertTrue(SyncKinds.ALBUM_LINK in MacSyncKinds.bothWays)
            assertTrue(SyncKinds.SONG_ABOUT in MacSyncKinds.shownOnly)
            // Still only carried (the sheet's "Kept in your Drive" line).
            listOf(SyncKinds.LYRICS_TRANSLATION, SyncKinds.PLAYLIST_BACKUP).forEach { assertTrue(it !in kinds, it) }
        } finally {
            scope.cancel()
            tmp.toFile().deleteRecursively()
        }
    }
}
