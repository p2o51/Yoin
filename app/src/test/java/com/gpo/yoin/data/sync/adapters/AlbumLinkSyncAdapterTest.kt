package com.gpo.yoin.data.sync.adapters

import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.sync.ApplyOutcome
import com.gpo.yoin.data.sync.ConflictPolicy
import com.gpo.yoin.data.sync.FileClass
import com.gpo.yoin.data.sync.SkipReason
import com.gpo.yoin.data.sync.SyncFormat
import com.gpo.yoin.data.sync.SyncKinds
import com.gpo.yoin.data.sync.testing.SyncDomainFixtures
import com.gpo.yoin.data.sync.testing.hashOf
import com.gpo.yoin.data.sync.testing.payload
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlbumLinkSyncAdapterTest {
    private val fixtures = SyncDomainFixtures()
    private val adapter = AlbumLinkSyncAdapter(fixtures.db)
    private val dao = fixtures.db.syncDomainDao()

    @After
    fun tearDown() = fixtures.close()

    private val key = SyncFormat.compositeKey("spotify", "al-1", "al-2")

    private fun remote(state: String = "linked", at: Long = 150L) = payload(
        """{"provider":"spotify","albumIdA":"al-1","albumIdB":"al-2","state":"$state","updatedAt":$at,"futureField":1}""",
    )

    @Test
    fun should_declareAPerAccountStateKind_withoutTombstones() {
        assertEquals("album_link", SyncKinds.ALBUM_LINK)
        assertEquals(SyncKinds.ALBUM_LINK, adapter.kind)
        assertTrue(adapter.perAccount)
        assertFalse(adapter.propagatesDeletes)
        assertEquals(FileClass.STATE, adapter.fileClass)
        assertEquals(ConflictPolicy.LWW, adapter.conflictPolicy)
    }

    @Test
    fun should_readBackSameProjection_when_payloadApplied() = runTest {
        val outcome = adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null)

        val row = adapter.readAll("p1").single()
        val expected = hashOf(adapter.project(remote()))
        assertEquals(ApplyOutcome.Applied(expected), outcome)
        assertEquals(expected, hashOf(row.projection))
        assertEquals(key, row.key)
        assertEquals(150L, row.rowTs)
        assertEquals(AlbumLink("p1", "spotify", "al-1", "al-2", "linked", 150L), dao.albumLink("p1", "spotify", "al-1", "al-2"))
    }

    @Test
    fun should_syncAnUnlink_asTheRemovedState() = runTest {
        adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null)
        val linkedHash = hashOf(adapter.readAll("p1").single().projection)

        adapter.apply("p1", key, remote(state = "removed", at = 300L), versionTs = 300L, expectedLocalHash = linkedHash)

        assertEquals("removed", dao.albumLink("p1", "spotify", "al-1", "al-2")?.state)
        assertEquals(300L, adapter.readAll("p1").single().rowTs)
    }

    @Test
    fun should_skipChangedLocally_when_rowDiffersFromExpectedHash() = runTest {
        dao.writeAlbumLink(AlbumLink("p1", "spotify", "al-1", "al-2", "dismissed", 400L))
        val localHash = hashOf(adapter.readAll("p1").single().projection)

        val outcome = adapter.apply("p1", key, remote(), versionTs = 200L, expectedLocalHash = "stale")

        assertEquals(ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, localHash), outcome)
        assertEquals("dismissed", dao.albumLink("p1", "spotify", "al-1", "al-2")?.state)
    }

    @Test
    fun should_keepAccountsApart() = runTest {
        adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null)

        assertEquals(emptyList<Any>(), adapter.readAll("p2"))
    }

    @Test
    fun should_skipUnsupported_when_stateUnknown_orKeyDisagrees() = runTest {
        val future = remote(state = "merged")
        assertEquals(ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null), adapter.apply("p1", key, future, 1L, null))
        assertNull(adapter.project(future))

        val otherKey = SyncFormat.compositeKey("spotify", "al-1", "al-9")
        assertEquals(ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null), adapter.apply("p1", otherKey, remote(), 1L, null))
        val unordered = SyncFormat.compositeKey("spotify", "al-2", "al-1")
        assertEquals(ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null), adapter.apply("p1", unordered, remote(), 1L, null))
        assertNull(dao.albumLink("p1", "spotify", "al-1", "al-2"))
    }

    @Test
    fun should_leaveANewerClientsRowAlone() = runTest {
        dao.writeAlbumLink(AlbumLink("p1", "spotify", "al-1", "al-2", "merged", 400L))

        assertEquals(emptyList<Any>(), adapter.readAll("p1"))
        val outcome = adapter.apply("p1", key, remote(), versionTs = 500L, expectedLocalHash = null)

        assertEquals(ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null), outcome)
        assertEquals("merged", dao.albumLink("p1", "spotify", "al-1", "al-2")?.state)
    }

    @Test
    fun should_neverDeleteARow_onAStrayTombstone() = runTest {
        adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null)
        val hash = hashOf(adapter.readAll("p1").single().projection)

        assertEquals(ApplyOutcome.Skipped(SkipReason.POLICY, hash), adapter.delete("p1", key, expectedLocalHash = hash))
        assertEquals("linked", dao.albumLink("p1", "spotify", "al-1", "al-2")?.state)
        assertEquals(ApplyOutcome.Applied(null), adapter.delete("p1", SyncFormat.compositeKey("spotify", "x", "y"), null))
    }
}
