package com.gpo.yoin.shared.sync.adapters

import com.gpo.yoin.shared.sync.ApplyOutcome
import com.gpo.yoin.shared.sync.CanonicalJson
import com.gpo.yoin.shared.sync.ConflictPolicy
import com.gpo.yoin.shared.sync.FileClass
import com.gpo.yoin.shared.sync.InMemorySyncStore
import com.gpo.yoin.shared.sync.SkipReason
import com.gpo.yoin.shared.sync.SyncFormat
import com.gpo.yoin.shared.sync.SyncKinds
import com.gpo.yoin.shared.sync.testing.FakeSyncDomain
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The shared port of Android's AlbumLinkSyncAdapter (app/src/test/.../AlbumLinkSyncAdapterTest, PR #389): the same
 * kind, key, payload and rules, so iOS and Android round-trip each other's album links.
 */
class AlbumLinkSyncAdapterTest {
    private val domain = FakeSyncDomain()
    private val adapter = AlbumLinkSyncAdapter(domain)
    private val key = SyncFormat.compositeKey("spotify", "al-1", "al-2")

    private fun payload(json: String) = Json.parseToJsonElement(json).jsonObject

    private fun remote(state: String = "linked", at: Long = 150L) = payload(
        """{"provider":"spotify","albumIdA":"al-1","albumIdB":"al-2","state":"$state","updatedAt":$at,"futureField":1}""",
    )

    private fun hashOf(o: JsonObject?) = o?.let(CanonicalJson::hash)

    @Test
    fun should_declareAPerAccountStateKind_withoutTombstones() {
        assertEquals("album_link", SyncKinds.ALBUM_LINK)
        assertEquals(SyncKinds.ALBUM_LINK, adapter.kind)
        assertTrue(adapter.perAccount)
        assertFalse(adapter.propagatesDeletes)
        assertEquals(FileClass.STATE, adapter.fileClass)
        assertEquals(ConflictPolicy.LWW, adapter.conflictPolicy)
        assertTrue(SharedSyncAdapters.create(FakeSyncDomain(), InMemorySyncStore()).any { it.kind == SyncKinds.ALBUM_LINK })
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
        assertEquals(AlbumLinkRow("spotify", "al-1", "al-2", "linked", 150L), domain.albumLink("p1", "spotify", "al-1", "al-2"))
        assertEquals(setOf("provider", "albumIdA", "albumIdB", "state", "updatedAt"), row.projection.keys)
    }

    @Test
    fun should_syncAnUnlink_asTheRemovedState() = runTest {
        adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null)
        val linkedHash = hashOf(adapter.readAll("p1").single().projection)

        adapter.apply("p1", key, remote(state = "removed", at = 300L), versionTs = 300L, expectedLocalHash = linkedHash)

        assertEquals("removed", domain.albumLink("p1", "spotify", "al-1", "al-2")?.state)
        assertEquals(300L, adapter.readAll("p1").single().rowTs)
    }

    @Test
    fun should_skipChangedLocally_when_rowDiffersFromExpectedHash() = runTest {
        domain.putAlbumLink("p1", AlbumLinkRow("spotify", "al-1", "al-2", "dismissed", 400L))
        val localHash = hashOf(adapter.readAll("p1").single().projection)

        val outcome = adapter.apply("p1", key, remote(), versionTs = 200L, expectedLocalHash = "stale")

        assertEquals(ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, localHash), outcome)
        assertEquals("dismissed", domain.albumLink("p1", "spotify", "al-1", "al-2")?.state)
    }

    @Test
    fun should_keepAccountsApart() = runTest {
        adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null)

        assertEquals(emptyList(), adapter.readAll("p2"))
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
        assertNull(domain.albumLink("p1", "spotify", "al-1", "al-2"))
    }

    @Test
    fun should_leaveANewerClientsRowAlone() = runTest {
        domain.putAlbumLink("p1", AlbumLinkRow("spotify", "al-1", "al-2", "merged", 400L))

        assertEquals(emptyList(), adapter.readAll("p1"))
        val outcome = adapter.apply("p1", key, remote(), versionTs = 500L, expectedLocalHash = null)

        assertEquals(ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null), outcome)
        assertEquals("merged", domain.albumLink("p1", "spotify", "al-1", "al-2")?.state)
    }

    @Test
    fun should_neverDeleteARow_onAStrayTombstone() = runTest {
        adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null)
        val hash = hashOf(adapter.readAll("p1").single().projection)

        assertEquals(ApplyOutcome.Skipped(SkipReason.POLICY, hash), adapter.delete("p1", key, expectedLocalHash = hash))
        assertEquals("linked", domain.albumLink("p1", "spotify", "al-1", "al-2")?.state)
        assertEquals(ApplyOutcome.Applied(null), adapter.delete("p1", SyncFormat.compositeKey("spotify", "x", "y"), null))
    }

    @Test
    fun should_failTheRecord_when_theWriteDoesNotPersist() = runTest {
        domain.failWrites = true
        val failed = runCatching { adapter.apply("p1", key, remote(), versionTs = 150L, expectedLocalHash = null) }
        assertTrue(failed.exceptionOrNull() is SyncDomainWriteException)
        assertNull(domain.albumLink("p1", "spotify", "al-1", "al-2"))
    }
}
