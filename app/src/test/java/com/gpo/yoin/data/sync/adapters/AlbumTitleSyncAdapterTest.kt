package com.gpo.yoin.data.sync.adapters

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.sync.ApplyOutcome
import com.gpo.yoin.data.sync.ConflictPolicy
import com.gpo.yoin.data.sync.FileClass
import com.gpo.yoin.data.sync.SkipReason
import com.gpo.yoin.data.sync.SyncKinds
import com.gpo.yoin.data.sync.testing.SyncDomainFixtures
import com.gpo.yoin.data.sync.testing.hashOf
import com.gpo.yoin.data.sync.testing.payload
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlbumTitleSyncAdapterTest {

    private val fixtures = SyncDomainFixtures()
    private val adapter = AlbumTitleSyncAdapter(fixtures.db)
    private val dao = fixtures.db.albumMemoryTitleDao()

    private val profileId = "profile-1"
    private val key = albumKey(MediaId.PROVIDER_SUBSONIC, "al-42")

    @After
    fun tearDown() = fixtures.close()

    @Test
    fun should_declarePerAccountLwwMetadataWithDeletes_when_inspectingAdapter() {
        assertEquals(SyncKinds.ALBUM_TITLE, adapter.kind)
        assertEquals(FileClass.STATE, adapter.fileClass)
        assertTrue(adapter.perAccount)
        assertTrue(adapter.propagatesDeletes)
        assertEquals(ConflictPolicy.LWW, adapter.conflictPolicy)
    }

    @Test
    fun should_trimTitleAndRoundTripProjectionAndTimestamp_when_applyingAndReadingAll() = runTest {
        val remote = payload("""{"title":"  Summer Nights  "}""")

        val outcome = adapter.apply(profileId, key, remote, versionTs = 5_000L, expectedLocalHash = null)
        val projected = adapter.project(remote)!!
        val expectedHash = hashOf(projected)

        assertEquals(ApplyOutcome.Applied(expectedHash), outcome)
        val stored = dao.get(profileId, MediaId.PROVIDER_SUBSONIC, "al-42")!!
        assertEquals("Summer Nights", stored.title)
        assertEquals(5_000L, stored.updatedAt)

        val rows = adapter.readAll(profileId)
        assertEquals(1, rows.size)
        assertEquals(key, rows.single().key)
        assertEquals(projected, rows.single().projection)
        assertEquals(5_000L, rows.single().rowTs)
    }

    @Test
    fun should_resolveConflictsViaExpectedHashOnApplyAndDelete_when_localStateDiverges() = runTest {
        val first = payload("""{"title":"First Name"}""")
        adapter.apply(profileId, key, first, versionTs = 100L, expectedLocalHash = null)
        val firstHash = hashOf(adapter.project(first))

        // Stale apply with wrong hash is skipped without mutating the DB.
        val skippedApply = adapter.apply(
            profileId,
            key,
            payload("""{"title":"Stale Name"}"""),
            versionTs = 200L,
            expectedLocalHash = "stale-hash",
        )
        assertEquals(ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, firstHash), skippedApply)
        assertEquals("First Name", dao.get(profileId, MediaId.PROVIDER_SUBSONIC, "al-42")?.title)

        // Matching hash updates the title cleanly.
        val second = payload("""{"title":"Updated Name"}""")
        val appliedUpdate = adapter.apply(profileId, key, second, versionTs = 300L, expectedLocalHash = firstHash)
        val secondHash = hashOf(adapter.project(second))
        assertEquals(ApplyOutcome.Applied(secondHash), appliedUpdate)
        assertEquals("Updated Name", dao.get(profileId, MediaId.PROVIDER_SUBSONIC, "al-42")?.title)

        // Delete with wrong hash skips with CHANGED_LOCALLY and preserves the row.
        val skippedDelete = adapter.delete(profileId, key, expectedLocalHash = firstHash)
        assertEquals(ApplyOutcome.Skipped(SkipReason.CHANGED_LOCALLY, secondHash), skippedDelete)
        assertEquals("Updated Name", dao.get(profileId, MediaId.PROVIDER_SUBSONIC, "al-42")?.title)

        // Delete with matching hash removes the row and returns Applied(null).
        val deleted = adapter.delete(profileId, key, expectedLocalHash = secondHash)
        assertEquals(ApplyOutcome.Applied(null), deleted)
        assertNull(dao.get(profileId, MediaId.PROVIDER_SUBSONIC, "al-42"))
        assertTrue(adapter.readAll(profileId).isEmpty())
    }

    @Test
    fun should_skipInvalidPayloadsAndTreatMissingDeletesAsIdempotent_when_inputsAreMalformedOrAbsent() = runTest {
        assertNull(adapter.project(payload("""{"title":"   "}""")))
        assertNull(adapter.project(payload("""{}""")))

        assertEquals(
            ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null),
            adapter.apply(profileId, "malformed-key", payload("""{"title":"Ok"}"""), 1L, null),
        )
        assertEquals(
            ApplyOutcome.Skipped(SkipReason.UNSUPPORTED, null),
            adapter.apply(profileId, key, payload("""{"title":"  "}"""), 1L, null),
        )

        // Deleting an already-absent row or malformed key is an idempotent no-op.
        assertEquals(ApplyOutcome.Applied(null), adapter.delete(profileId, key, expectedLocalHash = "any"))
        assertEquals(ApplyOutcome.Applied(null), adapter.delete(profileId, "malformed-key", expectedLocalHash = null))
    }
}
